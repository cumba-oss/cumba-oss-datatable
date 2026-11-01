package net.cumba.datatable.provider.sas.sas7bdat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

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
 * {@code Path.of} refuses every host off Windows.
 */
class BdatMmapCandidateHostRouteTest
{

    @Test
    void aUncFileIsAnMmapCandidate(@TempDir Path aDir) throws IOException
    {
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
        assertNull(BdatTableProvider.mmapCandidate(URI.create("file://HOST/share/x.sas7bdat"), u ->
        {
            throw new IllegalArgumentException("no host here");
        }));
    }
}
