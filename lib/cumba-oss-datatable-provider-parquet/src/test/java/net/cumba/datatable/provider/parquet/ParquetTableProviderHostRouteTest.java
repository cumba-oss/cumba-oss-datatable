package net.cumba.datatable.provider.parquet;

// OSS-IDENTITY datatable-host-route: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.io.FileInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A Parquet file on a {@code file:} URI with a host ({@code file://HOST/share/x.parquet}, a Windows
 * UNC path) is read in place through the host route (PLAN-file-uri-unc-access FU5); before,
 * {@code new File(URI)} refused the host. The route is driven through the injected resolver,
 * because {@code Path.of} refuses every host off Windows.
 */
class ParquetTableProviderHostRouteTest
{

    /** Disambiguates the provide overloads for a null argument. */
    private static final FileInfo NO_FILE_INFO = null;

    private static ParquetTableProvider providerFor(Path aTmp)
        throws IOException, URISyntaxException
    {
        URL url = ParquetTableProviderHostRouteTest.class
                .getResource("/pyfixtures/null_column.parquet");
        assertNotNull(url, "fixture /pyfixtures/null_column.parquet");
        Path copy = Files.copy(Path.of(url.toURI()), aTmp.resolve("null_column.parquet"));
        ParquetTableProvider provider = new ParquetTableProvider()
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
            return copy;
        };
        return provider;
    }


    @Test
    void aUncFileOpensAndItsMetadataAgrees(@TempDir Path aTmp)
        throws IOException, URISyntaxException
    {
        ParquetTableProvider provider = providerFor(aTmp);
        URI unc = URI.create("file://HOST/share/null_column.parquet");

        IDataTable table = provider.provide(unc, NO_FILE_INFO);
        DataTableMeta meta = provider.provideMetaData(unc, NO_FILE_INFO);

        assertEquals(table.getColumnCount(), meta.getColumnCount());
        assertTrue(table.getColumnCount() > 0, "the fixture has columns");
    }
}
