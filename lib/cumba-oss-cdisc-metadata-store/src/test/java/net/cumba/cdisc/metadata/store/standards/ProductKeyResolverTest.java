package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.cumba.cdisc.metadata.store.MetadataProductCatalogue;
import net.cumba.cdisc.metadata.store.standards.ProductKeyResolver.Result;
import org.junit.jupiter.api.Test;

/**
 * Phase 1a of {@code plans/done/PLAN-metadata-product-selection.md} — {@code --metadata-products}
 * token resolution by <b>unique-suffix match</b> against the cache's standard keys. Never a
 * dash-split heuristic and never a family table: an ambiguous or absent token errors instead of
 * guessing.
 */
class ProductKeyResolverTest
{

    /** A realistic key set covering all three published shapes (§2.5 of the plan). */
    private static final Set<String> KEYS = new LinkedHashSet<>(List.of(//
            "standards/sdtmig/3-4", //
            "standards/sdtmig/3-3", //
            "standards/adam/adamig-1-3", //
            "standards/adam/adam-occds-1-1", //
            "standards/tig/1-0/sdtm", //
            "standards/tig/1-0/adam"));

    private static String resolved(String token, Set<String> keys)
    {
        Result r = ProductKeyResolver.resolve(token, keys);
        assertInstanceOf(Result.Resolved.class, r, () -> token + " -> " + r);
        return ((Result.Resolved) r).cacheKey();
    }


    @Test
    void fullKeyResolvesVerbatim()
    {
        assertEquals("standards/adam/adamig-1-3", resolved("adam/adamig-1-3", KEYS));
        assertEquals("standards/tig/1-0/sdtm", resolved("tig/1-0/sdtm", KEYS));
    }


    @Test
    void standardsPrefixIsTolerated()
    {
        assertEquals("standards/adam/adamig-1-3", resolved("standards/adam/adamig-1-3", KEYS));
    }


    @Test
    void bareProductIdResolvesWhenUnique()
    {
        assertEquals("standards/adam/adamig-1-3", resolved("adamig-1-3", KEYS));
        assertEquals("standards/adam/adam-occds-1-1", resolved("adam-occds-1-1", KEYS));
        assertEquals("standards/sdtmig/3-4", resolved("sdtmig/3-4", KEYS));
    }


    @Test
    void dottedVersionIsDashNormalised()
    {
        assertEquals("standards/adam/adamig-1-3", resolved("adamig-1.3", KEYS));
    }


    @Test
    void caseAndWhitespaceAreNormalised()
    {
        assertEquals("standards/adam/adamig-1-3", resolved("  ADAMIG-1-3 ", KEYS));
    }


    @Test
    void ambiguousSuffixIsAnErrorListingTheMatches()
    {
        // Two keys end in /x-1-0 — a bare "x-1-0" must not guess between them.
        Set<String> keys = new LinkedHashSet<>(
                List.of("standards/adam/x-1-0", "standards/sendig/x-1-0"));
        Result r = ProductKeyResolver.resolve("x-1-0", keys);
        Result.Ambiguous a = assertInstanceOf(Result.Ambiguous.class, r);
        assertEquals(List.of("standards/adam/x-1-0", "standards/sendig/x-1-0"), a.matches());
    }


    @Test
    void absentTokenListsCandidates()
    {
        Result r = ProductKeyResolver.resolve("adamig-9-9", KEYS);
        Result.NotFound nf = assertInstanceOf(Result.NotFound.class, r);
        assertEquals("adamig-9-9", nf.token());
        assertTrue(nf.candidates().contains("standards/adam/adamig-1-3"),
                () -> "candidates should include the near-miss: " + nf.candidates());
    }


    @Test
    void emptyKeySetAcceptsFullFormOnly()
    {
        // No cache configured: full-key form passes verbatim, a bare suffix is refused.
        assertEquals("standards/adam/adamig-1-3", resolved("adam/adamig-1-3", Set.of()));
        Result bare = ProductKeyResolver.resolve("adamig-1-3", Set.of());
        assertInstanceOf(Result.NotFound.class, bare);
    }


