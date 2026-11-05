package net.cumba.cdisc.metadata.store.seed;

import java.util.Locale;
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
     * The key-and-URL access of {@link CdiscLibraryAccess#open(String, String)}: a blank key or one
     * holding anything outside visible ASCII is refused ({@link #requireUsableKey}), a null URL is
     * {@link CdiscLibraryClient#DEFAULT_BASE_URL}, no cache.
     */
    static CdiscLibraryAccess open(String aApiKey, @Nullable String aBaseUrl)
    {
        requireUsableKey(aApiKey);
        String baseUrl = aBaseUrl != null ? aBaseUrl : CdiscLibraryClient.DEFAULT_BASE_URL;
        CdiscLibraryClient builtClient = CdiscLibraryClient.builder()//
                .apiKey(aApiKey)//
                .cache(NoOpApiCache.INSTANCE)//
                .baseUrl(baseUrl)//
                .build();
        return new CdiscLibraryAccessImpl(builtClient);
    }


    /**
     * Refuses a key no request may carry, before any request is built (T2 review H1 of
     * PLAN-feature-seed-from-cdisc-api): a blank one, and one holding any character outside visible
     * ASCII ({@code 0x21}–{@code 0x7E}) — whitespace, a pasted zero-width space (U+200B), a
     * byte-order mark (U+FEFF), a line separator, any non-ASCII letter.
     *
     * <p>
     * ⛔ Not cosmetic: the JDK's HTTP client refuses such a header value with an
     * {@link IllegalArgumentException} whose message holds the <em>whole value</em>, and no seed
     * catches it before the log and the user's screen. The message here names the character and its
     * position, never the key (SD-2). Every key-taking entry point comes through here: the coreJ
     * CLI and the REST service ({@link #openIfConfigured()}), the rule editor
     * ({@link CdiscLibraryAccess#open(String, String)}), the data browser's local manager.
     * </p>
     *
     * @param aApiKey
     *            the key.
     * @throws IllegalArgumentException
     *             for an unusable key; the message never holds it.
     */
    static void requireUsableKey(@Nullable String aApiKey)
    {
        if (aApiKey == null || aApiKey.isBlank())
        {
            throw new IllegalArgumentException("no CDISC Library API key");
        }
        int i = 0;
        while (i < aApiKey.length())
        {
            int cp = aApiKey.codePointAt(i);
            if (cp < 0x21 || cp > 0x7E)
            {
                throw new IllegalArgumentException(
                        Character.isWhitespace(cp) ? "the CDISC Library API key contains whitespace"
                                : String.format(Locale.ROOT,
                                        "the CDISC Library API key contains U+%04X at position %d;"
                                                + " a key holds only visible ASCII characters",
                                        cp, aApiKey.codePointCount(0, i) + 1));
            }
            i += Character.charCount(cp);
        }
    }

}
