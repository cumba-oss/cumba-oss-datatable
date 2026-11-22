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
import java.util.Optional;
import java.util.logging.Level;
import net.cumba.cdisc.metadata.store.LoggerCapture;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreWriter;
import net.cumba.cdisc.metadata.store.Presence;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredCodelist;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredTerm;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import net.cumba.cdisc.metadata.store.standards.Provenance.Source;
import net.cumba.cdisc.metadata.store.standards.Provenance.Tier;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The store's standards view over products in the store's own shape: the FDA-SD0058 walks
 * (algorithm A and B), the SUPPQUAL cascade, the {@code AP--} and FINDINGS ABOUT shims, the ADaM
 * governing chain, the CT attributes, and {@link StandardsMetadata#bind}'s dispositions — each
 * answer with the tier that gave it.
 */
class StoreStandardsViewTest
{

    private static final String IG = "standards/sdtmig/3-4";

    private static final String MODEL = "models/sdtm/2-0";

    private static final String ADAMIG = "standards/adam/adamig-1-3";

    private static final String OCCDS = "standards/adam/adam-occds-1-1";

    /** The caller's class of an IG-absent domain when it knows none (the domain is not needed). */
    @SuppressWarnings("PMD.UnusedFormalParameter")
    private static @Nullable String noClass(String aDomain)
    {
        return null;
    }


    private static StoredVariable v(String aName, String aOrdinal, @Nullable String aCore,
            String aRole)
    {
        return StoredVariable.builder().name(aName).ordinal(aOrdinal).core(aCore).role(aRole)
                .simpleDatatype("Char").label(aName + " label").build();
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


    static StoredProduct model()
    {
        StoredVariable evdtyp = StoredVariable.builder().name("--EVDTYP").ordinal("11")
                .role("Record Qualifier").simpleDatatype("Char").usageRestrictions("MH domain only")
                .build();
        return StoredProduct.builder().key(MODEL).version("2-0").classes(List.of(
                cls("General Observations", List.of(v("STUDYID", "1", null, "Identifier"),
                        v("DOMAIN", "2", null, "Identifier"), v("USUBJID", "3", null, "Identifier"),
                        v("--SEQ", "4", null, "Identifier"), v("--DTC", "50", null, "Timing")),
                        List.of()),
                cls("Events",
                        List.of(v("--TERM", "10", null, "Topic"), evdtyp,
                                v("--SER", "12", null, "Record Qualifier")),
                        List.of()),
                cls("Findings",
                        List.of(v("--TESTCD", "10", null, "Topic"),
                                v("--TEST", "11", null, "Synonym Qualifier"),
                                v("--ORRES", "12", null, "Result Qualifier")),
                        List.of()),
                cls("Findings About", List.of(v("--OBJ", "10", null, "Record Qualifier")),
                        List.of()),
                cls("Associated Persons", List.of(v("STUDYID", "1", null, "Identifier"),
                        v("RSUBJID", "2", null, "Identifier"), v("APID", "3", null, "Identifier"),
                        v("USUBJID", "4", null, "Identifier")), List.of()),
                cls("Relationship", List.of(v("STUDYID", "1", null, "Identifier"),
                        v("RDOMAIN", "2", null, "Identifier"), v("QNAM", "3", null, "Topic"),
                        v("QVAL", "4", null, "Result Qualifier")), List.of()),
                cls("Special-Purpose", List.of(), List.of())))
                .datasets(List.of(
                        ds("DM", v("STUDYID", "1", null, "Identifier"),
                                v("AGE", "2", null, "Record Qualifier")),
                        ds("RELSUB", v("STUDYID", "1", null, "Identifier"),
                                v("SREL", "2", null, "Record Qualifier"))))
                .build();
    }


    static StoredProduct ig(boolean aWithSuppQual)
    {
        StoredDataset ae = ds("AE", v("STUDYID", "1", "Req", "Identifier"),
                v("DOMAIN", "2", "Req", "Identifier"), v("USUBJID", "3", "Req", "Identifier"),
                v("AESEQ", "4", "Req", "Identifier"), v("AETERM", "5", "Req", "Topic"),
                v("AEACN", "6", "Perm", "Record Qualifier"),
                v("AESER", "7", "Exp", "Record Qualifier"), v("AESTDTC", "8", "Exp", "Timing"));
        StoredDataset suppqual = ds("SUPPQUAL", v("STUDYID", "1", "Req", "Identifier"),
                v("RDOMAIN", "2", "Req", "Identifier"), v("QNAM", "3", "Req", "Topic"),
                v("QVAL", "4", "Req", "Result Qualifier"));
        return StoredProduct.builder().key(IG).version("3-4").modelHref("/mdr/sdtm/2-0")
                .classes(List.of(cls("Events", List.of(), List.of(ae)),
                        cls("Findings", List.of(),
                                List.of(ds("LB", v("LBTESTCD", "1", "Req", "Topic")))),
                        cls("Findings About", List.of(),
                                List.of(ds("FA", v("FAOBJ", "1", "Req", "Record Qualifier")))),
                        cls("Special-Purpose", List.of(),
                                List.of(ds("DM", v("STUDYID", "1", "Req", "Identifier"),
                                        v("AGE", "2", "Exp", "Record Qualifier")))),
                        cls("Trial Design", List.of(),
                                List.of(ds("TS", v("STUDYID", "1", "Req", "Identifier"),
                                        v("TSPARMCD", "2", "Req", "Topic")))),
                        cls("Relationship", List.of(),
                                aWithSuppQual ? List.of(suppqual) : List.of())))
                .build();
    }


    private static StoredDataStructure structure(String aName, String aClass,
            @Nullable String aSubClass, StoredVariable... aVars)
    {
        return new StoredDataStructure(aName, aName, "1", aClass, aSubClass,
                List.of(new StoredVariableSet("Set", "Set", "1", List.of(aVars), null)), null);
    }


    static StoredProduct adamig()
    {
        return StoredProduct.builder().key(ADAMIG).version("1-3")
                .dataStructures(List.of(
                        structure("ADSL", AdamDataStructureDetector.ADSL, null,
                                v("USUBJID", "1", "Req", "x"), v("TRT01P", "2", "Req", "x")),
                        structure("BDS", AdamDataStructureDetector.BDS, null,
                                v("PARAMCD", "1", "Req", "x"), v("AVAL", "2", "Cond", "x"))))
                .build();
    }


    static StoredProduct occds()
    {
        return StoredProduct.builder().key(OCCDS).version("1-1")
                .dataStructures(List.of(structure("OCCDS", AdamDataStructureDetector.OCCDS, null,
                        v("USUBJID", "1", "Req", "x"), v("--SEQ", "2", "Cond", "x"),
                        v("CMTRT", "3", "Req", "x")),
                        structure("AE", AdamDataStructureDetector.OCCDS,
                                AdamSubclassDetector.ADVERSE_EVENT, v("--SEQ", "1", "Req", "x"),
                                v("AEDECOD", "2", "Req", "x"))))
                .build();
    }


    private static StoredCtPackage ct(String aId, String aCode)
    {
        StoredTerm y = new StoredTerm("Y", "C49488", "Yes", null, null);
        return new StoredCtPackage(aId, List.of(new StoredCodelist("NY", aCode, "No Yes",
                "No Yes Response", null, null, Boolean.FALSE, List.of(y))));
    }


    private static StoreStandardsView sdtm(@Nullable StoredProduct aModel, boolean aWithSuppQual)
    {
        StoredCtPackage head = ct("sdtmct-2024-01-26", "C66742");
        return new StoreStandardsView("sdtmig", "3-4", ig(aWithSuppQual), aModel, List.of(),
                head.id(), head,
                id -> "sdtmct-2024-03-29".equals(id)
                        ? Optional.of(ct("sdtmct-2024-03-29", "C99999"))
                        : Optional.empty());
    }


    private static StoreStandardsView adam()
    {
        return new StoreStandardsView("adamig", "1-3", null, null,
                List.of(new DeclaredAdamProduct(ADAMIG, adamig()),
                        new DeclaredAdamProduct(OCCDS, occds())),
                null, null, null);
    }


    private static List<String> names(List<StandardVariable> aRows)
    {
        return aRows.stream().map(StandardVariable::name).toList();
    }


    private static StandardVariable row(List<StandardVariable> aRows, String aName)
    {
        return aRows.stream().filter(r -> r.name().equals(aName)).findFirst().orElseThrow();
    }

    // ------------------------------------------------------------------
    // SDTM / SEND
    // ------------------------------------------------------------------


    @Test
    void algorithmBMergesTheIgIntoTheModelWalkInsertingIgOnlyVariablesByRole()
    {
        List<StandardVariable> ae = sdtm(model(), true).standardVariables("AE",
                StoreStandardsViewTest::noClass);
        assertEquals(
                List.of("STUDYID", "DOMAIN", "USUBJID", "AESEQ", "AETERM", "AESER", "AEACN",
                        "AEDTC", "AESTDTC"),
                names(ae), "IG override in place, a qualifier before the timing, a timing last");
        assertEquals(new Provenance(Tier.IG_DATASET, Source.STORE, IG),
                row(ae, "AETERM").provenance());
        assertEquals(new Provenance(Tier.MODEL_CLASS_DETECTABLE, Source.STORE, MODEL),
                row(ae, "AEDTC").provenance());
        assertEquals("Req", row(ae, "AETERM").attributes().get("core"));
        assertFalse(names(ae).contains("AEEVDTYP"), "--EVDTYP is an MH-only model variable");
        assertEquals(List.of("STUDYID", "DOMAIN", "USUBJID", "AESEQ", "AETERM"),
                sdtm(model(), true).requiredVariables("AE", StoreStandardsViewTest::noClass));
        assertEquals(List.of("STUDYID", "DOMAIN", "USUBJID", "AESEQ", "AETERM", "AESER", "AESTDTC"),
                sdtm(model(), true).expectedVariables("AE", StoreStandardsViewTest::noClass));
    }


    @Test
    void anIgAbsentDomainIsWalkedUnderTheCallersClassAndKeepsItsRestrictedVariables()
    {
        List<StandardVariable> mh = sdtm(model(), true).standardVariables("MH",
                d -> "MH".equals(d) ? "EVENTS" : null);
        assertEquals(List.of("STUDYID", "DOMAIN", "USUBJID", "MHSEQ", "MHTERM", "MHEVDTYP", "MHSER",
                "MHDTC"), names(mh));
        assertEquals(List.of(),
                sdtm(model(), true).standardVariables("MH", StoreStandardsViewTest::noClass),
                "no class, no walk");
        assertEquals(List.of(), sdtm(model(), true).standardVariables("MH", _ -> "NO SUCH CLASS"));
    }


    @Test
    void algorithmAIsThePureModelWalkWithTheApAndFindingsAboutShims()
    {
        StoreStandardsView view = sdtm(model(), true);
        assertEquals(List.of("STUDYID", "DOMAIN", "USUBJID", "AESEQ", "AETERM", "AESER", "AEDTC"),
                names(view.modelVariables("AE", StoreStandardsViewTest::noClass)));
        List<StandardVariable> apae = view.modelVariables("APAE", StoreStandardsViewTest::noClass);
        assertEquals(
                List.of("STUDYID", "DOMAIN", "APID", "AESEQ", "RSUBJID", "AETERM", "AESER",
                        "AEDTC"),
                names(apae), "the AP identifiers join in the SDTMIG-AP order, USUBJID leaves");
        assertEquals(Tier.AP_IDENTIFIERS, row(apae, "APID").provenance().tier());
        assertEquals(Tier.MODEL_CLASS_DETECTABLE, row(apae, "STUDYID").provenance().tier(),
                "the first occurrence (GENERAL OBSERVATIONS) wins");
        List<StandardVariable> fa = view.modelVariables("FA", StoreStandardsViewTest::noClass);
        assertEquals(List.of("STUDYID", "DOMAIN", "USUBJID", "FASEQ", "FATESTCD", "FATEST", "FAOBJ",
                "FAORRES", "FADTC"), names(fa), "FINDINGS spliced around --TEST");
        assertEquals(Tier.FINDINGS_ABOUT_MERGE, row(fa, "FATEST").provenance().tier());
        assertEquals(Tier.MODEL_CLASS_DETECTABLE, row(fa, "FAOBJ").provenance().tier());
    }


    @Test
    void algorithmANonDetectableDomainsFallFromModelClassToModelDatasetToIgDataset()
    {
        StoreStandardsView view = sdtm(model(), true);
        List<StandardVariable> dm = view.modelVariables("DM", StoreStandardsViewTest::noClass);
        assertEquals(List.of("STUDYID", "AGE"), names(dm));
        assertEquals(new Provenance(Tier.MODEL_DATASET, Source.STORE, MODEL),
                dm.get(0).provenance());
        List<StandardVariable> ts = view.modelVariables("TS", StoreStandardsViewTest::noClass);
        assertEquals(List.of("STUDYID", "TSPARMCD"), names(ts));
        assertEquals(new Provenance(Tier.IG_DATASET_AS_MODEL, Source.STORE, IG),
                ts.get(0).provenance());
    }


    @Test
    void aForcedClassWalksThatClassUnderTheDatasetsOwnDomain()
    {
        StoreStandardsView view = sdtm(model(), true);
        assertEquals(List.of("STUDYID", "DOMAIN", "USUBJID", "BWSEQ", "BWTERM", "BWSER", "BWDTC"),
                names(view.modelVariablesForClass("BW", "EVENTS")));
        List<StandardVariable> rel = view.modelVariablesForClass("BW", "RELATIONSHIP");
        assertEquals(List.of("STUDYID", "RDOMAIN", "QNAM", "QVAL"), names(rel));
        assertEquals(Tier.MODEL_CLASS, rel.get(0).provenance().tier());
        assertEquals(List.of(), view.modelVariablesForClass("BW", "SPECIAL PURPOSE"),
                "no class variables");
        assertEquals(List.of(),
                view.modelVariablesForClass("SUPPAE", "EVENTS").stream()
                        .filter(r -> r.name().equals("SUPPAETERM")).toList(),
                "a SUPP-- table ignores the forced class");
    }


    @Test
    void theSuppQualCascadeFallsFromTheIgToTheModelToTheBuiltInList()
    {
        List<StandardVariable> fromIg = sdtm(model(), true).standardVariables("SUPPAE",
                StoreStandardsViewTest::noClass);
        assertEquals(List.of("STUDYID", "RDOMAIN", "QNAM", "QVAL"), names(fromIg));
        assertEquals(new Provenance(Tier.SUPPQUAL, Source.STORE, IG), fromIg.get(0).provenance());
        List<StandardVariable> fromModel = sdtm(model(), false).standardVariables("SUPPAE",
                StoreStandardsViewTest::noClass);
        assertEquals(new Provenance(Tier.SUPPQUAL, Source.STORE, MODEL),
                fromModel.get(0).provenance());
        List<StandardVariable> builtIn = sdtm(null, false).standardVariables("SUPPAE",
                StoreStandardsViewTest::noClass);
        assertEquals(List.of("STUDYID", "RDOMAIN", "USUBJID", "POOLID", "SPDEVID", "IDVAR",
                "IDVARVAL", "QNAM", "QLABEL", "QVAL", "QORIG", "QEVAL"), names(builtIn));
        assertEquals(Provenance.of(Tier.RELATIONSHIP_FALLBACK, Source.BUILT_IN),
                builtIn.get(0).provenance());
    }


    /**
     * The fixture Model with a top-level SUPPQUAL dataset in SDTM 1.4–1.8's shape ({@code APID},
     * {@code POOLID} after {@code USUBJID}), which the fixture IG's SUPPQUAL does not list.
     */
    private static StoredProduct modelWithSuppQual()
    {
        StoredProduct base = model();
        List<StoredDataset> datasets = new ArrayList<>(base.datasets());
        datasets.add(ds("SUPPQUAL", v("STUDYID", "1", null, "Identifier"),
                v("RDOMAIN", "2", null, "Identifier"), v("USUBJID", "3", null, "Identifier"),
                v("APID", "4", null, "Identifier"), v("POOLID", "5", null, "Identifier"),
                v("QNAM", "6", null, "Topic"), v("QVAL", "7", null, "Result Qualifier")));
        return StoredProduct.builder().key(base.key()).version(base.version())
                .classes(base.classes()).datasets(datasets).build();
    }


    /**
     * {@code PLAN-engine-gap-model-column-order-supp-relrec} MCO-T1 (MCO-D1): algorithm A walks a
     * SUPP-- dataset as the bound Model's own SUPPQUAL dataset — the Model's {@code APID} /
     * {@code POOLID} included — while algorithm B keeps the IG's table; a Model without a SUPPQUAL
     * dataset answers the IG's table as before; a forced class changes nothing (D-3).
     */
    @Test
    void algorithmAWalksASupplementAsTheModelsSuppQualDataset()
    {
        StoreStandardsView view = sdtm(modelWithSuppQual(), true);
        List<StandardVariable> walk = view.modelVariables("SUPPAE",
                StoreStandardsViewTest::noClass);
        assertEquals(List.of("STUDYID", "RDOMAIN", "USUBJID", "APID", "POOLID", "QNAM", "QVAL"),
                names(walk));
        assertEquals(new Provenance(Tier.SUPPQUAL, Source.STORE, MODEL),
                row(walk, "POOLID").provenance());
        assertEquals(names(walk), names(view.modelVariablesForClass("SUPPAE", "EVENTS")),
                "a SUPP-- table ignores the forced class");
        List<StandardVariable> ig = view.standardVariables("SUPPAE",
                StoreStandardsViewTest::noClass);
        assertEquals(List.of("STUDYID", "RDOMAIN", "QNAM", "QVAL"), names(ig),
                "algorithm B keeps the IG's SUPPQUAL");
        assertEquals(new Provenance(Tier.SUPPQUAL, Source.STORE, IG), ig.get(0).provenance());
        List<StandardVariable> noModelSuppQual = sdtm(model(), true).modelVariables("SUPPAE",
                StoreStandardsViewTest::noClass);
        assertEquals(List.of("STUDYID", "RDOMAIN", "QNAM", "QVAL"), names(noModelSuppQual),
                "a Model without SUPPQUAL: the IG's table");
        assertEquals(new Provenance(Tier.SUPPQUAL, Source.STORE, IG),
                noModelSuppQual.get(0).provenance());
    }


    @Test
    void theIgAbsentReadAnswersOnlyForDomainsTheIgDoesNotDefine()
    {
        StoreStandardsView view = sdtm(model(), true);
        Optional<StandardVariable> mhterm = view.igAbsentVariable("MH", "mhterm", _ -> "EVENTS");
        assertEquals("MHTERM", mhterm.orElseThrow().name());
        assertEquals(Optional.empty(), view.igAbsentVariable("AE", "AETERM", _ -> "EVENTS"),
                "the IG defines AE");
        assertEquals(Optional.empty(), view.igAbsentVariable("SUPPAE", "QVAL", _ -> "EVENTS"));
        assertEquals(Optional.empty(), view.igAbsentVariable("MH", "XYZ", _ -> "EVENTS"),
                "a sponsor variable");
        StandardVariable srel = view
                .igAbsentVariable("RELSUB", "srel", StoreStandardsViewTest::noClass).orElseThrow();
        assertEquals("SREL", srel.name(), "the model's own row, under its own name");
        assertEquals(Tier.MODEL_DATASET, srel.provenance().tier());
        assertEquals(Optional.empty(),
                view.igAbsentVariable("QQ", "X", StoreStandardsViewTest::noClass));
    }


    @Test
    void namesCustomDomainsAndTheProductReverseWalk()
    {
        StoreStandardsView view = sdtm(model(), true);
        assertEquals(List.of("AE", "LB", "FA", "DM", "TS", "SUPPQUAL", "RELSUB"),
                view.standardDatasetNames());
        assertTrue(view.standardVariableNames()
                .containsAll(List.of("AETERM", "LBTESTCD", "TSPARMCD")));
        assertFalse(view.isDomainCustom("AE"));
        assertFalse(view.isDomainCustom("RELSUB"), "the model defines it");
        assertTrue(view.isDomainCustom("XX"));
        assertTrue(view.igDefinesDomain("ae"));
        assertFalse(view.igDefinesDomain("MH"));
        assertEquals(Answer.of("Events", new Provenance(Tier.PRODUCT, Source.STORE, IG)),
                view.productClass("AE"));
        assertEquals(Answer.none(), view.productClass("MH"));
        StoreStandardsView none = new StoreStandardsView(null, null, null, null, List.of(), null,
                null, null);
        assertNull(none.standardDatasetNames());
        assertNull(none.standardVariableNames());
        assertEquals(List.of(), none.standardVariables("AE", StoreStandardsViewTest::noClass));
        assertEquals(List.of(), none.modelVariables("AE", StoreStandardsViewTest::noClass));
        assertEquals(List.of(), none.requiredVariables("AE", StoreStandardsViewTest::noClass));
        assertEquals(Optional.empty(), none.igAbsentVariable("MH", "MHTERM", _ -> "EVENTS"));
        assertFalse(none.hasSdtmProduct() || none.hasAdamProducts());
    }


    @Test
    void codelistAttributesComeFromTheRequestedPackageOnly()
    {
        StoreStandardsView view = sdtm(model(), true);
        assertEquals(List.of("C66742"),
                view.codelistAttribute("sdtmct-2024-01-26", "Codelist CCODE"));
        assertEquals(List.of("C99999"),
                view.codelistAttribute("sdtmct-2024-03-29", "Codelist CCODE"), "the loader");
        assertEquals(List.of("Y"),
                view.codelistAttribute("sdtmct-2024-01-26", "Term Submission Value"));
        assertEquals(List.of("Yes"),
                view.codelistAttribute("sdtmct-2024-01-26", "Term Preferred Term"));
        assertEquals(List.of(), view.codelistAttribute("sdtmct-2024-06-28", "Codelist CCODE"),
                "never another package");
        assertEquals(List.of(), view.codelistAttribute("sdtmct-2024-01-26", "bogus"));
    }

    // ------------------------------------------------------------------
    // ADaM
    // ------------------------------------------------------------------


    /**
     * The ADaM Expected accessor reads Req or Exp, as its interface states: ADaM has no Exp core
     * today (ADaMIG: Req / Cond / Perm), but a product carrying one is honoured, never narrowed to
     * the Required set.
     */
    @Test
    void theAdamExpectedAccessorHonoursAnExpCore()
    {
        StoredProduct withExp = StoredProduct.builder().key(OCCDS).version("1-1")
                .dataStructures(List.of(structure("OCCDS", AdamDataStructureDetector.OCCDS, null,
                        v("USUBJID", "1", "Req", "x"), v("AETERM", "2", "Exp", "x"),
                        v("AESEQ", "3", "Perm", "x"))))
                .build();
        StoreStandardsView view = new StoreStandardsView("adamig", "1-3", null, null,
                List.of(new DeclaredAdamProduct(OCCDS, withExp)), null, null, null);
        assertEquals(List.of("USUBJID", "AETERM"),
                view.expectedForStructure(AdamDataStructureDetector.OCCDS, List.of()));
        assertEquals(List.of("USUBJID"),
                view.requiredForStructure(AdamDataStructureDetector.OCCDS, List.of()));
    }


    @Test
    void theGoverningChainLetTheSubclassGovernAndTheBaseFillTheRest()
    {
        StoreStandardsView view = adam();
        List<String> ae = List.of(AdamSubclassDetector.ADVERSE_EVENT);
        assertEquals(List.of("--SEQ", "AEDECOD", "USUBJID", "CMTRT"),
                view.requiredForStructure(AdamDataStructureDetector.OCCDS, ae));
        assertEquals(List.of("USUBJID", "CMTRT"),
                view.requiredForStructure(AdamDataStructureDetector.OCCDS, List.of()),
                "no subclass: the base only, never the union");
        assertEquals(view.requiredForStructure(AdamDataStructureDetector.OCCDS, ae),
                view.expectedForStructure(AdamDataStructureDetector.OCCDS, ae), "ADaM has no Exp");
        assertNull(view.requiredForStructure(AdamDataStructureDetector.OTHER, List.of()));
        List<GoverningTier> tiers = view.governingTiers(AdamDataStructureDetector.OCCDS, ae);
        assertEquals(2, tiers.size());
        assertEquals(AdamSubclassDetector.ADVERSE_EVENT, tiers.get(0).subClass());
        assertNull(tiers.get(1).subClass());
        assertEquals(OCCDS, tiers.get(1).cacheKey());
        assertEquals(List.of(ADAMIG, OCCDS), view.structureKeyedProducts());
    }


    /**
     * BACKLOG / LOW batch B16: ADaMIG 1.3 publishes a {@code TIME-TO-EVENT} structure with no
     * variable set (measured on the real store: {@code TTE}, 0 variable sets). Declared first, it
     * used to supply the whole TTE tier, so ADaM-TTE 1.0's {@code BDS for TTE} (its subclass from
     * {@code SUBCLASS_OVERRIDES}) was never consulted. An empty structure is no description: the
     * first declared product that publishes a variable at the level governs it, whatever the
     * declaration order; and with only empty structures there the first declared one still does.
     */
    @Test
    void anEmptyStructureNeverGovernsATierAnotherProductDescribes()
    {
        String tte = "standards/adam/adam-tte-1-0";
        StoredProduct ig = StoredProduct.builder().key(ADAMIG).version("1-3")
                .dataStructures(List.of(
                        structure("BDS", AdamDataStructureDetector.BDS, null,
                                v("PARAMCD", "1", "Req", "x")),
                        new StoredDataStructure("TTE", "TTE", "3", AdamDataStructureDetector.BDS,
                                AdamSubclassDetector.TIME_TO_EVENT, List.of(), null)))
                .build();
        StoredProduct tteProduct = StoredProduct.builder().key(tte).version("1-0")
                .dataStructures(List.of(structure("BDS for TTE", AdamDataStructureDetector.BDS,
                        null, v("CNSR", "1", "Req", "x"))))
                .build();
        List<String> tteToken = List.of(AdamSubclassDetector.TIME_TO_EVENT);
        for (List<DeclaredAdamProduct> order : List.of(
                List.of(new DeclaredAdamProduct(ADAMIG, ig),
                        new DeclaredAdamProduct(tte, tteProduct)),
                List.of(new DeclaredAdamProduct(tte, tteProduct),
                        new DeclaredAdamProduct(ADAMIG, ig))))
        {
            StoreStandardsView view = new StoreStandardsView("adamig", "1-3", null, null, order,
                    null, null, null);
            List<GoverningTier> tiers = view.governingTiers(AdamDataStructureDetector.BDS,
                    tteToken);
            assertEquals(2, tiers.size(), order.get(0).cacheKey() + " first");
            assertEquals(AdamSubclassDetector.TIME_TO_EVENT, tiers.get(0).subClass());
            assertEquals(tte, tiers.get(0).cacheKey(),
                    order.get(0).cacheKey() + " first: ADaM-TTE 1.0 governs the TTE tier");
            assertEquals(ADAMIG, tiers.get(1).cacheKey(), "the IG's BDS is the base");
            assertEquals(List.of("CNSR", "PARAMCD"),
                    view.requiredForStructure(AdamDataStructureDetector.BDS, tteToken));
        }

        StoredProduct emptyToo = StoredProduct.builder().key(tte).version("1-0")
                .dataStructures(List.of(new StoredDataStructure("BDS for TTE", "BDS for TTE", "1",
                        AdamDataStructureDetector.BDS, null, List.of(), null)))
                .build();
        StoreStandardsView bothEmpty = new StoreStandardsView("adamig", "1-3", null, null, List
                .of(new DeclaredAdamProduct(ADAMIG, ig), new DeclaredAdamProduct(tte, emptyToo)),
                null, null, null);
        assertEquals(ADAMIG,
                bothEmpty.governingTiers(AdamDataStructureDetector.BDS, tteToken).get(0).cacheKey(),
                "no product describes the level: the first declared one keeps it");
    }


    @Test
    void theAdamWalkReadsTheNamedStructureElseTheDeclaredClassElseBds()
    {
        StoreStandardsView view = adam();
        List<StandardVariable> adsl = view.adamVariables("ADSL", StoreStandardsViewTest::noClass,
                _ -> List.of());
        assertEquals(List.of("USUBJID", "TRT01P"), names(adsl));
        assertEquals(new Provenance(Tier.STRUCTURE, Source.DECLARED, ADAMIG),
                adsl.get(0).provenance());
        assertFalse(adsl.get(0).attributes().containsKey("role"), "ADaM publishes no role");
        assertEquals(List.of("PARAMCD", "AVAL"),
                names(view.adamVariables("ADLB", StoreStandardsViewTest::noClass, _ -> List.of())),
                "an AD-prefixed dataset defaults to BDS");
        List<StandardVariable> adae = view.adamVariables("ADAE", _ -> "OCCDS",
                _ -> List.of(AdamSubclassDetector.ADVERSE_EVENT));
        assertEquals(List.of("--SEQ", "AEDECOD", "USUBJID", "CMTRT"), names(adae));
        assertEquals(Tier.SUBCLASS, adae.get(0).provenance().tier());
        assertEquals(List.of(),
                view.adamVariables("XYZ", StoreStandardsViewTest::noClass, _ -> List.of()));
        assertEquals(
                Answer.of(AdamDataStructureDetector.ADSL,
                        new Provenance(Tier.PRODUCT, Source.DECLARED, ADAMIG)),
                view.productClass("ADSL"));
        assertEquals(Answer.none(), view.productClass("ADXX"));
    }

    // ------------------------------------------------------------------
    // Binding a store
    // ------------------------------------------------------------------


    private static MetadataStore store(Path aDir) throws IOException
    {
        Path file = aDir.resolve("store.zip");
        new MetadataStoreWriter().addProduct(ig(true)).addProduct(model()).addProduct(adamig())
                .addProduct(occds()).addCtPackage(ct("sdtmct-2024-01-26", "C66742"))
                .publishedCtPackages(List.of("sdtmct-2024-01-26", "sdtmct-2024-09-27"))
                .productCatalogue(List.of(IG, ADAMIG, OCCDS)).write(file);
        return MetadataStore.open(file);
    }


    @Test
    void bindReadsTheIgItsModelAndTheCtPackagesSubstitutingAnAbsentOneEmpty(@TempDir Path aDir)
        throws IOException
    {
        try (MetadataStore store = store(aDir);
                LoggerCapture log = LoggerCapture.attach(StandardsMetadata.class.getName()))
        {
            StandardsMetadata.Binding b = StandardsMetadata
                    .bind(store,
                            StandardsRequest.sdtm("sdtmig", "3-4",
                                    List.of("sdtmct-2024-01-26", "sdtmct-2024-09-27")))
                    .orElseThrow();
            assertEquals(MODEL, b.view().sdtmModelProduct().key());
            assertEquals(List.of("sdtmct-2024-01-26", "sdtmct-2024-09-27"),
                    b.ctPackages().stream().map(StoredCtPackage::id).toList());
            assertEquals(List.of(), b.ctPackages().get(1).codelists(), "absent: substituted empty");
            assertEquals(List.of("C66742"),
                    b.view().codelistAttribute("sdtmct-2024-01-26", "Codelist CCODE"));
            assertEquals(Level.WARNING,
                    log.records().get(log.indexOfMessageContaining("substituting")).getLevel());
            StandardsMetadata.Binding noCt = StandardsMetadata
                    .bind(store, StandardsRequest.sdtm("sdtmig", "3-4", List.of())).orElseThrow();
            assertEquals(1, noCt.ctPackages().size());
            assertNull(noCt.ctPackages().get(0).id(), "one anonymous empty package");
            assertEquals(Optional.empty(),
                    StandardsMetadata.bind(store,
                            StandardsRequest.sdtm("sdtmig", "9-9", List.of())),
                    "no IG product: silent");
        }
    }


    @Test
    void bindDeclaresTheAdamProductsInOrderAndDegradesOnAnAbsentOne(@TempDir Path aDir)
        throws IOException
    {
        try (MetadataStore store = store(aDir);
                LoggerCapture log = LoggerCapture.attach(StandardsMetadata.class.getName()))
        {
            StandardsMetadata.Binding b = StandardsMetadata
                    .bind(store,
                            StandardsRequest.adam("adamig", "1-3", List.of(ADAMIG, OCCDS),
                                    List.of("sdtmct-2024-01-26"),
                                    List.of("sdtmct-2024-01-26", "sdtmct-2024-09-27")))
                    .orElseThrow();
            assertEquals(List.of(ADAMIG, OCCDS), b.view().structureKeyedProducts());
            assertEquals(List.of("sdtmct-2024-01-26"),
                    b.ctPackages().stream().map(StoredCtPackage::id).toList());
            assertEquals(List.of("sdtmct-2024-01-26"),
                    b.sdtmCtPackages().stream().map(StoredCtPackage::id).toList(),
                    "the SDTM fallback drops a package the store lacks");
            assertEquals(List.of("sdtmct-2024-01-26", "sdtmct-2024-09-27"),
                    b.publishedCtPackages());
            assertEquals(Optional.empty(),
                    StandardsMetadata.bind(store, StandardsRequest.adam("adamig", "1-3",
                            List.of("standards/adam/adam-nosuch-1-0"), List.of(), List.of())));
            assertTrue(log.indexOfMessageContaining("cannot serve the declared ADaM products") >= 0,
                    log.messages().toString());
        }
    }


    @Test
    void theCatalogueAnswersWithoutBinding(@TempDir Path aDir) throws IOException
    {
        try (MetadataStore store = store(aDir))
        {
            StoreCatalogue catalogue = new StoreCatalogue(store);
            assertEquals(Presence.PRESENT, catalogue.presence("sdtmct-2024-01-26"));
            assertTrue(catalogue.servesProduct(IG));
            assertFalse(catalogue.servesProduct("standards/sdtmig/9-9"));
            assertEquals(List.of("sdtmct-2024-01-26", "sdtmct-2024-09-27"),
                    catalogue.publishedCtPackages());
        }
    }


    @Test
    void aRowsAttributeMapCarriesItsName()
    {
        StandardVariable row = new StandardVariable("AETERM", Map.of("role", "Topic"),
                Provenance.of(Tier.IG_DATASET, Source.STORE));
        assertEquals(Map.of("role", "Topic", "name", "AETERM"), row.toAttributeMap());
        assertEquals("Topic", row.role());
        assertEquals("",
                new StandardVariable("X", Map.of(), Provenance.of(Tier.IG_DATASET, Source.STORE))
                        .role());
        StoredVariable empty = StoredVariable.builder().name("X").label("").build();
        assertEquals(Map.of("label", ""), StandardVariable.scalarAttributes(empty),
                "an empty string is kept");
        assertEquals(List.of("b", "a", "c"),
                StandardVariable
                        .byOrdinal(List.of(v("a", "2", null, "x"), v("c", "zz", null, "x"),
                                v("b", "1", null, "x")))
                        .stream().map(StoredVariable::name).toList(),
                "an unparseable ordinal sorts last");
    }
}
