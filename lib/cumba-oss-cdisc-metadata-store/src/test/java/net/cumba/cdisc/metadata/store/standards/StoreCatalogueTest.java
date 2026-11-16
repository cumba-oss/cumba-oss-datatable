package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.cumba.cdisc.metadata.store.MetadataProductKeys;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreWriter;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredCodelist;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredTerm;
import net.cumba.cdisc.metadata.store.StoredVariable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link StoreCatalogue}'s unbound questions over a store written per test: a standard's products
 * and versions, an IG's model, the CT binding of a Define-XML check (precedence, D-6, D-15) and the
 * labels a document names (D-10 – D-14, the base-IG view, the FA qualifier restriction).
 */
class StoreCatalogueTest
{

    private static final String IG = "standards/sdtmig/3-4";

    private static final String MD = "standards/sdtmig/md-1-1";

    private static final String SEND = "standards/sendig/3-1";

    private static final String AR = "standards/sendig/ar-1-0";

    private static final String DART = "standards/sendig/dart-1-2";

    private static final String MODEL = "models/sdtm/2-0";

    private static final String OLD = "sdtmct-2023-12-15";

    private static final String NEW = "sdtmct-2024-03-29";

    @TempDir
    Path tempDir;

    private static StoredVariable v(String aName, @Nullable String aLabel)
    {
        return StoredVariable.builder().name(aName).label(aLabel).core("Req")
                .codelistIds(List.of("C66731", "C66732")).description(aName + " notes").build();
    }


    private static StoredVariable restricted(String aName, String aLabel, String aRestriction)
    {
        return StoredVariable.builder().name(aName).label(aLabel).usageRestrictions(aRestriction)
                .build();
    }


    private static StoredClass cls(String aName, List<StoredVariable> aVars,
            List<StoredDataset> aDatasets)
    {
        return new StoredClass(aName, aName, "1", aVars, aDatasets, null, List.of(), List.of(),
                List.of());
    }


    private static StoredDataset ds(String aName, StoredVariable... aVars)
    {
        return new StoredDataset(aName, aName + " label", "1", null, List.of(aVars), null, null);
    }


    private static StoredTerm term(String aValue, @Nullable String aCode)
    {
        return new StoredTerm(aValue, aCode, aValue, null, null);
    }


