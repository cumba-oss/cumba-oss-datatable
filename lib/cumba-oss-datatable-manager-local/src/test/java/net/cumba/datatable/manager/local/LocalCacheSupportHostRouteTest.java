package net.cumba.datatable.manager.local;

// OSS-IDENTITY manager-local-host-route: byte-identical in cumba-oss-datatable too.
// Edit in cumba-datatable-manager-local, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;
import java.util.Set;
import java.util.logging.Level;
import net.cumba.datatable.manager.local.testsupport.LogCapture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A library or member opened through a {@code file:} URI with a host — a Windows UNC path,
 * {@code \\HOST\share\…}, also {@code \\localhost\…} — has a modification time
 * (PLAN-file-uri-unc-access FU3): {@code getLastModified} reads it through {@code Path.of} where
 * that accepts the host, so the table cache revalidates, "changed on disk" (B4-D13) sees an edit,
 * and a linked report gets its stamp (B4-D15, FU4's path). Linux and macOS refuse every host in
 * {@code Path.of}, so the host route is driven through the injected resolver; the
 * {@code file://localhost/…} pin runs the real {@code Path::of} there and keeps today's {@code -1}.
 */
class LocalCacheSupportHostRouteTest
{

    @TempDir
    Path tempDir;

    /** The resolver: accepts exactly {@code file://HOST/share/<name>}, mapped into the temp dir. */
    private Path resolveHost(URI aUri)
    {
        if (!"HOST".equals(aUri.getAuthority()) || aUri.getFragment() != null)
        {
            throw new IllegalArgumentException("not the test host: " + aUri);
        }
        return tempDir.resolve(Path.of(aUri.getPath()).getFileName().toString());
    }


    @Test
    void hostRoute_readsTheModificationTime_fragmentDropped() throws Exception
    {
        Path file = Files.writeString(tempDir.resolve("dm.xpt"), "x");
        Files.setLastModifiedTime(file, FileTime.fromMillis(1_700_000_000_000L));
        LocalCacheSupport cache = new LocalCacheSupport(this::resolveHost);

        assertEquals(1_700_000_000_000L,
                cache.getLastModified(URI.create("file://HOST/share/dm.xpt")));
        assertEquals(1_700_000_000_000L,
                cache.getLastModified(URI.create("file://HOST/share/dm.xpt#DM")),
                "a #member URI: the fragment is dropped before the resolver sees it");
    }


    @Test
    void hostRoute_aMissingFile_isUnknown()
    {
        LocalCacheSupport cache = new LocalCacheSupport(this::resolveHost);

        assertEquals(-1L, cache.getLastModified(URI.create("file://HOST/share/gone.xpt")),
                "unknown, as for a missing local file: isSourceChanged's arm (a) reads it as gone");
    }


    /**
     * U10 review L2: a share that cannot be reached (Windows maps BAD_NETPATH / BAD_NET_NAME to a
     * {@code FileSystemException}) is unknown, logged at DEBUG — never a stack trace at ERROR on
     * every poll. Driven by a file inside a directory without permissions (an
     * {@code AccessDeniedException}, a {@code FileSystemException} that is no
     * {@code NoSuchFileException}); skipped where nothing can deny it (no POSIX bits, root).
     */
    @Test
    void hostRoute_anUnreachablePath_isUnknown_withoutAnErrorLog() throws Exception
    {
        Path locked = Files.createDirectory(tempDir.resolve("locked"));
        Path inside = Files.writeString(locked.resolve("dm.xpt"), "x");
        assumeTrue(locked.getFileSystem().supportedFileAttributeViews().contains("posix"),
                "no POSIX permission bits on this file system (Windows)");
        assumeFalse(runsAsRoot(tempDir),
                "runs as root, which reads inside a mode-000 folder; CI runs as uid 1000");
        assumeModeStored(tempDir, "---------");
        Files.setPosixFilePermissions(locked, Set.of());
        try
        {
            assertEquals(PosixFilePermissions.fromString("---------"),
                    Files.getPosixFilePermissions(locked), "the lock took effect");
            assertFalse(Files.isReadable(inside),
                    "a non-root user must be refused a file inside a mode-000 folder");
            assertUnreachableIsQuiet(new LocalCacheSupport(uri -> inside));
        }
        finally
        {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"));
        }
    }


    /**
     * The build user is root when a file it creates is owned by uid 0 (also under
     * {@code unshare -r}).
     */
    private static boolean runsAsRoot(Path aDir) throws IOException
    {
        Path probe = Files.createTempFile(aDir, "uid", ".probe");
        try
        {
            return ((Number) Files.getAttribute(probe, "unix:uid")).intValue() == 0;
        }
        finally
        {
            Files.delete(probe);
        }
    }


    /**
     * Skips the test unless the file system keeps mode bits: a probe file of its own in the folder
     * gets the mode and must read it back. The skip depends on the file system only, never on the
     * test's own lock.
     */
    private static void assumeModeStored(Path aDir, String aMode) throws IOException
    {
        Path probe = Files.createTempFile(aDir, "mode", ".probe");
        try
        {
            Files.setPosixFilePermissions(probe, PosixFilePermissions.fromString(aMode));
            assumeTrue(
                    Files.getPosixFilePermissions(probe)
                            .equals(PosixFilePermissions.fromString(aMode)),
                    "the file system keeps no mode bits");
        }
        finally
        {
            Files.setPosixFilePermissions(probe, PosixFilePermissions.fromString("rw-------"));
            Files.delete(probe);
        }
    }


    private static void assertUnreachableIsQuiet(LocalCacheSupport aCache)
    {
        try (LogCapture logs = LogCapture.of(LocalCacheSupport.class))
        {
            assertEquals(-1L, aCache.getLastModified(URI.create("file://HOST/share/dm.xpt")));
            assertEquals(0L, logs.count(Level.WARNING),
                    "no WARNING / ERROR for an offline share: " + logs.records());
        }
    }


    /** Off Windows {@code Path.of} refuses {@code file://localhost/…}: today's {@code -1} stays. */
    @Test
    void localhostOffWindows_keepsTodaysUnknown() throws Exception
    {
        assumeFalse(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"),
                "Path.of accepts localhost on Windows");
        Path file = Files.writeString(tempDir.resolve("dm.xpt"), "x");

        assertEquals(-1L, new LocalCacheSupport()
                .getLastModified(URI.create("file://localhost" + file.toUri().getPath())));
    }


    /** A URI without a host keeps {@code File.lastModified}; a missing one is {@code -1}. */
    @Test
    void noHost_keepsTodaysAnswers() throws Exception
    {
        Path file = Files.writeString(tempDir.resolve("dm.xpt"), "x");
        LocalCacheSupport cache = new LocalCacheSupport(this::resolveHost);

        assertEquals(file.toFile().lastModified(), cache.getLastModified(file.toUri()));
        assertEquals(-1L, cache.getLastModified(tempDir.resolve("absent.xpt").toUri()));
        assertEquals(-1L, cache.getLastModified(URI.create("https://example.org/dm.xpt")));
    }


    @Test
    void localFile_hostRoute_isTheResolvedPath_fragmentDropped() throws Exception
    {
        Path dir = Files.createDirectory(tempDir.resolve("study"));
        LocalCacheSupport cache = new LocalCacheSupport(this::resolveHost);

        assertEquals(dir.toFile(), cache.localFile(URI.create("file://HOST/share/study")));
        assertEquals(dir.toFile(), cache.localFile(URI.create("file://HOST/share/study#X")),
                "the fragment is dropped before the resolver sees it (FU5)");
    }


    @Test
    void localFile_aRefusedHostOrNoHost_isTheFileConstructor()
    {
        LocalCacheSupport cache = new LocalCacheSupport(this::resolveHost);
        URI refused = URI.create("file://OTHER/share/study");
        URI local = tempDir.resolve("study").toUri();

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> cache.localFile(refused));
        assertEquals(
                assertThrows(IllegalArgumentException.class, () -> new File(refused)).getMessage(),
                e.getMessage(), "today's refusal, unchanged (FU5)");
        assertEquals(new File(local), cache.localFile(local));
    }
}
