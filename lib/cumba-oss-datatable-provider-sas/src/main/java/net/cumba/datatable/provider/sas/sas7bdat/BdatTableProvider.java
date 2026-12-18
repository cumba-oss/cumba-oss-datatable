package net.cumba.datatable.provider.sas.sas7bdat;

import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_CREATED;
import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_ENCODING;
import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_MODIFIED;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.net.URI;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import lombok.NonNull;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableColumnMeta.DataTableColumnMetaBuilder;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.DataTableMeta.DataTableMetaBuilder;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.help.CDT;
import net.cumba.datatable.help.URIHelper;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.impl.databuffer.AbstractDataBuffer;
import net.cumba.datatable.impl.io.LocalFileUris;
import net.cumba.datatable.impl.provider.AbstractDataTableProvider;
import net.cumba.datatable.impl.provider.AbstractTableDataParser;
import net.cumba.datatable.impl.provider.DataTableMetaSupport;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.io.Property;
import net.cumba.datatable.library.ILibraryMember;
import net.cumba.datatable.provider.sas.SasFormatSpelling;
import net.cumba.datatable.provider.sas.SasTextDecoding;
import net.cumba.datatable.provider.sas.SasTextDecoding.UndecodableTextException;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import net.cumba.sasutils.PositionAwareInputStream;
import net.cumba.sasutils.TextDecodingException;
import net.cumba.sasutils.VariableType;
import net.cumba.sasutils.bdat.BdatEncryption;
import net.cumba.sasutils.bdat.DatasetBdat;
import net.cumba.sasutils.bdat.EncryptedBdatException;
import net.cumba.sasutils.bdat.FormatAndLabelSubHeader;
import net.cumba.sasutils.bdat.ObservationIteratorBdat2;
import net.cumba.sasutils.bdat.ParserBdat;
import net.cumba.sasutils.bdat.VariableBdat;
import org.jspecify.annotations.Nullable;

/**
 * A data table provider that reads SAS sas7bdat (BDAT) files using the sas-utils library. Rows are
 * loaded in slices of 5,000 and columns are processed concurrently using {@link CompletableFuture}.
 */
public class BdatTableProvider extends AbstractDataTableProvider
{

    private static final Logger LOGGER = System.getLogger(BdatTableProvider.class.getName());