    private MetadataStore store() throws IOException
    {
        StoredProduct ig = StoredProduct.builder().key(IG).version("3-4").modelHref("/mdr/sdtm/2-0")
                .classes(List.of(cls("Events", List.of(), List.of(ds("AE", v("AETERM", "Term"))))))
                .datasets(List.of(ds("TS", v("TSPARMCD", "Parameter")))).build();
        StoredProduct md = StoredProduct.builder().key(MD).version("1-1")
                .modelHref("/mdr/sdtm/sdtm-9-9").build();
        StoredProduct send = StoredProduct.builder().key(SEND).version("3-1")
                .classes(List.of(cls("Findings", List.of(), List.of(ds("LB", v("LBTEST", "Lab"))))))
                .build();
        // an AR product reads its base SENDIG 3.1 through the base-IG view; a DART 1.2 product
        // names SENDIG 3.1.1, which the store lacks: a recorded miss
        StoredProduct ar = StoredProduct.builder().key(AR).version("1-0")
                .classes(List.of(cls("Findings", List.of(), List.of(ds("BW", v("BWTEST", "W"))))))
                .build();
        StoredProduct dart = StoredProduct.builder().key(DART).version("1-2")
                .classes(List.of(cls("Findings", List.of(), List.of(ds("PP", v("PPTEST", "P"))))))
                .build();
        StoredProduct model = StoredProduct.builder().key(MODEL).version("2-0")
                .classes(List.of(
                        cls("Events",
                                List.of(v("--OCCUR", "Occurrence"),
                                        restricted("--METHOD", "Method", "EX domain only"),
                                        restricted("--EVDTYP", "Evaluation Type", "MH domain only"),
                                        v("--NOLABEL", null)),
                                List.of()),
                        cls("Interventions", List.of(v("--DOSE", "Dose")), List.of()),
                        cls(null, List.of(v("--NULLCLS", "x")), List.of()),
                        cls("Findings", List.of(v("--ORRES", "Result")), List.of())))
                .build();
        StoredCodelist sexOld = new StoredCodelist("SEX", "C66731", "Sex", "CDISC SDTM Sex", null,
                null, Boolean.FALSE, List.of(term("F", "C16576"), term("M", "C20197")));
        StoredCodelist nameless = new StoredCodelist("NAMELESS", "C90000", null, null, null, null,
                Boolean.TRUE, List.of(term("A", "C90001"), term("A", "C90002")));
        StoredCodelist sexNew = new StoredCodelist("SEX", "C66731", "Sex", "Sex Revised", null,
                null, Boolean.FALSE,
                List.of(term("F", "C16576"), term("M", "C20197"), term("U", "C17998")));
        StoredCodelist renamed = new StoredCodelist("SEX2", "C66731", "Sex Other", "Sex Other",
                null, null, Boolean.FALSE, List.of(term("X", "C1")));
        StoredCodelist noExt = new StoredCodelist("NOEXT", "C91000", "No Extensible", "x", null,
                null, null, List.of(term("Q", "C91001")));
        StoredCodelist noCode = new StoredCodelist("NOCODE", null, "No Code", "x", null, null,
                Boolean.TRUE, List.of(term("Q", "C91001")));
        StoredCodelist unit = new StoredCodelist("UNIT", "C71620", "Unit", "Unit", null, null,
                Boolean.TRUE, List.of(term("mg", "C28253"), term("nocode", null),
                        new StoredTerm(null, "C1234", "no value", null, null)));
        Path file = tempDir.resolve("store.zip");
        new MetadataStoreWriter().addProduct(ig).addProduct(md).addProduct(send).addProduct(ar)
                .addProduct(dart).addProduct(model)
                .addCtPackage(new StoredCtPackage(OLD, List.of(sexOld, nameless)))
                .addCtPackage(
                        new StoredCtPackage(NEW, List.of(sexNew, renamed, noExt, noCode, unit)))
                .productCatalogue(List.of(IG, MD, SEND, AR, "standards/sdtmig/3-4/extra", MODEL,
                        "standards/adam/adamig-1-3", "standards/sendig/dart-1-1"))
                .publishedCtPackages(List.of(OLD, NEW)).write(file);
        return MetadataStore.open(file);
    }


    @Test
    void aStandardsProductsAndVersionsFollowItsFamilyAndVariant() throws IOException
    {
        try (MetadataStore store = store())
        {
            StoreCatalogue catalogue = new StoreCatalogue(store);
            assertEquals(List.of(IG), catalogue.products("SDTM-IG"));
            assertEquals(List.of("3.4"), catalogue.publishedStandardVersions("sdtmig"));
            assertEquals(List.of(MD), catalogue.products("SDTMIG-MD"));
            assertEquals(List.of("1.1"), catalogue.publishedStandardVersions("SDTMIG-MD"));
            assertEquals(List.of(AR), catalogue.products("SENDIG-AR"));
            assertEquals(List.of("3.1"), catalogue.publishedStandardVersions("SENDIG"));
            assertEquals(List.of(SEND), catalogue.products("SENDIG"));
            // PLAN-bugfix-store-open-held-products (SP-F3 (a)): the products are the held ones —
            // DART 1.2 is held but not catalogued, DART 1.1 catalogued but not held
            assertEquals(List.of(DART), catalogue.products("SENDIG-DART"),
                    "only what the store holds: dart-1-2 held, dart-1-1 only catalogued");
            assertEquals(List.of("1.1"), catalogue.publishedStandardVersions("SENDIG-DART"),
                    "the published versions stay the catalogue's (D-13, HO-D3)");
            // D-10: outside the two families nothing is served
            assertEquals(List.of(), catalogue.products("ADaMIG"));
            assertEquals(List.of(), catalogue.publishedStandardVersions("ADaMIG"));
            assertEquals(8, catalogue.productCatalogue().size());
            assertEquals(List.of(OLD, NEW), catalogue.publishedCtPackages());
        }
    }