    /**
     * CJ-2 W7 (lane F): the full-key test is "contains a {@code /}" (class javadoc), wherever the
     * slash stands — a leading one included: with no catalogue the token is taken verbatim, and it
     * is no short form.
     */
    @Test
    void aSlashInFirstPositionMakesAFullKeyToo()
    {
        assertEquals("standards//adamig-1-3", resolved("/adamig-1-3", Set.of()));
        assertFalse(ProductKeyResolver.isShortForm("/adamig-1-3"));
    }


    @Test
    void blankTokenIsNotFound()
    {
        assertInstanceOf(Result.NotFound.class, ProductKeyResolver.resolve("  ", KEYS));
    }


    @Test
    void resolveAllPreservesOrderAndDeduplicates()
    {
        List<String> out = ProductKeyResolver.resolveAll(
                List.of("adam-occds-1-1", "adamig-1.3", "adam/adam-occds-1-1"),
                MetadataProductCatalogue.of(KEYS));
        assertEquals(List.of("standards/adam/adam-occds-1-1", "standards/adam/adamig-1-3"), out);
    }


    @Test
    void resolveAllReportsEveryFailureAtOnce()
    {
        Set<String> keys = new LinkedHashSet<>(
                List.of("standards/adam/x-1-0", "standards/sendig/x-1-0"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ProductKeyResolver.resolveAll(List.of("nope-1", "x-1-0", "nope-2"),
                        MetadataProductCatalogue.of(keys)));
        // All three bad tokens are named in the single message.
        assertTrue(e.getMessage().contains("nope-1"), e.getMessage());
        assertTrue(e.getMessage().contains("x-1-0"), e.getMessage());
        assertTrue(e.getMessage().contains("nope-2"), e.getMessage());
    }


    @Test
    void resolveAllWithNoCacheNamesTheMissingStoreReason()
    {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ProductKeyResolver.resolveAll(List.of("adamig-1-3"),
                        MetadataProductCatalogue.of(Set.of())));
        assertTrue(e.getMessage().contains("no unified metadata store"), e.getMessage());
    }

    // ------------------------------------------------------------------
    // Phase 7b — source-agnostic catalogue resolution
    // ------------------------------------------------------------------


    @Test
    void anEmptyCatalogueAcceptsFullFormOnly()
    {
        // No source available at all: full-form tokens pass verbatim, bare suffixes error with
        // the no-catalogue reason.
        MetadataProductCatalogue none = MetadataProductCatalogue.of(Set.of());
        assertEquals(List.of("standards/adam/adamig-1-3"),
                ProductKeyResolver.resolveAll(List.of("adam/adamig-1-3"), none));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ProductKeyResolver.resolveAll(List.of("adamig-1-3"), none));
        assertTrue(e.getMessage().contains("no product catalogue"), e.getMessage());
    }


    @Test
    void aStoreCatalogueResolvesABareToken()
    {
        MetadataProductCatalogue store = MetadataProductCatalogue.of(KEYS);
        assertEquals(List.of("standards/adam/adamig-1-3"),
                ProductKeyResolver.resolveAll(List.of("adamig-1-3"), store));
    }


    @Test
    void aTigTokenAgainstAStoreWithoutTigFailsWithTheSeedingReason()
    {
        // A store without TIG products must say so and how to get them, not present a
        // mysterious not-found. Both seeders load the TIG legs (the CDISC Library API seeder from
        // /mdr/integrated/tig/..., PLAN-engine-tig-standard-runs X-4), so the message no longer
        // sends the user to a pickle source only.
        MetadataProductCatalogue withoutTig = MetadataProductCatalogue
                .of(Set.of("standards/sdtmig/3-4"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ProductKeyResolver.resolveAll(List.of("tig/1-0/adam"), withoutTig));
        assertTrue(e.getMessage().contains("names a TIG product"), e.getMessage());
        assertTrue(e.getMessage().contains("re-seed the store"), e.getMessage());
        assertFalse(e.getMessage().contains("only when it is seeded from"), e.getMessage());
    }
}
