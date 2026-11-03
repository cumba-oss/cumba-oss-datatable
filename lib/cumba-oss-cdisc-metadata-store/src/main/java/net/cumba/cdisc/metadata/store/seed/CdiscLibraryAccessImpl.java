package net.cumba.cdisc.metadata.store.seed;

import java.nio.file.Path;
import java.util.Optional;
import net.cumba.cdisc.library.api.client.CdiscLibraryClient;
import net.cumba.web.api.cache.ApiCache;
import net.cumba.web.api.cache.GzipFileApiCache;
import org.jspecify.annotations.Nullable;

/**
 * Default {@link CdiscLibraryAccess} implementation, wrapping a {@link CdiscLibraryClient}.
 *
 * <p>
 * {@code public final} so the type is visible (which lets {@link WebApiStoreSeeder} cast a
 * {@code CdiscLibraryAccess} to the impl to reach {@link #client()}), but the constructor is
 * package-private — downstream modules cannot instantiate it. The helpers ({@link #client()},
 * {@link #forTesting(CdiscLibraryClient)}) are {@code public} so that a caller outside this package
 * can reach them, which a package-private member cannot; they are scoped <em>by convention</em>,
 * not by language: any non-test downstream caller has to import a {@code cdisc.library.*} type to
 * use them, which re-introduces the very coupling this API removes — self-defeating.
 * </p>
 */
public final class CdiscLibraryAccessImpl implements CdiscLibraryAccess
{

    private final CdiscLibraryClient client;

    /**
     * Package-private: only same-package factories on {@link CdiscLibraryAccess} and the
     * {@link #forTesting(CdiscLibraryClient)} seam can construct.
     */
    CdiscLibraryAccessImpl(CdiscLibraryClient aClient)
    {
        client = aClient;
    }


    /**
     * Visible-for-testing factory. Wraps the supplied client without consulting environment
     * variables or system properties. Non-test callers must already import
     * {@link CdiscLibraryClient}, which re-introduces the cdisc.library coupling this API removes —
     * so production use is self-defeating by construction.
     */
    public static CdiscLibraryAccess forTesting(CdiscLibraryClient aMockClient)
    {
        return new CdiscLibraryAccessImpl(aMockClient);
    }


    /**
     * Public for cross-package use by {@code WebApiStoreSeeder}. Returns a cdisc.library type
     * intentionally; the same self-defeating-import argument keeps non-test downstream consumers
     * out.
     */
    public CdiscLibraryClient client()
    {
        return client;
    }


    /**
     * Open access using the env/sysprop-resolved API key. Returns {@link Optional#empty()} when no
     * key is configured (manager.local pattern — degrade silently rather than substituting a
     * dummy). Package-private so the {@link CdiscLibraryAccess} static factories on the interface
     * stay the only entry point.
     */
    static Optional<CdiscLibraryAccess> openIfConfigured(@Nullable Path aCacheDir)
    {
        String apiKey = CdiscLibraryClient.getApiKey();
        if (apiKey == null || apiKey.isBlank())
        {
            return Optional.empty();
        }
        String apiUrl = CdiscLibraryClient.getApiUrl();
        ApiCache cache = resolveCache(aCacheDir);
        CdiscLibraryClient builtClient = CdiscLibraryClient.builder()//
                .apiKey(apiKey)//
                .cache(cache)//
                .baseUrl(apiUrl)//
                .build();
        return Optional.of(new CdiscLibraryAccessImpl(builtClient));
    }


    /**
     * Open access with full configuration (the seeder fixtures' seam; no production caller).
     * Null/blank {@code aApiKey} substitutes {@code "dummy"} (Library rule endpoints are reachable
     * anonymously). Null {@code aBaseUrl} falls back to
     * {@link CdiscLibraryClient#DEFAULT_BASE_URL}. Null {@code aCacheDir} falls back to
     * {@link CdiscLibraryClient#getCache()}.
     */
    static CdiscLibraryAccess open(String aApiKey, @Nullable String aBaseUrl,
            @Nullable Path aCacheDir)
    {
        String apiKey = (aApiKey == null || aApiKey.isBlank()) ? "dummy" : aApiKey;
        String baseUrl = aBaseUrl != null ? aBaseUrl : CdiscLibraryClient.DEFAULT_BASE_URL;
        ApiCache cache = resolveCache(aCacheDir);
        CdiscLibraryClient builtClient = CdiscLibraryClient.builder()//
                .apiKey(apiKey)//
                .cache(cache)//
                .baseUrl(baseUrl)//
                .build();
        return new CdiscLibraryAccessImpl(builtClient);
    }


    private static ApiCache resolveCache(@Nullable Path aCacheDir)
    {
        if (aCacheDir == null)
        {
            return CdiscLibraryClient.getCache();
        }
        return new GzipFileApiCache(aCacheDir.toAbsolutePath(), ".json");
    }

}