    @Test
    void anIgsModelIsTheOneDerivationOfItsLink() throws IOException
    {
        assertEquals(Optional.of(MODEL), MetadataProductKeys.modelKeyOf("/mdr/sdtm/2-0"));
        assertEquals(Optional.of(MODEL), MetadataProductKeys.modelKeyOf("/mdr/sdtm/sdtm-2-0"));
        assertEquals(Optional.of(MODEL), MetadataProductKeys.modelKeyOf("/mdr/sdtm/2.0"));
        assertEquals(Optional.of(MODEL), MetadataProductKeys.modelKeyOf("/mdr/sdtm/2-0/"));
        assertEquals(Optional.empty(), MetadataProductKeys.modelKeyOf("/mdr/sdtm"));
        // a foreign href derives no key (the retired StoreLibraryProvider.modelProduct required
        // the /mdr/ prefix): no garbage miss key from a link of another shape
        assertEquals(Optional.empty(), MetadataProductKeys.modelKeyOf("/foo/sdtm/2-0"));
        assertEquals(Optional.empty(), MetadataProductKeys.modelKeyOf("mdr/sdtm/2-0/x"));
        assertEquals(Optional.empty(), MetadataProductKeys.modelKeyOf("x/mdr/sdtm/2-0"));
        assertEquals(Optional.empty(), MetadataProductKeys.modelKeyOf(""));
        assertEquals(Optional.empty(), MetadataProductKeys.modelKeyOf(null));
        try (MetadataStore store = store())
        {
            StoreCatalogue catalogue = new StoreCatalogue(store);
            assertEquals(MODEL,
                    catalogue.modelOf(store.product(IG).orElseThrow()).orElseThrow().key());
            // a model the store lacks, and an IG that names none
            assertEquals(Optional.empty(), catalogue.modelOf(store.product(MD).orElseThrow()));
            assertEquals(Optional.empty(), catalogue.modelOf(store.product(SEND).orElseThrow()));
        }
    }


    @Test
    void theCtBindingMergesInPrecedenceOrderFirstWinsPerCodelist() throws IOException
    {
        try (MetadataStore store = store())
        {
            CtBinding binding = new StoreCatalogue(store).ctBinding(List.of(OLD, NEW));
            assertEquals(List.of(OLD, NEW), binding.packageIds());
            CtBinding.Codelist sex = binding.byCCode("C66731").orElseThrow();
            assertEquals(Map.of("F", "C16576", "M", "C20197"), sex.terms(), "OLD wins the c-code");
            assertFalse(sex.extensible());
            assertEquals("CDISC SDTM Sex", sex.preferredTerm());
            assertSame(sex, binding.byName("Sex").orElseThrow());
            // a c-code loser whose name is still free is reachable by its name only
            assertEquals(Map.of("X", "C1"), binding.byName("Sex Other").orElseThrow().terms());
            assertSame(sex, binding.byCCode("C66731").orElseThrow());
            // D-15: a nameless codelist stays reachable by c-code; the first term of a value wins
            assertEquals(Map.of("A", "C90001"), binding.byCCode("C90000").orElseThrow().terms());
            assertNull(binding.byCCode("C90000").orElseThrow().preferredTerm());
            // D-6: unpublished extensibility or c-code is unknown to CT; unpublished terms drop
            assertEquals(Optional.empty(), binding.byCCode("C91000"));
            assertEquals(Optional.empty(), binding.byName("No Code"));
            assertEquals(Map.of("mg", "C28253"), binding.byCCode("C71620").orElseThrow().terms());
            assertTrue(binding.byCCode("C71620").orElseThrow().extensible());
            assertEquals(3, binding.count());
            assertEquals(3, binding.codelists().size());
            assertTrue(binding.names().containsAll(Set.of("Sex", "Sex Other")),
                    binding.names().toString());
            // the reverse order: NEW wins
            CtBinding reverse = new StoreCatalogue(store).ctBinding(List.of(NEW, OLD));
            assertEquals("Sex Revised", reverse.byCCode("C66731").orElseThrow().preferredTerm());
            IllegalStateException gone = assertThrows(IllegalStateException.class,
                    () -> new StoreCatalogue(store).ctBinding(List.of("sdtmct-1999-01-01")));
            assertTrue(gone.getMessage().contains("sdtmct-1999-01-01"), gone.getMessage());
        }
    }


