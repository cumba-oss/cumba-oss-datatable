package net.cumba.datatable.provider.define.library;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.library.ILibraryProvider;
import net.cumba.datatable.library.ILibrarySupplier;
import org.jspecify.annotations.Nullable;

/**
 * Library supplier, registered as an {@code ILibrarySupplier} service, for Define-XML documents: it
 * hands out a {@link DefineXmlLibraryProvider} for a source marked with {@link #FI_DEFINE_XML} or,
 * without a file info, for a URI whose last path segment is a {@code define*.xml} name - it starts
 * with {@code define} and ends in {@code .xml}, compared ignoring case (owner CX-D31,
 * PLAN-explorer-view §10 VT-11: {@code define_sdtm.xml} is a Define-XML, {@code pom.xml},
 * {@code mydefine.xml} and {@code define.xml.bak} are not).
 */
public class DefineXmlLibrarySupplier implements ILibrarySupplier
{

    private static final String ID_FI_DEFINE_XML = "3c901eb0-f7c4-489d-94b4-0136ee99b97a";

    /** Every {@code define*.xml}, by its whole name, ignoring case (CX-D31). */
    public static final FileInfo FI_DEFINE_XML = FileInfo.create("xml", "(?i)define.*\\.xml",
            "Define XML (define*.xml)", ID_FI_DEFINE_XML);

    private static final String NAME_START = "define";

    private static final String NAME_END = ".xml";

    @Override
    public List<FileInfo> getSupportedFileInfos()
    {
        return Arrays.asList(FI_DEFINE_XML);
    }


    @Override
    public boolean canProvideFor(URI aUri, @Nullable FileInfo aFileInfo)
    {
        if (aFileInfo != null)
        {
            return aFileInfo.equals(FI_DEFINE_XML);
        }

        String path = aUri.getPath();
        if (path == null)
        {
            return false;
        }
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        return name.startsWith(NAME_START) && name.endsWith(NAME_END);
    }


    @Override
    public @Nullable ILibraryProvider getProvider(URI aUri, @Nullable FileInfo aFileInfo)
    {
        if (canProvideFor(aUri, aFileInfo))
        {
            return new DefineXmlLibraryProvider();
        }
        return null;
    }

}
