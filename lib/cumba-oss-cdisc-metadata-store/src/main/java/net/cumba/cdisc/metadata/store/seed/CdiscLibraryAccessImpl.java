package net.cumba.cdisc.metadata.store.seed;

import java.util.Optional;
import net.cumba.cdisc.library.api.client.CdiscLibraryClient;
import net.cumba.web.api.cache.NoOpApiCache;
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
 *
 * <p>
 * ⛔ Every client built here has {@link NoOpApiCache#INSTANCE}: a seed from a key reads and writes
 * no response cache (PLAN-feature-seed-from-cdisc-api SC-Q4 / SC-Q7).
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
     * variables or system properties — a test builds that client over a recorded or scripted
     * transport. Non-test callers must already import {@link CdiscLibraryClient}, which
     * re-introduces the cdisc.library coupling this API removes — so production use is
     * self-defeating by construction.
     */
    public static CdiscLibraryAccess forTesting(CdiscLibraryClient aClient)
    {
        return new CdiscLibraryAccessImpl(aClient);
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
     * The env / sysprop key sent to {@link CdiscLibraryClient#getApiUrl()}, no cache; empty when no
     * key is configured (degrade, never a dummy key). Package-private so the
     * {@link CdiscLibraryAccess} static factories on the interface stay the only entry point.
     */
    static Optional<CdiscLibraryAccess> openIfConfigured()
    {
        String apiKey = CdiscLibraryClient.getApiKey();
        if (apiKey == null || apiKey.isBlank())
        {
            return Optional.empty();
        }
        return Optional.of(open(apiKey, CdiscLibraryClient.getApiUrl()));
    }


    /**
     * The key-and-URL access of {@link CdiscLibraryAccess#open(String, String)}: a blank key is
     * refused, a null URL is {@link CdiscLibraryClient#DEFAULT_BASE_URL}, no cache.
     */
    static CdiscLibraryAccess open(String aApiKey, @Nullable String aBaseUrl)
    {
        if (aApiKey == null || aApiKey.isBlank())
        {
            throw new IllegalArgumentException("no CDISC Library API key");
        }
        String baseUrl = aBaseUrl != null ? aBaseUrl : CdiscLibraryClient.DEFAULT_BASE_URL;
        CdiscLibraryClient builtClient = CdiscLibraryClient.builder()//
                .apiKey(aApiKey)//
                .cache(NoOpApiCache.INSTANCE)//
                .baseUrl(baseUrl)//
                .build();
        return new CdiscLibraryAccessImpl(builtClient);
    }

}
