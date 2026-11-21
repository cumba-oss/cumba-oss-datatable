package net.cumba.cdisc.metadata.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * {@link BaseIgView#compose} over two small products shaped like the real ones: an AR-like IG
 * (datasets 1–4; class 7 is Trial Design, no Relationship class) and a SENDIG-like base (datasets
 * 1–7; class 7 is Relationship) — the ordinal collision of {@code B-GRAIN}.
 */
class BaseIgViewTest
{

    private static final String IG_KEY = "standards/sendig/ar-1-0";

    private static final String BASE_KEY = "standards/sendig/3-1";

    @Test
    void addsEveryBaseDatasetTheIgLacksIncludingSuppqualInBaseOrder()
    {
        BaseIgView.Composition view = BaseIgView.compose(arLikeIg(), baseLike());

        // DM is the IG's own; every other base dataset comes in, SUPPQUAL included (B-SUPP).
        assertEquals(List.of("CO", "EX", "LB", "TS", "RELREC", "SUPPQUAL"), view.addedDatasets());
        assertEquals(BASE_KEY, view.baseKey());
        assertEquals(List.of("DM", "CO", "CM", "EX", "MB", "LB", "AC", "TS", "RELREC", "SUPPQUAL"),
                datasetNames(view.product()));
    }


    @Test
    void aDomainTheIgPrintsKeepsTheIgsOwnSpecification()
    {
        StoredProduct ig = arLikeIg();
        BaseIgView.Composition view = BaseIgView.compose(ig, baseLike());

        // B-GRAIN: domain-level precedence, never a per-variable merge.
        assertSame(dataset(ig, "DM"), dataset(view.product(), "DM"));
        assertEquals(List.of("STUDYID", "ARDMVAR"), dataset(view.product(), "DM").variables()
                .stream().map(StoredVariable::name).toList());
    }


    @Test
    void addedDatasetsCarryTheBaseContentUnderRenumberedOrdinals()
    {
        BaseIgView.Composition view = BaseIgView.compose(arLikeIg(), baseLike());

        StoredDataset lb = dataset(view.product(), "LB");
        StoredDataset baseLb = dataset(baseLike(), "LB");
        assertEquals(baseLb.label(), lb.label());
        assertEquals(baseLb.variables(), lb.variables());
        assertEquals(baseLb.datasetStructure(), lb.datasetStructure());
        // The IG's datasets are 1-4; the six added ones follow in base order.
        assertEquals(
                Map.of("CO", "5", "EX", "6", "LB", "7", "TS", "8", "RELREC", "9", "SUPPQUAL", "10"),
                addedOrdinals(view));
    }


    @Test
    void ordinalsAreUniqueAcrossTheComposedProduct()
    {
        StoredProduct product = BaseIgView.compose(arLikeIg(), baseLike()).product();

        List<String> datasetOrdinals = new ArrayList<>();
        List<String> classOrdinals = new ArrayList<>();
        for (StoredClass klass : product.classes())
        {
            classOrdinals.add(klass.ordinal());
            for (StoredDataset ds : klass.datasets())
            {
                datasetOrdinals.add(ds.ordinal());
            }
        }
        assertEquals(datasetOrdinals.size(), new HashSet<>(datasetOrdinals).size(),
                "dataset ordinals " + datasetOrdinals);
        assertEquals(classOrdinals.size(), new HashSet<>(classOrdinals).size(),
                "class ordinals " + classOrdinals);
    }


    @Test
    void datasetsJoinTheIgClassOfTheSameNameAndAMissingClassIsAddedAfterTheIgs()
    {
        StoredProduct product = BaseIgView.compose(arLikeIg(), baseLike()).product();

        assertEquals(List.of("DM", "CO"), datasetsOf(product, "Special-Purpose"));
        assertEquals(List.of("AC", "TS"), datasetsOf(product, "Trial Design"));
        assertEquals(List.of("CM", "EX"), datasetsOf(product, "Interventions"));
        // AR has no Relationship class: it is added, numbered after the IG's highest class (7).
        StoredClass relationship = product.classes().get(product.classes().size() - 1);
        assertEquals("Relationship", relationship.name());
        assertEquals("8", relationship.ordinal());
        assertEquals(List.of("RELREC", "SUPPQUAL"),
                relationship.datasets().stream().map(StoredDataset::name).toList());
        // The IG's own classes keep their ordinals.
        assertEquals("7", classNamed(product, "Trial Design").ordinal());
    }


    @Test
    void theComposedProductKeepsTheIgsIdentityAndModel()
    {
        StoredProduct ig = arLikeIg();
        StoredProduct product = BaseIgView.compose(ig, baseLike()).product();

        assertEquals(ig.key(), product.key());
        assertEquals(ig.name(), product.name());
        assertEquals(ig.version(), product.version());
        assertEquals(ig.modelHref(), product.modelHref());
    }


    @Test
    void aBaseThatAddsNothingLeavesTheIgUntouched()
    {
        StoredProduct ig = arLikeIg();
        StoredProduct base = product(BASE_KEY, "/mdr/sdtm/1-5",
                List.of(klass("Special-Purpose", "2", dataset("DM", "1", "STUDYID"))));

        BaseIgView.Composition view = BaseIgView.compose(ig, base);

        assertSame(ig, view.product());
        assertTrue(view.addedDatasets().isEmpty());
    }


    @Test
    void scopeIsTheFourProductsEachWithTheBaseItsDocumentNames()
    {
        // B-SCOPE + B-BASE (owner 2026-10-15): AR 1.0 and DART 1.1 name SENDIG v3.1, DART 1.2
        // names SENDIG v3.1.1, and so does GENETOX 1.0 (SENDIG-Genetox §1.3) — the fourth entry,
        // zero behaviour on today's store (PLAN-engine-gap-genetox-base-ig-view CGX-D1).
        assertEquals(Map.of("standards/sendig/ar-1-0", "standards/sendig/3-1",
                "standards/sendig/dart-1-1", "standards/sendig/3-1", "standards/sendig/dart-1-2",
                "standards/sendig/3-1-1", "standards/sendig/genetox-1-0", "standards/sendig/3-1-1"),
                BaseIgView.BASE_IG);
        assertEquals("standards/sendig/3-1-1",
                BaseIgView.baseKeyFor("standards/sendig/genetox-1-0"));
        assertNull(BaseIgView.baseKeyFor("standards/sendig/3-1"));
        assertNull(BaseIgView.baseKeyFor("standards/sendig/3-1-1"));
        assertNull(BaseIgView.baseKeyFor("standards/sdtmig/3-4"));
        assertNull(BaseIgView.baseKeyFor(null));
    }


    /**
     * CGX-D1 / CGX-D3: the GENETOX 1.0 product carries every base dataset itself (measured on the
     * real store, CGX-M0: SENDIG 3.1.1's 30 plus {@code GV}), so its composition adds nothing and
     * is the IG itself — the same object, not an equal copy.
     */
    @Test
    void aGenetoxShapedIgCarryingEveryBaseDatasetComposesToItself()
    {
        StoredProduct base = product("standards/sendig/3-1-1", "/mdr/sdtm/1-5",
                baseLike().classes());
        StoredProduct genetox = product("standards/sendig/genetox-1-0", "/mdr/sdtm/1-5", List.of(
                klass("Special-Purpose", "2", dataset("DM", "1", "STUDYID"),
                        dataset("CO", "2", "COVAL")),
                klass("Interventions", "3", dataset("EX", "3", "EXTRT")),
                klass("Findings", "5", dataset("LB", "4", "LBTESTCD", "LBORRES"),
                        dataset("GV", "5", "GVTESTCD")),
                klass("Trial Design", "6", dataset("TS", "6", "TSPARMCD")), klass("Relationship",
                        "7", dataset("RELREC", "7", "RELID"), dataset("SUPPQUAL", "8", "QNAM"))));

        BaseIgView.Composition view = BaseIgView.compose(genetox, base);

        assertSame(genetox, view.product());
        assertEquals(List.of(), view.addedDatasets());
        assertEquals("standards/sendig/3-1-1", view.baseKey());
    }


    /**
     * STORE-AP3: the SDTMIG versions whose model has the Associated Persons class (SDTM 1.4 and
     * later; SDTMIG-AP 1.0 "corresponding to version 1.4") read SDTMIG-AP 1.0's datasets; no other
     * product does, and no SENDIG.
     */
    @Test
    void theAssociatedPersonsScopeIsSdtmig32To34()
    {
        assertEquals(Map.of("standards/sdtmig/3-2", "standards/sdtmig/ap-1-0",
                "standards/sdtmig/3-3", "standards/sdtmig/ap-1-0", "standards/sdtmig/3-4",
                "standards/sdtmig/ap-1-0"), BaseIgView.ASSOCIATED_PERSONS_IG);
        assertNull(BaseIgView.associatedPersonsKeyFor("standards/sdtmig/3-1-3"));
        assertNull(BaseIgView.associatedPersonsKeyFor("standards/sdtmig/ap-1-0"));
        assertNull(BaseIgView.associatedPersonsKeyFor("standards/sendig/3-1"));
        assertNull(BaseIgView.associatedPersonsKeyFor(null));
        assertNull(BaseIgView.baseKeyFor("standards/sdtmig/ap-1-0"));
    }


    /**
     * SDTMIG-AP 1.0's APDM joins the IG's Special-Purpose class (§3.3.1, "Associated Persons
     * Special Purpose Domains") and APRELSUB its Relationship class (§4.1.1) — not the library
     * product's one Associated Persons class, which would have taken APDM out of every rule scoped
     * to the Special-Purpose class.
     */
    @Test
    void theAssociatedPersonsDatasetsJoinTheClassesTheGuidePutsThemIn()
    {
        StoredProduct ig = product("standards/sdtmig/3-4", "/mdr/sdtm/2-0",
                List.of(klass("Special-Purpose", "6", dataset("DM", "1", "STUDYID", "USUBJID")),
                        klass("Events", "3", dataset("AE", "2", "AETERM")),
                        klass("Relationship", "9", dataset("RELSUB", "3", "RSUBJID"))));
        BaseIgView.Composition view = BaseIgView.composeAssociatedPersons(ig, apLike());

        assertEquals(List.of("APDM", "APRELSUB"), view.addedDatasets());
        assertEquals("standards/sdtmig/ap-1-0", view.baseKey());
        assertEquals(List.of("DM", "APDM"), datasetsOf(view.product(), "Special-Purpose"));
        assertEquals(List.of("RELSUB", "APRELSUB"), datasetsOf(view.product(), "Relationship"));
        assertEquals(List.of("Special-Purpose", "Events", "Relationship"),
                view.product().classes().stream().map(StoredClass::name).toList(),
                "no Associated Persons class");
        assertEquals(Map.of("APDM", "4", "APRELSUB", "5"), addedOrdinals(view));
        assertEquals(dataset(apLike(), "APDM").variables(),
                dataset(view.product(), "APDM").variables(), "the guide's definition, whole");
        assertEquals(ig.key(), view.product().key());
        assertEquals(ig.modelHref(), view.product().modelHref());
    }


    /** An IG without a Relationship class gets one, after its own classes (as compose does). */
    @Test
    void anAssociatedPersonsClassTheIgLacksIsAddedAfterItsClasses()
    {
        StoredProduct ig = product("standards/sdtmig/3-2", "/mdr/sdtm/1-4",
                List.of(klass("Special-Purpose", "6", dataset("DM", "1", "STUDYID"))));
        StoredProduct product = BaseIgView.composeAssociatedPersons(ig, apLike()).product();

        assertEquals(List.of("Special-Purpose", "Relationship"),
                product.classes().stream().map(StoredClass::name).toList());
        assertEquals("7", classNamed(product, "Relationship").ordinal());
        assertEquals(List.of("DM", "APDM"), datasetsOf(product, "Special-Purpose"));
    }


    /** A dataset the run's IG already prints keeps the IG's own definition. */
    @Test
    void anAssociatedPersonsDatasetTheIgPrintsKeepsTheIgs()
    {
        StoredProduct ig = product("standards/sdtmig/3-4", "/mdr/sdtm/2-0",
                List.of(klass("Special-Purpose", "6", dataset("APDM", "1", "STUDYID", "OWN")),
                        klass("Relationship", "9", dataset("APRELSUB", "2", "STUDYID"))));
        BaseIgView.Composition view = BaseIgView.composeAssociatedPersons(ig, apLike());

        assertSame(ig, view.product());
        assertTrue(view.addedDatasets().isEmpty());
    }


    /**
     * {@link BaseIgView#productOf} composes the stored SDTMIG with the Associated Persons guide the
     * store holds; without the guide the IG is answered as stored, and a key the store lacks is
     * empty.
     */
    @Test
    void productOfComposesAStoredIgWithTheAssociatedPersonsGuideTheStoreHolds(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path aDir)
        throws java.io.IOException
    {
        StoredProduct ig = product("standards/sdtmig/3-4", "/mdr/sdtm/2-0",
                List.of(klass("Special-Purpose", "6", dataset("DM", "1", "STUDYID")),
                        klass("Relationship", "9", dataset("RELSUB", "2", "RSUBJID"))));
        java.nio.file.Path withGuide = aDir.resolve("with-guide.zip");
        new MetadataStoreWriter().addProduct(ig).addProduct(apLike()).publishedCtPackages(List.of())
                .productCatalogue(List.of()).write(withGuide);
        java.nio.file.Path without = aDir.resolve("without.zip");
        new MetadataStoreWriter().addProduct(ig).publishedCtPackages(List.of())
                .productCatalogue(List.of()).write(without);

        try (MetadataStore store = MetadataStore.open(withGuide))
        {
            StoredProduct composed = BaseIgView.productOf(store, "standards/sdtmig/3-4")
                    .orElseThrow();
            assertEquals(List.of("DM", "APDM"), datasetsOf(composed, "Special-Purpose"));
            assertEquals(List.of("RELSUB", "APRELSUB"), datasetsOf(composed, "Relationship"));
            assertTrue(BaseIgView.productOf(store, "standards/sdtmig/3-3").isEmpty());
        }
        try (MetadataStore store = MetadataStore.open(without))
        {
            assertEquals(List.of("DM", "RELSUB"), datasetNames(
                    BaseIgView.productOf(store, "standards/sdtmig/3-4").orElseThrow()));
        }
    }


    /**
     * The SDTMIG-AP 1.0 library product's shape: one Associated Persons class holding APDM and
     * APRELSUB, plus a dataset the class map does not name (it keeps its own class).
     */
    static StoredProduct apLike()
    {
        return product("standards/sdtmig/ap-1-0", "/mdr/sdtm/1-4",
                List.of(klass("Associated Persons", "1",
                        dataset("APDM", "1", "STUDYID", "DOMAIN", "APID", "RSUBJID", "SREL"),
                        dataset("APRELSUB", "2", "STUDYID", "APID", "RSUBJID", "SREL"))));
    }


    /**
     * Two guide classes the IG lacks are added in the guide's class order (its ordinals), not in
     * the order the guide lists them.
     */
    @Test
    void guideClassesTheIgLacksAreAddedInTheGuidesClassOrder()
    {
        StoredProduct ap = product("standards/sdtmig/ap-1-0", "/mdr/sdtm/1-4",
                List.of(klass("Zeta", "2", dataset("APXX", "1", "APID")),
                        klass("Alpha", "1", dataset("APYY", "2", "APID"))));
        StoredProduct ig = product("standards/sdtmig/3-4", "/mdr/sdtm/2-0",
                List.of(klass("Special-Purpose", "6", dataset("DM", "1", "STUDYID"))));
        StoredProduct product = BaseIgView.composeAssociatedPersons(ig, ap).product();

        assertEquals(List.of("Special-Purpose", "Alpha", "Zeta"),
                product.classes().stream().map(StoredClass::name).toList());
    }


    @Test
    void aDatasetTheClassMapDoesNotNameKeepsItsLibraryClass()
    {
        StoredProduct ap = product("standards/sdtmig/ap-1-0", "/mdr/sdtm/1-4",
                List.of(klass("Associated Persons", "1", dataset("APXX", "1", "APID"))));
        StoredProduct ig = product("standards/sdtmig/3-4", "/mdr/sdtm/2-0",
                List.of(klass("Special-Purpose", "6", dataset("DM", "1", "STUDYID"))));
        StoredProduct product = BaseIgView.composeAssociatedPersons(ig, ap).product();

        assertEquals(List.of("APXX"), datasetsOf(product, "Associated Persons"));
        assertEquals("7", classNamed(product, "Associated Persons").ordinal());
    }


    /**
     * CJ-2 W5 (SIDEFX / RETVAL): within one base class the missing datasets come in BASE ORDINAL
     * order, not in the order the class lists them.
     */
    @Test
    void datasetsOfOneBaseClassAreAddedInTheirOrdinalOrderNotTheirListOrder()
    {
        StoredProduct base = product(BASE_KEY, "/mdr/sdtm/1-5",
                List.of(klass("Relationship", "7", dataset("SUPPQUAL", "7", "QNAM"),
                        dataset("RELREC", "6", "RELID"), dataset("RELSUB", "8", "RSUBJID"))));

        BaseIgView.Composition view = BaseIgView.compose(arLikeIg(), base);

        assertEquals(List.of("RELREC", "SUPPQUAL", "RELSUB"), view.addedDatasets());
        assertEquals(Map.of("RELREC", "5", "SUPPQUAL", "6", "RELSUB", "7"), addedOrdinals(view));
    }

    // ------------------------------------------------------------------ fixtures


    /** AR-like: DM (Special-Purpose), CM (Interventions), MB (Findings), AC (Trial Design, 7). */
    static StoredProduct arLikeIg()
    {
        return product(IG_KEY, "/mdr/sdtm/1-8",
                List.of(klass("General Observations", "1"),
                        klass("Special-Purpose", "2", dataset("DM", "1", "STUDYID", "ARDMVAR")),
                        klass("Interventions", "3", dataset("CM", "2", "CMTRT")),
                        klass("Findings", "5", dataset("MB", "3", "MBTESTCD")),
                        klass("Trial Design", "7", dataset("AC", "4", "ACPARMCD"))));
    }


    /** SENDIG-like: Relationship is class 7; JSON class order is not ordinal order (3-1-1). */
    static StoredProduct baseLike()
    {
        return product(BASE_KEY, "/mdr/sdtm/1-5", List.of(klass("General Observations", "1"),
                klass("Interventions", "3", dataset("EX", "3", "EXTRT")),
                klass("Special-Purpose", "2", dataset("DM", "1", "STUDYID", "BASEDMVAR"),
                        dataset("CO", "2", "COVAL")),
                klass("Findings", "5", dataset("LB", "4", "LBTESTCD", "LBORRES")),
                klass("Trial Design", "6", dataset("TS", "5", "TSPARMCD")), klass("Relationship",
                        "7", dataset("RELREC", "6", "RELID"), dataset("SUPPQUAL", "7", "QNAM"))));
    }


    static StoredProduct product(String aKey, String aModelHref, List<StoredClass> aClasses)
    {
        return StoredProduct.builder().key(aKey).name(aKey)
                .version(aKey.substring(aKey.lastIndexOf('/') + 1)).modelHref(aModelHref)
                .classes(aClasses).build();
    }


    static StoredClass klass(String aName, String aOrdinal, StoredDataset... aDatasets)
    {
        return new StoredClass(aName, aName, aOrdinal, List.of(), List.of(aDatasets), null,
                List.of(), List.of(), List.of());
    }


    static StoredDataset dataset(String aName, String aOrdinal, String... aVariables)
    {
        List<StoredVariable> vars = new ArrayList<>();
        int ordinal = 1;
        for (String name : aVariables)
        {
            vars.add(StoredVariable.builder().name(name).label(aName + " " + name)
                    .ordinal(Integer.toString(ordinal++)).core("Req").role("Identifier")
                    .simpleDatatype("Char").build());
        }
        return new StoredDataset(aName, aName + " label", aOrdinal, "One record per " + aName, vars,
                null, null);
    }


    private static List<String> datasetNames(StoredProduct aProduct)
    {
        return aProduct.classes().stream().flatMap(c -> c.datasets().stream())
                .map(StoredDataset::name).toList();
    }


    private static StoredDataset dataset(StoredProduct aProduct, String aName)
    {
        return aProduct.classes().stream().flatMap(c -> c.datasets().stream())
                .filter(d -> aName.equals(d.name())).findFirst().orElseThrow();
    }


    private static StoredClass classNamed(StoredProduct aProduct, String aName)
    {
        return aProduct.classes().stream().filter(c -> aName.equals(c.name())).findFirst()
                .orElseThrow();
    }


    private static List<String> datasetsOf(StoredProduct aProduct, String aClass)
    {
        return classNamed(aProduct, aClass).datasets().stream().map(StoredDataset::name).toList();
    }


    private static Map<String, String> addedOrdinals(BaseIgView.Composition aView)
    {
        Set<String> added = Set.copyOf(aView.addedDatasets());
        Map<String, String> out = new HashMap<>();
        aView.product().classes().stream().flatMap(c -> c.datasets().stream())
                .filter(d -> added.contains(d.name())).forEach(d -> out.put(d.name(), d.ordinal()));
        return out;
    }
}
