package net.cumba.cdisc.metadata.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import net.cumba.cdisc.metadata.store.MetadataProductKeys.KeySegments;
import net.cumba.cdisc.metadata.store.MetadataProductKeys.ProductKind;
import net.cumba.cdisc.metadata.store.MetadataProductKeys.SdtmLoader;
import org.junit.jupiter.api.Test;

/**
 * Phase 7 of {@code plans/done/PLAN-metadata-product-selection.md} — the shared key-family
 * classifier. Every shape asserted here is a <b>real cache key</b> (the pickle's
 * {@code standards_details.pkl} holds exactly the three shapes; §2.5 of the plan).
 */
class MetadataProductKeysTest
{

    @Test
    void adamProductIdOfAcceptsOnlyPlainAdamKeys()
    {
        assertEquals("adamig-1-3",
                MetadataProductKeys.adamProductIdOf("standards/adam/adamig-1-3"));
        assertEquals("adam-occds-1-1",
                MetadataProductKeys.adamProductIdOf("standards/adam/adam-occds-1-1"));
        assertNull(MetadataProductKeys.adamProductIdOf("standards/sdtmig/3-4"));
        assertNull(MetadataProductKeys.adamProductIdOf("standards/tig/1-0/adam"),
                "the TIG ADaM leg has no /mdr/adam id — it is ADaM-family but not id-addressable");
        assertNull(MetadataProductKeys.adamProductIdOf("standards/adam/"));
        assertNull(MetadataProductKeys.adamProductIdOf("standards/adam/x/y"));
        assertNull(MetadataProductKeys.adamProductIdOf("standards/adam//adamig-1-3"),
                "CJ-2 W7: a slash right after the family is another shape too");
    }


    @Test
    void tigLegClassification()
    {
        assertEquals("adam", MetadataProductKeys.tigLegOf("standards/tig/1-0/adam"));
        assertEquals("sdtm", MetadataProductKeys.tigLegOf("standards/tig/1-0/sdtm"));
        assertEquals("send", MetadataProductKeys.tigLegOf("standards/tig/1-0/send"));
        assertEquals("cdash", MetadataProductKeys.tigLegOf("standards/tig/1-0/cdash"));
        assertNull(MetadataProductKeys.tigLegOf("standards/adam/adamig-1-3"));
        assertNull(MetadataProductKeys.tigLegOf("standards/tig/1-0"));
        assertTrue(MetadataProductKeys.isTigAdamLeg("standards/tig/1-0/adam"));
        assertFalse(MetadataProductKeys.isTigAdamLeg("standards/tig/1-0/sdtm"));
    }


    @Test
    void isAdamFamilyCoversThePlainKeyAndTheTigLeg()
    {
        // §7-2 — the TIG ADaM leg counting as ADaM-family is what lets a declared tig/<v>/adam
        // enter the ordered product list at all.
        assertTrue(MetadataProductKeys.isAdamFamily("standards/adam/adamig-1-3"));
        assertTrue(MetadataProductKeys.isAdamFamily("standards/tig/1-0/adam"));
        assertFalse(MetadataProductKeys.isAdamFamily("standards/tig/1-0/sdtm"));
        assertFalse(MetadataProductKeys.isAdamFamily("standards/tig/1-0/send"));
        assertFalse(MetadataProductKeys.isAdamFamily("standards/tig/1-0/cdash"));
        assertFalse(MetadataProductKeys.isAdamFamily("standards/sdtmig/3-4"));
        assertFalse(MetadataProductKeys.isAdamFamily("standards/sendig/dart-1-1"));
    }


