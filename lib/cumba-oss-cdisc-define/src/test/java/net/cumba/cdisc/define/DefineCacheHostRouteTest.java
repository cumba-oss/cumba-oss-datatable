package net.cumba.cdisc.define;

// OSS-IDENTITY cdisc-define-cache: byte-identical in cumba-cdisc and cumba-oss-datatable.
// Edit in cumba-cdisc, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A define opened through a {@code file:} URI with a host — a Windows UNC path,
 * {@code \\HOST\share\define.xml}, also {@code \\localhost\…} — is re-checked like a local one
 * (PLAN-file-uri-unc-access FU2): its modification time is read through {@code Path.of} where that
 * accepts the host, so an edit invalidates the entry; a host-route stat that fails invalidates it
 * too (a constant failure stamp would compare equal, as {@code 0 == 0} did). Linux and macOS refuse
 * every host in {@code Path.of}, so the host route is driven through the injected resolver, which
 * maps {@code file://HOST/share/…} to a temp file; the {@code file://localhost/…} pin runs the real
 * {@code Path::of} there and keeps today's answer.
 */
class DefineCacheHostRouteTest
{

    private static final URI HOST_URI = URI.create("file://HOST/share/define.xml");

    @TempDir
    Path tempDir;

    private static DefineSupport support(URI aUri)
    {
        return new DefineSupport(aUri, ODM.builder().fileOID("F").build());
    }


    /** The resolver: accepts exactly {@code file://HOST/share/<name>}, mapped into the temp dir. */
    private Path resolveHost(URI aUri)
    {
        if (!"HOST".equals(aUri.getAuthority()) || aUri.getFragment() != null)
        {
            throw new IllegalArgumentException("not the test host: " + aUri);
        }
        return tempDir.resolve(Path.of(aUri.getPath()).getFileName().toString());
    }


    /** An entry for {@code aUri} past the revalidation window, stamped {@code aLastModified}. */
    private static DefineCache.CacheEntry agedEntry(URI aUri, long aLastModified)
    {
        return new DefineCache.CacheEntry(aUri, support(aUri), aLastModified,
                System.currentTimeMillis() - 60_000L);
    }


    @Test
    void hostRoute_readsTheFilesModificationTime() throws Exception
    {
        Path file = Files.writeString(tempDir.resolve("define.xml"), "<ODM/>");
        Files.setLastModifiedTime(file, FileTime.fromMillis(1_700_000_000_000L));
        DefineCache cache = new DefineCache(this::resolveHost);

        assertEquals(1_700_000_000_000L, cache.getLastModified(HOST_URI));
        assertEquals(1_700_000_000_000L,
                cache.getLastModified(URI.create("file://HOST/share/define.xml#member")),
                "the fragment is dropped before the resolver sees the URI");
    }


    @Test
    void hostRoute_anEditInvalidatesTheEntry() throws Exception
    {
        Path file = Files.writeString(tempDir.resolve("define.xml"), "<ODM/>");
        Files.setLastModifiedTime(file, FileTime.fromMillis(1_700_000_000_000L));
        DefineCache cache = new DefineCache(this::resolveHost);
        DefineCache.CacheEntry entry = agedEntry(HOST_URI, cache.getLastModified(HOST_URI));

        assertTrue(cache.getFromEntry(entry) != null, "control: unchanged, still valid");

        Files.setLastModifiedTime(file, FileTime.fromMillis(1_700_000_005_000L));
        assertNull(cache.getFromEntry(agedEntry(HOST_URI, entry.getLastModified())),
                "an edit through the UNC path is picked up");
    }


    @Test
    void hostRoute_aFailingStatInvalidatesTheEntry_evenAgainstTheSameFailure()
    {
        DefineCache cache = new DefineCache(this::resolveHost);
        long failed = cache.getLastModified(HOST_URI);

        assertEquals(DefineCache.UNREADABLE, failed, "no such file on the share");
        assertNull(cache.getFromEntry(agedEntry(HOST_URI, failed)),
                "a failure never compares equal to the stored stamp");
    }


    /**
     * Off Windows {@code Path.of} refuses {@code file://localhost/…}: the URI keeps today's answer
     * (0, no stat) and its entry is kept — no re-parse every 2 s (the owner's condition, FU-Q1:
     * Linux and macOS unaffected).
     */
    @Test
    void localhostOffWindows_keepsTodaysZero_andTheEntry() throws Exception
    {
        assumeFalse(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"),
                "Path.of accepts localhost on Windows");
        Path file = Files.writeString(tempDir.resolve("define.xml"), "<ODM/>");
        URI localhost = URI.create("file://localhost" + file.toUri().getPath());
        DefineCache cache = new DefineCache();

        assertEquals(0L, cache.getLastModified(localhost));
        DefineCache.CacheEntry entry = agedEntry(localhost, 0L);
        assertSame(entry.getDefine(), cache.getFromEntry(entry));
    }


    /** A local file (no host) keeps {@code File.lastModified}: 0 for a missing one. */
    @Test
    void noHost_keepsTodaysAnswers() throws Exception
    {
        Path file = Files.writeString(tempDir.resolve("define.xml"), "<ODM/>");
        DefineCache cache = new DefineCache(this::resolveHost);

        assertEquals(file.toFile().lastModified(), cache.getLastModified(file.toUri()));
        assertEquals(0L, cache.getLastModified(tempDir.resolve("absent.xml").toUri()));
    }
}