    @Test
    void theLabelsAnswerTheIgAndReportEachMissOnce() throws IOException
    {
        try (MetadataStore store = store())
        {
            List<String> missed = new ArrayList<>();
            StoreLabels labels = new StoreCatalogue(store).labels(missed::add);
            assertEquals(Optional.of("AE label"), labels.datasetLabel("SDTM-IG", "3.4", "AE"));
            assertEquals(Optional.of("TS label"), labels.datasetLabel("SDTMIG", "3.4", "TS"));
            assertEquals(Optional.empty(), labels.datasetLabel("SDTMIG", "3.4", "XX"));
            assertEquals(Optional.of("Term"),
                    labels.variableLabel("SDTMIG", "3.4", "AE", "AETERM"));
            assertEquals(Optional.empty(), labels.variableLabel("SDTMIG", "3.4", "AE", "AEXX"));
            assertEquals(Optional.empty(), labels.variableLabel("SDTMIG", "3.4", "XX", "AETERM"));
            assertEquals(List.of("C66731", "C66732"),
                    labels.variableCodelistCCodes("SDTMIG", "3.4", "AE", "AETERM"));
            assertEquals(List.of(), labels.variableCodelistCCodes("SDTMIG", "3.4", "AE", "AEXX"));
            assertEquals(Optional.of("Req"),
                    labels.variableCoreDesignation("SDTMIG", "3.4", "AE", "AETERM"));
            assertEquals(Optional.of("AETERM notes"),
                    labels.variableDescription("SDTMIG", "3.4", "AE", "AETERM"));
            // the FA qualifier: Events / Interventions roots only, restricted ones excluded (F8)
            assertEquals(Optional.of("Occurrence"),
                    labels.qualifierVariableLabel("SDTMIG", "3.4", "OCCUR"));
            assertEquals(Optional.empty(),
                    labels.qualifierVariableLabel("SDTMIG", "3.4", "METHOD"));
            assertEquals(Optional.empty(),
                    labels.qualifierVariableLabel("SDTMIG", "3.4", "EVDTYP"));
            assertEquals(Optional.of("Dose"),
                    labels.qualifierVariableLabel("SDTMIG", "3.4", "DOSE"));
            assertEquals(Optional.empty(), labels.qualifierVariableLabel("SDTMIG", "3.4", "ORRES"));
            assertEquals(Optional.empty(),
                    labels.qualifierVariableLabel("SDTMIG", "3.4", "NOLABEL"));
            assertEquals(Optional.empty(),
                    labels.qualifierVariableLabel("SDTMIG", "3.4", "NULLCLS"));
            assertEquals(List.of(), missed, "nothing missed yet");
            // D-14: a model the store lacks, an IG it lacks, the base of an AR product it lacks
            assertEquals(Optional.empty(), labels.qualifierVariableLabel("SDTMIG-MD", "1.1", "X"));
            assertEquals(Optional.empty(), labels.qualifierVariableLabel("SENDIG", "3.1", "X"));
            assertEquals(Optional.empty(), labels.datasetLabel("SDTMIG", "9.9", "AE"));
            assertEquals(Optional.of("BW label"), labels.datasetLabel("SENDIG-AR", "1.0", "BW"));
            assertEquals(Optional.of("LB label"), labels.datasetLabel("SENDIG-AR", "1.0", "LB"),
                    "the base-IG view: a SENDIG domain the AR product does not print");
            assertEquals(Optional.of("PP label"), labels.datasetLabel("SENDIG-DART", "1.2", "PP"));
            assertEquals(Optional.empty(), labels.datasetLabel("SDTMIG", "9.9", "DM"));
            // D-10: an ADaM standard answers empty and is no miss
            assertEquals(Optional.empty(), labels.datasetLabel("ADaMIG", "1.3", "ADSL"));
            assertEquals(
                    List.of("models/sdtm/9-9", "standards/sdtmig/9-9", "standards/sendig/3-1-1"),
                    missed);
        }
    }
}