    @Test
    void sdtmLoaderOfCoversAllThreeSdtmFamilyShapes()
    {
        assertEquals(new SdtmLoader("sdtmig", "3-4"),
                MetadataProductKeys.sdtmLoaderOf("standards/sdtmig/3-4"));
        // The version segment stays unparsed — supplement/vertical versions are real keys.
        assertEquals(new SdtmLoader("sendig", "dart-1-1"),
                MetadataProductKeys.sdtmLoaderOf("standards/sendig/dart-1-1"));
        // The TIG SDTM leg reassembles through the compound version, verbatim key form.
        assertEquals(new SdtmLoader("tig", "1-0/sdtm"),
                MetadataProductKeys.sdtmLoaderOf("standards/tig/1-0/sdtm"));
        // PLAN-engine-tig-standard-runs X-1: the SEND leg is SDTM-family exactly as a SENDIG is.
        assertEquals(new SdtmLoader("tig", "1-0/send"),
                MetadataProductKeys.sdtmLoaderOf("standards/tig/1-0/send"));
        assertEquals(new SdtmLoader("tig", "1-0/send"),
                MetadataProductKeys.sdtmLoaderOf(" Standards/TIG/1-0/SEND "));
        assertNull(MetadataProductKeys.sdtmLoaderOf("standards/tig/1-0/adam"));
        assertNull(MetadataProductKeys.sdtmLoaderOf("standards/tig/1-0/cdash"),
                "the CDASH leg is CDASH-family, never an SDTM-family loader");
        assertNull(MetadataProductKeys.sdtmLoaderOf("standards/tig/1-0/other"),
                "an unknown leg is no family's (fail closed)");
        assertNull(MetadataProductKeys.sdtmLoaderOf("standards/adam/adamig-1-3"));
        // "sdtm" is the MODEL family, not an IG — deliberately not SDTM-family here, so a
        // -s sdtm run keeps its -s/-v pair (behaviour-preserving fallback).
        assertNull(MetadataProductKeys.sdtmLoaderOf("standards/sdtm/2-0"));
    }


    @Test
    void isCdashFamilyCoversTheCdashIgAndTheTigCdashLeg()
    {
        // PLAN-engine-tig-standard-runs X-2 — the one answer the store's CDASH binding gates on
        assertTrue(MetadataProductKeys.isCdashFamily("standards/cdashig/2-3"));
        assertTrue(MetadataProductKeys.isCdashFamily("standards/tig/1-0/cdash"));
        assertTrue(MetadataProductKeys.isCdashFamily(" Standards/CDASHIG/2-3 "),
                "the family is read ignoring case, as standardsKey keeps the request's spelling");
        assertFalse(MetadataProductKeys.isCdashFamily("standards/tig/1-0/sdtm"));
        assertFalse(MetadataProductKeys.isCdashFamily("standards/tig/1-0/send"));
        assertFalse(MetadataProductKeys.isCdashFamily("standards/tig/1-0/adam"));
        assertFalse(MetadataProductKeys.isCdashFamily("standards/sdtmig/3-4"));
        assertFalse(MetadataProductKeys.isCdashFamily("standards/adam/adamig-1-3"));
        assertFalse(MetadataProductKeys.isCdashFamily("models/cdash/1-2"),
                "the CDASH model is no CDASH IG");
        assertFalse(MetadataProductKeys.isCdashFamily("standards/cdashig/2-3/x"));
        assertFalse(MetadataProductKeys.isCdashFamily("standards/tig/1-0"));
    }


    @Test
    void firstOfFamilySelectionIsOrderSensitive()
    {
        List<String> keys = List.of("standards/adam/adam-occds-1-1", "standards/sendig/3-1-1",
                "standards/sdtmig/3-4", "standards/tig/1-0/adam");
        assertEquals(new SdtmLoader("sendig", "3-1-1"), MetadataProductKeys.firstSdtmLoader(keys));
        assertNull(MetadataProductKeys.firstSdtmLoader(List.of("standards/adam/adamig-1-3")));
        // a TIG run naming its SEND leg first takes the SEND leg (X-1), the CDASH leg never counts
        assertEquals(new SdtmLoader("tig", "1-0/send"),
                MetadataProductKeys.firstSdtmLoader(List.of("standards/tig/1-0/cdash",
                        "standards/tig/1-0/send", "standards/tig/1-0/sdtm")));
    }


