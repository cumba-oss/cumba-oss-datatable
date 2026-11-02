package net.cumba.datatable.provider.sas.xpt;

// OSS-IDENTITY datatable-host-route: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.io.FileInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A {@code file:} URI with a host ({@code file://HOST/share/x.xpt}, a Windows UNC path) is read in
 * place through the host route (PLAN-file-uri-unc-access FU5); before, {@code new File(URI)}
 * refused the host. The route is driven through the injected resolver, because {@code Path.of}
 * refuses every host off Windows. Every test reads a throw-away copy of a fixture.
 */
class XptTableProviderHostRouteTest
{

    /** Disambiguates provide(URI, FileInfo) from provide(URI, File) for a null argument. */
    private static final FileInfo NO_FILE_INFO = null;

    private static Path copyOf(String aFixture, Path aTmp) throws IOException
    {
        File src = new File(System.getProperty("repoRoot"), aFixture);
        assertTrue(src.isFile(), () -> "expected fixture: " + src.getAbsolutePath());
        return Files.copy(src.toPath(), aTmp.resolve(src.getName()));
    }


    /** A provider whose host route maps every host URI to {@code aTarget}, and never downloads. */
    private static XptTableProvider providerFor(Path aTarget)
    {
        XptTableProvider provider = new XptTableProvider()
        {

            @Override
            protected File downloadToFile(URI aUri) throws IOException
            {
                throw new IOException("must not download " + aUri);
            }
        };
        provider.hostResolver = u ->
        {
            assertEquals("HOST", u.getAuthority());
            return aTarget;
        };
        return provider;
    }


    @Test
    void aUncFileOpens(@TempDir Path aTmp) throws IOException
    {
        Path copy = copyOf("testdata/xpt/01_plain/adsl.xpt", aTmp);

        IDataTable table = providerFor(copy).provide(URI.create("file://HOST/share/adsl.xpt"),
                NO_FILE_INFO);

        assertEquals(49, table.getColumnCount());
    }


    @Test
    void aUncMemberOpensByItsFragment(@TempDir Path aTmp) throws IOException
    {
        Path copy = copyOf("testdata/xpt/05_multiple/sdtm.xpt", aTmp);
        XptTableProvider provider = providerFor(copy);
        URI member = URI.create("file://HOST/share/sdtm.xpt#AE");

        IDataTable table = provider.provide(member, NO_FILE_INFO);
        DataTableMeta meta = provider.provideMetaData(member, NO_FILE_INFO);

        assertTrue(table.getColumnCount() > 0, "the member AE has columns");
        assertEquals(table.getColumnCount(), meta.getColumnCount(),
                "the metadata path opens the same member");
    }


    @Test
    void aUncFilesMetadataIsRead(@TempDir Path aTmp) throws IOException
    {
        Path copy = copyOf("testdata/xpt/01_plain/adsl.xpt", aTmp);

        DataTableMeta meta = providerFor(copy)
                .provideMetaData(URI.create("file://HOST/share/adsl.xpt"), NO_FILE_INFO);

        assertEquals(49, meta.getColumnCount());
    }
}
