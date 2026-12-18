package net.cumba.datatable.provider.sas.xpt;

import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_CREATED;
import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_MODIFIED;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableColumnMeta.DataTableColumnMetaBuilder;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.DataTableMeta.DataTableMetaBuilder;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.help.CDT;
import net.cumba.datatable.help.URIHelper;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.impl.io.LocalFileUris;
import net.cumba.datatable.impl.provider.AbstractDataTableProvider;
import net.cumba.datatable.impl.provider.AbstractTableDataParser;
import net.cumba.datatable.impl.provider.DataTableMetaSupport;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.io.Property;
import net.cumba.datatable.library.ILibraryMember;
import net.cumba.datatable.provider.IDataTableProvider;
import net.cumba.datatable.provider.sas.SasFormatSpelling;
import net.cumba.datatable.provider.sas.SasTextDecoding;
import net.cumba.datatable.provider.sas.SasTextDecoding.UndecodableTextException;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryMember;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import net.cumba.sasutils.TextDecodingException;
import net.cumba.sasutils.VariableType;
import net.cumba.sasutils.xpt.DatasetXpt;
import net.cumba.sasutils.xpt.LibraryXpt;
import net.cumba.sasutils.xpt.ParserXpt;
import net.cumba.sasutils.xpt.VariableXpt;
import net.cumba.sasutils.xpt.XptConstants;
import net.cumba.sasutils.xpt.XptFormatException;
import org.jspecify.annotations.Nullable;

/**
 * A data table provider that reads SAS XPT (v5 transport) files using the sas-utils library.
 * Supports multi-dataset XPT libraries via URI fragments. Rows are loaded in slices of 5,000 and
 * columns are processed concurrently using {@link CompletableFuture}.
 */
public class XptTableProvider extends AbstractDataTableProvider
{

    private static final Logger LOGGER = System.getLogger(XptTableProvider.class.getName());

    /** Every XPT record is 80 bytes long (TS-140). */
    private static final int XPT_RECORD = 80;

    /** The start of the record that opens a member: its member header record. */
    private static final byte[] NEXT_MEMBER_TAG = (XptConstants.HEADER_TAG
            + "MEMBER  HEADER RECORD").getBytes(StandardCharsets.US_ASCII);

