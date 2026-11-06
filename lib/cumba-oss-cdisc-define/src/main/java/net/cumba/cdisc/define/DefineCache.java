package net.cumba.cdisc.define;

// OSS-IDENTITY cdisc-define-cache: byte-identical in cumba-cdisc and cumba-oss-datatable.
// Edit in cumba-cdisc, then copy; check_oss_identity.py fails on any divergence.

import java.io.File;
import java.io.IOException;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.lang.ref.Reference;
import java.lang.ref.SoftReference;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.function.Function;

import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import net.cumba.datatable.help.URIHelper;
import org.jspecify.annotations.Nullable;

/**
 * The define cache is a cache for the define.xml. This cache uses {@link SoftReference} to keep the
 * define.xml longer than with {@link WeakReference}.
 *
 * <p>
 * An entry is valid while the define's millisecond modification time and its {@link DefineStamp}
 * (size, full-resolution modification time, status-change time) are both unchanged. For 2 s after
 * an entry was loaded or last checked it is returned without that check: the window saves the check
 * (a few metadata reads; on a UNC share network round trips), never a parse, because a valid hit is
 * never parsed again. A reader that builds a fresh instance calls {@link #revalidate(URI)} first,
 * so it reads the define as it is now (PLAN-bugfix-define-cache-stamp, DC-D3).
 * </p>
 */
public class DefineCache
{

    private static final Logger LOGGER = System.getLogger(DefineCache.class.getName());

    /**
     * The globally shared instance.
     */
    private static volatile @Nullable DefineCache sharedInstance;

    /**
     * Returns the globally shared instance.
     *
     * @return the globally shared instance.
     */
    public static DefineCache sharedInstance()
    {
        DefineCache res = sharedInstance;
        if (res == null)
        {
            synchronized (DefineCache.class)
            {
                res = sharedInstance;
                if (res == null)
                {
                    sharedInstance = res = new DefineCache();
                }
            }
        }
        return res;
    }

    /**
     * The cache map that maps from a URI to the CacheEntry.
     */
    private final Map<URI, CacheEntry> cacheMap = new HashMap<>();

    /**
     * One lock per URI being loaded: a load runs outside the map lock (DL26: it used to run inside
     * {@code synchronized (cacheMap)}, so one slow load blocked every lookup), serialised only with
     * the other loads of the same URI.
     */
    private final java.util.concurrent.ConcurrentHashMap<URI, Object> loadLocks = new java.util.concurrent.ConcurrentHashMap<>();

    @Getter
    @Setter
    @NonNull
    private IDefineLoader defineLoader = DefineSupport::new;

    /**
     * The first cache timeout in milli seconds. Deliberately not a compile-time constant: javac
     * would inline a constant initializer, leaving an instance field SpotBugs reports as
     * SS_SHOULD_BE_STATIC, and {@code DefineCacheSeamTest} reads this field by name.
     */
    private final long cacheTimeout1 = Duration.ofSeconds(2).toMillis();

    /**
     * Maps a {@code file:} URI with a host to its path: {@code Path::of} in production (the UNC
     * path on Windows; it refuses every host elsewhere). A test injects one that accepts a host on
     * any platform (PLAN-file-uri-unc-access FU2, the seam of FU-D2).
     */
    private final Function<URI, Path> hostResolver;

    /**
     * The stamp of a {@code file:} URI with a host whose modification time cannot be read (the
     * share is gone, the file missing): an entry is never valid against it, not even against the
     * same stamp (FU2, review M3).
     */
    static final long UNREADABLE = Long.MIN_VALUE;

    /** A cache that maps a host URI through {@code Path.of}. */
    public DefineCache()
    {
        this(Path::of);
    }


    /** Visible for tests: a cache with the host route's resolver injected. */
    DefineCache(Function<URI, Path> aHostResolver)
    {
        hostResolver = aHostResolver;
    }


