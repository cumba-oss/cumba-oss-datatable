package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.cumba.cdisc.metadata.store.LoggerCapture;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreWriter;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import net.cumba.cdisc.metadata.store.standards.Provenance.Tier;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The shims of the standards walks the main view test leaves out — the {@code AP--} additions on
 * algorithm B and on non-detectable domains, {@code SQAP--}, FINDINGS ABOUT on algorithm B, an
 * IG-only identifier — and the provenance log lines of the ADaM chain pooled across products.
 */
class StoreStandardsViewShimsTest
{

    private static StoredVariable v(String aName, String aOrdinal, @Nullable String aCore,
            String aRole)
    {
        return StoredVariable.builder().name(aName).ordinal(aOrdinal).core(aCore).role(aRole)
                .simpleDatatype("Char").build();
    }


    /** The main fixture IG plus an IG-side ASSOCIATED PERSONS class and an MH dataset. */
    private static StoredProduct igWithApAndMh()
    {
        StoredProduct base = StoreStandardsViewTest.ig(true);
        List<StoredClass> classes = new ArrayList<>();
        for (StoredClass published : base.classes())
        {
            StoredClass c = published;
            if ("Events".equals(c.name()))
            {
                List<StoredDataset> datasets = new ArrayList<>(c.datasets());
                datasets.add(new StoredDataset("MH", "Medical History", "2", null,
                        List.of(v("MHGRPID", "1", "Perm", "Identifier")), null, null));
                c = new StoredClass(c.name(), c.label(), c.ordinal(), c.classVariables(), datasets,
                        null, List.of(), List.of(), List.of());
            }
            classes.add(c);
        }
        classes.add(new StoredClass("Associated Persons", "Associated Persons", "9",
                List.of(v("STUDYID", "1", null, "Identifier"),
                        v("RSUBJID", "2", null, "Identifier"), v("APID", "3", null, "Identifier"),
                        v("USUBJID", "4", null, "Identifier")),
                List.of(), null, List.of(), List.of(), List.of()));
        return StoredProduct.builder().key(base.key()).version(base.version())
                .modelHref(base.modelHref()).classes(classes).build();
    }


    private static StoreStandardsView view()
    {
        return new StoreStandardsView("sdtmig", "3-4", igWithApAndMh(),
                StoreStandardsViewTest.model(), List.of(), null, null, null);
    }


    private static List<String> names(List<StandardVariable> aRows)
    {
        return aRows.stream().map(StandardVariable::name).toList();
    }


    private static @Nullable String none(String aDomain)
    {
        return aDomain.isEmpty() ? "EVENTS" : null;
    }


    @Test
    void anApDatasetGainsTheAssociatedPersonsIdentifiersOnBothAlgorithms()
    {
        List<StandardVariable> apae = view().standardVariables("APAE",
                StoreStandardsViewShimsTest::none);
        assertEquals(
                List.of("STUDYID", "DOMAIN", "APID", "AESEQ", "RSUBJID", "AETERM", "AESER", "AEACN",
                        "AEDTC", "AESTDTC"),
                names(apae),
                "SDTMIG-AP 1.0 §2.1.1: APID after DOMAIN, RSUBJID after the identifiers (SAP-F11)");
        assertEquals(Tier.AP_IDENTIFIERS, apae.get(2).provenance().tier());
        assertEquals(Tier.AP_IDENTIFIERS, apae.get(4).provenance().tier());
        assertEquals(Tier.IG_DATASET, apae.get(0).provenance().tier(),
                "the IG overrides the model's STUDYID");
        assertEquals(List.of("STUDYID", "APID", "RSUBJID", "AGE"),
                names(view().standardVariables("APDM", StoreStandardsViewShimsTest::none)),
                "a non-detectable IG domain without DOMAIN: APID after STUDYID, RSUBJID after the"
                        + " identifiers, then the IG's qualifiers");
        List<StandardVariable> apdm = view().modelVariables("APDM",
                StoreStandardsViewShimsTest::none);
        assertEquals(List.of("STUDYID", "APID", "RSUBJID", "AGE"), names(apdm));
        assertEquals(Tier.MODEL_DATASET, apdm.get(3).provenance().tier());
        assertEquals(Tier.AP_IDENTIFIERS, apdm.get(1).provenance().tier());
    }


