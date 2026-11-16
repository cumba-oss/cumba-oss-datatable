package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreFixtures;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredField;
import net.cumba.cdisc.metadata.store.StoredScenario;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code PLAN-corej-engine-cdash-metadata} C-3 (CE-D3, CE-D5, CE-D12, CE-D13) — a CDASH request
 * binds the CDASH IG in the <b>CDASH mode</b> of {@link StoreStandardsView}: its own product slot,
 * no SDTM IG and no SDTM model (the CDASHIG's model link names the CDASH model), per-domain field
 * tables in ordinal order with the core verbatim, a scenario-only domain that says it has no field
 * table, and its two CT lists kept apart. Over the synthetic
 * {@link MetadataStoreFixtures#cdashigProduct()}; the real-store rows (AE 2.3, a 2.1 C-code, DM
 * 2.3, scenario sets per version) live in the rules repository over the seeded store.
 */
class StandardsMetadataCdashTest
{

    @TempDir
    Path temp;

    private MetadataStore store;

    @BeforeEach
    void openStore() throws IOException
    {
        Path file = temp.resolve("store.zip");
        MetadataStoreFixtures.populatedWriterWithCdash().write(file);
        store = MetadataStore.open(file);
    }


    @AfterEach
    void closeStore() throws IOException
    {
        store.close();
    }


    private StandardsMetadata.Binding bind(List<String> aCdashCt, List<String> aSdtmCt)
    {
        return StandardsMetadata
                .bind(store, StandardsRequest.cdash("cdashig", "2-3", aCdashCt, aSdtmCt))
                .orElseThrow();
    }


    @Test
    void theCdashIgBindsInItsOwnSlot_neverAsTheSdtmIgOrModel()
    {
        StoreStandardsView view = bind(List.of(), List.of()).view();
        assertTrue(view.hasCdashProduct());
        assertEquals(MetadataStoreFixtures.CDASH_KEY, view.cdashProduct().key());
        assertFalse(view.hasSdtmProduct(), "no SDTM walk may read the CDASH product");
        assertNull(view.sdtmProduct());
        // look L7: the CDASHIG's modelHref /mdr/cdash/1-3 is never served as the SDTM model
        assertNull(view.sdtmModelProduct());
        assertFalse(view.hasAdamProducts());
        assertEquals("cdashig", view.standard());
        assertEquals("2-3", view.version());
    }


    @Test
    void aDomainListsItsFieldsInOrdinalOrderWithTheCoreVerbatim()
    {
        CdashDomain ae = bind(List.of(), List.of()).view().cdashDomain("ae").orElseThrow();
        assertEquals("AE", ae.code());
        assertEquals("Events", ae.className());
        assertTrue(ae.hasFieldTable());
        // the fixture lists them out of order: ordinal decides
        assertEquals(List.of("STUDYID", "SITEID", "SUBJID", "AEYN", "AETERM", "AESEV"),
                ae.fieldNames());
        assertEquals(List.of("HR", "HR", "HR", "O", "HR", "R/C"),
                ae.fields().stream().map(StoredField::core).toList(),
                "CDASHIG's own core values, never mapped to Req / Exp / Perm (Q361)");
    }


    @Test
    void aScenarioOnlyDomainReportsNoFieldTable_neverAnEmptyList()
    {
        StoreStandardsView view = bind(List.of(), List.of()).view();
        CdashDomain dm = view.cdashDomain("DM").orElseThrow();
        assertFalse(dm.hasFieldTable(), "DM 2.3 publishes no domain-level field table");
        assertEquals(
                List.of("Birth date collection using three date fields",
                        "Birth date collection using a single date field"),
                dm.scenarios().stream().map(StoredScenario::scenario).toList());
        assertEquals(Optional.empty(), view.cdashDomain("XX"), "a domain the IG does not define");
        assertTrue(view.cdashDomains().contains(dm), "every domain is listed, DM among them");
    }


    @Test
    void standardDomainsAndVariableNamesComeFromTheCdashIg()
    {
        StoreStandardsView view = bind(List.of(), List.of()).view();
        assertEquals(List.of("AE", "DM"), view.standardDatasetNames());
        List<String> names = view.standardVariableNames();
        assertEquals(
                List.of("STUDYID", "SITEID", "SUBJID", "AEYN", "AETERM", "AESEV", "BRTHYY",
                        "BRTHMO", "BRTHDD", "BRTHDAT"),
                names, "domain fields, then scenario fields; a template field names no variable");
        assertEquals("Events", view.productClass("AE").value().orElseThrow());
        assertEquals("Special-Purpose", view.productClass("DM").value().orElseThrow());
        assertTrue(view.productClass("XX").value().isEmpty());
    }


    @Test
    void theTwoCtListsStayApart_cdashctFirst()
    {
        StandardsMetadata.Binding bound = bind(List.of(MetadataStoreFixtures.PKG_CDASH),
                List.of(MetadataStoreFixtures.PKG_SDTM_2, MetadataStoreFixtures.PKG_SDTM_1));
        assertEquals(List.of(MetadataStoreFixtures.PKG_CDASH),
                bound.ctPackages().stream().map(StoredCtPackage::id).toList());
        assertEquals(List.of(MetadataStoreFixtures.PKG_SDTM_2, MetadataStoreFixtures.PKG_SDTM_1),
                bound.sdtmCtPackages().stream().map(StoredCtPackage::id).toList(),
                "the sdtmct list is its own: its head picks the codetable edition (CE-D5)");
        // the view's configured package is the merged precedence head, the others load
        assertEquals(List.of("C900100"),
                bound.view().codelistAttribute(MetadataStoreFixtures.PKG_CDASH, "Codelist CCODE"));
        assertTrue(
                bound.view().codelistAttribute(MetadataStoreFixtures.PKG_SDTM_1, "Codelist Value")
                        .contains("NY"));
    }


    @Test
    void ctDispositions_aMissingCdashctIsSubstitutedEmpty_aMissingSdtmctDropped()
    {
        StandardsMetadata.Binding bound = bind(List.of("cdashct-1999-01-01"),
                List.of("sdtmct-1999-01-01", MetadataStoreFixtures.PKG_SDTM_1));
        assertEquals(List.of("cdashct-1999-01-01"),
                bound.ctPackages().stream().map(StoredCtPackage::id).toList());
        assertTrue(bound.ctPackages().get(0).codelists().isEmpty());
        assertEquals(List.of(MetadataStoreFixtures.PKG_SDTM_1),
                bound.sdtmCtPackages().stream().map(StoredCtPackage::id).toList());
        // no CT at all: one anonymous empty package, as on the SDTM and ADaM paths
        StandardsMetadata.Binding none = bind(List.of(), List.of());
        assertEquals(1, none.ctPackages().size());
        assertNull(none.ctPackages().get(0).id());
        assertTrue(none.sdtmCtPackages().isEmpty());
    }


    @Test
    void aCdashVersionTheStoreLacksBindsNothing()
    {
        assertTrue(StandardsMetadata
                .bind(store, StandardsRequest.cdash("cdashig", "1-1-1", List.of(), List.of()))
                .isEmpty());
        assertTrue(StandardsMetadata
                .bind(store, StandardsRequest.cdash("cdashig", "2-1", List.of(), List.of()))
                .isPresent(), "any stored cdashig/<v> binds (CE-D13)");
    }


    @Test
    void aNonCdashKeyNeverBindsAsCdash()
    {
        // E9 T2 review L5 — the twin of bindSdtm's C-3b refusal: a CDASH request naming a stored
        // SDTM IG must not serve that IG in the CDASH slot
        assertTrue(store.product(MetadataStoreFixtures.IG_KEY).isPresent(),
                "premise: the store holds " + MetadataStoreFixtures.IG_KEY);
        assertTrue(StandardsMetadata
                .bind(store, StandardsRequest.cdash("sdtmig", "3-4", List.of(), List.of()))
                .isEmpty(), "an SDTM IG is never bound as a CDASH IG");
    }
}
