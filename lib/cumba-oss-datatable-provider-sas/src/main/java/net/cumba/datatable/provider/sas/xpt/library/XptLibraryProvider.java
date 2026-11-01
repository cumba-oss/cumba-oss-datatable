package net.cumba.datatable.provider.sas.xpt.library;

// OSS-IDENTITY provider-sas: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.io.File;
import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.help.CDT;
import net.cumba.datatable.help.URIHelper;
import net.cumba.datatable.impl.io.LocalFileUris;
import net.cumba.datatable.impl.library.AbstractLibraryProvider;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.io.Property;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.library.ILibraryMember;
import net.cumba.datatable.library.ILibraryProvider;
import net.cumba.datatable.provider.sas.SasFormatSpelling;
import net.cumba.datatable.provider.sas.xpt.XptTableProvider;
import net.cumba.datatable.values.DataValueType;
import net.cumba.sasutils.VariableType;
import net.cumba.sasutils.xpt.DatasetXpt;
import net.cumba.sasutils.xpt.LibraryXpt;
import net.cumba.sasutils.xpt.ParserXpt;
import net.cumba.sasutils.xpt.VariableXpt;
import org.jspecify.annotations.Nullable;

/**
 * Reads SAS Transport (XPT) files as multi-dataset libraries, parsing dataset and variable metadata
 * from the transport file headers. A file whose layout is damaged is refused as a whole; a member
 * whose NAMESTR records carry a defect is listed without columns, and only opening it fails.
 */
public class XptLibraryProvider extends AbstractLibraryProvider
{

    private static final Logger LOGGER = System.getLogger(XptLibraryProvider.class.getName());

    /**
     * Maps a {@code file:} URI with a host to its path: {@code Path::of}, the UNC path on Windows
     * (it refuses every host elsewhere). A test injects one that accepts a host on any platform
     * (PLAN-file-uri-unc-access FU5).
     */
    Function<URI, Path> hostResolver = Path::of;

    /**
     * Creates the provider; the file to read is passed per call to {@code provide}.
     */
    @SuppressWarnings("this-escape")
    public XptLibraryProvider()
    {
        setName("XptLibraryProvider");
        setDescription("Provides SAS v5 XPORT files as library");
    }


    @Override
    public List<FileInfo> getSupportedFileInfos()
    {
        return XptLibrarySupplier.FIS;
    }


    @Override
    public List<Property> getProviderProperties(URI aUri, @Nullable FileInfo aFileInfo)
    {
        return List.of(
                ILibraryProvider.libraryNameProperty(aUri, aFileInfo, getLibraryNameFor(aUri)),
                XptTableProvider.PROP_CHARSET);
    }


    // NullAway: IGenericProvider.provide is declared @NonNull, but this provider returns null for
    // a non-file: URI (a contract the library-provider factory already null-tolerates, and which an
    // existing test pins). The interface lives in a sibling module and cannot be relaxed here, so
    // the narrowed @Nullable return is suppressed rather than the behaviour being changed.
    @Override
    @SuppressWarnings("NullAway")
    public @Nullable IDataTableLibrary provide(URI aUri, @Nullable FileInfo aFileInfo)
        throws IOException
    {
        return provide(aUri, aFileInfo, Map.of());
    }