    @Test
    void keysAreCanonicalisedBeforeClassification()
    {
        assertEquals("adamig-1-3",
                MetadataProductKeys.adamProductIdOf(" Standards/Adam/ADAMIG-1-3 "));
    }


    @Test
    void isTigAcceptsBothKeyAndBareTokenForms()
    {
        // Used by the resolver's failure wording — a NotFound token may be bare or full-form.
        assertTrue(MetadataProductKeys.isTig("standards/tig/1-0/adam"));
        assertTrue(MetadataProductKeys.isTig("tig/1-0/adam"));
        assertFalse(MetadataProductKeys.isTig("standards/sdtmig/3-4"));
        assertFalse(MetadataProductKeys.isTig("adamig-1-3"));
    }


    /** A plain ADaM product id starts with a product name and a dash; a CT package id does not. */
    @Test
    void isAdamProductIdTellsAProductFromACtPackage()
    {
        for (String id : List.of("adamig-1-3", "ADAMIG-1-0", "adam-adae-1-0", "adam-md-1-0",
                "adam-nca-1-0", "adam-occds-1-1", "adam-tte-1-0", "adam-poppk-1-0"))
        {
            assertTrue(MetadataProductKeys.isAdamProductId(id), id);
        }
        for (String id : List.of("adamct-2025-09-26", "adamig", "adam", "adam-x-1-0", "sdtmig-3-4",
                ""))
        {
            assertFalse(MetadataProductKeys.isAdamProductId(id), id);
        }
    }


    /**
     * PLAN-feature-store-library-provider SP-D19: a held key's segments — kind, family, the
     * unparsed version and the TIG leg — for every real shape (keys of a pickle-seeded store,
     * measured 2026-11-05: IGs, ADaM products, models, TIG legs).
     */
    @Test
    void segmentsOfSplitsEveryHeldShapeAtTheSlashOnly()
    {
        assertEquals(Optional.of(new KeySegments(ProductKind.IG, "sdtmig", "3-4", null)),
                MetadataProductKeys.segmentsOf("standards/sdtmig/3-4"));
        assertEquals(Optional.of(new KeySegments(ProductKind.IG, "sendig", "dart-1-2", null)),
                MetadataProductKeys.segmentsOf("standards/sendig/dart-1-2"));
        assertEquals(Optional.of(new KeySegments(ProductKind.IG, "adam", "adam-occds-1-1", null)),
                MetadataProductKeys.segmentsOf("standards/adam/adam-occds-1-1"),
                "the version segment stays unparsed");
        assertEquals(Optional.of(new KeySegments(ProductKind.IG, "cdashig", "1-1-1", null)),
                MetadataProductKeys.segmentsOf("standards/cdashig/1-1-1"));
        assertEquals(Optional.of(new KeySegments(ProductKind.MODEL, "sdtm", "2-0", null)),
                MetadataProductKeys.segmentsOf("models/sdtm/2-0"));
        assertEquals(Optional.of(new KeySegments(ProductKind.MODEL, "adam", "2-1", null)),
                MetadataProductKeys.segmentsOf("models/adam/2-1"));
        assertEquals(Optional.of(new KeySegments(ProductKind.TIG_LEG, "tig", "1-0", "send")),
                MetadataProductKeys.segmentsOf("standards/tig/1-0/send"));
    }


    @Test
    void segmentsOfRefusesEveryOtherShape()
    {
        for (String key : List.of("", "standards", "standards/sdtmig", "standards/sdtmig/",
                "standards//3-4", "standards/sdtmig/3-4/x", "models/sdtm", "models/sdtm/2-0/x",
                "standards/tig/1-0", "standards/tig/1-0/", "standards/tig//sdtm",
                "standards/tig/1-0/sdtm/x", "other/sdtm/2-0", "sdtmct-2024-09-27"))
        {
            assertEquals(Optional.empty(), MetadataProductKeys.segmentsOf(key), key);
        }
        assertEquals(Optional.empty(), MetadataProductKeys.segmentsOf(null));
    }
}
