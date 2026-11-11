package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreFixtures;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredDomain;
import net.cumba.cdisc.metadata.store.StoredField;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code PLAN-engine-tig-standard-runs} P1 (rows X-1 … X-3) — each TIG leg binds through its own
 * family's binding, from its own product {@code standards/tig/<v>/<leg>} (TX-D4): the SDTM and SEND
 * legs as SDTM-family products (the SEND leg exactly as a SENDIG does), the CDASH leg in the CDASH
 * mode of the view, the ADaM leg as an ADaM product. The leg-qualified version {@code <v>/<leg>} is
 * the one the engine hands every TIG provider (TX-D5), and it is the store key's tail.
 *
 * <p>
 * Before P1 the SEND leg was refused by the SDTM binding (C-3b: {@code sdtmLoaderOf} mapped only
 * the {@code sdtm} leg) and the CDASH leg by the CDASH binding (only
 * {@code standards/cdashig/<v>}), so a TIG run on either leg was not served. The refusals that must
 * survive — no leg is ever served in another family's slot — are the planted controls at the end.
 * </p>
 *
 * <p>
 * Over a synthetic store: each leg product carries a dataset or domain no other product holds
 * ({@code IN} on the SDTM leg, {@code GT} on the SEND leg, {@code EM} on the CDASH leg — datasets
 * the TIG legs publish and the family IGs do not), so a bound view proves it reads the leg's own
 * product.
 * </p>
 */
class StandardsMetadataTigLegTest
{

    private static final String SDTM_LEG = "standards/tig/1-0/sdtm";

    private static final String SEND_LEG = "standards/tig/1-0/send";

    private static final String CDASH_LEG = "standards/tig/1-0/cdash";

    private static final String ADAM_LEG = "standards/tig/1-0/adam";

    @TempDir
    Path temp;

    private MetadataStore store;

    @BeforeEach
    void openStore() throws IOException
    {
        Path file = temp.resolve("store.zip");
        MetadataStoreFixtures.populatedWriterWithCdash().addProduct(sdtmShaped(SDTM_LEG, "IN"))
                .addProduct(sdtmShaped(SEND_LEG, "GT")).addProduct(cdashShaped(CDASH_LEG, "EM"))
                .addProduct(adamShaped(ADAM_LEG)).write(file);
        store = MetadataStore.open(file);
    }


    @AfterEach
    void closeStore() throws IOException
    {
        store.close();
    }


    /**
     * An SDTM-shaped leg product: DM plus the leg-only dataset {@code aOwnDataset}; its model link
     * names the fixture's SDTM model, as both real SDTM-family legs name {@code /mdr/sdtm/2-1}.
     */
    private static StoredProduct sdtmShaped(String aKey, String aOwnDataset)
    {
        StoredVariable studyid = StoredVariable.builder().name("STUDYID").ordinal("1").core("Req")
                .build();
        StoredVariable usubjid = StoredVariable.builder().name("USUBJID").ordinal("2").core("Req")
                .build();
        return StoredProduct.builder().key(aKey).name(aKey).version("1-0")
                .modelHref("/mdr/sdtm/2-0")
                .classes(
                        List.of(new StoredClass("SpecialPurpose", "Special-Purpose", "1", List.of(),
                                List.of(new StoredDataset("DM", "Demographics", "1", null,
                                        List.of(studyid), null, null),
                                        new StoredDataset(aOwnDataset, aOwnDataset, "2", null,
                                                List.of(studyid, usubjid), null, null)),
                                null, List.of(), List.of(), List.of())))
                .build();
    }


    /**
     * A CDASH-shaped leg product: one domain {@code aOwnDomain} with two fields; its model link
     * names the CDASH model, which must never be served as the SDTM model.
     */
    private static StoredProduct cdashShaped(String aKey, String aOwnDomain)
    {
        StoredField studyid = StoredField.builder().name("STUDYID").label("Study Identifier")
                .ordinal("1").core("HR").simpleDatatype("Char").build();
        StoredField subjid = StoredField.builder().name("SUBJID").label("Subject Identifier")
                .ordinal("2").core("HR").simpleDatatype("Char").build();
        StoredDomain own = new StoredDomain(aOwnDomain, aOwnDomain, "1", null,
                List.of(subjid, studyid));
        return StoredProduct.builder().key(aKey).name("CDASH for TIG v1.0").version("1-0")
                .modelHref("/mdr/cdash/1-2")
                .classes(List.of(new StoredClass("Special-Purpose", "Special-Purpose", "1",
                        List.of(), List.of(), null, List.of(own), List.of(), List.of())))
                .build();
    }