    @Override
    public @Nullable IDataTableLibrary provide(URI aUri, @Nullable FileInfo aFileInfo,
            Map<Property, String> aProperties)
        throws IOException
    {
        if (!"file".equalsIgnoreCase(aUri.getScheme()))
        {
            return null;
        }

        File f = LocalFileUris.asFile(aUri, hostResolver);
        // The charset first: an illegal or unsupported name fails before the file is read
        // (XU-Q2), and the labels decode with it (F4) — a member whose label it cannot decode
        // lists as a defective member, opening it names the label and says to reopen the library
        // with another Charset (XU-Q6).
        Charset charset = XptTableProvider.resolveCharset(aProperties);
        LibraryXpt library = new ParserXpt().parseLibrary(f, true, charset);

        List<DatasetXpt> dataSets = library.getDatasets();

        String libName = ILibraryProvider.resolveLibraryName(aUri, aFileInfo, aProperties,
                getLibraryNameFor(aUri));
        XptLibrary lib = new XptLibrary(libName, null, aUri);

        List<XptLibraryMember> mems = new ArrayList<>();

        for (DatasetXpt ds : dataSets)
        {
            URI dsUri = URIHelper.replaceFragment(aUri, ds.getName());

            int[] counter =
            {
                    0
            };
            // A member whose NAMESTR records carry a defect is listed without columns (its
            // variables may not even have a type); opening it fails with that defect, while the
            // other members of the file still list and open.
            DataTableColumnMeta[] columns = ds.getDefect() != null ? new DataTableColumnMeta[0]
                    : ds.getVariables().stream()//
                            .map(v -> mapToColumnMeta(v, counter[0]++, dsUri))//
                            .toArray(DataTableColumnMeta[]::new);

            XptLibraryMember mem = XptLibraryMember.builder()//
                    .library(lib)//
                    .name(ds.getName())//
                    .label(Objects.requireNonNullElse(ds.getLabel(), ""))//
                    .columns(columns)//
                    .uri(dsUri)//
                    .charset(charset)//
                    .build();

            mems.add(mem);
        }

        lib.setMembers(mems);

        return lib;
    }


    protected DataTableColumnMeta mapToColumnMeta(VariableXpt aVariable, int aIndex, URI aUri)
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
        String dispFmt = getFullFormatName(aVariable);

        String columnName = aVariable.getName();
        if (columnName == null)
        {
            columnName = "V" + (aIndex + 1);
            LOGGER.log(Level.WARNING, "XPT column %d has no name; using fallback '%s' (uri=%s)"
                    .formatted(aIndex, columnName, aUri));
        }

        return DataTableColumnMeta.builder()//
                .index(aIndex)//
                .name(columnName)//
                .type(type)//
                .nativeType(nativeType)//
                // F-prov-13: the stored byte length was missing here while BOTH siblings set it --
                // XptTableProvider.addColumn and CdtLibraryProvider.mapToColumnMeta -- so the
                // library browser showed no length for an XPT member and opening the very same
                // dataset showed one. Three parallel copies, one not updated, nothing red.
                .length(aVariable.getLength())//
                .label(aVariable.getLabel())//
                .displayFormat(dispFmt)//
                .build();
    }


    /**
     * The SAS display format of a library member's column, spelled by
     * {@link SasFormatSpelling#assemble} exactly as {@code XptTableProvider} spells it when the
     * dataset is opened.
     */
    protected @Nullable String getFullFormatName(VariableXpt aVariable)
    {
        return SasFormatSpelling.assemble(aVariable.getFormatTypeString(),
                aVariable.getFormatLength(), aVariable.getFormatDecimals(),
                aVariable.getType() == VariableType.NUMERIC);
    }


    protected String getLibraryNameFor(URI aUri)
    {
        String name = aUri.getPath();
        if (name == null)
        {
            return "";
        }
        name = CDT.getAfterLast(name, '/');
        name = CDT.getBeforeLast(name, '.');
        return name.toUpperCase(Locale.ROOT);
    }


    @Override
    public Stream<? extends ILibraryMember> provideLibraryMembers(IDataTableLibrary aLibrary)
        throws IOException
    {
        if (aLibrary instanceof XptLibrary xptLib)
        {
            return xptLib.getMembers();
        }
        return Stream.empty();
    }


    @Override
    public Stream<? extends DataTableColumnMeta> provideLibraryMemberColumns(ILibraryMember aMember)
        throws IOException
    {
        if (aMember instanceof XptLibraryMember xptMember)
        {
            DataTableColumnMeta[] columns = xptMember.getColumns();
            if (columns != null)
            {
                return Stream.of(columns);
            }
        }
        return Stream.empty();
    }


    @Override
    public @Nullable Object getLibraryAttribute(IDataTableLibrary aLibrary,
            @Nullable String aAttributeKey)
    {
        // TODO Auto-generated method stub
        return null;
    }

}
