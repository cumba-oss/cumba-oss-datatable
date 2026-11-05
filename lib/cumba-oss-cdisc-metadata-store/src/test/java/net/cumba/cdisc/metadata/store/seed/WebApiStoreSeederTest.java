package net.cumba.cdisc.metadata.store.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.Presence;
import net.cumba.web.api.ApiException;
import net.cumba.web.api.cache.ApiCache;
import net.cumba.web.api.cache.GzipFileApiCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link WebApiStoreSeeder} over recorded responses ({@link RecordedResponsesTransport}: no API key
 * exists here, no request leaves the process, an unrecorded request is answered 404).
 */
class WebApiStoreSeederTest
{

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    private Path temp;

    private Path cacheDir;

    private Path target;

    @BeforeEach
    void setUp() throws IOException
    {
        Path pickleDir = Files.createDirectories(temp.resolve("pickles"));
        cacheDir = Files.createDirectories(temp.resolve("web-cache"));
        target = temp.resolve("store").resolve("metadata-cache.zip");
        SeedFixtures.writePickleDir(pickleDir);
        SeedFixtures.writeWebCache(pickleDir, cacheDir);
    }


    private WebApiStoreSeeder seeder()
    {
        return new WebApiStoreSeeder(SeedFixtures.offlineAccess(cacheDir));
    }


    /**
     * ⛔ Both spellings must resolve. A trailing slash is an ordinary URL variation a proxy, mirror
     * or endpoint revision can introduce, and rejecting it seeds the store <b>without the
     * foundational SDTM model</b> — {@code projectProducts} warns and continues, so every
     * model-tier resolution downstream runs IG-only. Neither direction was pinned before (review
     * N1, 2026-09-17), which is how a {@code split("/", -1)} tightening filed as hygiene changed
     * what the seeder accepts.
     */
    @Test
    void modelKeyForAcceptsAHrefWithOrWithoutATrailingSlash()
    {
        assertEquals("models/sdtm/2-0", WebApiStoreSeeder.modelKeyFor("/mdr/sdtm/2-0"));
        assertEquals("models/sdtm/2-0", WebApiStoreSeeder.modelKeyFor("/mdr/sdtm/2-0/"),
                "a trailing slash must not cost the foundational model");
        assertEquals("models/sdtm/2-0", WebApiStoreSeeder.modelKeyFor("/mdr/sdtm/sdtm-2-0"),
                "the product-prefixed spelling still resolves");

        // Genuinely malformed shapes stay rejected — the tightening's real intent.
        assertNull(WebApiStoreSeeder.modelKeyFor("/mdr/sdtm"), "one segment is not the shape");
        assertNull(WebApiStoreSeeder.modelKeyFor("/mdr/sdtm/2-0/extra"), "three segments are not");
        assertNull(WebApiStoreSeeder.modelKeyFor("/mdr//2-0"), "an empty first segment is not");
        assertNull(WebApiStoreSeeder.modelKeyFor("/other/sdtm/2-0"), "a foreign prefix is not");
    }


