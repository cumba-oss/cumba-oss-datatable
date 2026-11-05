package net.cumba.cdisc.metadata.store.seed;

import java.nio.file.Path;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

/**
 * Front-door to the CDISC Library. Since cache P4 this is a <b>seeding-time</b> API only — the
 * validation run path never opens one (ruling R2: no network during a run); its one consumer is
 * {@code WebApiStoreSeeder} (where an API key legitimately belongs). Hides
 * {@link net.cumba.cdisc.library.api.client.CdiscLibraryClient} from downstream modules so that
 * neither {@code manager.local} nor the coreJ clients need an
 * {@code import net.cumba.cdisc.library.*} line in either production or test code; it declares no
 * instance methods at all — it is the factory seam over the client, nothing more.
 *
 * <p>
 * ⛔ A seed from a key uses <b>no response cache</b> (owner, PLAN-feature-seed-from-cdisc-api SC-Q4
 * / SC-Q7): every request goes to the Library and nothing is written to disk. Within one seed every
 * endpoint is requested at most once, so a cache would only ever be written, never read — and a
 * persistent one made every later seed re-read its first answers forever (finding F1). The library
 * browser's own response cache ({@code CdiscLibraryClient.getCache()}) is not a seed's.
 * </p>
 *
 * <p>
 * Instances come from the static factories below. The default implementation
 * ({@link CdiscLibraryAccessImpl}) wraps a
 * {@link net.cumba.cdisc.library.api.client.CdiscLibraryClient}; tests use
 * {@link CdiscLibraryAccessImpl#forTesting(net.cumba.cdisc.library.api.client.CdiscLibraryClient)}
 * over a client with a recorded or scripted transport (the test-jar's
 * {@code RecordedResponsesTransport}).
 * </p>
 */
public interface CdiscLibraryAccess
{

    /**
     * Open access with the key of the {@code CDISC_API_KEY} environment variable or the
     * {@code cdisc.library.api.key} system property, sent to the configured base URL
     * ({@code CdiscLibraryClient.getApiUrl()}, passed explicitly); no response cache. Returns
     * {@link Optional#empty()} when no key is configured. Production callers: the coreJ CLI's
     * {@code --seed-cache-from-api} and the REST service's {@code corej.cache-seed.from-api}.
     *
     * @return the access, or empty without a key.
     */
    static Optional<CdiscLibraryAccess> openIfConfigured()
    {
        return CdiscLibraryAccessImpl.openIfConfigured();
    }


    /**
     * Open access for a seed from the given key (PLAN-feature-seed-from-cdisc-api SD-7): no
     * response cache. Production callers: the data browser's API seed (through the local manager)
     * and the rule editor's REST seed, each with a key from its own input — never the process
     * environment.
     *
     * @param aApiKey
     *            the key; a blank key is refused (it was once sent as {@code "dummy"}).
     * @param aBaseUrl
     *            the Library's base URL, or {@code null} for
     *            {@link net.cumba.cdisc.library.api.client.CdiscLibraryClient#DEFAULT_BASE_URL} —
     *            never the environment's {@code CDISC_API_URL}. A non-{@code https} URL is refused
     *            by the seed, before its first request.
     * @return the access.
     * @throws IllegalArgumentException
     *             for a null or blank key; the message never holds the key.
     */
    static CdiscLibraryAccess open(String aApiKey, @Nullable String aBaseUrl)
    {
        return CdiscLibraryAccessImpl.open(aApiKey, aBaseUrl);
    }


    /**
     * ⚠ Interim only, removed with its last caller (the rule editor's
     * {@code EngineStoreSeedSource}, PLAN-feature-seed-from-cdisc-api §4b): the cache directory is
     * <b>ignored</b> — this is {@link #open(String, String)}, with no response cache (SC-Q7). Not
     * annotated {@code @Deprecated}: its caller compiles with {@code -Werror}.
     *
     * @param aApiKey
     *            the key; a blank key is refused.
     * @param aBaseUrl
     *            the base URL, or {@code null} for the default Library.
     * @param aIgnoredCacheDir
     *            ignored.
     * @return {@link #open(String, String)}.
     */
    static CdiscLibraryAccess open(String aApiKey, @Nullable String aBaseUrl,
            @Nullable Path aIgnoredCacheDir)
    {
        return open(aApiKey, aBaseUrl);
    }
}
