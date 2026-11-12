package net.cumba.cdisc.metadata.store.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;
import net.cumba.cdisc.library.api.client.CdiscLibraryClient;
import net.cumba.web.api.cache.NoOpApiCache;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests for {@link CdiscLibraryAccess} and {@link CdiscLibraryAccessImpl}: the key and URL
 * resolution, the refused blank key and — since PLAN-feature-seed-from-cdisc-api SC-Q7 — that no
 * access reads or writes a response cache.
 *
 * <p>
 * Some tests skip when the {@code CDISC_API_KEY} environment variable is set on the developer's
 * machine: the env var bypasses the sysprop, which would defeat the "no key configured → empty"
 * assertion. In CI the env is unset and the tests run.
 * </p>
 */
class CdiscLibraryAccessTest
{

    private static final String SP_KEY = CdiscLibraryClient.SP_CDISC_API_KEY;

    /**
     * The retired response-cache setting, spelled out: the client no longer declares it
     * (PLAN-retire-cdisc-api-browser RA-C5), and a user's old value must still feed no seed.
     */
    private static final String ENV_RETIRED_CACHE = "CDISC_API_CACHE";

    private static final String SP_RETIRED_CACHE = "cdisc.library.api.cache";

    private String savedSysprop;

    @BeforeEach
    void saveSysprop()
    {
        savedSysprop = System.getProperty(SP_KEY);
        System.clearProperty(SP_KEY);
    }


    @AfterEach
    void restoreSysprop()
    {
        if (savedSysprop != null)
        {
            System.setProperty(SP_KEY, savedSysprop);
        }
        else
        {
            System.clearProperty(SP_KEY);
        }
    }

    // --------------------------------------------------------------------
    // openIfConfigured / open
    // --------------------------------------------------------------------


    @Test
    void openIfConfigured_returnsEmptyWhenNoKey()
    {
        Assumptions.assumeTrue(
                System.getenv(CdiscLibraryClient.ENV_CDISC_API_KEY) == null
                        || System.getenv(CdiscLibraryClient.ENV_CDISC_API_KEY).isBlank(),
                "Test requires CDISC_API_KEY env var to be unset");
        // Sysprop already cleared in @BeforeEach.
        assertEquals(Optional.empty(), CdiscLibraryAccess.openIfConfigured());
    }


    @Test
    void openIfConfigured_returnsPresentWhenSyspropSet()
    {
        System.setProperty(SP_KEY, "test-key-abc");
        Optional<CdiscLibraryAccess> access = CdiscLibraryAccess.openIfConfigured();
        assertTrue(access.isPresent());
    }


    /**
     * ⭐ F1 (PLAN-feature-seed-from-cdisc-api SC-Q7, the red-first of SD-8): a configured response
     * cache directory ({@code cdisc.library.api.cache}, retired) no longer feeds a seed. Before the
     * fix the CLI / REST access read and wrote it forever, so a re-seed fetched nothing new.
     */
    @Test
    void openIfConfigured_usesNoCache_evenWithAConfiguredCacheDirectory(@TempDir Path cacheDir)
        throws IOException
    {
        Assumptions.assumeTrue(
                System.getenv(ENV_RETIRED_CACHE) == null
                        || System.getenv(ENV_RETIRED_CACHE).isBlank(),
                "Test requires CDISC_API_CACHE env var to be unset");
        String saved = System.getProperty(SP_RETIRED_CACHE);
        System.setProperty(SP_KEY, "test-key-abc");
        System.setProperty(SP_RETIRED_CACHE, cacheDir.toString());
        try
        {
            CdiscLibraryAccess access = CdiscLibraryAccess.openIfConfigured().orElseThrow();
            assertSame(NoOpApiCache.INSTANCE, ((CdiscLibraryAccessImpl) access).client().cache(),
                    "a seed from a key reads and writes no response cache");
            try (Stream<Path> files = Files.list(cacheDir))
            {
                assertEquals(0, files.count(), "nothing is written to the configured directory");
            }
        }
        finally
        {
            restore(SP_RETIRED_CACHE, saved);
        }
    }