    /**
     * The class's {@code APID} alone, after {@code RDOMAIN} in a structure without {@code USUBJID}
     * (the {@code sqapmh} example); the class's {@code RSUBJID} is no SUPPQUAL variable. With no
     * Model class the IG's is read (the base-class lookup).
     */
    @Test
    void anSqApSupplementGainsTheAssociatedPersonsApid()
    {
        assertEquals(new SdtmDomainCanonicalisation("SUPPQUAL", "SQAPAE", true),
                SdtmDomainCanonicalisation.of("SQAPAE"));
        assertEquals(new SdtmDomainCanonicalisation("SUPPQUAL", "SQAE", false),
                SdtmDomainCanonicalisation.of("SQAE"));
        List<StandardVariable> sqap = view().standardVariables("SQAPAE",
                StoreStandardsViewShimsTest::none);
        assertEquals(List.of("STUDYID", "RDOMAIN", "APID", "QNAM", "QVAL"), names(sqap));
        assertEquals(Tier.AP_IDENTIFIERS, sqap.get(2).provenance().tier());
        assertEquals(names(sqap),
                names(view().modelVariables("SQAPAE", StoreStandardsViewShimsTest::none)),
                "algorithm A shares the cascade");
    }


    @Test
    void findingsAboutOnAlgorithmBAndAnIgOnlyIdentifier()
    {
        List<StandardVariable> fa = view().standardVariables("FA",
                StoreStandardsViewShimsTest::none);
        assertEquals(List.of("STUDYID", "DOMAIN", "USUBJID", "FASEQ", "FATESTCD", "FATEST", "FAOBJ",
                "FAORRES", "FADTC"), names(fa));
        assertEquals(Tier.IG_DATASET, fa.get(6).provenance().tier(),
                "the IG's FAOBJ overrides in place");
        assertEquals(Tier.FINDINGS_ABOUT_MERGE, fa.get(5).provenance().tier());
        assertEquals(
                List.of("STUDYID", "DOMAIN", "USUBJID", "MHSEQ", "MHGRPID", "MHTERM", "MHEVDTYP",
                        "MHSER", "MHDTC"),
                names(view().standardVariables("MH", StoreStandardsViewShimsTest::none)),
                "an IG-only identifier joins the end of the identifiers");
    }


    @Test
    void theRowFilterHelpersReadTheServedKeys()
    {
        List<Map<String, String>> rows = List.of(Map.of("name", "A", "role", "Topic"),
                Map.of("name", "B", "core", "Req"));
        assertTrue(LibraryVariableAttributes.carriedByAny(rows, "core"));
        assertFalse(LibraryVariableAttributes.carriedByAny(rows, "codelist"));
        assertEquals(List.of("core", "name", "role"),
                List.copyOf(LibraryVariableAttributes.publishedKeys(rows)));
        assertEquals(Set.of(), LibraryVariableAttributes.publishedKeys(List.of()));
    }

    // ------------------------------------------------------------------
    // ADaM: the chain pooled across products, and its log lines
    // ------------------------------------------------------------------


    private static StoredDataStructure occds(String aName, @Nullable String aSubClass,
            StoredVariable... aVars)
    {
        return new StoredDataStructure(aName, aName, "1", AdamDataStructureDetector.OCCDS,
                aSubClass, List.of(new StoredVariableSet("S", "S", "1", List.of(aVars), null)),
                null);
    }


    private static DeclaredAdamProduct product(String aKey, StoredDataStructure... aStructures)
    {
        return new DeclaredAdamProduct(aKey,
                StoredProduct.builder().key(aKey).dataStructures(List.of(aStructures)).build());
    }


    private static StoreStandardsView adam(DeclaredAdamProduct... aProducts)
    {
        return new StoreStandardsView("adamig", "1-3", null, null, List.of(aProducts), null, null,
                null);
    }


    @Test
    void anEquallySpecificTieIsBrokenByDeclarationOrderAndLogged()
    {
        StoreStandardsView view = adam(
                product("standards/adam/adam-x-1-0",
                        occds("OC1", null, v("USUBJID", "1", "Req", "x"))),
                product("standards/adam/adam-y-1-0", occds("OC2", null,
                        v("USUBJID", "1", "Req", "x"), v("XTRT", "2", "Req", "x"))));
        try (LoggerCapture log = LoggerCapture.attach(StoreStandardsView.class.getName()))
        {
            assertEquals(List.of("USUBJID"),
                    view.requiredForStructure(AdamDataStructureDetector.OCCDS, List.of()));
            assertTrue(log.indexOfMessageContaining("by declaration order") >= 0,
                    log.messages().toString());
        }
    }


