package net.cumba.datatable.impl.io;

// OSS-IDENTITY datatable-host-route: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link LocalFileUris}: the dispatch rule of {@code URIHelper.openStream} for the readers that
 * need a {@link File} (PLAN-file-uri-unc-access FU5). The host route is driven through the injected
 * resolver, because {@code Path.of} refuses every host off Windows.
 */
class LocalFileUrisTest
{

    private static final URI HOST_URI = URI.create("file://HOST/share/dm.xpt");

    @Test
    void aHostThePathResolverAcceptsIsMappedThroughThatPath(@TempDir Path aTmp) throws Exception
    {
        Path target = Files.createFile(aTmp.resolve("dm.xpt"));
        List<URI> seen = new ArrayList<>();

        File file = LocalFileUris.asFile(HOST_URI, u ->
        {
            seen.add(u);
            return target;
        });

        assertEquals(target.toFile(), file);
        assertEquals(List.of(HOST_URI), seen, "the resolver gets the URI as it is");
    }


    @Test
    void theFragmentIsDroppedBeforeTheResolverSeesTheUri(@TempDir Path aTmp) throws Exception
    {
        Path target = Files.createFile(aTmp.resolve("lb.xpt"));
        List<URI> seen = new ArrayList<>();

        File file = LocalFileUris.asFile(URI.create("file://HOST/share/lb.xpt#LB"), u ->
        {
            seen.add(u);
            return target;
        });

        assertEquals(target.toFile(), file);
        assertEquals(1, seen.size());
        assertNull(seen.get(0).getFragment(), "Path.of refuses a fragment");
        assertEquals(URI.create("file://HOST/share/lb.xpt"), seen.get(0));
    }


    @Test
    void aHostTheResolverRefusesKeepsTheFileConstructorsRefusal()
    {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> LocalFileUris.asFile(HOST_URI, u ->
                {
                    throw new IllegalArgumentException("no host here");
                }));

        assertEquals(expectedRefusal(HOST_URI), refused.getMessage());
    }


    @Test
    void aUriWithoutAHostIsTheFileConstructorAndNeverReachesTheResolver(@TempDir Path aTmp)
    {
        URI local = aTmp.resolve("x.xpt").toUri();

        File file = LocalFileUris.asFile(local, u ->
        {
            throw new AssertionError("no host, no resolver: " + u);
        });

        assertEquals(new File(local), file);
    }


    @Test
    void anEmptyAuthorityIsNoHost(@TempDir Path aTmp)
    {
        // file:///tmp/x has an empty authority on some JDK paths; it must keep File(URI).
        URI local = URI.create("file://" + aTmp.resolve("x.xpt").toUri().getRawPath());

        File file = LocalFileUris.asFile(local, u ->
        {
            throw new AssertionError("no host, no resolver: " + u);
        });

        assertEquals(new File(local), file);
    }


    @Test
    void aFragmentWithoutAHostKeepsTheFileConstructorsRefusal(@TempDir Path aTmp)
    {
        // Unchanged on purpose: only the host route drops a fragment; callers strip their own.
        URI withFragment = URI.create(aTmp.resolve("lb.xpt").toUri() + "#LB");

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> LocalFileUris.asFile(withFragment, u ->
                {
                    throw new AssertionError("no host, no resolver: " + u);
                }));

        assertEquals(expectedRefusal(withFragment), refused.getMessage());
    }


    @Test
    void offWindowsLocalhostIsRefusedAsBefore()
    {
        // The owner's FU-Q1 condition ("does not affect linux/mac"): Path.of refuses every host
        // off Windows, so the one-argument form answers exactly what new File(URI) answered.
        assumeFalse(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"));
        URI localhost = URI.create("file://localhost/tmp/x.xpt");

        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> LocalFileUris.asFile(localhost));

        assertEquals(expectedRefusal(localhost), refused.getMessage());
    }


    private static String expectedRefusal(URI aUri)
    {
        return assertThrows(IllegalArgumentException.class, () -> new File(aUri)).getMessage();
    }
}