    /** An ADaM-shaped leg product: one ADSL structure. */
    private static StoredProduct adamShaped(String aKey)
    {
        StoredVariable usubjid = StoredVariable.builder().name("USUBJID").ordinal("1").core("Req")
                .simpleDatatype("Char").build();
        return StoredProduct.builder().key(aKey).name("ADaM for TIG v1.0").version("1-0")
                .dataStructures(List.of(new StoredDataStructure("ADSL",
                        "Subject-Level Analysis Dataset", "1", "SUBJECT LEVEL ANALYSIS DATASET",
                        "ADSL SUBCLASS", List.of(new StoredVariableSet("Identifier",
                                "Identifier Variables", "1", List.of(usubjid), null)),
                        null)))
                .build();
    }


    private StoreStandardsView bindSdtm(String aStandard, String aVersion)
    {
        return StandardsMetadata.bind(store, StandardsRequest.sdtm(aStandard, aVersion, List.of()))
                .orElseThrow(() -> new AssertionError(
                        aStandard + " " + aVersion + " must bind as an SDTM-family product"))
                .view();
    }


    private StoreStandardsView bindCdash(String aStandard, String aVersion)
    {
        return StandardsMetadata
                .bind(store, StandardsRequest.cdash(aStandard, aVersion, List.of(), List.of()))
                .orElseThrow(() -> new AssertionError(
                        aStandard + " " + aVersion + " must bind as a CDASH product"))
                .view();
    }


    private boolean bindsAsSdtm(String aStandard, String aVersion)
    {
        return StandardsMetadata.bind(store, StandardsRequest.sdtm(aStandard, aVersion, List.of()))
                .isPresent();
    }


    private boolean bindsAsCdash(String aStandard, String aVersion)
    {
        return StandardsMetadata
                .bind(store, StandardsRequest.cdash(aStandard, aVersion, List.of(), List.of()))
                .isPresent();
    }


    @Test
    void theSdtmLegBindsAsAnSdtmFamilyProductFromItsOwnProduct()
    {
        StoreStandardsView view = bindSdtm("tig", "1-0/sdtm");
        assertNotNull(view.sdtmProduct());
        assertEquals(SDTM_LEG, view.sdtmProduct().key());
        assertTrue(view.igDefinesDomain("IN"), "IN is the SDTM leg's own dataset");
        assertFalse(view.igDefinesDomain("GT"), "GT belongs to the SEND leg only");
        assertNotNull(view.sdtmModelProduct(), "the leg's model link binds the SDTM model");
        assertEquals(MetadataStoreFixtures.MODEL_KEY, view.sdtmModelProduct().key());
        assertEquals("tig", view.standard());
        assertEquals("1-0/sdtm", view.version());
    }


    @Test
    void theSendLegBindsAsAnSdtmFamilyProductFromItsOwnProduct()
    {
        // red before P1: sdtmLoaderOf mapped only the sdtm leg, so C-3b refused tig/1-0/send
        StoreStandardsView view = bindSdtm("tig", "1-0/send");
        assertNotNull(view.sdtmProduct());
        assertEquals(SEND_LEG, view.sdtmProduct().key());
        assertTrue(view.igDefinesDomain("GT"), "GT is the SEND leg's own dataset");
        assertFalse(view.igDefinesDomain("IN"), "IN belongs to the SDTM leg only");
        // the SEND leg is its own product, never a base-IG composition over a SENDIG
        assertFalse(view.igDefinesDomain("LB"));
        assertNotNull(view.sdtmModelProduct(), "the leg's model link binds the SDTM model");
        assertEquals("tig", view.standard());
        assertEquals("1-0/send", view.version());
        assertFalse(view.hasCdashProduct());
    }