    /**
     * Renders the header's created/modified stamps. SAS stores them without a time zone, so the
     * wall-clock value is formatted as is; no zone conversion is applied.
     */
    private static final DateTimeFormatter META_TIMESTAMP = DateTimeFormatter
            .ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);

    /**
     * Charset to use when decoding character values from the XPT file. XPT v5 officially supports
     * only 7-bit ASCII, but SAS writes values using the session encoding without recording it in
     * the file, so the user must pick one.
     */
    public static final Property PROP_CHARSET = Property.forOneOfOrCustom(//
            "Charset", //
            "Character set used to decode string variables and labels in the XPT file; XPT does"
                    + " not record one. A value the charset cannot decode fails the load and names"
                    + " the variable and row. ISO-8859-1 decodes every byte and the windows-125x"
                    + " charsets almost every byte, so a wrong choice there usually shows as wrong"
                    + " characters, not as an error. The list is a set of common suggestions; any"
                    + " JVM-supported charset name may be entered.", //
            StandardCharsets.UTF_8.name(), //
            StandardCharsets.UTF_8.name(), //
            "US-ASCII", //
            "ISO-8859-1", //
            "windows-1252", //
            "windows-1250", //
            "windows-1251", //
            "Shift_JIS", //
            "GB2312", //
            "Big5", //
            "EUC-JP", //
            "EUC-KR");

    private static final List<Property> FILE_PROPERTIES = List.of(PROP_CHARSET);

    /**
     * The charset to be used when parsing character values from the XPT file.<br/>
     * The SAS v5 XPORT engine officially supports only latin1 7bit chars, but SAS itself simply
     * exports the data with the session encoding. Unfortunately XPT does not store the used
     * encoding.<br/>
     * We use UTF-8 as default here as this is the standard encoding in most recent versions of SAS.
     */
    @Getter
    @Setter
    private Charset charset = ObservationIteratorXpt.DEFAULT_CHARSET;

    /**
     * Whether the dataset being read is a member of an XPT library opened as such, whose charset
     * the library fixed (XU-Q6): an undecodable value then tells the user to reopen the library.
     */
    private boolean libraryMember;

    /** The remedy an undecodable value of a single file names (XU-P4). */
    static final String REMEDY_FILE = "Reopen the file and choose its charset in the \"Charset\""
            + " option.";

    /** The remedy an undecodable value of a library member names (XU-Q6). */
    static final String REMEDY_MEMBER = "Reopen the library with another Charset.";

    /**
     * Maps a {@code file:} URI with a host to its path: {@code Path::of}, the UNC path on Windows
     * (it refuses every host elsewhere). A test injects one that accepts a host on any platform
     * (PLAN-file-uri-unc-access FU5).
     */
    Function<URI, Path> hostResolver = Path::of;

    /**
     * Creates the provider, which names and describes itself: {@code getName()} and
     * {@code getDescription()} are non-null by the {@code IGenericProvider} contract (RB1 #3).
     */
    // this-escape: the base's setters are final and only assign their field
    @SuppressWarnings("this-escape")
    public XptTableProvider()
    {
        setName("XptTableProvider");
        setDescription("Provides SAS v5 XPORT files as data tables.");
    }


    /**
     * Resolve a {@link Charset} from the given property map: a blank or absent value is
     * {@link ObservationIteratorXpt#DEFAULT_CHARSET}; any other value must name a charset the JVM
     * supports (owner ruling XU-Q2: the user's choice is never silently replaced).
     *
     * @throws IOException
     *             if the value is not a legal charset name or the JVM does not support it; the
     *             message names the value and the "Charset" option
     */
    public static Charset resolveCharset(@Nullable Map<Property, String> aProperties)
        throws IOException
    {
        if (aProperties == null)
        {
            return ObservationIteratorXpt.DEFAULT_CHARSET;
        }
        String requested = aProperties.get(PROP_CHARSET);
        // NullAway does not narrow through CDT.isBlankOrNull (it carries no @Contract), so the
        // non-blank arm is asserted explicitly; Property.defaultValue() is non-null by record
        // component.
        String name = CDT.isBlankOrNull(requested) ? PROP_CHARSET.defaultValue()
                : Objects.requireNonNull(requested).trim();
        boolean supported;
        try
        {
            supported = Charset.isSupported(name);
        }
        catch (IllegalArgumentException ex)
        {
            throw new IOException("The \"Charset\" option names '" + name
                    + "', which is not a legal charset name.", ex);
        }
        if (!supported)
        {
            throw new IOException("The \"Charset\" option names '" + name
                    + "', which this Java runtime does not support.");
        }
        return Charset.forName(name);
    }


    /**
     * {@inheritDoc}
     */
    @Override
    public List<FileInfo> getSupportedFileInfos()
    {
        return XptProviderSupplier.FIS;
    }


    @Override
    public List<Property> getProviderProperties(URI aUri, @Nullable FileInfo aFileInfo)
    {
        return FILE_PROPERTIES;
    }


    @Override
    public List<Property> getProviderProperties(ILibraryMember aMember,
            @Nullable FileInfo aFileInfo)
    {
        if (aMember instanceof XptLibraryMember)
        {
            return Collections.emptyList();
        }
        return FILE_PROPERTIES;
    }


    @Override
    public IDataTable provide(URI aUri, @Nullable FileInfo aFileInfo,
            Map<Property, String> aProperties)
        throws IOException
    {
        setCharset(resolveCharset(aProperties));
        libraryMember = false;
        return provide(aUri, aFileInfo);
    }


    @Override
    public @Nullable IDataTable provide(ILibraryMember aMember, @Nullable FileInfo aFileInfo,
            Map<Property, String> aProperties)
        throws IOException
    {
        if (aMember instanceof XptLibraryMember xptMember && xptMember.getCharset() != null)
        {
            setCharset(xptMember.getCharset());
            libraryMember = true;
        }
        else
        {
            setCharset(resolveCharset(aProperties));
            libraryMember = false;
        }
        return provide(aMember, aFileInfo);
    }


    /**
     * The metadata-only read adopts the charset property exactly like
     * {@link #provide(URI, FileInfo, Map)}, so it reports the charset a load would decode with (the
     * interface default drops the properties).
     */
    @Override
    public DataTableMeta provideMetaData(URI aUri, @Nullable FileInfo aFileInfo,
            Map<Property, String> aProperties)
        throws IOException
    {
        setCharset(resolveCharset(aProperties));
        libraryMember = false;
        return provideMetaData(aUri, aFileInfo);
    }


    /**
     * The metadata-only read of a library member: the member's own charset first (chosen when its
     * library was opened), else the property — exactly like
     * {@link #provide(ILibraryMember, FileInfo, Map)}.
     */
    @Override
    public DataTableMeta provideMetaData(ILibraryMember aMember, @Nullable FileInfo aFileInfo,
            Map<Property, String> aProperties)
        throws IOException
    {
        if (aMember instanceof XptLibraryMember xptMember && xptMember.getCharset() != null)
        {
            setCharset(xptMember.getCharset());
            libraryMember = true;
        }
        else
        {
            setCharset(resolveCharset(aProperties));
            libraryMember = false;
        }
        return provideMetaData(aMember, aFileInfo);
    }


    /**
     * {@inheritDoc}
     */
    @Override
    @SuppressWarnings("PMD.EmptyCatchBlock")
    public IDataTable provide(URI aUri, @Nullable FileInfo aFileInfo) throws IOException
    {
        String fragment = aUri.getFragment();

        if ("file".equalsIgnoreCase(aUri.getScheme()))
        {
            // F-prov-16: strip the fragment for BOTH arms. new File(URI) rejects any URI that has
            // a fragment component at all, so a blank-but-present one ("...adsl.xpt#") classified
            // as "no fragment" here used to reach it and die with an IllegalArgumentException
            // instead of opening the file's first dataset.
            URI noFragment = URIHelper.replaceFragment(aUri, null);
            if (CDT.isBlankOrNull(fragment))
            {
                return provide(aUri, LocalFileUris.asFile(noFragment, hostResolver));
            }
            return provide(aUri, LocalFileUris.asFile(noFragment, hostResolver), fragment);
        }

        File f = downloadToFile(aUri);
        f.deleteOnExit();
        try
        {
            if (CDT.isBlankOrNull(fragment))
            {
                return provide(aUri, f);
            }
            else
            {
                return provide(aUri, f, fragment);
            }
        }
        finally
        {
            try
            {
                Files.deleteIfExists(f.toPath());
            }
            catch (IOException _)
            {
                // best-effort cleanup
            }
        }
    }


    @SuppressWarnings("PMD.EmptyCatchBlock")
    @Override
    public DataTableMeta provideMetaData(URI aUri, @Nullable FileInfo aFileInfo) throws IOException
    {
        String fragment = aUri.getFragment();

        if ("file".equalsIgnoreCase(aUri.getScheme()))
        {
            // ⚠ The caller's own file — NOT ours to delete. This path returns before the cleanup
            // below is even reachable, which is the whole point: see the note on that finally.
            // F-prov-16: unconditionally fragment-free, because new File(URI) rejects a URI with
            // any fragment component, a blank one included.
            URI uri = URIHelper.replaceFragment(aUri, null);
            return buildMetaFrom(LocalFileUris.asFile(uri, hostResolver), aUri, fragment);
        }

        File f = downloadToFile(aUri);
        f.deleteOnExit();
        try
        {
            return buildMetaFrom(f, aUri, fragment);
        }
        finally
        {
            // ⚠⚠ Reachable ONLY on the download path, so `f` is provably a temp file we created.
            // Do NOT restructure this into a single exit guarded by an `isTemporary` flag: the
            // flag then becomes the only thing between this line and the caller's dataset, and
            // one desynchronised branch silently deletes the user's data. A mutation run proved
            // the blast radius by flipping exactly such a flag and eating a committed fixture.
            // Note the delete is merely PROMPT cleanup — deleteOnExit above already guarantees
            // it — so the upside here is small and the downside is unbounded. Keep the local
            // case out of this block by construction, as provide(URI, FileInfo) above and
            // ParquetTableProvider both do.
            try
            {
                Files.deleteIfExists(f.toPath());
            }
            catch (IOException _)
            {
                // best-effort cleanup
            }
        }
    }


    /**
     * Parse the XPT library in {@code aFile} and build the {@link DataTableMeta} for the dataset
     * the URI selects, without reading any observations.
     *
     * <p>
     * Extracted so {@link #provideMetaData(URI, FileInfo)} can serve a caller-owned file and a
     * downloaded temp file from two separate exits, rather than one exit that has to decide at
     * runtime which kind of file it is holding.
     * </p>
     *
     * @param aFile
     *            the local XPT file to parse, whoever owns it.
     * @param aUri
     *            the original URI, used for the table metadata.
     * @param aFragment
     *            the dataset name selected by the URI fragment, or blank for the first dataset.
     * @return the metadata for the selected dataset.
     * @throws net.cumba.sasutils.xpt.XptFormatException
     *             if the file is not a well-formed XPT file.
     * @throws IOException
     *             if the file cannot be read, holds no datasets, or none matching
     *             {@code aFragment}.
     */
    private DataTableMeta buildMetaFrom(File aFile, URI aUri, @Nullable String aFragment)
        throws IOException
    {
        LibraryXpt library = new ParserXpt().parseLibrary(aFile, true, getCharset());
        if (library.getDatasets().isEmpty())
        {
            throw new IOException("XPT file contains no datasets");
        }

        DatasetXpt ds;
        if (CDT.isBlankOrNull(aFragment))
        {
            ds = library.getDatasets().get(0);
        }
        else
        {
            ds = library.getDatasets().stream()//
                    .filter(d -> d.getName().equalsIgnoreCase(aFragment))//
                    .findAny()//
                    .orElseThrow(() -> new IOException(
                            "XPT file does not contain dataset: " + aFragment));
        }

        requireReadable(ds);
        return buildMeta(aUri, ds, headerRowCount(aFile, library.getDatasets(), ds));
    }


    /**
     * Build a {@link DataTableMeta} from a pre-parsed XPT dataset descriptor without iterating any
     * observations.
     *
     * @throws net.cumba.sasutils.xpt.XptFormatException
     *             if the member's NAMESTR records carry a defect ({@link DatasetXpt#getDefect()}).
     */
    protected DataTableMeta buildMeta(URI aUri, DatasetXpt aDataSet) throws IOException
    {
        return buildMeta(aUri, aDataSet, -1);
    }


    /**
     * {@link #buildMeta(URI, DatasetXpt)} with the member's record count when it is known
     * ({@link #headerRowCount}): a positive count becomes the meta's row count and total row count,
     * as Dataset-JSON states its records in its header (UT-C6-1).
     */
    private DataTableMeta buildMeta(URI aUri, DatasetXpt aDataSet, long aHeaderRows)
        throws IOException
    {
        requireReadable(aDataSet);
        DataTableMetaSupport dtms = new DataTableMetaSupport(getMetadata());

        dtms.setTable(aUri, aDataSet.getName());
        dtms.setFileFormat("XPORT", "5");
        dtms.setDatasetSize(aUri);

        List<VariableXpt> vars = aDataSet.getVariables();
        for (int i = 0; i < vars.size(); i++)
        {
            addColumn(dtms, vars.get(i), i, aUri);
        }

        applyTableMetaData(dtms, aDataSet);
        if (aHeaderRows > 0)
        {
            dtms.getTableMeta().rowCount(aHeaderRows).totalRowCount(aHeaderRows);
        }

        return dtms.getTableMeta().build();
    }


    /**
     * The number of observations a load of member {@code aDataSet} reads, computed from the layout
     * alone (UT-C6-1): XPT v5 states no record count, but its records are fixed-size. The member's
     * data section runs from its observation start to the next member's header record (the file's
     * end for the last member), and holds {@code floor(length / observation size)} whole frames.
     * The frames are not read; at most the section's last record (or, for an observation longer
     * than a record, the bytes past its last whole frame) and the next member's tag are.
     * <p>
     * The count applies the framing rule of {@code ObservationFrameReaderXpt}, which the load uses:
     * the blank padding of the last 80-byte record is not data, and an all-blank frame that lies
     * wholly in that record with only blanks after it is padding too - so the trailing frames of
     * blanks in the last record are not counted, exactly as the load does not deliver them. The
     * member's first frame is never padding (SAS reads an all-blank member of one record as 1 row),
     * so a non-empty section counts at least 1. File size and observation size alone cannot give
     * that count; the last record's bytes can. The count is SAS's {@code %XPT2LOC}'s on every
     * SAS-written member measured; SAS's {@code LIBNAME XPORT} engine differs on some multi-record
     * members because it drops records - a known SAS defect, not followed
     * (PLAN-bugfix-xpt-reader-trailing-blank-rows.md, TB-Q1 (a)).
     * </p>
     * <p>
     * Every layout the count cannot be exact for answers {@code -1} (unknown), never a guess: a
     * data section that is not a whole number of 80-byte records (TS-140 pads every record), a next
     * member whose header record is not where its parsed layout puts it, non-blank bytes after the
     * last whole frame (a truncated or malformed member, which the load refuses or reads
     * otherwise), a member without variables.
     * </p>
     *
     * @param aFile
     *            the parsed XPT file.
     * @param aMembers
     *            the members the parser found in it, in file order.
     * @param aDataSet
     *            the member, one of {@code aMembers}.
     * @return the number of observations; {@code -1} when it cannot be computed exactly.
     * @throws IOException
     *             if the file cannot be read.
     */
    static long headerRowCount(File aFile, List<DatasetXpt> aMembers, DatasetXpt aDataSet)
        throws IOException
    {
        int index = -1;
        for (int i = 0; i < aMembers.size() && index < 0; i++)
        {
            if (aMembers.get(i) == aDataSet)
            {
                index = i;
            }
        }
        long observation = observationSize(aDataSet);
        if (index < 0 || observation <= 0)
        {
            return -1;
        }
        long start = aDataSet.getObservationStartByte();
        boolean last = index == aMembers.size() - 1;
        long end;
        if (last)
        {
            end = aFile.length();
        }
        else
        {
            DatasetXpt next = aMembers.get(index + 1);
            // TS-140: the member header, descriptor header, two descriptor records and the NAMESTR
            // header (5 records), the NAMESTR records padded to a record, the OBS header record.
            long namestrs = 140L * next.getVariables().size();
            long header = 5L * XPT_RECORD + roundUpToRecord(namestrs) + XPT_RECORD;
            end = next.getObservationStartByte() - header;
        }
        long length = end - start;
        if (length < 0 || length % XPT_RECORD != 0)
        {
            return -1;
        }
        long frames = length / observation;
        long remainder = length - frames * observation;
        int tailLength = (int) Math.min(length, Math.max(XPT_RECORD, remainder));
        byte[] tail = new byte[tailLength];
        byte[] tag = new byte[NEXT_MEMBER_TAG.length];
        try (RandomAccessFile in = new RandomAccessFile(aFile, "r"))
        {
            in.seek(end - tailLength);
            in.readFully(tail);
            if (!last)
            {
                in.readFully(tag);
                if (!Arrays.equals(tag, NEXT_MEMBER_TAG))
                {
                    return -1;
                }
            }
        }
        // tail[i] is the section's byte (length - tailLength + i)
        long tailStart = length - tailLength;
        if (!blankFrom(tail, frames * observation - tailStart))
        {
            return -1;
        }
        long rows = frames;
        if (observation < XPT_RECORD)
        {
            // the frames wholly in the last record, from the back, while they are blank: each is
            // the padding the load stops at (blanks after it up to the record's end, checked by
            // the previous step) - except the member's first frame, which the load returns as a
            // row even when blank (an all-blank member of one record reads 1 row, as in SAS)
            while (rows > 1 && (rows - 1) * observation >= length - XPT_RECORD
                    && blankFrom(tail, (rows - 1) * observation - tailStart))
            {
                rows--;
            }
        }
        return rows;
    }


    /** The packed size of one observation: the variables' lengths, as the load frames them. */
    private static long observationSize(DatasetXpt aDataSet)
    {
        long size = 0;
        for (VariableXpt v : aDataSet.getVariables())
        {
            size += v.getLength();
        }
        return size;
    }


    private static long roundUpToRecord(long aBytes)
    {
        return (aBytes + XPT_RECORD - 1) / XPT_RECORD * XPT_RECORD;
    }


    /** Whether every byte of {@code aBytes} from {@code aFrom} on is the ASCII blank. */
    private static boolean blankFrom(byte[] aBytes, long aFrom)
    {
        for (int i = (int) aFrom; i < aBytes.length; i++)
        {
            if (aBytes[i] != ObservationIteratorXpt.SENTINEL)
            {
                return false;
            }
        }
        return true;
    }


    /**
     * Read the first dataset from the given XPT file.
     *
     * @param aUri
     *            the original URI (used for metadata).
     * @param aFile
     *            the XPT file.
     * @return the parsed data table.
     * @throws net.cumba.sasutils.xpt.XptFormatException
     *             if the file is not a well-formed XPT file, or is truncated inside an observation.
     * @throws IOException
     *             in case of any I/O error.
     */
    public IDataTable provide(URI aUri, File aFile) throws IOException
    {
        LibraryXpt library = new ParserXpt().parseLibrary(aFile, false, getCharset());

        if (library.getDatasets().isEmpty())
        {
            throw new IOException("XPT file contains no datasets");
        }
        DatasetXpt ds = library.getDatasets().get(0);

        return provide(aUri, aFile, ds);
    }


    /**
     * Read a specific named dataset from the given XPT file.
     *
     * @param aFile
     *            the XPT file.
     * @param aUri
     *            the original URI (used for metadata).
     * @param aDataSetName
     *            the dataset name to look up (case-insensitive).
     * @return the parsed data table.
     * @throws net.cumba.sasutils.xpt.XptFormatException
     *             if the file is not a well-formed XPT file, or is truncated inside an observation.
     * @throws IOException
     *             in case of any I/O error, or if the named dataset is not present in the file.
     */
    public IDataTable provide(URI aUri, File aFile, String aDataSetName) throws IOException
    {
        LibraryXpt library = new ParserXpt().parseLibrary(aFile, true, getCharset());

        Optional<DatasetXpt> ds = library.getDatasets().stream()
                .filter(d -> d.getName().equalsIgnoreCase(aDataSetName)).findAny();

        if (ds.isPresent())
        {
            return provide(aUri, aFile, ds.get());
        }
        throw new IOException("XPT file does not contain dataset: " + aDataSetName);
    }


    /**
     * Read a specific dataset from the given XPT file into an {@link IDataTable}.
     *
     * @param aFile
     *            the XPT file.
     * @param aUri
     *            the original URI (used for metadata).
     * @param aDataSet
     *            the parsed dataset descriptor.
     * @return the parsed data table.
     * @throws net.cumba.sasutils.xpt.XptFormatException
     *             if the member's NAMESTR records carry a defect ({@link DatasetXpt#getDefect()}),
     *             or the file is truncated inside an observation.
     * @throws IOException
     *             in case of any I/O error.
     */
    public IDataTable provide(URI aUri, File aFile, DatasetXpt aDataSet) throws IOException
    {
        requireReadable(aDataSet);
        if (aDataSet.getVariables().isEmpty())
        {
            // SAS writes such a member with an empty data section and reads it as 0 rows; a table
            // needs a column, so say what the member is instead of letting the table parser
            // fail with an unrelated "At least 1 column must be specified!".
            // name the member also for a plain file URI, which opens the file's first member
            String file = sourceLabel(aUri, aDataSet);
            String member = file.endsWith("#" + aDataSet.getName()) ? file
                    : file + "#" + aDataSet.getName();
            throw new IOException(member
                    + " has no variables: SAS reads it as 0 rows, and a table needs at least one"
                    + " column.");
        }
        DataTableMetaSupport dtms = new DataTableMetaSupport(getMetadata());

        dtms.setTable(aUri, aDataSet.getName());
        dtms.setFileFormat("XPORT", "5");
        // aFile is what was actually parsed: for a non-file URI provide(URI, FileInfo) downloads
        // to a temp file first, so this reports a real size where stat'ing the URI reports none.
        dtms.setDatasetSize(aFile, aUri);
        List<VariableXpt> vars = aDataSet.getVariables();

        for (int i = 0; i < vars.size(); i++)
        {
            addColumn(dtms, vars.get(i), i, aUri);
        }

        applyTableMetaData(dtms, aDataSet);

        DataTableMeta meta = dtms.getTableMeta().build();

        XptTableDataParser tableParser = new XptTableDataParser(this, meta,
                sourceLabel(aUri, aDataSet), charsetOrigin(), remedy());

        // 262_144 = 256*1024
        try (FileInputStream fin = new FileInputStream(aFile);
                BufferedInputStream bin = new BufferedInputStream(fin, 262_144))
        {
            ObservationIteratorXpt iter = new ObservationIteratorXpt(aDataSet, getCharset(), bin);

            while (iter.hasNext())
            {
                tableParser.addDataRow(iter.next());
            }
        }
        catch (IllegalStateException ex)
        {
            // F-D16: ObservationIteratorXpt wraps underlying IOExceptions as
            // IllegalStateException to honour the Iterator contract. Restore the declared
            // throws IOException by unwrapping the cause where present.
            if (ex.getCause() instanceof IOException ioe)
            {
                // The iterator's wrapper survives as a suppressed exception.
                ioe.addSuppressed(ex);
                throw ioe;
            }
            throw ex;
        }

        return tableParser.completeTable();

    }


    /**
     * {@link DatasetXpt#requireReadable()}, adding the remedy when the member's defect is a label
     * the charset cannot decode (F4): choose another Charset, or reopen the library (XU-Q6).
     */
    private void requireReadable(DatasetXpt aDataSet) throws IOException
    {
        try
        {
            aDataSet.requireReadable();
        }
        catch (XptFormatException e)
        {
            if (hasCause(e, TextDecodingException.class))
            {
                throw new XptFormatException(
                        e.getMessage() + " (" + charsetOrigin() + "). " + remedy(), e);
            }
            throw e;
        }
    }


    private static boolean hasCause(Throwable aThrowable, Class<? extends Throwable> aType)
    {
        for (Throwable t = aThrowable; t != null; t = t.getCause())
        {
            if (aType.isInstance(t))
            {
                return true;
            }
        }
        return false;
    }


    /** Where the charset came from, for an undecodable value's message (XU-P4). */
    private String charsetOrigin()
    {
        return libraryMember ? "the library's \"Charset\" option" : "the \"Charset\" option";
    }


    private String remedy()
    {
        return libraryMember ? REMEDY_MEMBER : REMEDY_FILE;
    }


    /** The file name, or {@code file#MEMBER} when the URI selects a member. */
    static String sourceLabel(URI aUri, DatasetXpt aDataSet)
    {
        String path = aUri.getPath();
        String name = CDT.isBlankOrNull(path) ? aUri.toString()
                : path.substring(path.lastIndexOf('/') + 1);
        boolean selectsMember = !CDT.isBlankOrNull(aUri.getFragment());
        return selectsMember ? name + "#" + aDataSet.getName() : name;
    }


    /**
     * Create a new {@link CachedDataTableColumn} for the given column metadata.
     *
     * @param aMeta
     *            the column metadata.
     * @return the new column instance.
     */
    protected CachedDataTableColumn createColumnFor(DataTableColumnMeta aMeta)
    {
        return new CachedDataTableColumn(aMeta.getIndex(), aMeta.getType());
    }


    protected void addColumn(DataTableMetaSupport aSupport, VariableXpt aVariable, int aIndex,
            URI aUri)
    {
        DataValueType type;
        String nativeType = aVariable.getType().toString();
        if (aVariable.getType() == VariableType.NUMERIC)
        {
            type = DataValueType.DOUBLE;
        }
        else
        {
            type = DataValueType.STRING;
        }

        String columnName = aVariable.getName();
        if (columnName == null)
        {
            columnName = "V" + (aIndex + 1);
            LOGGER.log(Level.WARNING, "XPT column %d has no name; using fallback '%s' (uri=%s)"
                    .formatted(aIndex, columnName, aUri));
        }

        DataTableColumnMetaBuilder b = aSupport.addColumn(columnName, type)//
                .nativeType(nativeType)//
                .length(aVariable.getLength());

        String dispFmt = getFullFormatName(aVariable);

        if (!CDT.isBlankOrNull(dispFmt))
        {
            b.displayFormat(dispFmt);
        }

        if (!CDT.isBlankOrNull(aVariable.getLabel()))
        {
            b.label(aVariable.getLabel());
        }
    }


    protected void applyTableMetaData(DataTableMetaSupport aSupport, DatasetXpt aDataSet)
    {
        // XPT records no encoding (E3): the charset decoded with, CONFIGURED when it is not the
        // property's default.
        Charset effective = getCharset();
        aSupport.setEncoding(effective.name(), DataTableMetaSupport
                .requestedCharsetSource(effective, Charset.forName(PROP_CHARSET.defaultValue())));
        DataTableMetaBuilder b = aSupport.getTableMeta();

        if (aDataSet.getCreated() != null)
        {
            b.addMetaData(META_KEY_CREATED, META_TIMESTAMP.format(aDataSet.getCreated()));
        }
        if (aDataSet.getModified() != null)
        {
            b.addMetaData(META_KEY_MODIFIED, META_TIMESTAMP.format(aDataSet.getModified()));
        }
        // The one place the data set label is set, for the load and the metadata read alike; a
        // blank one leaves a define pre-fill in place.
        String dsLabel = aDataSet.getLabel();
        if (dsLabel != null && !CDT.isBlankOrNull(dsLabel))
        {
            b.label(dsLabel);
        }
    }


    /**
     * The SAS display format stored in the XPT variable's NAMESTR record ({@code nform},
     * {@code nfl}, {@code nfd}), spelled by {@link SasFormatSpelling#assemble}. SAS's plain number
     * format {@code w.d} is stored with a blank name and comes back as {@code 8.} / {@code 8.1}; a
     * blank name without a width, or on a character column, is no format (no synthetic {@code $w.}
     * default is produced). {@code XptLibraryProvider} and the BDAT provider spell through the same
     * helper.
     *
     * @param aVariable
     *            the XPT variable descriptor.
     * @return the format string (e.g. "BEST12.2", "DATE9.", "8.1"), or {@code null} when the
     *         variable has no stored format.
     */
    protected @Nullable String getFullFormatName(VariableXpt aVariable)
    {
        return SasFormatSpelling.assemble(aVariable.getFormatTypeString(),
                aVariable.getFormatLength(), aVariable.getFormatDecimals(),
                aVariable.getType() == VariableType.NUMERIC);
    }

    private static class XptTableDataParser extends AbstractTableDataParser<XptObservation>
    {

        private final String source;

        private final String charsetOrigin;

        private final String remedy;

        XptTableDataParser(@NonNull IDataTableProvider aProvider, @NonNull DataTableMeta aMeta,
                String aSource, String aCharsetOrigin, String aRemedy)
        {
            super(aProvider, aMeta);
            source = aSource;
            charsetOrigin = aCharsetOrigin;
            remedy = aRemedy;
        }


        @Override
        protected void addData2Column(List<XptObservation> aRowSlice, int aColumnIndex,
                DataTableColumnMeta aMetaColumn, CachedDataTableColumn aDataColumn)
        {
            int rowCount = aRowSlice.size();
            for (int ridx = 0; ridx < rowCount; ridx++)
            {
                XptObservation obs = aRowSlice.get(ridx);
                Object val;
                try
                {
                    val = obs.getValue(aColumnIndex);
                }
                catch (UndecodableTextException e)
                {
                    // XU-P1: raised in the per-column task; joinOrThrowIO unwraps it to the
                    // IOException provide declares.
                    throw new UncheckedIOException(
                            new IOException(SasTextDecoding.message(source, aMetaColumn.getName(),
                                    null, obs.getRow(), e, charsetOrigin, remedy), e));
                }
                switch (val)
                {
                // Explicit null arm so the pattern switch cannot throw NPE on a null cell, and so
                // this method answers the same way its BDAT twin does -- which was given this arm
                // under F-RS9 while this copy was left without one. Unreachable today
                // (XptVarParser.getValue yields a boxed Double or a String, or throws); the point
                // is that the two mirrored methods no longer disagree about what a null cell means.
                case null -> aDataColumn
                        .addElement(aMetaColumn.getType() == DataValueType.STRING ? ""
                                : MissingValue.MIS_UNKNOWN);
                case String str -> aDataColumn.addElement(tri(str));
                case Number num ->
                {
                    double dbl = num.doubleValue();
                    if (Double.isNaN(dbl))
                    {
                        // forNaN: the SAS code XptVarParser encoded, else MIS for a bare NaN
                        // (owner ruling E5, "NaN should get mis"; latent -- an IBM float cannot be
                        // one), else MIS_UNKNOWN.
                        aDataColumn.addElement(MissingValue.forNaN(dbl));
                    }
                    else
                    {
                        aDataColumn.addElement(dbl);
                    }
                }
                default -> aDataColumn.addElement(MissingValue.MIS_UNKNOWN);
                }
            }
        }

    }
}
