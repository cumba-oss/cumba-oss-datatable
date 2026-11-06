package net.cumba.cdisc.define;

// OSS-IDENTITY cdisc-define-cache: byte-identical in cumba-cdisc and cumba-oss-datatable.
// Edit in cumba-cdisc, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PLAN-bugfix-define-cache-stamp P1: an entry is valid only while the define's millisecond stamp
 * AND its define stamp (size, full-resolution modification time, status-change time; no file key)
 * still match (DC-D1, DC-D2), and {@code revalidate(URI)} runs that check now, ignoring the 2 s
 * window (DC-D3). Real temp files; a virtual clock ({@code clock()}) decides inside / past the
 * window, and a counting loader makes every re-read a load count. The minimal define uses plain
 * Define-XML 2.1 elements only, so it parses alike under both twins' {@code DefineDomIo} (review
 * L6).
 */
class DefineCacheStampTest
{

    private static final String LABEL_A = "Demographics A";

    /** The same length as {@link #LABEL_A}: a same-size rewrite. */
    private static final String LABEL_B = "Demographics B";

    /** Longer than {@link #LABEL_A}: a resized rewrite. */
    private static final String LABEL_REVISED = "Demographics (revised)";

    /** Past the 2 s window. */
    private static final long PAST_WINDOW = 3_000L;

    /** Inside the 2 s window. */
    private static final long INSIDE_WINDOW = 500L;

    /** A modification time with digits below the millisecond (…123400 µs). */
    private static final Instant SUB_MS_BASE = Instant.parse("2026-01-02T03:04:05.123400Z");

    /** The same millisecond, other digits below it (…123700 µs). */
    private static final Instant SUB_MS_OTHER = Instant.parse("2026-01-02T03:04:05.123700Z");

    @TempDir
    Path tempDir;

    /**
     * A cache on a virtual clock that counts its loads (around whatever loader is set; the default
     * parses the URI). The host-route cache reads the file the resolver maps the URI to.
     */
    static class ClockCache extends DefineCache
    {

        long now = 1_000_000L;

        final AtomicInteger loads = new AtomicInteger();

        private final @Nullable Function<URI, Path> resolver;

        ClockCache()
        {
            resolver = null;
        }


        ClockCache(Function<URI, Path> aResolver)
        {
            super(aResolver);
            resolver = aResolver;
        }


        @Override
        protected DefineSupport loadDefine(URI aUri) throws IOException
        {
            loads.incrementAndGet();
            return resolver != null ? new DefineSupport(resolver.apply(aUri).toUri())
                    : super.loadDefine(aUri);
        }


        @Override
        protected long clock()
        {
            return now;
        }
    }


    /**
     * C-T11: the stamp read at the load is the real one passed through {@code atLoad}; every later
     * read passes through {@code later} — so exactly one part can differ, on every platform.
     */
    static final class SkewedStampCache extends ClockCache
    {

        private final UnaryOperator<DefineStamp> atLoad;

        private final UnaryOperator<DefineStamp> later;

        private int reads;

        SkewedStampCache(UnaryOperator<DefineStamp> aAtLoad, UnaryOperator<DefineStamp> aLater)
        {
            atLoad = aAtLoad;
            later = aLater;
        }


        @Override
        @Nullable
        DefineStamp stampOf(URI aUri)
        {
            DefineStamp real = super.stampOf(aUri);
            if (real == null)
            {
                return null;
            }
            return reads++ == 0 ? atLoad.apply(real) : later.apply(real);
        }
    }


    /**
     * C-T12 (review L1): counts the define stamp reads; {@code laterMillis}, when set, replaces the
     * millisecond stamp every check reads (the load's own read is the real one).
     */
    static final class CountingStampCache extends ClockCache
    {

        final AtomicInteger stampReads = new AtomicInteger();

        @Nullable
        Long laterMillis;

        @Override
        @Nullable
        DefineStamp stampOf(URI aUri)
        {
            stampReads.incrementAndGet();
            return super.stampOf(aUri);
        }


        @Override
        protected long getLastModified(CacheEntry aEntry)
        {
            Long millis = laterMillis;
            return millis != null ? millis : super.getLastModified(aEntry);
        }
    }