    /**
     * Retrieve the define for the given URI from the cache or load it.
     *
     * @param aUri
     *            the URI to retrieve the define for.
     * @return the define for the given URI.
     * @throws IOException
     *             in case loading the define from the given URI fails.
     */
    public DefineSupport getOrLoad(URI aUri) throws IOException
    {
        // clean up cache before each access
        cleanUpCache();

        DefineSupport cached = getCached(aUri);
        if (cached != null)
        {
            return cached;
        }

        Object loadLock = loadLocks.computeIfAbsent(aUri, k -> new Object());
        synchronized (loadLock)
        {
            // another thread may have loaded this URI while we waited for its lock
            cached = getCached(aUri);
            if (cached != null)
            {
                return cached;
            }
            // we use the last modified date and the stamp before the load to avoid race
            // conditions: a rewrite during the load shows as a change (DC-D2)
            long lm = getLastModified(aUri);
            DefineStamp stamp = stampOf(aUri);
            DefineSupport res = loadDefine(aUri);
            synchronized (cacheMap)
            {
                cacheMap.put(aUri, new CacheEntry(aUri, res, lm, stamp, clock()));
            }
            return res;
        }
    }


    /**
     * Checks the cached define of {@code aUri} against the file now, ignoring the 2 s window, and
     * drops it when the file changed; the next {@link #getOrLoad(URI)} then reads the define again.
     * A reader that builds a fresh instance calls this first, so the instance reads the define as
     * it is now (PLAN-bugfix-define-cache-stamp DC-D3; a detected change evicts, RL-Q2 (a)). An
     * unchanged entry is kept and its window restarts, as after a valid check in
     * {@link #getFromEntry(CacheEntry)}. No entry: nothing happens, and nothing is ever loaded.
     *
     * <p>
     * It holds the URI's load lock, so it waits for an in-flight load of the same URI and then
     * judges what that load stored. The file is read outside the map lock (up to three metadata
     * reads: the millisecond time, size + modification time, the status-change time; on a UNC
     * define, network round trips); the map lock is taken only to compare. Lock order: load lock,
     * then map lock, never the reverse.
     * </p>
     *
     * @param aUri
     *            the define's URI, as passed to {@link #getOrLoad(URI)}.
     */
    public void revalidate(URI aUri)
    {
        Object loadLock = loadLocks.computeIfAbsent(aUri, k -> new Object());
        synchronized (loadLock)
        {
            CacheEntry ce;
            synchronized (cacheMap)
            {
                ce = cacheMap.get(aUri);
            }
            if (ce == null || ce.getDefine() == null)
            {
                return;
            }
            long lastModified = getLastModified(ce);
            // review L1: a moved or unreadable ms stamp decides alone, without the stamp's reads
            DefineStamp stamp = millisMatch(ce, lastModified) && ce.getStamp() != null
                    ? stampOf(aUri)
                    : null;
            synchronized (cacheMap)
            {
                if (cacheMap.get(aUri) != ce)
                {
                    // reaped meanwhile (a cleared reference): the next getOrLoad loads anyway
                    return;
                }
                if (matches(ce, lastModified, stamp))
                {
                    ce.timestamp = clock();
                }
                else
                {
                    cacheMap.remove(aUri);
                }
            }
        }
    }


    /**
     * Whether an entry still matches the file: the millisecond stamp is readable and equal (FU2:
     * {@link #UNREADABLE} never compares equal, not even to itself), and the entry has no define
     * stamp or the same one as now ({@code null} now: invalid).
     */
    private static boolean matches(CacheEntry aEntry, long aLastModifiedNow,
            @Nullable DefineStamp aStampNow)
    {
        if (!millisMatch(aEntry, aLastModifiedNow))
        {
            return false;
        }
        DefineStamp stored = aEntry.getStamp();
        return stored == null || stored.equals(aStampNow);
    }


    /**
     * Whether the entry's millisecond stamp is readable and equal to {@code aLastModifiedNow} (FU2:
     * {@link #UNREADABLE} never compares equal). When it is not, the entry is invalid whatever the
     * define stamp says, so the callers skip {@link #stampOf(URI)} then (review L1).
     */
    private static boolean millisMatch(CacheEntry aEntry, long aLastModifiedNow)
    {
        return aLastModifiedNow != UNREADABLE && aEntry.getLastModified() == aLastModifiedNow;
    }

