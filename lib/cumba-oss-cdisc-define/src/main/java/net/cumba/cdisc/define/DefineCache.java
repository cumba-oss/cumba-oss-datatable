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
            // we use the last modified date before the load to avoid race conditions
            long lm = getLastModified(aUri);
            DefineSupport res = loadDefine(aUri);
            synchronized (cacheMap)
            {
                cacheMap.put(aUri, new CacheEntry(aUri, res, lm, clock()));
            }
            return res;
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
     * resolver refuses its host ({@code Path.of} throws {@link IllegalArgumentException} —
     * {@code InvalidPathException} is one — for every host off Windows): the dispatch rule of
     * {@code URIHelper.openStream} (FU1). The fragment is dropped first.
     */
    private @Nullable Path hostPath(URI aUri)
    {
        String authority = aUri.getAuthority();
        if (!"file".equalsIgnoreCase(aUri.getScheme()) || authority == null || authority.isEmpty())
        {
            return null;
        }
        URI bare = aUri.getFragment() == null ? aUri : URIHelper.replaceFragment(aUri, null);
        try
        {
            return hostResolver.apply(bare);
        }
        catch (IllegalArgumentException ex)
        {
            return null;
        }
    }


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
        if (lastModified == UNREADABLE || aEntry.getLastModified() != lastModified)
        {
            // FU2: an unreadable host-route stamp never compares equal, not even to itself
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

        CacheEntry(URI aUri, DefineSupport aDefine, long aLastModified, long aNow)
        {
            uri = aUri;
            ref = new SoftReference<>(aDefine);
            lastModified = aLastModified;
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