    private static String define(String aDescription)
    {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <ODM xmlns="http://www.cdisc.org/ns/odm/v1.3" xmlns:def="http://www.cdisc.org/ns/def/v2.1"
                     FileOID="F" FileType="Snapshot" ODMVersion="1.3.2"
                     CreationDateTime="2026-11-06T00:00:00">
                  <Study OID="S"><GlobalVariables><StudyName>S</StudyName>
                    <StudyDescription>S</StudyDescription><ProtocolName>S</ProtocolName></GlobalVariables>
                    <MetaDataVersion OID="MDV" Name="MDV" def:DefineVersion="2.1.0">
                      <ItemGroupDef OID="IG.DM" Name="DM" Repeating="No" SASDatasetName="DM">
                        <Description><TranslatedText xml:lang="en">%s</TranslatedText></Description>
                        <ItemRef ItemOID="IT.DM.USUBJID" Mandatory="Yes" OrderNumber="1"/>
                      </ItemGroupDef>
                      <ItemDef OID="IT.DM.USUBJID" Name="USUBJID" DataType="text" Length="2"/>
                    </MetaDataVersion>
                  </Study>
                </ODM>
                """
                .formatted(aDescription);
    }


    private Path writeDefine(String aLabel) throws IOException
    {
        return Files.writeString(tempDir.resolve("define.xml"), define(aLabel),
                StandardCharsets.UTF_8);
    }


    private static String label(DefineSupport aDefine)
    {
        return DefineSupport
                .getDescriptionString(aDefine.getItemGroupDefByName("DM").orElseThrow());
    }


    /** Whether the file system shows a status-change time ({@code unix:ctime}) for this file. */
    private static boolean ctimeReadable(Path aFile)
    {
        return ctimeOf(aFile) != null;
    }


    private static @Nullable Object ctimeOf(Path aFile)
    {
        try
        {
            return Files.getAttribute(aFile, "unix:ctime");
        }
        catch (IOException | UnsupportedOperationException | IllegalArgumentException ex)
        {
            return null;
        }
    }


    /**
     * Rewrite with {@code aLabel} and restore the modification time exactly, repeated after a short
     * pause until the status-change time moved (a coarse kernel clock may need a tick). Callers
     * {@code assumeTrue(ctimeReadable)} first.
     */
    private static void rewriteKeepingMtime(Path aFile, String aLabel)
        throws IOException, InterruptedException
    {
        FileTime mtime = Files.getLastModifiedTime(aFile);
        Object ctime = ctimeOf(aFile);
        for (int i = 0; i < 100; i++)
        {
            Thread.sleep(15);
            Files.writeString(aFile, define(aLabel), StandardCharsets.UTF_8);
            Files.setLastModifiedTime(aFile, mtime);
            if (!Objects.equals(ctime, ctimeOf(aFile)))
            {
                return;
            }
        }
        throw new IllegalStateException(
                "fixture: the status-change time of " + aFile + " never moved");
    }


    /** Rewrite with a longer label (a new size) and restore the modification time exactly. */
    private static void rewriteResizedKeepingMtime(Path aFile) throws IOException
    {
        FileTime mtime = Files.getLastModifiedTime(aFile);
        long size = Files.size(aFile);
        Files.writeString(aFile, define(LABEL_REVISED), StandardCharsets.UTF_8);
        Files.setLastModifiedTime(aFile, mtime);
        assertNotEquals(size, Files.size(aFile), "fixture: the size moved");
        assertEquals(mtime, Files.getLastModifiedTime(aFile), "fixture: the mtime is restored");
    }


    /** Set a sub-millisecond modification time and report whether the file system kept it. */
    private static boolean setSubMs(Path aFile, Instant aTime) throws IOException
    {
        Files.setLastModifiedTime(aFile, FileTime.from(aTime));
        return Files.getLastModifiedTime(aFile).toInstant().equals(aTime);
    }


    @Test
    void cT1_sameSizeMtimeRestored_pastTheWindow_isReadAgain() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        assumeTrue(ctimeReadable(file), "no unix:ctime on this file system");
        URI uri = file.toUri();
        ClockCache cache = new ClockCache();
        assertEquals(LABEL_A, label(cache.getOrLoad(uri)));

        rewriteKeepingMtime(file, LABEL_B);
        cache.now += PAST_WINDOW;

        assertEquals(LABEL_B, label(cache.getOrLoad(uri)), "the status-change time moved");
        assertEquals(2, cache.loads.get());
    }


    @Test
    void cT2_sameSizeRewrittenWithinTheSameMillisecond_pastTheWindow_isReadAgain() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        assumeTrue(setSubMs(file, SUB_MS_BASE), "no sub-millisecond mtime on this file system");
        URI uri = file.toUri();
        ClockCache cache = new ClockCache();
        assertEquals(LABEL_A, label(cache.getOrLoad(uri)));

        Files.writeString(file, define(LABEL_B), StandardCharsets.UTF_8);
        assertTrue(setSubMs(file, SUB_MS_OTHER), "fixture: the other sub-ms digits stuck");
        assertEquals(SUB_MS_BASE.toEpochMilli(), SUB_MS_OTHER.toEpochMilli(),
                "fixture: the same millisecond");
        cache.now += PAST_WINDOW;

        assertEquals(LABEL_B, label(cache.getOrLoad(uri)), "the full-resolution mtime moved");
        assertEquals(2, cache.loads.get());
    }


    @Test
    void cT3_resizedMtimeRestored_pastTheWindow_isReadAgain() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        URI uri = file.toUri();
        ClockCache cache = new ClockCache();
        assertEquals(LABEL_A, label(cache.getOrLoad(uri)));

        rewriteResizedKeepingMtime(file);
        cache.now += PAST_WINDOW;

        assertEquals(LABEL_REVISED, label(cache.getOrLoad(uri)), "the size moved");
        assertEquals(2, cache.loads.get());
    }


    @Test
    void cT4_anUnchangedFile_pastTheWindow_staysAndRestartsTheWindow() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        URI uri = file.toUri();
        ClockCache cache = new ClockCache();
        DefineSupport first = cache.getOrLoad(uri);

        cache.now += PAST_WINDOW;
        assertSame(first, cache.getOrLoad(uri), "checked and valid");
        cache.now += PAST_WINDOW;
        assertSame(first, cache.getOrLoad(uri), "checked and valid again");
        assertEquals(1, cache.loads.get());

        // the last check restarted the window: a change now is not looked at for 2 s
        rewriteResizedKeepingMtime(file);
        cache.now += INSIDE_WINDOW;
        assertSame(first, cache.getOrLoad(uri), "inside the restarted window: unchecked");
        assertEquals(1, cache.loads.get());
    }


    @Test
    void cT5_insideTheWindow_theEntryIsReturnedUnchecked() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        URI uri = file.toUri();
        ClockCache cache = new ClockCache();
        DefineSupport first = cache.getOrLoad(uri);

        rewriteResizedKeepingMtime(file);
        cache.now += INSIDE_WINDOW;

        assertSame(first, cache.getOrLoad(uri), "DC-D4: the window stays");
        assertEquals(LABEL_A, label(first));
        assertEquals(1, cache.loads.get());
    }


    @Test
    void cT6_revalidate_insideTheWindow_dropsAChangedEntry() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        URI uri = file.toUri();
        ClockCache cache = new ClockCache();
        cache.getOrLoad(uri);

        rewriteResizedKeepingMtime(file);
        cache.now += INSIDE_WINDOW;
        cache.revalidate(uri);

        assertEquals(LABEL_REVISED, label(cache.getOrLoad(uri)));
        assertEquals(2, cache.loads.get());
    }


    @Test
    void cT7_revalidate_keepsAnUnchangedEntry_andNeverLoads() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        URI uri = file.toUri();
        ClockCache cache = new ClockCache();
        DefineSupport first = cache.getOrLoad(uri);

        cache.now += PAST_WINDOW;
        cache.revalidate(uri);
        assertSame(first, cache.getOrLoad(uri), "unchanged: kept");
        assertEquals(1, cache.loads.get());

        // the revalidation restarted the window
        cache.now += PAST_WINDOW;
        cache.revalidate(uri);
        rewriteResizedKeepingMtime(file);
        cache.now += INSIDE_WINDOW;
        assertSame(first, cache.getOrLoad(uri), "inside the window revalidate restarted");
        assertEquals(1, cache.loads.get());

        URI never = tempDir.resolve("never.xml").toUri();
        cache.revalidate(never);
        assertEquals(1, cache.loads.get(), "revalidate never loads");
        assertFalse(cache.cacheSnapshot().containsKey(never), "and adds no entry");
    }


    @Test
    void cT8_aRewriteDuringTheLoad_isSeenByRevalidate() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        URI uri = file.toUri();
        ClockCache cache = new ClockCache();
        cache.setDefineLoader(u ->
        {
            DefineSupport parsed = new DefineSupport(u);
            if (cache.loads.get() == 1)
            {
                // the define changes after it was parsed, before the entry is stored
                rewriteResizedKeepingMtime(file);
            }
            return parsed;
        });
        assertEquals(LABEL_A, label(cache.getOrLoad(uri)));

        cache.revalidate(uri);

        assertEquals(LABEL_REVISED, label(cache.getOrLoad(uri)),
                "the stamp was read before the load, so it names the old content");
        assertEquals(2, cache.loads.get());
    }


    @Test
    void cT9_hostRoute_revalidateReadsTheStampThroughTheResolver() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        URI hostUri = URI.create("file://share/x/define.xml");
        ClockCache cache = new ClockCache(u ->
        {
            if (!"share".equals(u.getAuthority()))
            {
                throw new IllegalArgumentException("not the test host: " + u);
            }
            return tempDir.resolve(Path.of(u.getPath()).getFileName().toString());
        });
        assertEquals(LABEL_A, label(cache.getOrLoad(hostUri)));

        rewriteResizedKeepingMtime(file);
        cache.revalidate(hostUri);

        assertEquals(LABEL_REVISED, label(cache.getOrLoad(hostUri)));
        assertEquals(2, cache.loads.get());
    }


    @Test
    void cT10_revalidate_waitsForAnInFlightLoadOfTheSameUri() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        URI uri = file.toUri();
        ClockCache cache = new ClockCache();
        CountDownLatch parsed = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        cache.setDefineLoader(u ->
        {
            DefineSupport define = new DefineSupport(u);
            if (cache.loads.get() == 1)
            {
                // parse first, then wait (review L1): A's entry will hold the old define
                parsed.countDown();
                awaitOrFail(release);
            }
            return define;
        });
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread a = new Thread(() -> run(() -> cache.getOrLoad(uri), failure), "C-T10-load");
        a.start();
        assertTrue(parsed.await(5, TimeUnit.SECONDS), "A parsed");

        rewriteResizedKeepingMtime(file);
        Thread b = new Thread(() -> run(() ->
        {
            cache.revalidate(uri);
            return null;
        }, failure), "C-T10-revalidate");
        b.start();
        Thread.State bState = blockedOrDone(b, 5_000L);

        release.countDown();
        a.join(5_000L);
        b.join(5_000L);
        assertFalse(a.isAlive() || b.isAlive(), "both threads finished");
        assertNull(failure.get(), () -> "a thread failed: " + failure.get());
        assertEquals(Thread.State.BLOCKED, bState,
                "revalidate waits on the URI's load lock while A loads");
        assertEquals(LABEL_REVISED, label(cache.getOrLoad(uri)));
        assertEquals(2, cache.loads.get());
    }


    /** The first of BLOCKED / TERMINATED the thread reaches within the bound, else its state. */
    private static Thread.State blockedOrDone(Thread aThread, long aMillis)
        throws InterruptedException
    {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(aMillis);
        Thread.State state = aThread.getState();
        while (state != Thread.State.BLOCKED && state != Thread.State.TERMINATED
                && System.nanoTime() < deadline)
        {
            Thread.sleep(1);
            state = aThread.getState();
        }
        return state;
    }


    private static void awaitOrFail(CountDownLatch aLatch) throws IOException
    {
        try
        {
            if (!aLatch.await(10, TimeUnit.SECONDS))
            {
                throw new IOException("C-T10: never released");
            }
        }
        catch (InterruptedException ex)
        {
            Thread.currentThread().interrupt();
            InterruptedIOException io = new InterruptedIOException("C-T10: interrupted");
            io.initCause(ex);
            throw io;
        }
    }

    /** A step that may throw, for the C-T10 threads. */
    @FunctionalInterface
    interface Step
    {

        @Nullable
        Object run() throws IOException;
    }

    private static void run(Step aStep, AtomicReference<Throwable> aFailure)
    {
        try
        {
            aStep.run();
        }
        catch (IOException | RuntimeException ex)
        {
            aFailure.compareAndSet(null, ex);
        }
    }

    // C-T11 (review M2): each stamp part is load-bearing on its own.


    private void assertReadAgain(SkewedStampCache aCache, String aPart) throws Exception
    {
        URI uri = writeDefine(LABEL_A).toUri();
        DefineSupport first = aCache.getOrLoad(uri);
        aCache.now += PAST_WINDOW;
        assertNotSame(first, aCache.getOrLoad(uri), aPart + " alone differs: read again");
        assertEquals(2, aCache.loads.get(), aPart);
    }


    @Test
    void cT11_size_isLoadBearing() throws Exception
    {
        assertReadAgain(new SkewedStampCache(
                s -> new DefineCache.DefineStamp(s.size() + 1, s.modified(), s.changed()),
                UnaryOperator.identity()), "size");
    }


    @Test
    void cT11_modified_isLoadBearing() throws Exception
    {
        assertReadAgain(
                new SkewedStampCache(s -> new DefineCache.DefineStamp(s.size(),
                        "1999-01-01T00:00:00Z", s.changed()), UnaryOperator.identity()),
                "modified");
    }


    @Test
    void cT11_changed_isLoadBearing() throws Exception
    {
        assertReadAgain(
                new SkewedStampCache(
                        s -> new DefineCache.DefineStamp(s.size(), s.modified(), "ctime-at-load"),
                        s -> new DefineCache.DefineStamp(s.size(), s.modified(), "ctime-now")),
                "changed");
    }


    @Test
    void cT11_changed_fromNull_isLoadBearing() throws Exception
    {
        assertReadAgain(
                new SkewedStampCache(s -> new DefineCache.DefineStamp(s.size(), s.modified(), null),
                        s -> new DefineCache.DefineStamp(s.size(), s.modified(), "ctime-now")),
                "changed from null");
    }


    @Test
    void cT11_changedNullOnBothSides_isValid() throws Exception
    {
        SkewedStampCache cache = new SkewedStampCache(
                s -> new DefineCache.DefineStamp(s.size(), s.modified(), null),
                s -> new DefineCache.DefineStamp(s.size(), s.modified(), null));
        URI uri = writeDefine(LABEL_A).toUri();
        DefineSupport first = cache.getOrLoad(uri);
        cache.now += PAST_WINDOW;
        assertSame(first, cache.getOrLoad(uri), "all-null optional parts compare equal");
        assertEquals(1, cache.loads.get());
    }

    // C-T12 (review L1): a moved or unreadable ms stamp decides without reading the define stamp.


    @Test
    void cT12_aMillisMismatch_pastTheWindow_readsNoDefineStamp() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        URI uri = file.toUri();
        CountingStampCache cache = new CountingStampCache();
        DefineSupport first = cache.getOrLoad(uri);
        assertEquals(1, cache.stampReads.get(), "the load reads the stamp");

        // the counter sees the unchanged path's read
        cache.now += PAST_WINDOW;
        assertSame(first, cache.getOrLoad(uri));
        assertEquals(2, cache.stampReads.get(), "an unchanged ms stamp: the stamp is compared");

        Files.setLastModifiedTime(file,
                FileTime.fromMillis(Files.getLastModifiedTime(file).toMillis() + 10_000L));
        cache.now += PAST_WINDOW;
        assertNotSame(first, cache.getOrLoad(uri), "the ms stamp moved: read again");
        assertEquals(2, cache.loads.get());
        assertEquals(3, cache.stampReads.get(), "only the new load read a stamp");
    }


    @Test
    void cT12_aMillisMismatch_revalidateReadsNoDefineStamp() throws Exception
    {
        Path file = writeDefine(LABEL_A);
        URI uri = file.toUri();
        CountingStampCache cache = new CountingStampCache();
        cache.getOrLoad(uri);

        Files.setLastModifiedTime(file,
                FileTime.fromMillis(Files.getLastModifiedTime(file).toMillis() + 10_000L));
        cache.revalidate(uri);
        assertFalse(cache.cacheSnapshot().containsKey(uri), "dropped");
        assertEquals(1, cache.stampReads.get(), "only the load read a stamp");
    }


    @Test
    void cT12_anUnreadableMillisStamp_readsNoDefineStamp() throws Exception
    {
        URI uri = writeDefine(LABEL_A).toUri();
        CountingStampCache cache = new CountingStampCache();
        DefineSupport first = cache.getOrLoad(uri);
        cache.laterMillis = DefineCache.UNREADABLE;

        cache.revalidate(uri);
        assertFalse(cache.cacheSnapshot().containsKey(uri), "revalidate dropped it");
        assertEquals(1, cache.stampReads.get(), "revalidate read no stamp");

        DefineSupport second = cache.getOrLoad(uri);
        assertNotSame(first, second);
        cache.now += PAST_WINDOW;
        assertNotSame(second, cache.getOrLoad(uri), "past the window: unreadable, read again");
        assertEquals(3, cache.loads.get());
        assertEquals(3, cache.stampReads.get(), "only the three loads read a stamp");
    }
}