    /**
     * Renders the header's created/modified stamps. SAS stores them without a time zone, so the
     * wall-clock value is formatted as is; no zone conversion is applied.
     */
    private static final DateTimeFormatter META_TIMESTAMP = DateTimeFormatter
            .ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);

    /**
     * The byte at file offset 70 ({@code SasFileConstants.ENCODING_OFFSET}), in either byte order
     * ({@code DatasetBdat.getEncodingByte()}), indicates the character encoding of string data. The
     * SAS_CHARACTER_ENCODINGS map links the values that are known to occur and the associated
     * encoding. This list excludes encodings present in SAS but missing support in
     * {@link java.nio.charset} <br/>
     * This list is copied from parso library (https://github.com/epam/parso)
     */
    public static final Map<Byte, String> SAS_CHARACTER_ENCODINGS;

    static
    {
        Map<Byte, String> map = new HashMap<>();

        put(map, 0x14, "UTF-8");
        put(map, 0x1C, "US-ASCII");
        put(map, 0x1D, "ISO-8859-1");
        put(map, 0x1E, "ISO-8859-2");
        put(map, 0x1F, "ISO-8859-3");

        put(map, 0x20, "ISO-8859-4");
        put(map, 0x21, "ISO-8859-5");
        put(map, 0x22, "ISO-8859-6");
        put(map, 0x23, "ISO-8859-7");
        put(map, 0x24, "ISO-8859-8");
        put(map, 0x25, "ISO-8859-9");
        put(map, 0x27, "x-iso-8859-11");
        put(map, 0x28, "ISO-8859-15");
        put(map, 0x2B, "IBM437");
        put(map, 0x2C, "IBM850");
        put(map, 0x2D, "IBM852");
        put(map, 0x2E, "IBM00858");
        put(map, 0x2F, "IBM862");

        put(map, 0x33, "IBM866");
        put(map, 0x3A, "IBM857");
        put(map, 0x3C, "windows-1250");
        put(map, 0x3D, "windows-1251");
        put(map, 0x3E, "windows-1252");
        put(map, 0x3F, "windows-1253");

        put(map, 0x40, "windows-1254");
        put(map, 0x41, "windows-1255");
        put(map, 0x42, "windows-1256");
        put(map, 0x43, "windows-1257");
        put(map, 0x44, "windows-1258");
        put(map, 0x45, "x-MacRoman");
        put(map, 0x46, "x-MacArabic");
        put(map, 0x47, "x-MacHebrew");
        put(map, 0x48, "x-MacGreek");
        put(map, 0x49, "x-MacThai");
        put(map, 0x4B, "x-MacTurkish");
        put(map, 0x4C, "x-MacUkraine");
        put(map, 0x4E, "IBM037");

        put(map, 0x57, "IBM424");
        put(map, 0x58, "IBM500");
        put(map, 0x59, "IBM-Thai");
        put(map, 0x5A, "IBM870");
        put(map, 0x5B, "x-IBM875");
        put(map, 0x5F, "x-IBM1025");

        put(map, 0x62, "x-IBM1112");
        put(map, 0x63, "x-IBM1122");
        put(map, 0x66, "IBM424");
        put(map, 0x67, "IBM-Thai");
        put(map, 0x68, "IBM870");
        put(map, 0x69, "x-IBM875");
        put(map, 0x6C, "x-IBM1025");
        put(map, 0x6D, "IBM1026");
        put(map, 0x6E, "IBM1047");
        put(map, 0x6F, "x-IBM1112");

        put(map, 0x70, "x-IBM1122");
        put(map, 0x75, "x-IBM937");
        put(map, 0x76, "x-windows-950");
        put(map, 0x77, "x-EUC-TW");
        put(map, 0x7B, "Big5");
        put(map, 0x7C, "x-IBM935");
        put(map, 0x7D, "GBK");
        put(map, 0x7E, "x-mswin-936");

        put(map, 0x80, "x-IBM1381");
        put(map, 0x81, "x-IBM939");
        put(map, 0x82, "x-IBM930");
        put(map, 0x86, "EUC-JP");
        put(map, 0x88, "x-windows-iso2022jp");
        put(map, 0x89, "x-IBM942");
        put(map, 0x8A, "Shift_JIS");
        put(map, 0x8B, "x-IBM933");
        put(map, 0x8C, "EUC-KR");
        put(map, 0x8D, "x-windows-949");
        put(map, 0x8E, "x-IBM949");

        put(map, 0xA3, "x-MacIceland");
        put(map, 0xA7, "ISO-2022-JP");
        put(map, 0xA8, "ISO-2022-KR");
        put(map, 0xA9, "x-ISO2022-CN-GB");
        put(map, 0xAC, "x-ISO2022-CN-CNS");
        put(map, 0xAD, "IBM037");

        put(map, 0xB7, "IBM01140");
        put(map, 0xB8, "IBM01141");
        put(map, 0xB9, "IBM01142");
        put(map, 0xBA, "IBM01143");
        put(map, 0xBB, "IBM01144");
        put(map, 0xBC, "IBM01145");
        put(map, 0xBD, "IBM01146");
        put(map, 0xBE, "IBM01147");
        put(map, 0xBF, "IBM01148");

        put(map, 0xC0, "IBM01140");
        put(map, 0xC1, "IBM01141");
        put(map, 0xC2, "IBM01142");
        put(map, 0xC3, "IBM01143");
        put(map, 0xC4, "IBM01144");
        put(map, 0xC5, "IBM01145");
        put(map, 0xC6, "IBM01146");
        put(map, 0xC7, "IBM01147");
        put(map, 0xC8, "IBM01148");
        put(map, 0xCD, "GB18030");
        put(map, 0xCF, "x-IBM1097");

        put(map, 0xD0, "x-IBM1097");
        put(map, 0xD3, "IBM01149");
        put(map, 0xD4, "IBM01149");

        put(map, 0xEA, "x-IBM930");
        put(map, 0xEB, "x-IBM933");
        put(map, 0xEC, "x-IBM935");
        put(map, 0xED, "x-IBM937");
        put(map, 0xEE, "x-IBM939");

        put(map, 0xF2, "ISO-8859-13");
        put(map, 0xF5, "x-MacCroatian");
        put(map, 0xF6, "x-MacCyrillic");
        put(map, 0xF7, "x-MacRomania");
        put(map, 0xF8, "JIS_X0201");

        SAS_CHARACTER_ENCODINGS = Collections.unmodifiableMap(map);
    }

    /**
     * Creates the provider, which names and describes itself: {@code getName()} and
     * {@code getDescription()} are non-null by the {@code IGenericProvider} contract (RB1 #3).
     */
    // this-escape: the base's setters are final and only assign their field
    @SuppressWarnings("this-escape")
    public BdatTableProvider()
    {
        setName("BdatTableProvider");
        setDescription("Provides SAS sas7bdat files as data tables (sas-utils reader).");
    }

    /**
     * The value of {@link #PROP_CHARSET} that keeps the encoding the file declares (its default; a
     * blank value means the same).
     */
    public static final String DECLARED_CHARSET = "(declared by the file)";

    /**
     * Charset override for the character values and the metadata text (names, labels, formats, the
     * dataset label) of a SAS7BDAT file (owner ruling XU-Q3). The file declares its encoding; this
     * property's default keeps it.
     */
    public static final Property PROP_CHARSET = Property.forOneOfOrCustom(//
            "Charset", //
            "Character set used to decode string variables and labels in the SAS7BDAT file."
                    + " SAS7BDAT records its encoding; this overrides it. A value the charset"
                    + " cannot decode fails the load and names the variable and row. ISO-8859-1"
                    + " decodes every byte and the windows-125x charsets almost every byte, so a"
                    + " wrong choice there usually shows as wrong characters, not as an error. The"
                    + " list is a set of common suggestions; any JVM-supported charset name may be"
                    + " entered.", //
            DECLARED_CHARSET, //
            DECLARED_CHARSET, //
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

    /** The remedy when the user chose the charset (XU-P4). */
    static final String REMEDY_OVERRIDE = "Reopen the file and choose its charset in the"
            + " \"Charset\" option.";

    /** The remedy when the charset is the file's own (XU-P4). */
    static final String REMEDY_DECLARED = "Reopen the file and choose a Charset to override the"
            + " declared encoding.";

    /**
     * The charset the user chose to override the declared encoding with ({@link #PROP_CHARSET}), or
     * {@code null} to use the declared one; set by the overloads that take properties.
     */
    private @Nullable Charset charsetOverride;

    /**
     * Adds an encoding-id → charset-name entry to the given map, failing fast with an
     * {@link IllegalStateException} when the id was already mapped. The current entries contain no
     * duplicates — the guard protects future edits of the table above.
     */
    private static void put(Map<Byte, String> aMap, int aId, String aName)
    {
        String previous = aMap.putIfAbsent((byte) aId, aName);
        if (previous != null)
        {
            throw new IllegalStateException("Duplicate SAS encoding id 0x"
                    + Integer.toHexString(aId) + ": " + previous + " vs " + aName);
        }
    }


    /**
     * Map a SAS encoding byte from the BDAT file header to the corresponding Java charset name.
     *
     * @param encodingByte
     *            the encoding byte (low 8 bits used).
     * @return the Java charset name when the byte is known, or {@code null} when the byte does not
     *         appear in the SAS encoding table. Callers are expected to log the raw byte at ERROR
     *         and fall back to a safe charset (typically {@code ISO-8859-1}).
     */
    public static @Nullable String getEncodingName(int encodingByte)
    {
        return SAS_CHARACTER_ENCODINGS.get((byte) encodingByte);
    }


    /**
     * {@inheritDoc}
     */
    @Override
    public List<FileInfo> getSupportedFileInfos()
    {
        return BdatProviderSupplier.FIS;
    }


    /**
     * {@inheritDoc}
     */
    @Override
    public IDataTable provide(URI aUri, @Nullable FileInfo aFileInfo) throws IOException
    {
        try (InputStream in = URIHelper.openStream(aUri))
        {
            try (PositionAwareInputStream pais = new PositionAwareInputStream(in))
            {
                // the reopener serves text SAS stored after the data pages (FR-D14); the rows
                // keep reading pais
                DatasetBdat bdat = parse(aUri, () -> new ParserBdat().parseDataset(null, null, pais,
                        () -> URIHelper.openStream(aUri)));
                return provide(aUri, pais, bdat, mmapCandidate(aUri));
            }
        }
    }


    @Override
    public DataTableMeta provideMetaData(URI aUri, @Nullable FileInfo aFileInfo) throws IOException
    {
        try (InputStream in = URIHelper.openStream(aUri))
        {
            try (PositionAwareInputStream pais = new PositionAwareInputStream(in))
            {
                // the reopener serves text SAS stored after the data pages (FR-D14)
                DatasetBdat bdat = parse(aUri, () -> new ParserBdat().parseDataset(null, null, pais,
                        () -> URIHelper.openStream(aUri)));
                DataTableMeta meta = buildMeta(aUri, bdat);
                logCutLabels(aUri, bdat);
                return meta;
            }
        }
    }


    /**
     * Resolve the BDAT-header encoding byte to a {@link Charset}:
     * <ul>
     * <li>known byte + JVM-supported → that charset, decoded strictly (XU-Q3)</li>
     * <li>unmapped byte, or a known one the JVM cannot supply → US-ASCII, decoded strictly: an
     * all-ASCII file reads as before, the first byte of 0x80 or above fails naming the encoding
     * byte (owner ruling XU-Q9 Ⓑ, 2026-10-31: <em>"SAS7BDAT has an encoding set, if the files does
     * not match this encoding, loading should fail."</em>) — never a guessed charset</li>
     * </ul>
     */
    static Charset resolveCharset(int aEncodingByte)
    {
        String encodingName = getEncodingName(aEncodingByte);
        if (encodingName == null || !Charset.isSupported(encodingName))
        {
            LOGGER.log(Level.DEBUG,
                    "BDAT encoding byte 0x{0} ({1}) names no charset this runtime supports;"
                            + " reading the text as strict US-ASCII.",
                    Integer.toHexString(aEncodingByte), encodingName);
            return StandardCharsets.US_ASCII;
        }
        return Charset.forName(encodingName);
    }


    /**
     * The {@code EncodingSource} of the charset {@link #resolveCharset(int)} answers for a header
     * byte (E5, PLAN-provider-encoding-metadata): {@code DECLARED} when the byte maps to a charset
     * the JVM supports, else {@code DEFAULT} — the strict US-ASCII reading was never declared.
     */
    static String resolveEncodingSource(int aEncodingByte)
    {
        String encodingName = getEncodingName(aEncodingByte);
        return encodingName != null && Charset.isSupported(encodingName)
                ? DataTableMetaSupport.ENCODING_SOURCE_DECLARED
                : DataTableMetaSupport.ENCODING_SOURCE_DEFAULT;
    }


    /**
     * The charset override a property map asks for: {@code null} for an absent or blank value or
     * {@link #DECLARED_CHARSET}; else a charset the JVM supports (owner ruling XU-Q2: the user's
     * choice is never silently replaced).
     *
     * @throws IOException
     *             if the value is not a legal charset name or the JVM does not support it; the
     *             message names the value and the "Charset" option
     */
    static @Nullable Charset resolveOverride(@Nullable Map<Property, String> aProperties)
        throws IOException
    {
        String requested = aProperties == null ? null : aProperties.get(PROP_CHARSET);
        if (requested == null || requested.isBlank() || DECLARED_CHARSET.equals(requested.trim()))
        {
            return null;
        }
        String name = requested.trim();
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
     * The charset the file is read with: the override, else the declared one
     * ({@link #resolveCharset(int)}). It is also set on the dataset for its metadata text, so
     * names, labels and values decode alike; the parse decoded none (F6).
     */
    private Charset applyCharset(DatasetBdat aDataSet)
    {
        Charset override = charsetOverride;
        Charset charset = override != null ? override : resolveCharset(aDataSet.getEncodingByte());
        aDataSet.setTextCharset(charset);
        return charset;
    }


    /** {@code EncodingSource}: {@code DECLARED} when the effective charset is the declared one. */
    private String encodingSource(DatasetBdat aDataSet, Charset aCharset)
    {
        int encoding = aDataSet.getEncodingByte();
        String declaredSource = resolveEncodingSource(encoding);
        if (charsetOverride == null)
        {
            return declaredSource;
        }
        boolean declared = DataTableMetaSupport.ENCODING_SOURCE_DECLARED.equals(declaredSource)
                && resolveCharset(encoding).equals(aCharset);
        return declared ? DataTableMetaSupport.ENCODING_SOURCE_DECLARED
                : DataTableMetaSupport.ENCODING_SOURCE_CONFIGURED;
    }


    /** Where the charset came from, for an undecodable text's message (XU-P4, XU-Q9). */
    private String charsetOrigin(DatasetBdat aDataSet)
    {
        if (charsetOverride != null)
        {
            return "the \"Charset\" option";
        }
        int encoding = aDataSet.getEncodingByte();
        if (DataTableMetaSupport.ENCODING_SOURCE_DECLARED.equals(resolveEncodingSource(encoding)))
        {
            return "the file's declared encoding";
        }
        return "the file's encoding byte 0x" + String.format(Locale.ROOT, "%02X", encoding)
                + " names no supported charset, so the text is read as US-ASCII";
    }


    private String remedy()
    {
        return charsetOverride != null ? REMEDY_OVERRIDE : REMEDY_DECLARED;
    }

    /** A parse of the file's header and metadata pages. */
    @FunctionalInterface
    private interface BdatParse
    {

        DatasetBdat parse() throws IOException;
    }

    /**
     * Runs {@code aParse}; an encrypted member fails naming the file, the kind and what it needs
     * (RD-D5: SAS's ENCRYPT=YES / ENCRYPT=AES markers, recognised before the metadata pages).
     */
    private static DatasetBdat parse(URI aUri, BdatParse aParse) throws IOException
    {
        try
        {
            return aParse.parse();
        }
        catch (EncryptedBdatException e)
        {
            BdatEncryption kind = e.getEncryption();
            throw new IOException(sourceLabel(aUri) + " is encrypted by SAS (" + kind.option()
                    + ") and cannot be read without its "
                    + (kind == BdatEncryption.AES ? "key" : "password")
                    + ". Open it in a SAS session that has it.", e);
        }
    }


    /**
     * One DEBUG line per member that held values SAS cut mid-character (the cut character is
     * dropped silently, as SAS shows the values; RD-Q1 (a)), counted per column.
     */
    private static void logCutTails(URI aUri, List<BdatVarParser> aParsers)
    {
        if (!LOGGER.isLoggable(Level.DEBUG))
        {
            return;
        }
        StringBuilder columns = new StringBuilder();
        long total = 0;
        for (BdatVarParser parser : aParsers)
        {
            long cut = parser.getCutTails();
            if (cut > 0)
            {
                total += cut;
                columns.append(columns.isEmpty() ? "" : ", ").append(parser.getBdatVar().getName())
                        .append(": ").append(cut);
            }
        }
        if (total > 0)
        {
            LOGGER.log(Level.DEBUG,
                    "{0}: dropped the cut multi-byte character at the end of {1}"
                            + " value(s) SAS cut at their column length ({2})",
                    sourceLabel(aUri), total, columns);
        }
    }


    /**
     * One DEBUG line per member whose labels SAS cut at their 256-byte cap mid-character (the cut
     * character is dropped silently, as SAS drops it for values; owner ruling RD-Q1 (a) for
     * labels).
     */
    private static void logCutLabels(URI aUri, DatasetBdat aDataSet)
    {
        int labels = aDataSet.getCutLabelTails();
        if (labels > 0)
        {
            LOGGER.log(Level.DEBUG, "{0}: dropped the cut multi-byte character at the end of {1}"
                    + " label(s) SAS cut at 256 bytes", sourceLabel(aUri), labels);
        }
    }


    /** The file name of a URI, for messages. */
    static String sourceLabel(URI aUri)
    {
        String path = aUri.getPath();
        return CDT.isBlankOrNull(path) ? aUri.toString()
                : path.substring(path.lastIndexOf('/') + 1);
    }


    /**
     * The failure of a load whose metadata text does not decode: the column (its number when the
     * name is the text that fails), the field, the charset, where it came from and the remedy.
     */
    private IOException metadataFailure(URI aUri, DatasetBdat aDataSet, @Nullable String aColumn,
            String aField, UncheckedIOException aFailure)
    {
        if (aFailure.getCause() instanceof TextDecodingException tde)
        {
            return new IOException(
                    SasTextDecoding.message(sourceLabel(aUri), aColumn, aField, 0,
                            new UndecodableTextException(tde), charsetOrigin(aDataSet), remedy()),
                    tde);
        }
        // UncheckedIOException's cause is never null (its constructors require it)
        return Objects.requireNonNull(aFailure.getCause());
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
        return FILE_PROPERTIES;
    }


    @Override
    public IDataTable provide(URI aUri, @Nullable FileInfo aFileInfo,
            Map<Property, String> aProperties)
        throws IOException
    {
        charsetOverride = resolveOverride(aProperties);
        return provide(aUri, aFileInfo);
    }


    @Override
    public DataTableMeta provideMetaData(URI aUri, @Nullable FileInfo aFileInfo,
            Map<Property, String> aProperties)
        throws IOException
    {
        charsetOverride = resolveOverride(aProperties);
        return provideMetaData(aUri, aFileInfo);
    }


    /**
     * A member of a folder library ("Open With Properties..." on a library entry): the interface
     * default would drop the properties, so the Charset would be ignored.
     */
    @Override
    public @Nullable IDataTable provide(ILibraryMember aMember, @Nullable FileInfo aFileInfo,
            Map<Property, String> aProperties)
        throws IOException
    {
        charsetOverride = resolveOverride(aProperties);
        return provide(aMember, aFileInfo);
    }


    /** The metadata-only read of a library member, adopting the Charset as a load would. */
    @Override
    public DataTableMeta provideMetaData(ILibraryMember aMember, @Nullable FileInfo aFileInfo,
            Map<Property, String> aProperties)
        throws IOException
    {
        charsetOverride = resolveOverride(aProperties);
        return provideMetaData(aMember, aFileInfo);
    }


    /**
     * Build a {@link DataTableMeta} from a pre-parsed BDAT dataset descriptor without touching any
     * observation data.
     */
    protected DataTableMeta buildMeta(URI aUri, DatasetBdat aDataSet) throws IOException
    {
        Charset charset = applyCharset(aDataSet);

        DataTableMetaSupport dtms = new DataTableMetaSupport(getMetadata());
        dtms.setTable(aUri);
        dtms.setFileFormat("SAS7BDAT", null);
        dtms.setDatasetSize(aUri);

        List<VariableBdat> vars = aDataSet.getVariables();
        addColumns(dtms, aDataSet, vars, aUri);

        // F-prov-14: the LIVE row count, not the header's. DatasetBdat.getRowCount() counts the
        // rows SAS has marked deleted as well -- which is why provide() has to reconcile them in
        // checkAllRowsRead and why BdatRowAccountingTest pins header 10 / declared 2 / delivered 8
        // as agreement. buildMeta() reads no observations, so it cannot count them; it can however
        // subtract the count the header itself declares, which is exactly the figure provide()
        // then delivers. Before this, provideMetaData() over-reported by the deleted-row count and
        // a metadata-only consumer (the library browser's row-count column, a preview, the report
        // metadata) disagreed with the table the user went on to open.
        long liveRows = clampExpectedRows(requireRowCount(aDataSet),
                deletedObservationCount(aDataSet));

        applyTableMetaDataOrFail(dtms, aDataSet, liveRows, charset, aUri);

        return dtms.getTableMeta().build();
    }


    /**
     * Parse and provide a data table from the given BDAT file.
     *
     * @param aUri
     *            the original URI (used for metadata).
     * @param aFile
     *            the local file.
     * @return the parsed data table.
     * @throws IOException
     *             in case of any I/O error.
     */
    public IDataTable provide(URI aUri, File aFile) throws IOException
    {
        DatasetBdat bdat = parse(aUri, () -> new ParserBdat().parseDataset(aFile));
        try (InputStream in = new FileInputStream(aFile))
        {
            return provide(aUri, in, bdat, isMmapEnabled() ? aFile : null);
        }
    }


    /**
     * Parse and provide a data table from a pre-parsed BDAT dataset (stream path; no mmap).
     *
     * @param aUri
     *            the original URI (used for metadata).
     * @param aStream
     *            the input stream to read the dataset rows from.
     * @param aDataSet
     *            the pre-parsed BDAT dataset descriptor.
     * @return the parsed data table.
     * @throws IOException
     *             in case of any I/O error.
     */
    public IDataTable provide(URI aUri, InputStream aStream, DatasetBdat aDataSet)
        throws IOException
    {
        return provide(aUri, aStream, aDataSet, null);
    }


    /**
     * Parse and provide a data table from a pre-parsed BDAT dataset.
     *
     * @param aUri
     *            the original URI (used for metadata).
     * @param aStream
     *            the input stream to read the dataset rows from (used unless mmap is taken).
     * @param aDataSet
     *            the pre-parsed BDAT dataset descriptor.
     * @param aMmapFile
     *            when non-{@code null} (a local file) and the parallel + mmap fast path is enabled,
     *            rows are read via a memory-mapped segment with parallel per-page reads instead of
     *            the stream; otherwise this is ignored.
     * @return the parsed data table.
     * @throws IOException
     *             in case of any I/O error.
     */
    public IDataTable provide(URI aUri, InputStream aStream, DatasetBdat aDataSet,
            @Nullable File aMmapFile)
        throws IOException
    {
        long totalRows = requireRowCount(aDataSet);
        if (totalRows > AbstractDataBuffer.SOFT_MAX_ARRAY_LENGTH)
        {
            throw new OutOfMemoryError("Too many rows!");
        }

        Charset charset = applyCharset(aDataSet);

        DataTableMetaSupport dtms = new DataTableMetaSupport(getMetadata());

        dtms.setTable(aUri);
        dtms.setFileFormat("SAS7BDAT", null);
        dtms.setDatasetSize(aMmapFile, aUri);

        List<VariableBdat> vars = aDataSet.getVariables();

        addColumns(dtms, aDataSet, vars, aUri);

        applyTableMetaDataOrFail(dtms, aDataSet, totalRows, charset, aUri);

        List<BdatVarParser> parsers = new ArrayList<>();

        ByteOrder bo = aDataSet.getByteOrder().getByteOrder();

        // A value SAS cut mid-character at its column's byte length loses the cut character, but
        // only under the declared charset: SAS cuts in the declared encoding, so under any other
        // one a cut-looking tail is the wrong charset and fails (RD-D2, RD-Q1 (a)).
        int encodingByte = aDataSet.getEncodingByte();
        boolean cutTolerant = DataTableMetaSupport.ENCODING_SOURCE_DECLARED
                .equals(resolveEncodingSource(encodingByte))
                && resolveCharset(encodingByte).equals(charset);
        for (VariableBdat variable : aDataSet.getVariables())
        {
            parsers.add(new BdatVarParser(variable, charset, bo, cutTolerant));
        }

        DataTableMeta builtMeta = dtms.getTableMeta().build();

        long identifiedDeletedRecords;
        IDataTable table;

        if (isParallelEnabled())
        {
            long[] deletedOut = new long[1];
            if (aMmapFile != null)
            {
                table = loadMmap(aDataSet, aMmapFile, builtMeta, parsers, deletedOut,
                        undecodableReporter(aUri, aDataSet, builtMeta));
            }
            else
            {
                table = loadParallel(aDataSet, aStream, builtMeta, parsers, deletedOut,
                        undecodableReporter(aUri, aDataSet, builtMeta));
            }
            identifiedDeletedRecords = deletedOut[0];
        }
        else
        {
            BdatTableDataParser tableParser = new BdatTableDataParser(builtMeta, sourceLabel(aUri),
                    charsetOrigin(aDataSet), remedy());

            try
            {
                ObservationIteratorBdat2 iter = new ObservationIteratorBdat2(aDataSet, aStream);
                // D7: the 1-based table row; the iterator skips deleted rows, so they are not
                // counted, as on the parallel paths (XU-P2).
                long row = 0;
                while (iter.hasNext())
                {
                    row++;
                    tableParser.addDataRow(new BdatObservation(parsers, iter.next(), row));
                }
                identifiedDeletedRecords = iter.getParsedDeletedRowCount();
            }
            catch (IllegalStateException ex)
            {
                // The page iterator wraps a read failure (a file cut short: EOFException) as an
                // IllegalStateException to honour the Iterator contract. Restore the declared
                // throws IOException, as XptTableProvider does (F-D16) and as the parallel paths
                // already did; the iterator's wrapper survives as a suppressed exception.
                if (ex.getCause() instanceof IOException ioe)
                {
                    ioe.addSuppressed(ex);
                    throw ioe;
                }
                throw ex;
            }
            table = tableParser.completeTable();
        }

        checkAllRowsRead(aDataSet.getRowCount(), aDataSet.getDeletedObservationCount(),
                identifiedDeletedRecords, table.getRowCount());
        logCutTails(aUri, parsers);
        logCutLabels(aUri, aDataSet);
        return table;

    }


    /**
     * Row-accounting guard: every row the header declares must either have been delivered or be
     * accounted for by the header's declared deleted-row count.
     *
     * <p>
     * F-prov-07: the expected row count is derived from the header's <em>declared</em> deleted
     * count, never from the count the reader itself found. Subtracting the found count would make
     * this guard tautological for exactly the failure it exists to catch: a deleted-row
     * misdetection changes the found count and the delivered row count in lockstep, so the two
     * sides of the comparison could never disagree.
     * </p>
     *
     * @param aHeaderRowCount
     *            the total row count the file header declares ({@code null} reads as 0).
     * @param aDeclaredDeleted
     *            the deleted-row count the file header declares.
     * @param aFoundDeleted
     *            the deleted-row count the reader actually identified while reading.
     * @param aActualRows
     *            the number of rows delivered into the table.
     * @throws IOException
     *             if the delivered row count does not match the header's declaration.
     */
    static void checkAllRowsRead(@Nullable Long aHeaderRowCount, long aDeclaredDeleted,
            long aFoundDeleted, long aActualRows)
        throws IOException
    {
        if (aFoundDeleted != aDeclaredDeleted)
        {
            LOGGER.log(Level.WARNING,
                    "Found unexpected number of deleted records. Found {0} but expected {1}.",
                    aFoundDeleted, aDeclaredDeleted);
        }
        else if (aFoundDeleted > 0)
        {
            LOGGER.log(Level.DEBUG, "Found {0} deleted records (as expected).", aFoundDeleted);
        }

        // F-D17: clamp to >= 0 - if a corrupt header declares more deleted records than rows
        // we must not produce a negative expected count (which would always trip the error
        // path below and mislead the user about the actual problem).
        long expectedRows = clampExpectedRows(aHeaderRowCount, aDeclaredDeleted);
        if (expectedRows != aActualRows)
        {
            throw new IOException("Can't read all rows. Expected=%d, found=%d"
                    .formatted(expectedRows, aActualRows));
        }
    }


    /**
     * Whether the parallel page-pipeline loader is enabled. Defaults to {@code true}; set the
     * system property {@code -Dbdat.parallel=false} to fall back to the single-threaded loop
     * (safety net / A-B benchmarking).
     *
     * @return {@code true} unless {@code bdat.parallel} is set to {@code false}.
     */
    static boolean isParallelEnabled()
    {
        return !"false".equalsIgnoreCase(System.getProperty("bdat.parallel"));
    }


    /**
     * Load the observation rows with the parallel page pipeline, then run the same finalisation
     * tail as the sequential {@code AbstractTableDataParser#completeTable()}.
     *
     * @param aDataSet
     *            the parsed dataset metadata.
     * @param aStream
     *            the row data stream.
     * @param aMeta
     *            the built table metadata.
     * @param aParsers
     *            the per-variable value parsers.
     * @param aDeletedOut
     *            single-element out-parameter receiving the identified deleted-row count.
     * @return the assembled data table.
     * @throws IOException
     *             on any worker/producer failure or user abort.
     */
    private IDataTable loadParallel(DatasetBdat aDataSet, InputStream aStream, DataTableMeta aMeta,
            List<BdatVarParser> aParsers, long[] aDeletedOut,
            BdatParallelLoader.UndecodableReporter aReporter)
        throws IOException
    {
        CachedDataTableColumn[] columns = createCachedColumns(aMeta);

        DataValueType[] columnTypes = new DataValueType[aMeta.getColumnCount()];
        for (int i = 0; i < columnTypes.length; i++)
        {
            columnTypes[i] = aMeta.getColumn(i).getType();
        }

        PositionAwareInputStream pais = aStream instanceof PositionAwareInputStream existing
                ? existing
                : new PositionAwareInputStream(aStream);

        int parallelism = BdatParallelLoader.defaultParallelism();
        BdatParallelLoader loader = new BdatParallelLoader(aDataSet, pais, aParsers, columns,
                columnTypes, _ ->
                {
                }, parallelism, BdatParallelLoader.defaultMaxInFlight(parallelism));
        loader.setUndecodableReporter(aReporter);

        BdatParallelLoader.LoadResult result = loader.load();
        aDeletedOut[0] = result.deletedCount();
        return finalizeParallelTable(aMeta, columns, result.rowCount());
    }


    /**
     * Whether the memory-mapped fast path is enabled for local {@code file:} inputs. Defaults to
     * {@code true}; set {@code -Dbdat.mmap=false} to force the stream pipeline.
     *
     * @return {@code true} unless {@code bdat.mmap} is set to {@code false}.
     */
    static boolean isMmapEnabled()
    {
        return !"false".equalsIgnoreCase(System.getProperty("bdat.mmap"));
    }


    /**
     * Resolve a URI to a local file eligible for the mmap fast path: only when mmap + parallel are
     * enabled, the scheme is {@code file}, and the target is a regular readable file. Returns
     * {@code null} otherwise (the caller then uses the stream pipeline). A {@code file:} URI with a
     * host (a Windows UNC path) is mapped as {@link LocalFileUris#asFile(URI)} maps it
     * (PLAN-file-uri-unc-access FU5).
     *
     * @param aUri
     *            the source URI.
     * @return the local {@link File}, or {@code null} when mmap should not be used.
     */
    static @Nullable File mmapCandidate(URI aUri)
    {
        return mmapCandidate(aUri, Path::of);
    }


    /**
     * Visible for tests: {@link #mmapCandidate(URI)} with the host route's resolver injected (the
     * one-argument form passes {@code Path::of}).
     */
    static @Nullable File mmapCandidate(URI aUri, Function<URI, Path> aHostResolver)
    {
        if (!isMmapEnabled() || !isParallelEnabled() || aUri == null
                || !"file".equalsIgnoreCase(aUri.getScheme()))
        {
            return null;
        }
        try
        {
            File file = LocalFileUris.asFile(aUri, aHostResolver);
            return file.isFile() && file.canRead() ? file : null;
        }
        catch (IllegalArgumentException _)
        {
            // Not an absolute hierarchical file: URI — fall back to the stream pipeline.
            return null;
        }
    }


    /**
     * Load rows via a memory-mapped segment with parallel per-page reads: workers self-serve their
     * page slice from the shared read-only {@link MemorySegment}, removing the single-reader
     * serialisation of the stream pipeline. Falls through the same finalisation tail and
     * post-checks as {@link #loadParallel}.
     *
     * @param aDataSet
     *            the parsed dataset metadata.
     * @param aFile
     *            the local file to map.
     * @param aMeta
     *            the built table metadata.
     * @param aParsers
     *            the per-variable value parsers.
     * @param aDeletedOut
     *            single-element out-parameter receiving the identified deleted-row count.
     * @return the assembled data table.
     * @throws IOException
     *             on any worker failure, mapping failure, or user abort.
     */
    private IDataTable loadMmap(DatasetBdat aDataSet, File aFile, DataTableMeta aMeta,
            List<BdatVarParser> aParsers, long[] aDeletedOut,
            BdatParallelLoader.UndecodableReporter aReporter)
        throws IOException
    {
        CachedDataTableColumn[] columns = createCachedColumns(aMeta);

        DataValueType[] columnTypes = new DataValueType[aMeta.getColumnCount()];
        for (int i = 0; i < columnTypes.length; i++)
        {
            columnTypes[i] = aMeta.getColumn(i).getType();
        }

        int parallelism = BdatParallelLoader.defaultParallelism();
        try (Arena arena = Arena.ofShared();
                FileChannel channel = FileChannel.open(aFile.toPath(), StandardOpenOption.READ))
        {
            MemorySegment segment = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size(),
                    arena);
            BdatParallelLoader loader = new BdatParallelLoader(aDataSet,
                    BdatParallelLoader.mmapSource(aDataSet, segment), aParsers, columns,
                    columnTypes, _ ->
                    {
                    }, parallelism, BdatParallelLoader.defaultMaxInFlight(parallelism));
            loader.setUndecodableReporter(aReporter);

            BdatParallelLoader.LoadResult result = loader.load();
            aDeletedOut[0] = result.deletedCount();
            return finalizeParallelTable(aMeta, columns, result.rowCount());
        }
    }


    /**
     * Reproduce the sequential {@code completeTable()} tail for the parallel path: complete
     * columns, reconcile STRING lengths, set the actual row count and build the table.
     *
     * @param aMeta
     *            the table metadata before reconciliation.
     * @param aColumns
     *            the filled columns.
     * @param aRowCount
     *            the actual appended row count.
     * @return the assembled table.
     * @throws IOException
     *             if column completion fails.
     */
    private IDataTable finalizeParallelTable(DataTableMeta aMeta, CachedDataTableColumn[] aColumns,
            long aRowCount)
        throws IOException
    {
        completeParsedColumns(Arrays.stream(aColumns));

        DataTableColumnMeta[] reconciled = AbstractTableDataParser.reconcileColumnLengths(aMeta,
                aColumns);

        DataTableMetaBuilder builder = DataTableMeta.builderFrom(aMeta).rowCount(aRowCount)
                .totalRowCount(aRowCount);
        if (reconciled != null)
        {
            builder.columns(reconciled);
        }
        DataTableMeta finalMeta = builder.build();

        return new ColumnCachedDataTable(finalMeta, aColumns);
    }


    /**
     * Compute the expected non-deleted row count, clamped to {@code >= 0}.
     * <p>
     * F-D17: a corrupt BDAT header may report more deleted observations than declared rows. Without
     * clamping, the subtraction underflows into a negative number that always trips the "Can't read
     * all rows" error path and obscures the real corruption signal. We surface the count
     * consistently as a small non-negative number; the row-count assertion downstream will still
     * detect actual mismatches.
     *
     * @param aRowCount
     *            the declared row count from the BDAT header; may be {@code null} (treated as 0).
     * @param aDeleted
     *            the number of deleted observations identified during the scan.
     * @return {@code max(0, rowCount - deleted)}.
     */
    static long clampExpectedRows(@Nullable Long aRowCount, long aDeleted)
    {
        long rows = aRowCount == null ? 0L : aRowCount;
        return Math.max(0L, rows - aDeleted);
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


    /**
     * Convert a single BDAT variable descriptor into column metadata and add it to the support.
     *
     * @param aSupport
     *            the metadata support to add the column to.
     * @param aVariable
     *            the BDAT variable descriptor.
     * @param aIndex
     *            the zero-based column index (used for the fallback name and the warning message).
     * @param aUri
     *            the source URI (used for the warning message); may be {@code null}.
     */
    protected void addColumn(DataTableMetaSupport aSupport, VariableBdat aVariable, int aIndex,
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
            LOGGER.log(Level.WARNING, "BDAT column %d has no name; using fallback '%s' (uri=%s)"
                    .formatted(aIndex, columnName, aUri));
        }

        DataTableColumnMetaBuilder b = aSupport.addColumn(columnName, type)//
                .nativeType(nativeType);

        Integer varLen = aVariable.getLength();
        if (varLen != null)
        {
            b.length(varLen);
        }
        else if (type == DataValueType.DOUBLE)
        {
            b.length(8);
        }

        FormatAndLabelSubHeader flsh = aVariable.getFormatAndLabelSubHeader();

        // The stored name, digits and decimals, spelled by the helper the XPT readers share: SAS's
        // plain number format w.d is stored with a BLANK name and comes back as "8." / "8.1"; a
        // blank name without a width (a bare "." is no format) or on a character column stays no
        // format (PLAN-sas-bare-wd-format-read). formatDigits/formatDecimals are nullable Short on
        // the wire model; a format without a digit/decimal count is valid and must not NPE the
        // load.
        if (flsh != null)
        {
            String dispFmt = SasFormatSpelling.assemble(flsh.getFormat(),
                    flsh.formatDigits != null ? flsh.formatDigits : 0,
                    flsh.formatDecimals != null ? flsh.formatDecimals : 0,
                    type == DataValueType.DOUBLE);
            if (dispFmt != null)
            {
                b.displayFormat(dispFmt);
            }
        }

        if (!CDT.isBlankOrNull(aVariable.getLabel()))
        {
            b.label(aVariable.getLabel());
        }

    }


    /**
     * {@link #addColumn} for every variable; metadata text the charset cannot decode fails the load
     * naming the column and the field (D9, F6): {@code name} (the column then named by its number),
     * {@code label} or {@code format}.
     */
    private void addColumns(DataTableMetaSupport aSupport, DatasetBdat aDataSet,
            List<VariableBdat> aVariables, URI aUri)
        throws IOException
    {
        for (int i = 0; i < aVariables.size(); i++)
        {
            VariableBdat variable = aVariables.get(i);
            String column = "column " + (i + 1);
            String field = "name";
            try
            {
                String name = variable.getName();
                if (name != null)
                {
                    column = name;
                }
                field = "label";
                variable.getLabel();
                field = "format";
                FormatAndLabelSubHeader flsh = variable.getFormatAndLabelSubHeader();
                if (flsh != null)
                {
                    flsh.getFormat();
                }
            }
            catch (UncheckedIOException e)
            {
                throw metadataFailure(aUri, aDataSet, column, field, e);
            }
            addColumn(aSupport, variable, i, aUri);
        }
    }


    /**
     * {@link #applyTableMetaData}, naming the field {@code dataset label} if it does not decode.
     */
    private void applyTableMetaDataOrFail(DataTableMetaSupport aSupport, DatasetBdat aDataSet,
            long aRowCount, Charset aCharset, URI aUri)
        throws IOException
    {
        try
        {
            aDataSet.getDataSetLabel();
        }
        catch (UncheckedIOException e)
        {
            throw metadataFailure(aUri, aDataSet, null, "dataset label", e);
        }
        applyTableMetaData(aSupport, aDataSet, aRowCount, aCharset);
    }


    /** The parallel loaders' undecodable cell: the column name, the row and the XU-P4 tokens. */
    private BdatParallelLoader.UndecodableReporter undecodableReporter(URI aUri,
            DatasetBdat aDataSet, DataTableMeta aMeta)
    {
        String source = sourceLabel(aUri);
        String origin = charsetOrigin(aDataSet);
        String remedy = remedy();
        return (aColumn, aRow,
                aCause) -> new IOException(SasTextDecoding.message(source,
                        aMeta.getColumn(aColumn).getName(), null, aRow, aCause, origin, remedy),
                        aCause);
    }


    /**
     * Read the row count once and fail loudly if it is absent.
     *
     * <p>
     * {@code DatasetBdat.getRowCount()} returns a boxed {@link Long}, and every use here feeds a
     * primitive {@code long}. Calling it inline therefore unboxes a value nothing has checked - an
     * absent row count would surface as a bare {@link NullPointerException} from deep inside the
     * metadata build rather than as a statement about the file. Reading it once into a local and
     * checking it turns that into a diagnosable error, and is what SpotBugs'
     * NP_NULL_ON_SOME_PATH_FROM_RETURN_VALUE is pointing at.
     * </p>
     *
     * @param aDataSet
     *            the parsed dataset descriptor.
     * @return the row count.
     */
    private static long requireRowCount(DatasetBdat aDataSet)
    {
        Long rowCount = aDataSet.getRowCount();
        if (rowCount == null)
        {
            throw new IllegalStateException(
                    "SAS7BDAT dataset has no row count in its row-size subheader");
        }
        return rowCount;
    }


    /**
     * The deleted-observation count the BDAT header declares, reading an absent value as 0.
     *
     * @param aDataSet
     *            the parsed dataset descriptor.
     * @return the declared deleted-row count, never negative-by-absence.
     */
    private static long deletedObservationCount(DatasetBdat aDataSet)
    {
        Long deleted = aDataSet.getDeletedObservationCount();
        return deleted == null ? 0L : deleted;
    }


    /**
     * Apply BDAT dataset properties as table metadata to the support.
     *
     * @param aSupport
     *            the metadata support to update.
     * @param aDataSet
     *            the BDAT dataset descriptor.
     * @param aRowCount
     *            the actual number of rows loaded.
     * @param aCharset
     *            the character encoding used.
     */
    protected void applyTableMetaData(DataTableMetaSupport aSupport, DatasetBdat aDataSet,
            long aRowCount, Charset aCharset)
    {
        String rawCompr = aDataSet.getCompression().orElse(null);

        String compr;
        if (CDT.isBlankOrNull(rawCompr))
        {
            compr = "NO";
        }
        else
        {
            // isBlankOrNull(rawCompr) is false here, so rawCompr is non-null.
            String present = Objects.requireNonNull(rawCompr);
            if (present.equals("SASYZCR2"))
            {
                compr = "BINARY";
            }
            else if (present.equals("SASYZCRL"))
            {
                compr = "CHAR";
            }
            else
            {
                compr = present;
            }
        }

        DataTableMetaBuilder b = aSupport.getTableMeta()//
                .rowCount(aRowCount)//
                .totalRowCount(aRowCount)//
                .addMetaData("Compression", compr)//
                .addMetaData(META_KEY_ENCODING, aCharset.name())//
                .addMetaData(DataTableMetaSupport.META_KEY_ENCODING_SOURCE,
                        encodingSource(aDataSet, aCharset))//
                .addMetaData("Row Length", aDataSet.getRowLength())//
        ;

        if (aDataSet.getCreated() != null)
        {
            b.addMetaData(META_KEY_CREATED, META_TIMESTAMP.format(aDataSet.getCreated()));
        }
        if (aDataSet.getModified() != null)
        {
            b.addMetaData(META_KEY_MODIFIED, META_TIMESTAMP.format(aDataSet.getModified()));
        }

        aDataSet.getDataSetLabel().ifPresent(b::label);
    }

    private class BdatTableDataParser extends AbstractTableDataParser<BdatObservation>
    {

        private final String source;

        private final String charsetOrigin;

        private final String remedy;

        BdatTableDataParser(@NonNull DataTableMeta aMeta, String aSource, String aCharsetOrigin,
                String aRemedy)
        {
            super(BdatTableProvider.this, aMeta);
            source = aSource;
            charsetOrigin = aCharsetOrigin;
            remedy = aRemedy;
        }


        @Override
        protected void addData2Column(List<BdatObservation> aRowSlice, int aColumnIndex,
                DataTableColumnMeta aMetaColumn, CachedDataTableColumn aDataColumn)
        {
            int rowCount = aRowSlice.size();
            for (int ridx = 0; ridx < rowCount; ridx++)
            {
                BdatObservation obs = aRowSlice.get(ridx);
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
                // F-RS9: explicit null arm so the pattern switch doesn't throw NPE on a null
                // cell value. Defensive on both paths — BdatVarParser.getValue cannot return
                // null today (it yields a boxed Double or a String, or throws), which corrects
                // the earlier note here claiming sparse SAS rows produce one.
                //
                // Non-STRING columns resolve to MIS_UNKNOWN, not MIS: a null cell is an
                // unexpected state and should read as one, rather than as an ordinary SAS '.'
                // missing that the file deliberately contained. This also aligns the arm with
                // BdatParallelLoader, which already used MIS_UNKNOWN — the two silently
                // disagreed here, which would have become a real divergence on a default-on
                // path the moment the case turned reachable.
                case null -> aDataColumn
                        .addElement(aMetaColumn.getType() == DataValueType.STRING ? ""
                                : MissingValue.MIS_UNKNOWN);
                case String str -> aDataColumn.addElement(tri(str));
                case Number num ->
                {
                    double dbl = num.doubleValue();
                    if (Double.isNaN(dbl))
                    {
                        // forNaN: the SAS code BdatVarParser encoded, else MIS for a bare NaN
                        // (owner ruling E5, "NaN should get mis"; BdatVarParser already turns one
                        // into MIS's payload, ruling N1), else MIS_UNKNOWN.
                        aDataColumn.addElement(MissingValue.forNaN(dbl));
                    }
                    else
                    {
                        aDataColumn.addElement(dbl);
                    }
                }
                default ->
                {
                    // Type-aware fallback: STRING columns get an empty string (matches the parso
                    // provider behaviour for unrecognised cell values), other types get
                    // MIS_UNKNOWN so that downstream code can still detect the cell as missing.
                    if (aMetaColumn.getType() == DataValueType.STRING)
                    {
                        aDataColumn.addElement("");
                    }
                    else
                    {
                        aDataColumn.addElement(MissingValue.MIS_UNKNOWN);
                    }
                }
                }
            }
        }
    }

}