    /**
     * The define stamp: the parts of manager-local's {@code FileStamp.sameCacheStamp} (size,
     * full-resolution modification time, status-change time), read by the cache itself because no
     * caller has a stamp to hand over (DC-D1). There is no file key: it can be unstable between two
     * reads on CIFS {@code noserverino} / sshfs without {@code use_ino} (RL-D10). Windows has no
     * status-change time, so there it is size + modification time (100 ns on NTFS), and a same-size
     * rewrite with the full-resolution time restored is not seen (DC-D7).
     *
     * @param size
     *            the file's size in bytes.
     * @param modified
     *            the full-resolution modification time ({@link FileTime#toString()}).
     * @param changed
     *            the status-change time ({@code unix:ctime}), {@code null} where it cannot be read.
     */
    record DefineStamp(long size, String modified, @Nullable String changed)
    {
    }

    /**
     * The define stamp of {@code aUri} now: the host route's path when the resolver accepts the
     * URI's host, else {@link URIHelper#asFile(URI)}, as {@link #getLastModified(URI)}. Size and
     * modification time come from one attribute read. The status-change time reader is the third
     * copy of one rule (manager-local {@code FileStamp.changeTimeOf},
     * {@code RemoteDataTableManagerBackendImpl.changeTimeOf}).
     *
     * @param aUri
     *            the define's URI.
     * @return the stamp; {@code null} for a non-{@code file:} URI, a missing file, a folder, or a
     *         read failure.
     */
    @Nullable
    DefineStamp stampOf(URI aUri)
    {
        Path path;
        BasicFileAttributes attrs;
        try
        {
            path = hostPath(aUri);
            if (path == null)
            {
                File f = URIHelper.asFile(aUri);
                if (f == null)
                {
                    return null;
                }
                path = f.toPath();
            }
            attrs = Files.readAttributes(path, BasicFileAttributes.class);
        }
        catch (IOException | UnsupportedOperationException | IllegalArgumentException
                | SecurityException ex)
        {
            LOGGER.log(Level.TRACE, () -> "No define stamp of " + aUri + ": " + ex);
            return null;
        }
        if (!attrs.isRegularFile())
        {
            return null;
        }
        return new DefineStamp(attrs.size(), attrs.lastModifiedTime().toString(),
                changeTimeOf(path));
    }


    /** The status-change time ({@code unix:ctime}), {@code null} where it cannot be read. */
    private static @Nullable String changeTimeOf(Path aPath)
    {
        try
        {
            return Files.getAttribute(aPath, "unix:ctime") instanceof FileTime t ? t.toString()
                    : null;
        }
        catch (IOException | UnsupportedOperationException | IllegalArgumentException
                | SecurityException ex)
        {
            LOGGER.log(Level.TRACE, () -> "No status-change time of " + aPath + ": " + ex);
            return null;
        }
    }


    /**
     * The define of a valid cache entry for the URI, or {@code null} for none (under the map lock).
     */
    private @Nullable DefineSupport getCached(URI aUri)
    {
        synchronized (cacheMap)
        {
            CacheEntry ce = cacheMap.get(aUri);
            return ce != null ? getFromEntry(ce) : null;
        }
    }


    /**
     * Returns the current time in milliseconds. Test subclasses may override this to drive the
     * cache against a virtual clock instead of wall time — avoiding {@code Thread.sleep} in the
     * cache-window tests, which made them timing-dependent and flaky under JIT / mocking-agent
     * load.
     *
     * @return current time in milliseconds (default: {@link System#currentTimeMillis()}).
     */
    protected long clock()
    {
        return System.currentTimeMillis();
    }


    protected long getLastModified(CacheEntry aEntry)
    {
        return getLastModified(aEntry.getUri());
    }