    /** {@code openIfConfigured} passes the configured base URL explicitly (SD-7). */
    @Test
    void openIfConfigured_sendsToTheConfiguredBaseUrl()
    {
        Assumptions.assumeTrue(
                System.getenv(CdiscLibraryClient.ENV_CDISC_API_URL) == null
                        || System.getenv(CdiscLibraryClient.ENV_CDISC_API_URL).isBlank(),
                "Test requires CDISC_API_URL env var to be unset");
        String saved = System.getProperty(CdiscLibraryClient.SP_CDISC_API_URL);
        System.setProperty(SP_KEY, "test-key-abc");
        System.setProperty(CdiscLibraryClient.SP_CDISC_API_URL, "https://gateway.example/api/");
        try
        {
            CdiscLibraryAccess access = CdiscLibraryAccess.openIfConfigured().orElseThrow();
            assertEquals("https://gateway.example/api",
                    ((CdiscLibraryAccessImpl) access).client().baseUrl());
        }
        finally
        {
            restore(CdiscLibraryClient.SP_CDISC_API_URL, saved);
        }
    }


    /**
     * A null base URL is the CDISC Library itself — never the environment's {@code CDISC_API_URL}
     * (SD-7: the rule editor's config-only key must not follow a container's URL).
     */
    @Test
    void open_nullBaseUrlFallsBackToDefault()
    {
        String saved = System.getProperty(CdiscLibraryClient.SP_CDISC_API_URL);
        System.setProperty(CdiscLibraryClient.SP_CDISC_API_URL, "https://elsewhere.example/api/");
        try
        {
            CdiscLibraryAccess access = CdiscLibraryAccess.open("k", null);
            // baseUrl() is the AbstractApiClient instance accessor and strips trailing slash.
            String expected = CdiscLibraryClient.DEFAULT_BASE_URL.endsWith("/")
                    ? CdiscLibraryClient.DEFAULT_BASE_URL.substring(0,
                            CdiscLibraryClient.DEFAULT_BASE_URL.length() - 1)
                    : CdiscLibraryClient.DEFAULT_BASE_URL;
            assertEquals(expected, ((CdiscLibraryAccessImpl) access).client().baseUrl());
        }
        finally
        {
            restore(CdiscLibraryClient.SP_CDISC_API_URL, saved);
        }
    }


    @Test
    void open_explicitBaseUrlIsKept_andNoCacheIsUsed()
    {
        CdiscLibraryAccess access = CdiscLibraryAccess.open("k", "https://example.test/api/");
        CdiscLibraryClient client = ((CdiscLibraryAccessImpl) access).client();
        // baseUrl() strips trailing slash.
        assertEquals("https://example.test/api", client.baseUrl());
        assertSame(NoOpApiCache.INSTANCE, client.cache());
    }