    @Test
    void equallySpecificStructuresOfOneProductAreUnionedAndLogged()
    {
        StoreStandardsView view = adam(
                product("standards/adam/adam-z-1-0", occds("OC3A", null, v("A", "1", "Req", "x")),
                        occds("OC3B", null, v("B", "1", "Req", "x"))));
        try (LoggerCapture log = LoggerCapture.attach(StoreStandardsView.class.getName()))
        {
            assertEquals(List.of("A", "B"),
                    view.requiredForStructure(AdamDataStructureDetector.OCCDS, List.of()));
            assertTrue(log.indexOfMessageContaining("unioned") >= 0, log.messages().toString());
        }
    }


    @Test
    void aTokenPublishedOnlyUnderOtherSubclassesIsAbsentNotEmpty()
    {
        StoreStandardsView view = adam(product("standards/adam/adam-ae-1-0",
                occds("AE", AdamSubclassDetector.ADVERSE_EVENT, v("AEDECOD", "1", "Req", "x"))));
        try (LoggerCapture log = LoggerCapture.attach(StoreStandardsView.class.getName()))
        {
            assertNull(view.requiredForStructure(AdamDataStructureDetector.OCCDS, List.of()));
            assertTrue(log.indexOfMessageContaining("only under subclasses") >= 0,
                    log.messages().toString());
        }
        assertEquals(List.of("AEDECOD"),
                view.requiredForStructure(AdamDataStructureDetector.OCCDS,
                        List.of("", " adverse event ", AdamSubclassDetector.ADVERSE_EVENT)),
                "blank and repeated subclass tokens are skipped, case-insensitively");
    }


    @Test
    void aChainDrawnFromTwoProductsNamesEveryContributor()
    {
        StoreStandardsView view = adam(
                product("standards/adam/adam-base-1-0",
                        occds("OCCDS", null, v("USUBJID", "1", "Req", "x"),
                                v("--SEQ", "2", "Cond", "x"))),
                product("standards/adam/adam-ae-1-0", occds("AE",
                        AdamSubclassDetector.ADVERSE_EVENT, v("--SEQ", "1", "Req", "x"))));
        try (LoggerCapture log = LoggerCapture.attach(StoreStandardsView.class.getName()))
        {
            assertEquals(List.of("--SEQ", "USUBJID"), view.requiredForStructure(
                    AdamDataStructureDetector.OCCDS, List.of(AdamSubclassDetector.ADVERSE_EVENT)));
            int at = log.indexOfMessageContaining("resolves across");
            assertTrue(at >= 0, log.messages().toString());
            assertTrue(
                    java.util.Arrays.toString(log.parametersOf(at))
                            .contains("AE@standards/adam/adam-ae-1-0"),
                    java.util.Arrays.toString(log.parametersOf(at)));
        }
    }

    // ------------------------------------------------------------------
    // The model link of a bound IG
    // ------------------------------------------------------------------


    @Test
    void theIgsModelLinkIsReadFromItsHref(@TempDir Path aDir) throws IOException
    {
        StoredProduct base = StoreStandardsViewTest.ig(true);
        Path file = aDir.resolve("store.zip");
        new MetadataStoreWriter().addProduct(StoreStandardsViewTest.model())
                .addProduct(StoredProduct.builder().key("standards/sdtmig/3-2").version("3-2")
                        .classes(base.classes()).build())
                .addProduct(StoredProduct.builder().key("standards/sdtmig/3-3").version("3-3")
                        .modelHref("/mdr/sdtm").classes(base.classes()).build())
                .addProduct(StoredProduct.builder().key("standards/sdtmig/3-1-3").version("3-1-3")
                        .modelHref("/mdr/sdtm/sdtm-2-0").classes(base.classes()).build())
                .addProduct(StoreStandardsViewTest.adamig()).publishedCtPackages(List.of())
                .productCatalogue(List.of()).write(file);
        try (MetadataStore store = MetadataStore.open(file))
        {
            assertNull(model(store, "3-2"), "no href, no model");
            assertNull(model(store, "3-3"), "an href without a version");
            assertEquals("models/sdtm/2-0", model(store, "3-1-3"),
                    "a version spelled with its standard");
            StandardsMetadata.Binding adam = StandardsMetadata
                    .bind(store,
                            StandardsRequest.adam("adamig", "1-3",
                                    List.of("standards/adam/adamig-1-3"), List.of(), List.of()))
                    .orElseThrow();
            assertEquals(1, adam.ctPackages().size(), "no ADaM CT: one anonymous empty package");
            assertNull(adam.ctPackages().get(0).id());
        }
    }


    private static @Nullable String model(MetadataStore aStore, String aVersion)
    {
        StoredProduct model = StandardsMetadata
                .bind(aStore, StandardsRequest.sdtm("sdtmig", aVersion, List.of())).orElseThrow()
                .view().sdtmModelProduct();
        return model == null ? null : model.key();
    }
}