    /**
     * The modification time of the define at {@code aUri}, compared on revalidation. A
     * {@code file:} URI with a host that {@code Path.of} accepts (a Windows UNC path, incl.
     * {@code localhost}) is read through that path, and a failure there is {@link #UNREADABLE},
     * which invalidates the entry (PLAN-file-uri-unc-access FU2); every other URI keeps
     * {@link java.io.File#lastModified()} — 0 for a missing file, a non-{@code file:} URI, or a
     * host {@code Path.of} refuses (Linux, macOS), so such an entry is never re-checked.
     *
     * @param aUri
     *            the define's URI.
     * @return the modification time in milliseconds, 0 when none can be read, or
     *         {@link #UNREADABLE}.
     */
    protected long getLastModified(URI aUri)
    {
        Path host = hostPath(aUri);
        if (host != null)
        {
            try
            {
                return Files.getLastModifiedTime(host).toMillis();
            }
            catch (IOException | RuntimeException ex)
            {
                LOGGER.log(Level.WARNING, () -> "Cannot read the modification time of " + host
                        + " (" + ex + "); the cached define is read again.");
                return UNREADABLE;
            }
        }
        try
        {
            File f = URIHelper.asFile(aUri);
            return f != null ? f.lastModified() : 0;
        }
        catch (Exception ex)
        {
            LOGGER.log(Level.ERROR, ex.getMessage(), ex);
            return 0;
        }
    }


    /**
     * The path of a {@code file:} URI with a host, or {@code null} when the URI is not one or the
     * resolver refuses its host: {@link URIHelper#hostFilePath(URI, Function)}, the one copy of the
     * dispatch rule of {@code URIHelper.openStream} (FU1, PLAN-file-uri-host-path-helper).
     */
    private @Nullable Path hostPath(URI aUri)
    {
        return URIHelper.hostFilePath(aUri, hostResolver);
    }


    /**
     * The entry's define while it is valid, else {@code null}. Inside the 2 s window it is returned
     * unchecked (the window saves the check, never a parse); past it, the millisecond stamp and the
     * define stamp are compared, and a valid check restarts the window.
     *
     * <p>
     * Called under the map lock ({@link #getCached(URI)}), so its file reads are held under that
     * lock: a moved or {@link #UNREADABLE} millisecond stamp returns after one read, an unchanged
     * one costs up to three metadata reads (the millisecond time, size + modification time, the
     * status-change time). On a UNC define these are network round trips, and lookups of other URIs
     * wait meanwhile. Only past the window, so at most once per entry and 2 s; the locking contract
     * of this {@code protected} method is unchanged (review L1).
     * </p>
     *
     * @param aEntry
     *            the cache entry.
     * @return the cached define, or {@code null} when it is cleared or stale.
     */
    protected @Nullable DefineSupport getFromEntry(CacheEntry aEntry)
    {
        DefineSupport res = aEntry.getDefine();
        if (res == null)
        {
            return null;
        }
        long now = clock();
        long age = now - aEntry.getTimestamp();
        if (age < cacheTimeout1)
        {
            // we do no further checks within cacheTimeout1 period
            return res;
        }

        long lastModified = getLastModified(aEntry);
        // FU2: an unreadable host-route stamp never compares equal, not even to itself
        // (millisMatch); review L1: a moved or unreadable ms stamp returns before the define
        // stamp is read, so its reads happen only on the unchanged path. An entry without a define
        // stamp (a non-file URI) is checked by its ms stamp alone
        if (!millisMatch(aEntry, lastModified))
        {
            return null;
        }
        DefineStamp stamp = aEntry.getStamp() != null ? stampOf(aEntry.getUri()) : null;
        if (!matches(aEntry, lastModified, stamp))
        {
            return null;
        }

        // entry is still valid --> update cache timestamp
        aEntry.timestamp = now;

        return res;
    }


    /**
     * Load a define from the given URI. This is called from {@link #getOrLoad(URI)} in case the
     * define is not in cache.
     *
     * @param aUri
     *            the URI to load the define from.
     * @return the define that was loaded from the given URI.
     * @throws IOException
     *             in case loading the define from the given URI fails.
     */
    protected DefineSupport loadDefine(URI aUri) throws IOException
    {
        return defineLoader.load(aUri);
    }


