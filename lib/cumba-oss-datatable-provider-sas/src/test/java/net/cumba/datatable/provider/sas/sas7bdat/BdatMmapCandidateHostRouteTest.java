package net.cumba.datatable.provider.sas.sas7bdat;

// OSS-IDENTITY datatable-host-route: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A {@code sas7bdat} on a {@code file:} URI with a host ({@code file://HOST/share/x.sas7bdat}, a
 * Windows UNC path) takes the memory-mapped fast path through the host route
 * (PLAN-file-uri-unc-access FU5); before, {@code new File(URI)} refused the host and the file fell
 * back to the stream pipeline. The route is driven through the injected resolver, because
 * {@code Path.of} refuses every host off Windows. Both arms need the fast path switched on: with
 * {@code -Dbdat.mmap=false} or parallel reads off every URI answers {@code null}, which would pass
 * the fallback arm without reaching the host route, so they are skipped then.
 */
class BdatMmapCandidateHostRouteTest
{

    private static void assumeMmapPathOn()
    {
        assumeTrue(BdatTableProvider.isMmapEnabled() && BdatTableProvider.isParallelEnabled(),
                "the mmap fast path is off (-Dbdat.mmap=false or parallel reads off)");
    }


    @Test
    void aUncFileIsAnMmapCandidate(@TempDir Path aDir) throws IOException
    {
        assumeMmapPathOn();
        Path file = Files.write(aDir.resolve("x.sas7bdat"), new byte[]
        {
                1, 2, 3
        });

        assertEquals(file.toFile(), BdatTableProvider
                .mmapCandidate(URI.create("file://HOST/share/x.sas7bdat"), u -> file));
    }


    @Test
    void aHostTheResolverRefusesFallsBackToTheStreamPipeline()
    {
        assumeMmapPathOn();
        assertNull(BdatTableProvider.mmapCandidate(URI.create("file://HOST/share/x.sas7bdat"), u ->
        {
            throw new IllegalArgumentException("no host here");
        }));
    }
}