    @Test
    void walksAllFiveFamilies() throws IOException
    {
        StoreSeedReport report = seeder().seed(StoreSeedOptions.of(target));

        assertEquals(5, report.productsSeeded(), "3 IGs + 2 distinct linked models");
        assertEquals(3, report.ctPackagesFetched());
        assertEquals(List.of(), report.warnings());
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(
                    List.of(SeedFixtures.ADAM_KEY, SeedFixtures.IG_KEY, SeedFixtures.DART_12_KEY,
                            SeedFixtures.TIG_KEY),
                    store.productCatalogue(),
                    "only Implementation-Guide-typed entries enter the catalogue (and the E14"
                            + " supplement)");
            assertTrue(store.product(SeedFixtures.ADAM_MODEL_KEY).isPresent(),
                    "/mdr/adam/adam-2-1 must land under models/adam/2-1");
            assertTrue(store.product(SeedFixtures.TIG_KEY).isPresent(),
                    "the TIG substandard is fetched bare and keyed under standards/tig/…");
            assertEquals(true, store.ctPackage(SeedFixtures.PKG_2).orElseThrow().codelists().get(1)
                    .extensible(), "the API's string \"true\" must land as a real Boolean");
            assertEquals(WebApiStoreSeeder.PROVENANCE_SOURCE,
                    store.manifest().provenance().get(0).source());
        }
    }


    @Test
    void aPublishedButUndeliverablePackageIsEnumeratedAndAbsent() throws IOException
    {
        writeIndex(SeedFixtures.PKG_1, SeedFixtures.PKG_2, SeedFixtures.PKG_QS,
                "sendct-2024-03-29");

        StoreSeedReport report = seeder().seed(StoreSeedOptions.of(target));

        assertEquals(List.of("sendct-2024-03-29"), report.ctPackagesMissed());
        assertEquals(3, report.ctPackagesFetched());
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertTrue(store.publishedCtPackages().contains("sendct-2024-03-29"),
                    "published is first-class data, independent of what could be loaded");
            assertEquals(Presence.ABSENT, store.presence("sendct-2024-03-29"));
        }
    }


    @Test
    void aMalformedPackageLinkIsWarnedAndExcluded() throws IOException
    {
        writeIndex(SeedFixtures.PKG_1, SeedFixtures.PKG_2, SeedFixtures.PKG_QS, "not-a-package");

        StoreSeedReport report = seeder().seed(StoreSeedOptions.of(target));

        assertTrue(report.warnings().stream().anyMatch(w -> w.contains("not-a-package")),
                "the malformed link must be warned about: " + report.warnings());
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertFalse(store.publishedCtPackages().contains("not-a-package"));
        }
    }


    @Test
    void anUnreachableEnumerationFailsTheSeedLoudly() throws IOException
    {
        Path emptyCache = Files.createDirectories(temp.resolve("empty-cache"));
        WebApiStoreSeeder seeder = new WebApiStoreSeeder(SeedFixtures.offlineAccess(emptyCache));

        assertThrows(IOException.class, () -> seeder.seed(StoreSeedOptions.of(target)),
                "a dead or keyless API must not produce a hollow store");
        assertFalse(Files.exists(target));
    }


    /**
     * SD-7: the key is only ever sent over https — an http base URL is refused before the first
     * request, naming the URL.
     */
    @Test
    void anHttpBaseUrlIsRefusedBeforeAnyRequest()
    {
        RecordedResponsesTransport transport = new RecordedResponsesTransport(cacheDir);
        WebApiStoreSeeder seeder = new WebApiStoreSeeder(
                transport.access("fake-key-not-real", "http://127.0.0.1:1/api/"));

        IOException ex = assertThrows(IOException.class,
                () -> seeder.seed(StoreSeedOptions.of(target)));
        assertTrue(ex.getMessage().contains("http://127.0.0.1:1/api")
                && ex.getMessage().contains("https"), ex.getMessage());
        assertFalse(ex.getMessage().contains("fake-key-not-real"), ex.getMessage());
        assertEquals(List.of(), transport.seen(), "refused before the first request");
        assertFalse(Files.exists(target));
    }


    /**
     * SD-2 at the store: the key DOES arrive in the {@code api-key} header of every request (the
     * positive control — without it the absence checks below prove nothing), and it is in neither
     * the store file, any of its entries, nor the report.
     */
    @Test
    void theKeyTravelsInTheHeaderAndNowhereElse() throws IOException
    {
        String sentinel = "SENTINEL-KEY-" + UUID.randomUUID();
        RecordedResponsesTransport transport = new RecordedResponsesTransport(cacheDir);
        StoreSeedReport report = new WebApiStoreSeeder(
                transport.access(sentinel, SeedFixtures.BASE_URL))
                        .seed(StoreSeedOptions.of(target));

        List<RecordedResponsesTransport.Seen> seen = transport.seen();
        assertFalse(seen.isEmpty());
        assertTrue(seen.stream().allMatch(r -> sentinel.equals(r.apiKey())),
                "every request carries the key: " + seen.size());
        assertTrue(seen.stream().anyMatch(r -> r.path().equals("/api/mdr/products")),
                "the enumerations reach the transport (no cache answered them)");
        byte[] needle = sentinel.getBytes(StandardCharsets.UTF_8);
        assertFalse(contains(Files.readAllBytes(target), needle), "the store file");
        try (ZipFile zip = new ZipFile(target.toFile()))
        {
            for (ZipEntry e : Collections.list(zip.entries()))
            {
                try (InputStream in = zip.getInputStream(e))
                {
                    assertFalse(contains(in.readAllBytes(), needle), e.getName());
                }
            }
        }
        assertFalse((report.summary() + report.warnings() + report.details()).contains(sentinel));
    }


    /** A refused key (401) fails the seed, the status kept in the cause chain, nothing written. */
    @Test
    void aRefusedKeyFailsTheSeedAndKeepsTheStatus()
    {
        String sentinel = "SENTINEL-KEY-" + UUID.randomUUID();
        RecordedResponsesTransport transport = new RecordedResponsesTransport(cacheDir)
                .answerEverything(401);
        WebApiStoreSeeder seeder = new WebApiStoreSeeder(
                transport.access(sentinel, SeedFixtures.BASE_URL));

        IOException ex = assertThrows(IOException.class,
                () -> seeder.seed(StoreSeedOptions.of(target)));
        Throwable t = ex;
        while (t != null && !(t instanceof ApiException))
        {
            t = t.getCause();
        }
        assertTrue(t instanceof ApiException api && api.statusCode() == 401, ex.toString());
        StringWriter trace = new StringWriter();
        ex.printStackTrace(new PrintWriter(trace));
        assertFalse(trace.toString().contains(sentinel), "the printed stack trace");
        assertFalse(Files.exists(target));
        assertEquals(sentinel, transport.seen().get(0).apiKey(), "the request was sent with it");
    }


    /** Byte search through ISO-8859-1, which maps every byte to one char. */
    private static boolean contains(byte[] aHaystack, byte[] aNeedle)
    {
        return new String(aHaystack, StandardCharsets.ISO_8859_1)
                .contains(new String(aNeedle, StandardCharsets.ISO_8859_1));
    }


    /**
     * ⭐ The incremental-acquisition proof on the API side: after the first seed, every recorded CT
     * package response is DELETED. A default re-seed still succeeds — presence in the existing
     * store replaces the ~206 package calls — while the products and enumerations are re-fetched as
     * always.
     */
    @Test
    void reseedCarriesPresentPackagesWithoutTouchingTheApi() throws IOException
    {
        seeder().seed(StoreSeedOptions.of(target));
        // The prefix is asked of the encoder, not spelled out. It used to read
        // "api_mdr_ct_packages_", which matched nothing once Q14 re-encoded cache file names —
        // so the deletion below removed NOTHING and every assertion still passed, because the
        // packages are carried from the store rather than the cache. The count assertion is what
        // makes that impossible to repeat.
        String packagePrefix = ApiCache.encodeKeyForFileName("/api/mdr/ct/packages/");
        List<Path> recorded;
        try (Stream<Path> entries = Files.list(cacheDir))
        {
            recorded = entries.filter(p -> p.getFileName().toString().startsWith(packagePrefix))
                    .toList();
        }
        assertEquals(3,
                recorded.stream().filter(p -> p.getFileName().toString().endsWith(".json.gz"))
                        .count(),
                "the three recorded CT package responses must be the ones being deleted");
        for (Path entry : recorded)
        {
            Files.delete(entry);
        }

        StoreSeedReport report = seeder().seed(StoreSeedOptions.of(target));

        assertEquals(3, report.ctPackagesCarried());
        assertEquals(0, report.ctPackagesFetched());
        assertEquals(List.of(), report.warnings(),
                "no package request may have been issued: " + report.warnings());
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(2, store.ctPackage(SeedFixtures.PKG_1).orElseThrow().codelists().size());
        }
    }


    /**
     * CJ-2 W5 (NC-BRANCH/SIDEFX): the three per-product warnings — an IG the source cannot deliver,
     * an IG that projects empty (the unexpanded document), and an IG whose model link is not
     * {@code /mdr/<standard>/<version>} — each name the product and the reason, and none fails the
     * seed.
     */
    @Test
    void undeliverableEmptyAndBadlyLinkedProductsAreEachWarnedAbout() throws IOException
    {
        List<Map<String, Object>> igs = Stream
                .of("/mdr/sdtmig/3-4", "/mdr/sdtmig/7-7", "/mdr/sdtmig/8-8", "/mdr/sdtmig/9-9")
                .map(href -> Map.<String, Object> of("href", href, "title", href, "type",
                        "Implementation Guide"))
                .toList();
        Map<String, Object> products = Map.of("_links",
                Map.of("data-tabulation", Map.of("_links", Map.of("sdtmig", igs))));
        GzipFileApiCache cache = new GzipFileApiCache(cacheDir.toAbsolutePath(), ".json");
        cache.write("/api/mdr/products",
                MAPPER.writeValueAsString(products).getBytes(StandardCharsets.UTF_8));
        cache.write("/api/mdr/sdtmig/8-8?expand=true", "{}".getBytes(StandardCharsets.UTF_8));
        Map<String, Object> badlyLinked = Map.of("name", "SDTMIG v7.7", "version", "7-7", "classes",
                List.of(Map.of("name", "Events", "datasets",
                        List.of(Map.of("name", "AE", "datasetVariables", List.of())))),
                "_links", Map.of("model", Map.of("href", "/mdr/sdtm")));
        cache.write("/api/mdr/sdtmig/7-7?expand=true",
                MAPPER.writeValueAsString(badlyLinked).getBytes(StandardCharsets.UTF_8));

        StoreSeedReport report = seeder().seed(StoreSeedOptions.of(target));

        List<String> warnings = report.warnings();
        assertEquals(3, warnings.size(), warnings.toString());
        assertTrue(warnings.contains("standards/sdtmig/8-8: /mdr/sdtmig/8-8 projected with no"
                + " classes, datasets or data structures - the source may not have served the"
                + " expanded document"), warnings.toString());
        assertTrue(warnings.contains(
                "/mdr/sdtm: model link does not look like /mdr/<standard>/<version> - skipped"),
                warnings.toString());
        String failed = warnings.stream().filter(
                w -> w.startsWith("standards/sdtmig/9-9: fetching /mdr/sdtmig/9-9 failed ("))
                .findFirst().orElseThrow(() -> new AssertionError(warnings.toString()));
        assertTrue(failed.endsWith(") - skipped"), failed);
    }


    /** Rewrites the recorded {@code /mdr/ct/packages} enumeration. */
    private void writeIndex(String... aIds) throws IOException
    {
        List<Map<String, Object>> links = Stream.of(aIds).map(id -> Map.<String, Object> of("href",
                "/mdr/ct/packages/" + id, "title", id, "type", "Terminology")).toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("_links", Map.of("packages", links));
        new GzipFileApiCache(cacheDir.toAbsolutePath(), ".json").write("/api/mdr/ct/packages",
                MAPPER.writeValueAsString(body).getBytes(StandardCharsets.UTF_8));
    }
}
