package net.cumba.datatable.impl.provider;

// OSS-IDENTITY datatable-host-route: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The {@code dataset_size} of a member on a {@code file:} URI with a host
 * ({@code file://HOST/share/lb.xpt#LB}, a Windows UNC path) is its container's size, read through
 * the host route (PLAN-file-uri-unc-access FU5); before, {@code new File(URI)} refused the host and
 * the size was unknown ({@code -1}). The route is driven through the injected resolver, because
 * {@code Path.of} refuses every host off Windows.
 */
class DataTableMetaSupportHostRouteTest
{

    @Test
    void aUncMembersSizeIsItsContainersSize(@TempDir Path aTmp) throws IOException
    {
        Path file = Files.write(aTmp.resolve("lb.xpt"), new byte[1234]);

        assertEquals(1234, DataTableMetaSupport.sizeOfUri(URI.create("file://HOST/share/lb.xpt#LB"),
                u -> file));
    }


    @Test
    void aHostTheResolverRefusesIsUnknown()
    {
        assertEquals(-1, DataTableMetaSupport.sizeOfUri(URI.create("file://HOST/share/lb.xpt"), u ->
        {
            throw new IllegalArgumentException("no host here");
        }));
    }
}