    /**
     * A snapshot of the cache contents, so a test can see what {@link #cleanUpCache()} reaped.
     *
     * <p>
     * Package-visible for testing, not API — nothing outside this package may depend on it. It
     * exists because reaping is otherwise <em>unobservable</em>: the map is private, and an entry
     * disappearing has no outward effect other than the heap it stops holding. The returned map is
     * an immutable copy, but the {@link CacheEntry} values are the live ones.
     * </p>
     *
     * @return an immutable copy of the current cache contents.
     */
    Map<URI, CacheEntry> cacheSnapshot()
    {
        synchronized (cacheMap)
        {
            return Map.copyOf(cacheMap);
        }
    }


    /**
     * Internal helper method to clean up the cache.
     */
    private void cleanUpCache()
    {
        synchronized (cacheMap)
        {
            // collect all URI keys for cache entries with a cleared reference.
            List<URI> outdated = cacheMap.entrySet().stream()
                    .filter(e -> e.getValue().getDefine() == null)//
                    .map(Entry::getKey).toList();

            // remove all collected keys from map
            outdated.forEach(cacheMap::remove);
        }
    }

    /**
     * The cache entry.
     *
     * <p>
     * Package-private, not private: {@code getLastModified(CacheEntry)} and
     * {@code getFromEntry(CacheEntry)} are {@code protected} extension points, so this type is part
     * of that surface and cannot be private (Error Prone {@code ExposedPrivateType}).
     * </p>
     */
    static class CacheEntry
    {

        @Getter
        private final URI uri;

        private final Reference<DefineSupport> ref;

        /**
         * The cache timestamp. This is the timestamp the cache was last identified to be valid.
         */
        @Getter
        private long timestamp;

        /**
         * The last modified date of the element that can be accessed by {@link #uri}. This might be
         * 0 if not available, or {@link DefineCache#UNREADABLE} for a host-route failure.
         */
        @Getter
        @Setter
        private long lastModified;

        /**
         * The define stamp read before the load (DC-D2), {@code null} when none could be read (a
         * non-{@code file:} URI): such an entry is checked by {@link #lastModified} alone.
         */
        @Getter
        private final @Nullable DefineStamp stamp;

        CacheEntry(URI aUri, DefineSupport aDefine, long aLastModified, long aNow)
        {
            this(aUri, aDefine, aLastModified, null, aNow);
        }


        CacheEntry(URI aUri, DefineSupport aDefine, long aLastModified,
                @Nullable DefineStamp aStamp, long aNow)
        {
            uri = aUri;
            ref = new SoftReference<>(aDefine);
            lastModified = aLastModified;
            stamp = aStamp;
            timestamp = aNow;
        }


        @Nullable
        DefineSupport getDefine()
        {
            return ref.get();
        }


        /**
         * Clears this entry's {@link SoftReference}, exactly as the collector does when the heap
         * comes under pressure.
         *
         * <p>
         * Package-visible for testing, not API. It is the seam that makes {@code cleanUpCache}
         * observable: a {@link SoftReference} cannot be forced to clear — {@code System.gc()} is a
         * hint, and filling the heap to provoke one would make every run of these tests a race — so
         * the test simulates the one event the cleanup exists to react to.
         * </p>
         */
        void clearReference()
        {
            ref.clear();
        }
    }


    /**
     * A custom loader that loads a define.xml from the given URI.
     */
    @FunctionalInterface
    public interface IDefineLoader
    {

        /**
         * Loads the define referenced by the given URI. The cache calls this on a miss or after an
         * entry expired, while it holds its lock, and stores the result for the URI.
         *
         * @param aUri
         *            the URI of the define.xml to load, as passed to the cache.
         * @return the loaded define.
         * @throws IOException
         *             when the define cannot be read or parsed.
         */
        DefineSupport load(URI aUri) throws IOException;
    }
}
