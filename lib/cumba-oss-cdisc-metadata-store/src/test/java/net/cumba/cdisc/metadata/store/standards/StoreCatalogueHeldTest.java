package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreWriter;
import net.cumba.cdisc.metadata.store.Presence;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredField;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.pickle.LocalPickleSource;
import net.cumba.cdisc.metadata.store.seed.PickleStoreSeeder;
import net.cumba.cdisc.metadata.store.seed.SeedFixtures;
import net.cumba.cdisc.metadata.store.seed.StoreSeedOptions;
import net.cumba.cdisc.metadata.store.seed.WebApiStoreSeeder;
import net.cumba.web.api.cache.ApiCache;
import net.cumba.web.api.cache.GzipFileApiCache;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PLAN-feature-store-library-provider SP-D18 (review H1): what a store HOLDS, asked of stores the
 * real seeders wrote — never a hand-set catalogue, which would confirm itself. The declarable
 * catalogue lacks every foundational model the seeders store and may keep a key whose product could
 * not be fetched; {@link StoreCatalogue#heldProducts()} answers the product parts instead,
 * {@link StoreCatalogue#heldCtPackages()} the published packages that are present.
 */
class StoreCatalogueHeldTest
{

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path temp;

    private Path pickleSeeded() throws IOException
    {
        Path pickles = Files.createDirectories(temp.resolve("pickles"));
        SeedFixtures.writePickleDir(pickles);
        Path target = temp.resolve("pickle-store.zip");
        new PickleStoreSeeder(new LocalPickleSource(pickles)).seed(StoreSeedOptions.of(target));
        return target;
    }


    /** A recorded web cache generated from the fixture pickles (the seeder tests' layout). */
    private Path webCache() throws IOException
    {
        Path pickles = Files.createDirectories(temp.resolve("web-pickles"));
        Path cache = Files.createDirectories(temp.resolve("web-cache"));
        SeedFixtures.writePickleDir(pickles);
        SeedFixtures.writeWebCache(pickles, cache);
        return cache;
    }


    @Test
    void thePickleSeedersModelsAreHeldThoughTheCatalogueLacksThem() throws IOException
    {
        try (MetadataStore store = MetadataStore.open(pickleSeeded()))
        {
            StoreCatalogue catalogue = new StoreCatalogue(store);

            assertFalse(catalogue.productCatalogue().contains(SeedFixtures.SDTM_MODEL_KEY),
                    "premise: the seeder catalogues IG keys only");
            assertFalse(catalogue.productCatalogue().contains(SeedFixtures.ADAM_MODEL_KEY),
                    "premise: the seeder catalogues IG keys only");
            assertEquals(
                    List.of(SeedFixtures.ADAM_KEY, SeedFixtures.IG_KEY, SeedFixtures.DART_12_KEY,
                            SeedFixtures.TIG_KEY, SeedFixtures.ADAM_MODEL_KEY,
                            SeedFixtures.SDTM_MODEL_KEY),
                    catalogue.heldProducts(),
                    "the catalogue's held keys in catalogue order, then the uncatalogued models"
                            + " sorted");
            for (String key : catalogue.heldProducts())
            {
                assertTrue(store.product(key).isPresent(), key + " is held, so it binds");
            }
        }
    }


    /**
     * A product whose fetch fails is skipped with a warning while its key stays in the catalogue
     * ({@code WebApiStoreSeeder}); the held set must not list it.
     */
    @Test
    void aCataloguedKeyWhoseFetchFailedIsNotHeld() throws IOException
    {
        Path cache = webCache();
        String prefix = ApiCache.encodeKeyForFileName("/api/mdr/adam/adamig-1-3");
        List<Path> adamIg;
        try (Stream<Path> entries = Files.list(cache))
        {
            adamIg = entries.filter(p -> p.getFileName().toString().startsWith(prefix)).toList();
        }
        assertFalse(adamIg.isEmpty(), "the recorded ADaM IG responses are the ones deleted");
        for (Path entry : adamIg)
        {
            Files.delete(entry);
        }
        Path target = temp.resolve("web-store.zip");

        new WebApiStoreSeeder(SeedFixtures.offlineAccess(cache)).seed(StoreSeedOptions.of(target));

        try (MetadataStore store = MetadataStore.open(target))
        {
            StoreCatalogue catalogue = new StoreCatalogue(store);
            assertTrue(catalogue.productCatalogue().contains(SeedFixtures.ADAM_KEY),
                    "premise: the failed product stays declarable");
            assertEquals(
                    List.of(SeedFixtures.IG_KEY, SeedFixtures.DART_12_KEY, SeedFixtures.TIG_KEY,
                            SeedFixtures.SDTM_MODEL_KEY),
                    catalogue.heldProducts(), "no ADaM IG and no model it alone links");
        }
    }


    /**
     * PLAN-bugfix-store-open-held-products (SP-F3 (a)): an SDTM IG whose fetch failed stays in the
     * declarable catalogue but is no product of its standard — {@link StoreCatalogue#products}
     * answers what the store holds. Its version stays published: the engine checks a Define-XML
     * document's standard version against the catalogue (D-13, HO-D3).
     */
    @Test
    void aCataloguedIgWhoseFetchFailedIsNoProductOfItsStandard() throws IOException
    {
        Path cache = webCache();
        String prefix = ApiCache.encodeKeyForFileName("/api/mdr/sdtmig/3-4");
        List<Path> sdtmIg;
        try (Stream<Path> entries = Files.list(cache))
        {
            sdtmIg = entries.filter(p -> p.getFileName().toString().startsWith(prefix)).toList();
        }
        assertFalse(sdtmIg.isEmpty(), "the recorded SDTM IG responses are the ones deleted");
        for (Path entry : sdtmIg)
        {
            Files.delete(entry);
        }
        Path target = temp.resolve("web-store-no-sdtmig.zip");

        new WebApiStoreSeeder(SeedFixtures.offlineAccess(cache)).seed(StoreSeedOptions.of(target));

        try (MetadataStore store = MetadataStore.open(target))
        {
            StoreCatalogue catalogue = new StoreCatalogue(store);
            assertTrue(catalogue.productCatalogue().contains(SeedFixtures.IG_KEY),
                    "premise: the failed product stays declarable");
            assertEquals(
                    List.of(SeedFixtures.ADAM_KEY, SeedFixtures.DART_12_KEY, SeedFixtures.TIG_KEY,
                            SeedFixtures.ADAM_MODEL_KEY, SeedFixtures.SDTM_MODEL_KEY),
                    catalogue.heldProducts(), "premise: the failed product is not held");
            assertEquals(List.of(), catalogue.products("SDTMIG"),
                    "only what the store holds: SDTMIG 3.4 is catalogued, not held");
            assertEquals(List.of("3.4"), catalogue.publishedStandardVersions("SDTMIG"),
                    "the published versions stay the catalogue's (D-13, HO-D3)");
        }
    }


    @Test
    void theHeldCtPackagesArePublishedAndPresentInPublishedOrder() throws IOException
    {
        Path cache = webCache();
        String unacquired = "sendct-2024-03-29";
        List<Map<String, Object>> links = Stream
                .of(SeedFixtures.PKG_2, unacquired, SeedFixtures.PKG_QS, SeedFixtures.PKG_1)
                .map(id -> Map.<String, Object> of("href", "/mdr/ct/packages/" + id, "title", id,
                        "type", "Terminology"))
                .toList();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("_links", Map.of("packages", links));
        new GzipFileApiCache(cache.toAbsolutePath(), ".json").write("/api/mdr/ct/packages",
                MAPPER.writeValueAsString(body).getBytes(StandardCharsets.UTF_8));
        Path target = temp.resolve("ct-store.zip");

        new WebApiStoreSeeder(SeedFixtures.offlineAccess(cache)).seed(StoreSeedOptions.of(target));

        try (MetadataStore store = MetadataStore.open(target))
        {
            StoreCatalogue catalogue = new StoreCatalogue(store);
            assertEquals(Presence.ABSENT, catalogue.presence(unacquired),
                    "premise: published, but the seed could not acquire it");
            List<String> published = catalogue.publishedCtPackages();
            List<String> held = catalogue.heldCtPackages();
            assertEquals(published.stream().filter(id -> !id.equals(unacquired)).toList(), held,
                    "published order, the unacquired package left out");
            assertEquals(3, held.size(), held.toString());
        }
    }


    /**
     * T2 review L3: a package the store holds but does not publish. No seeder writes one (they
     * acquire from the published list), but the format allows it and the store's own writer writes
     * it, so it is held and listed: the published packages present first, in published order, then
     * the held rest sorted — the shape of {@link StoreCatalogue#heldProducts()}.
     */
    @Test
    void aHeldButUnpublishedCtPackageIsHeldAfterThePublishedOnes() throws IOException
    {
        Path target = temp.resolve("written.zip");
        new MetadataStoreWriter().addCtPackage(new StoredCtPackage("sdtmct-2024-03-29", List.of()))
                .addCtPackage(new StoredCtPackage("sendct-2023-12-15", List.of()))
                .addCtPackage(new StoredCtPackage("adamct-2023-06-30", List.of()))
                .publishedCtPackages(List.of("sdtmct-2024-09-27", "sdtmct-2024-03-29"))
                .productCatalogue(List.of()).write(target);
        try (MetadataStore store = MetadataStore.open(target))
        {
            StoreCatalogue catalogue = new StoreCatalogue(store);
            assertEquals(Presence.ABSENT, catalogue.presence("sdtmct-2024-09-27"), "premise");
            assertFalse(catalogue.publishedCtPackages().contains("adamct-2023-06-30"), "premise");
            assertEquals(List.of("sdtmct-2024-03-29", "adamct-2023-06-30", "sendct-2023-12-15"),
                    catalogue.heldCtPackages());
        }
    }


    @Test
    void thePickleSeedersCtPackagesAreAllHeld() throws IOException
    {
        try (MetadataStore store = MetadataStore.open(pickleSeeded()))
        {
            StoreCatalogue catalogue = new StoreCatalogue(store);
            assertEquals(catalogue.publishedCtPackages(), catalogue.heldCtPackages());
            assertEquals(3, catalogue.heldCtPackages().size());
        }
    }


    /**
     * The opt-in CDASH model fixture survives the pickle projection with both of its levels (the
     * class {@code cdashModelFields} and the top-level domain fields, review M1) and is held, not
     * catalogued.
     */
    @Test
    void theOptInCdashModelIsHeldWithBothFieldLevels() throws IOException
    {
        Path pickles = Files.createDirectories(temp.resolve("cdash-pickles"));
        SeedFixtures.writePickleDirWithCdashModel(pickles);
        Path target = temp.resolve("cdash-store.zip");
        new PickleStoreSeeder(new LocalPickleSource(pickles)).seed(StoreSeedOptions.of(target));

        try (MetadataStore store = MetadataStore.open(target))
        {
            StoreCatalogue catalogue = new StoreCatalogue(store);
            assertEquals(
                    List.of(SeedFixtures.ADAM_KEY, SeedFixtures.IG_KEY, SeedFixtures.DART_12_KEY,
                            SeedFixtures.TIG_KEY, SeedFixtures.ADAM_MODEL_KEY,
                            SeedFixtures.CDASH_MODEL_KEY, SeedFixtures.SDTM_MODEL_KEY),
                    catalogue.heldProducts());
            StoredProduct model = store.product(SeedFixtures.CDASH_MODEL_KEY).orElseThrow();
            assertEquals(List.of("--TERM", "--OCCUR"), model.classes().get(0).cdashModelFields()
                    .stream().map(StoredField::name).toList());
            assertEquals(List.of("C66742"),
                    model.classes().get(0).cdashModelFields().get(0).codelistIds());
            assertEquals("true", model.classes().get(0).cdashModelFields().get(1).domainSpecific());
            assertEquals(List.of("AEYN"),
                    model.domains().get(0).fields().stream().map(StoredField::name).toList());
        }
    }
}