    @Test
    void aDottedLegVersionReachesTheSameProduct()
    {
        // the engine may hand the run's dotted version; the key takes the dash form
        assertEquals(SEND_LEG, bindSdtm("tig", "1.0/send").sdtmProduct().key());
        assertEquals(CDASH_LEG, bindCdash("tig", "1.0/cdash").cdashProduct().key());
    }


    @Test
    void theCdashLegBindsInTheCdashSlotFromItsOwnProduct()
    {
        // red before P1: the CDASH binding accepted only standards/cdashig/<v>
        StoreStandardsView view = bindCdash("tig", "1-0/cdash");
        assertTrue(view.hasCdashProduct());
        assertEquals(CDASH_LEG, view.cdashProduct().key());
        assertTrue(view.cdashDomain("EM").isPresent(), "EM is the CDASH leg's own domain");
        assertEquals(List.of("STUDYID", "SUBJID"), view.cdashDomain("EM").orElseThrow().fields()
                .stream().map(StoredField::name).toList(), "fields in ordinal order");
        assertFalse(view.cdashDomain("AE").isPresent(), "AE belongs to the CDASHIG fixture only");
        // the CDASH mode: no SDTM IG and never the CDASH model in the SDTM model slot
        assertFalse(view.hasSdtmProduct());
        assertNull(view.sdtmModelProduct());
        assertEquals("tig", view.standard());
        assertEquals("1-0/cdash", view.version());
    }


    @Test
    void theAdamLegBindsAsAnAdamProductFromItsLegQualifiedVersion()
    {
        // served before P1 too (the isTigAdamRun path); pinned here because TX-D5 makes the
        // leg-qualified version the fallback key: standards/tig/1-0/adam, never standards/tig/1-0
        StoreStandardsView view = StandardsMetadata
                .bind(store,
                        StandardsRequest.adam("tig", "1-0/adam", List.of(), List.of(), List.of()))
                .orElseThrow().view();
        assertTrue(view.hasAdamProducts());
        assertEquals(List.of(ADAM_LEG),
                view.adamProducts().stream().map(DeclaredAdamProduct::cacheKey).toList());
        assertFalse(view.hasSdtmProduct());
        assertFalse(view.hasCdashProduct());
    }

    // -- planted controls: no leg is served in another family's slot -----------------------------


    @Test
    void theSdtmBindingStillRefusesTheCdashAndAdamLegs()
    {
        assertTrue(store.product(CDASH_LEG).isPresent(), "a refusal, not a lookup miss");
        assertFalse(bindsAsSdtm("tig", "1-0/cdash"), "the CDASH leg is not SDTM-family");
        assertFalse(bindsAsSdtm("tig", "1-0/adam"), "the ADaM leg is not SDTM-family");
    }


    @Test
    void theCdashBindingRefusesEveryOtherLegAndEveryNonCdashProduct()
    {
        assertTrue(store.product(SDTM_LEG).isPresent(), "a refusal, not a lookup miss");
        assertFalse(bindsAsCdash("tig", "1-0/sdtm"), "the SDTM leg is not CDASH-family");
        assertFalse(bindsAsCdash("tig", "1-0/send"), "the SEND leg is not CDASH-family");
        assertFalse(bindsAsCdash("tig", "1-0/adam"), "the ADaM leg is not CDASH-family");
        assertFalse(bindsAsCdash("sdtmig", "3-4"), "an SDTM IG is not CDASH-family");
    }


    @Test
    void anUnknownLegBindsInNoSlot() throws IOException
    {
        Path file = temp.resolve("other-leg.zip");
        MetadataStoreFixtures.populatedWriter()
                .addProduct(sdtmShaped("standards/tig/1-0/other", "XX")).write(file);
        try (MetadataStore other = MetadataStore.open(file))
        {
            assertFalse(StandardsMetadata
                    .bind(other, StandardsRequest.sdtm("tig", "1-0/other", List.of())).isPresent(),
                    "an unknown leg is no SDTM-family product (fail closed)");
            assertFalse(StandardsMetadata
                    .bind(other, StandardsRequest.cdash("tig", "1-0/other", List.of(), List.of()))
                    .isPresent(), "an unknown leg is no CDASH product (fail closed)");
        }
    }
}