    /**
     * A null or blank key is refused (it used to be sent as {@code "dummy"}), with a message that
     * names no key.
     */
    @Test
    void open_refusesANullOrBlankKey()
    {
        for (String blank : new String[]
        {
                null, "", "   "
        })
        {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> CdiscLibraryAccess.open(blank, "https://example.test/api"));
            assertEquals("no CDISC Library API key", ex.getMessage());
        }
    }


    /**
     * T2 review H1 of PLAN-feature-seed-from-cdisc-api: a key holding an invisible character
     * (U+200B, U+FEFF), whitespace or anything else outside visible ASCII is refused when the
     * access is opened, so no request ever carries it; the refusal and its printed stack trace name
     * no part of the key. Before, the JDK's HTTP client refused the header with the whole key in
     * its message. Fake keys only.
     */
    @Test
    void open_refusesAKeyOutsideVisibleAsciiWithoutNamingIt()
    {
        for (String bad : new String[]
        {
                "SENTINEL-HEAD\u200BSENTINEL-TAIL", "\uFEFFSENTINEL-HEAD-SENTINEL-TAIL",
                "SENTINEL-HEAD-SENTINEL-TAIL\uFEFF", "SENTINEL-HEAD\u2028SENTINEL-TAIL",
                "SENTINEL-HEAD\u00E9SENTINEL-TAIL", "SENTINEL-HEAD SENTINEL-TAIL",
                "SENTINEL-HEAD-SENTINEL-TAIL\n", "SENTINEL-HEAD\uD83D\uDE00SENTINEL-TAIL"
        })
        {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> CdiscLibraryAccess.open(bad, "https://example.test/api"), bad);
            StringWriter trace = new StringWriter();
            ex.printStackTrace(new PrintWriter(trace));
            assertFalse(trace.toString().contains("SENTINEL"), trace.toString());
        }
        assertEquals(
                "the CDISC Library API key contains U+200B at position 9; a key holds only"
                        + " visible ASCII characters",
                assertThrows(IllegalArgumentException.class,
                        () -> CdiscLibraryAccess.open("SENTINEL\u200Bx", null)).getMessage());
        assertEquals(
                "the CDISC Library API key contains U+1F600 at position 2; a key holds only"
                        + " visible ASCII characters",
                assertThrows(IllegalArgumentException.class,
                        () -> CdiscLibraryAccess.open("S\uD83D\uDE00x", null)).getMessage(),
                "a code point, not a surrogate half");
        assertEquals("the CDISC Library API key contains whitespace",
                assertThrows(IllegalArgumentException.class,
                        () -> CdiscLibraryAccess.open("SENTINEL\tx", null)).getMessage());
        CdiscLibraryAccess bounds = CdiscLibraryAccess.open("!azAZ09-_.~",
                "https://example.test/api");
        assertSame(NoOpApiCache.INSTANCE, ((CdiscLibraryAccessImpl) bounds).client().cache(),
                "the visible-ASCII bounds themselves open");
    }


    /**
     * The same refusal for the configured key of the coreJ CLI and the REST service: a pasted
     * U+200B in {@code cdisc.library.api.key} fails at {@code openIfConfigured}, before the seeder
     * exists, and names no part of the key.
     */
    @Test
    void openIfConfigured_refusesAConfiguredKeyOutsideVisibleAscii()
    {
        Assumptions.assumeTrue(
                System.getenv(CdiscLibraryClient.ENV_CDISC_API_KEY) == null
                        || System.getenv(CdiscLibraryClient.ENV_CDISC_API_KEY).isBlank(),
                "CDISC_API_KEY env var is set; it would override the test's property");
        System.setProperty(SP_KEY, "SENTINEL-HEAD\u200BSENTINEL-TAIL");
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                CdiscLibraryAccess::openIfConfigured);
        assertFalse(ex.getMessage().contains("SENTINEL"), ex.getMessage());
        assertTrue(ex.getMessage().contains("U+200B"), ex.getMessage());
    }


    private static void restore(String aKey, String aSaved)
    {
        if (aSaved != null)
        {
            System.setProperty(aKey, aSaved);
        }
        else
        {
            System.clearProperty(aKey);
        }
    }

    // --------------------------------------------------------------------
    // forTesting + client()
    // --------------------------------------------------------------------


    @Test
    void forTesting_wrapsTheClientAndExposesItViaClient()
    {
        CdiscLibraryClient client = CdiscLibraryClient.builder().apiKey("k")
                .baseUrl(SeedFixtures.BASE_URL).cache(NoOpApiCache.INSTANCE)
                .transport(new RecordedResponsesTransport(null)).build();
        CdiscLibraryAccess access = CdiscLibraryAccessImpl.forTesting(client);
        assertSame(client, ((CdiscLibraryAccessImpl) access).client());
    }
}
