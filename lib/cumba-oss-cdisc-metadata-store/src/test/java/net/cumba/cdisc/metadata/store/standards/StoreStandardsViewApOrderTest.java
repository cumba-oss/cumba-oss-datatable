package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.standards.Provenance.Source;
import net.cumba.cdisc.metadata.store.standards.Provenance.Tier;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The order an {@code AP--} dataset's walk answers (SAP-F11): SDTMIG-AP 1.0 §2.1.1 orders the
 * Associated Persons variables {@code STUDYID, DOMAIN, APID, --SEQ, RSUBJID, RDEVID, SREL}, and its
 * examples keep the other general identifiers before {@code RSUBJID} (the APSC example:
 * {@code SCSEQ, SCGRPID, RSUBJID}). The ASSOCIATED PERSONS class's ordinals count within that class
 * ({@code APID} 1, {@code RSUBJID} 2, …) and are no position among the general identifiers, so
 * sorting the two classes together by ordinal answered {@code STUDYID, APID, DOMAIN, RSUBJID,
 * USUBJID, RDEVID, …}.
 *
 * <p>
 * The fixture has the real store's shapes: SDTM Model 2.0's GENERAL OBSERVATIONS identifiers and
 * ASSOCIATED PERSONS class ({@code APID, RSUBJID, RDEVID, SREL}, ordinals 1–4), and the 1.5–1.8
 * shape where {@code APID} is also a general identifier (ordinal 4, after {@code USUBJID}).
 * </p>
 */
class StoreStandardsViewApOrderTest
{

    /** SDTMIG-AP 1.0 §2.1.1, the variable table, for an MH twin. */
    private static final List<String> AP_TABLE_MH = List.of("STUDYID", "DOMAIN", "APID", "MHSEQ",
            "RSUBJID", "RDEVID", "SREL");

    /**
     * The APMH walk both algorithms answer over the fixture: no {@code USUBJID} and no
     * {@code SPDEVID}, the identifiers SDTMIG-AP 1.0 §2.1 names as applicable to study subjects
     * only.
     */
    private static final List<String> APMH = List.of("STUDYID", "DOMAIN", "APID", "POOLID", "MHSEQ",
            "MHGRPID", "RSUBJID", "RDEVID", "SREL", "MHTERM", "MHPRESP", "MHOCCUR", "MHDTC");

    /** The MH walk, which the AP placement must leave as it was. */
    private static final List<String> MH = List.of("STUDYID", "DOMAIN", "USUBJID", "POOLID",
            "SPDEVID", "MHSEQ", "MHGRPID", "MHTERM", "MHPRESP", "MHOCCUR", "MHDTC");

    private static StoredVariable v(String aName, String aOrdinal, String aRole)
    {
        return StoredVariable.builder().name(aName).ordinal(aOrdinal).role(aRole)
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


    /**
     * The SDTM Model in the store's shape.
     *
     * @param aApidIsAGeneralIdentifier
     *            the 1.5–1.8 shape: {@code APID} also among GENERAL OBSERVATIONS (ordinal 4)
     */
    private static StoredProduct model(boolean aApidIsAGeneralIdentifier)
    {
        List<StoredVariable> general = new ArrayList<>(List.of(v("STUDYID", "1", "Identifier"),
                v("DOMAIN", "2", "Identifier"), v("USUBJID", "3", "Identifier")));
        int o = 4;
        if (aApidIsAGeneralIdentifier)
        {
            general.add(v("APID", Integer.toString(o++), "Identifier"));
        }
        for (String name : List.of("POOLID", "SPDEVID", "--SEQ", "--GRPID"))
        {
            general.add(v(name, Integer.toString(o++), "Identifier"));
        }
        general.add(v("--DTC", "50", "Timing"));
        return StoredProduct.builder().key("models/sdtm/2-0").version("2-0")
                .classes(List.of(cls("General Observations", general, List.of()),
                        cls("Events",
                                List.of(v("--TERM", "10", "Topic"),
                                        v("--PRESP", "11", "Variable Qualifier"),
                                        v("--OCCUR", "12", "Record Qualifier")),
                                List.of()),
                        cls("Associated Persons", List.of(v("APID", "1", "Identifier"),
                                v("RSUBJID", "2", "Identifier"), v("RDEVID", "3", "Identifier"),
                                v("SREL", "4", "Identifier")), List.of()),
                        cls("Special-Purpose", List.of(), List.of())))
                .datasets(List.of(ds("DM", v("STUDYID", "1", "Identifier"),
                        v("DOMAIN", "2", "Identifier"), v("USUBJID", "3", "Identifier"),
                        v("SUBJID", "4", "Topic"), v("AGE", "5", "Record Qualifier"))))
                .build();
    }


    private static StoredProduct ig()
    {
        StoredDataset mh = ds("MH", v("STUDYID", "1", "Identifier"), v("DOMAIN", "2", "Identifier"),
                v("USUBJID", "3", "Identifier"), v("MHSEQ", "4", "Identifier"),
                v("MHGRPID", "5", "Identifier"), v("MHTERM", "6", "Topic"),
                v("MHPRESP", "7", "Variable Qualifier"), v("MHOCCUR", "8", "Record Qualifier"),
                v("MHDTC", "9", "Timing"));
        StoredDataset dm = ds("DM", v("STUDYID", "1", "Identifier"), v("DOMAIN", "2", "Identifier"),
                v("USUBJID", "3", "Identifier"), v("SUBJID", "4", "Topic"),
                v("AGE", "5", "Record Qualifier"));
        // SDTMIG 3.4's SUPPQUAL: no APID (the IGs carry no ASSOCIATED PERSONS class either);
        // USUBJID Req, as the IG publishes it
        StoredDataset suppqual = ds("SUPPQUAL", v("STUDYID", "1", "Identifier"),
                v("RDOMAIN", "2", "Identifier"), v("USUBJID", "3", "Identifier", "Req"),
                v("IDVAR", "4", "Identifier"), v("IDVARVAL", "5", "Identifier"),
                v("QNAM", "6", "Topic"), v("QLABEL", "7", "Synonym Qualifier"),
                v("QVAL", "8", "Result Qualifier"), v("QORIG", "9", "Record Qualifier"),
                v("QEVAL", "10", "Record Qualifier"));
        return StoredProduct.builder().key("standards/sdtmig/3-4").version("3-4")
                .modelHref("/mdr/sdtm/2-0")
                .classes(List.of(cls("Events", List.of(), List.of(mh)),
                        cls("Special-Purpose", List.of(), List.of(dm)),
                        cls("Relationship", List.of(), List.of(suppqual))))
                .build();
    }


    private static StoreStandardsView view(boolean aApidIsAGeneralIdentifier)
    {
        return new StoreStandardsView("sdtmig", "3-4", ig(), model(aApidIsAGeneralIdentifier),
                List.of(), null, null, null);
    }


    private static StoredVariable v(String aName, String aOrdinal, String aRole, String aCore)
    {
        return StoredVariable.builder().name(aName).ordinal(aOrdinal).role(aRole).core(aCore)
                .simpleDatatype("Char").label(aName + " label").build();
    }


    /**
     * The fixture IG with SDTMIG-AP 1.0's APDM and APRELSUB in the classes the guide puts them in,
     * as an SDTMIG 3.2–3.4 run reads them (BaseIgView's Associated Persons composition): APDM in
     * Special-Purpose (§3.3.1), APRELSUB in Relationship (§4.1.1), with the library product's
     * variables (APDM's APID the Topic, §2.1.1 "Except in APDM where it is the Topic variable").
     */
    private static StoreStandardsView viewWithApIg()
    {
        StoredProduct plain = ig();
        StoredDataset apdm = ds("APDM", v("STUDYID", "1", "Identifier", "Req"),
                v("DOMAIN", "2", "Identifier", "Req"), v("APID", "3", "Topic", "Req"),
                v("RSUBJID", "4", "Record Qualifier", "Exp"),
                v("RDEVID", "5", "Record Qualifier", "Perm"),
                v("SREL", "6", "Record Qualifier", "Req"),
                v("AGE", "7", "Record Qualifier", "Perm"),
                v("SEX", "8", "Record Qualifier", "Perm"));
        StoredDataset aprelsub = ds("APRELSUB", v("STUDYID", "1", "Identifier", "Req"),
                v("APID", "2", "Identifier", "Req"), v("RSUBJID", "3", "Identifier", "Exp"),
                v("RDEVID", "4", "Record Qualifier", "Perm"),
                v("SREL", "5", "Record Qualifier", "Req"));
        List<StoredClass> classes = new ArrayList<>();
        for (StoredClass c : plain.classes())
        {
            List<StoredDataset> datasets = new ArrayList<>(c.datasets());
            if ("Special-Purpose".equals(c.name()))
            {
                datasets.add(apdm);
            }
            if ("Relationship".equals(c.name()))
            {
                datasets.add(aprelsub);
            }
            classes.add(cls(c.name(), c.classVariables(), datasets));
        }
        StoredProduct composed = StoredProduct.builder().key(plain.key()).version(plain.version())
                .modelHref(plain.modelHref()).classes(classes).build();
        return new StoreStandardsView("sdtmig", "3-4", composed, model(false), List.of(), null,
                null, null);
    }


    /**
     * The real store's shapes ({@code PLAN-engine-gap-model-column-order-supp-relrec} MCO-T2 /
     * MCO-T8): the Model gains SDTM 2.0's top-level SUPPQUAL ({@code APID}, {@code POOLID},
     * {@code SPDEVID} after {@code USUBJID}), RELSUB ({@code POOLID} included) and APRELSUB; the IG
     * gains SDTMIG 3.4's RELSUB beside the composed APDM / APRELSUB of {@link #viewWithApIg}.
     */
    private static StoreStandardsView viewWithModelRelationshipDatasets()
    {
        return viewWithModelRelationshipDatasets(model(false));
    }


    /**
     * {@link #viewWithModelRelationshipDatasets()} over {@code aPlain}'s classes.
     *
     * @param aPlain
     *            the Model whose classes the view keeps ({@link #model})
     */
    private static StoreStandardsView viewWithModelRelationshipDatasets(StoredProduct aPlain)
    {
        List<StoredDataset> datasets = new ArrayList<>(aPlain.datasets());
        datasets.add(ds("SUPPQUAL", v("STUDYID", "1", "Identifier"),
                v("RDOMAIN", "2", "Identifier"), v("USUBJID", "3", "Identifier"),
                v("APID", "4", "Identifier"), v("POOLID", "5", "Identifier"),
                v("SPDEVID", "6", "Identifier"), v("IDVAR", "7", "Identifier"),
                v("IDVARVAL", "8", "Identifier"), v("QNAM", "9", "Topic"),
                v("QLABEL", "10", "Synonym Qualifier"), v("QVAL", "11", "Result Qualifier"),
                v("QORIG", "12", "Record Qualifier"), v("QEVAL", "13", "Record Qualifier")));
        datasets.add(ds("RELSUB", v("STUDYID", "1", "Identifier"), v("USUBJID", "2", "Identifier"),
                v("POOLID", "3", "Identifier"), v("RSUBJID", "4", "Identifier"),
                v("SREL", "5", "Record Qualifier")));
        datasets.add(ds("APRELSUB", v("STUDYID", "1", "Identifier"), v("APID", "2", "Identifier"),
                v("RSUBJID", "3", "Identifier"), v("RDEVID", "4", "Record Qualifier"),
                v("SREL", "5", "Record Qualifier")));
        StoredProduct model = StoredProduct.builder().key(aPlain.key()).version(aPlain.version())
                .classes(aPlain.classes()).datasets(datasets).build();
        StoredProduct ig = Objects.requireNonNull(viewWithApIg().sdtmProduct());
        List<StoredClass> classes = new ArrayList<>();
        for (StoredClass c : ig.classes())
        {
            List<StoredDataset> igDatasets = new ArrayList<>(c.datasets());
            if ("Relationship".equals(c.name()))
            {
                igDatasets.add(ds("RELSUB", v("STUDYID", "1", "Identifier", "Req"),
                        v("USUBJID", "2", "Identifier", "Exp"),
                        v("RSUBJID", "3", "Identifier", "Req"),
                        v("SREL", "4", "Record Qualifier", "Req")));
            }
            classes.add(cls(c.name(), c.classVariables(), igDatasets));
        }
        StoredProduct composed = StoredProduct.builder().key(ig.key()).version(ig.version())
                .modelHref(ig.modelHref()).classes(classes).build();
        return new StoreStandardsView("sdtmig", "3-4", composed, model, List.of(), null, null,
                null);
    }


    /**
     * MCO-T2 (MCO-D1, MCO-D13): over a Model SUPPQUAL that lists {@code APID}, {@code POOLID} and
     * {@code SPDEVID}, algorithm A's SQAP-- walk holds {@code APID} once after {@code USUBJID} —
     * the ASSOCIATED PERSONS class's, with its SDTMIG-AP Core — {@code USUBJID} permissible and
     * <b>no</b> {@code SPDEVID} or {@code POOLID} (SDTMIG-AP 1.0 §2.1: variables only applicable to
     * study subjects; the {@code sqapae} / {@code sqapmh} examples print neither); a subject's
     * SUPP-- walk is the Model's table whole; algorithm B keeps the IG's.
     */
    @Test
    void anApSupplementOverTheModelsSuppQualHoldsApidOnceAndNoSpdevidOrPoolid()
    {
        StoreStandardsView view = viewWithModelRelationshipDatasets();
        List<StandardVariable> sqap = view.modelVariables("SQAPAE",
                StoreStandardsViewApOrderTest::noClass);
        assertEquals(List.of("STUDYID", "RDOMAIN", "USUBJID", "APID", "IDVAR", "IDVARVAL", "QNAM",
                "QLABEL", "QVAL", "QORIG", "QEVAL"), names(sqap));
        assertEquals(Tier.AP_IDENTIFIERS, row(sqap, "APID").provenance().tier());
        assertEquals("Req", row(sqap, "APID").attributes().get("core"));
        assertEquals("Perm", row(sqap, "USUBJID").attributes().get("core"));
        assertEquals(Tier.SUPPQUAL, row(sqap, "IDVAR").provenance().tier());
        assertEquals(
                List.of("STUDYID", "RDOMAIN", "USUBJID", "APID", "POOLID", "SPDEVID", "IDVAR",
                        "IDVARVAL", "QNAM", "QLABEL", "QVAL", "QORIG", "QEVAL"),
                names(view.modelVariables("SUPPAE", StoreStandardsViewApOrderTest::noClass)),
                "a subject supplement: the Model's SUPPQUAL whole");
        assertEquals(
                List.of("STUDYID", "RDOMAIN", "USUBJID", "APID", "IDVAR", "IDVARVAL", "QNAM",
                        "QLABEL", "QVAL", "QORIG", "QEVAL"),
                names(view.standardVariables("SQAPAE", StoreStandardsViewApOrderTest::noClass)),
                "algorithm B: the IG's SUPPQUAL with APID placed");
    }


    /**
     * MCO-T2 (RV-P50T2 LOW-3): a Model whose SUPPQUAL lists {@code APID} but which carries no
     * ASSOCIATED PERSONS class (no real product has that shape) keeps the Model SUPPQUAL's own
     * {@code APID} row in its place, untagged as the class's and with no Core moved; the
     * subject-only identifiers still leave.
     */
    @Test
    void anApSupplementWithoutTheClassKeepsTheModelSuppQualsApid()
    {
        StoredProduct plain = model(false);
        List<StoredClass> classes = new ArrayList<>();
        for (StoredClass c : plain.classes())
        {
            if (!"Associated Persons".equals(c.name()))
            {
                classes.add(c);
            }
        }
        StoreStandardsView view = viewWithModelRelationshipDatasets(
                StoredProduct.builder().key(plain.key()).version(plain.version()).classes(classes)
                        .datasets(plain.datasets()).build());
        List<StandardVariable> sqap = view.modelVariables("SQAPAE",
                StoreStandardsViewApOrderTest::noClass);
        assertEquals(List.of("STUDYID", "RDOMAIN", "USUBJID", "APID", "IDVAR", "IDVARVAL", "QNAM",
                "QLABEL", "QVAL", "QORIG", "QEVAL"), names(sqap));
        assertEquals(Tier.SUPPQUAL, row(sqap, "APID").provenance().tier(), "the Model's own row");
        assertNull(row(sqap, "USUBJID").attributes().get("core"), "no class: no Core is moved");
    }


    /** MCO-T2: {@link StoreStandardsView#placeSupplementApid} places nothing twice. */
    @Test
    void theSupplementApidPlacementIsIdempotent()
    {
        StandardVariable apid = ap("APID");
        List<StandardVariable> once = StoreStandardsView.placeSupplementApid(
                List.of(walkRow("STUDYID", "Identifier"), walkRow("USUBJID", "Identifier")), apid);
        assertSame(once, StoreStandardsView.placeSupplementApid(once, apid));
        assertEquals(List.of("STUDYID", "USUBJID", "APID"), names(once));
    }


    /**
     * MCO-T8 (MCO-D16): an {@code AP--} dataset the Model defines under its own name walks that
     * Model dataset — APRELSUB is SDTM 1.4–2.1's {@code STUDYID APID RSUBJID RDEVID SREL}, not
     * RELSUB's walk with the Associated Persons variables placed (which carried RELSUB's
     * {@code POOLID}); APDM and APMH, which the Model does not define, keep their parents' walks.
     */
    @Test
    void anApDatasetTheModelDefinesWalksItsOwnModelDataset()
    {
        StoreStandardsView view = viewWithModelRelationshipDatasets();
        List<StandardVariable> aprelsub = view.modelVariables("APRELSUB",
                StoreStandardsViewApOrderTest::noClass);
        assertEquals(List.of("STUDYID", "APID", "RSUBJID", "RDEVID", "SREL"), names(aprelsub));
        assertEquals(Tier.MODEL_DATASET, row(aprelsub, "APID").provenance().tier());
        assertEquals(List.of("STUDYID", "USUBJID", "POOLID", "RSUBJID", "SREL"),
                names(view.modelVariables("RELSUB", StoreStandardsViewApOrderTest::noClass)),
                "RELSUB keeps its own table");
        assertEquals(
                List.of("STUDYID", "DOMAIN", "APID", "RSUBJID", "RDEVID", "SREL", "SUBJID", "AGE"),
                names(view.modelVariables("APDM", StoreStandardsViewApOrderTest::noClass)),
                "APDM: DM's walk with the Associated Persons variables placed");
        assertEquals(APMH,
                names(view.modelVariables("APMH", StoreStandardsViewApOrderTest::noClass)));
        assertEquals(List.of("STUDYID", "APID", "RSUBJID", "RDEVID", "SREL"),
                names(view.standardVariables("APRELSUB", StoreStandardsViewApOrderTest::noClass)),
                "algorithm B: the IG's APRELSUB");
    }


    @SuppressWarnings("PMD.UnusedFormalParameter")
    private static @Nullable String noClass(String aDomain)
    {
        return null;
    }


    private static List<String> names(List<StandardVariable> aRows)
    {
        return aRows.stream().map(StandardVariable::name).toList();
    }


    private static StandardVariable row(List<StandardVariable> aRows, String aName)
    {
        return aRows.stream().filter(r -> aName.equals(r.name())).findFirst().orElseThrow();
    }


    /** Whether {@code aColumns} occur in {@code aWalk} in this order (each one present). */
    private static void assertInOrder(List<String> aColumns, List<String> aWalk, String aWhat)
    {
        int last = -1;
        for (String c : aColumns)
        {
            int at = aWalk.indexOf(c);
            assertTrue(at > last, aWhat + ": " + c + " out of order in " + aWalk);
            last = at;
        }
    }


    /** Algorithm A (the model walk) and algorithm B (the IG-override walk). */
    private static List<BiFunction<StoreStandardsView, String, List<StandardVariable>>> walks()
    {
        return List.of((view, d) -> view.modelVariables(d, StoreStandardsViewApOrderTest::noClass),
                (view, d) -> view.standardVariables(d, StoreStandardsViewApOrderTest::noClass));
    }


    @Test
    void anApGeneralDatasetFollowsTheApIgTableOnBothAlgorithms()
    {
        for (boolean apidIsGeneral : List.of(false, true))
        {
            for (var walk : walks())
            {
                List<StandardVariable> apmh = walk.apply(view(apidIsGeneral), "APMH");
                String what = "APMH, APID a general identifier: " + apidIsGeneral;
                assertEquals(APMH, names(apmh), what);
                assertInOrder(AP_TABLE_MH, names(apmh), what + " (SDTMIG-AP 1.0 §2.1.1)");
                assertInOrder(List.of("STUDYID", "DOMAIN", "APID", "MHSEQ", "MHGRPID", "RSUBJID",
                        "SREL", "MHTERM"), names(apmh), what + " (the APSC example's shape)");
                for (String ap : List.of("APID", "RSUBJID", "RDEVID", "SREL"))
                {
                    assertEquals(Tier.AP_IDENTIFIERS, row(apmh, ap).provenance().tier(),
                            what + ": " + ap);
                }
            }
        }
    }


    @Test
    void anApDemographicsDatasetFollowsTheApIgTableOnBothAlgorithms()
    {
        for (var walk : walks())
        {
            List<StandardVariable> apdm = walk.apply(view(false), "APDM");
            assertEquals(List.of("STUDYID", "DOMAIN", "APID", "RSUBJID", "RDEVID", "SREL", "SUBJID",
                    "AGE"), names(apdm));
            // the SDTMIG-AP 1.0 APDM example
            assertInOrder(List.of("STUDYID", "DOMAIN", "APID", "RSUBJID", "SREL", "AGE"),
                    names(apdm), "APDM");
            assertEquals(Tier.AP_IDENTIFIERS, row(apdm, "APID").provenance().tier());
            assertEquals(Tier.AP_IDENTIFIERS, row(apdm, "SREL").provenance().tier());
        }
    }


    @Test
    void theParentWalksAreUnchanged()
    {
        for (boolean apidIsGeneral : List.of(false, true))
        {
            List<String> mh = new ArrayList<>(MH);
            if (apidIsGeneral)
            {
                mh.add(3, "APID");
            }
            for (var walk : walks())
            {
                assertEquals(mh, names(walk.apply(view(apidIsGeneral), "MH")));
                assertEquals(List.of("STUDYID", "DOMAIN", "USUBJID", "SUBJID", "AGE"),
                        names(walk.apply(view(apidIsGeneral), "DM")));
            }
        }
    }


    /**
     * SQAP-- (SAP-F11 follow-up): an AP supplement gains {@code APID} right after {@code USUBJID},
     * as SDTMIG-AP 1.0's examples print it ({@code sqapae.xpt}: {@code STUDYID RDOMAIN USUBJID APID
     * IDVAR …}) and the SUPPQUAL structure of SDTM Model 1.4–2.1 lists it ({@code STUDYID, RDOMAIN,
     * USUBJID, APID, POOLID, …}). The class's other variables ({@code RSUBJID, RDEVID, SREL}) are
     * no SUPPQUAL variables. The ASSOCIATED PERSONS class is the Model's: the real IGs carry none,
     * and reading it from the IG alone gave every SQAP-- walk no {@code APID} at all.
     */
    @Test
    void anApSupplementGainsApidAfterUsubjidOnBothAlgorithms()
    {
        List<String> suppqual = List.of("STUDYID", "RDOMAIN", "USUBJID", "IDVAR", "IDVARVAL",
                "QNAM", "QLABEL", "QVAL", "QORIG", "QEVAL");
        List<String> sqap = new ArrayList<>(suppqual);
        sqap.add(3, "APID");
        for (boolean apidIsGeneral : List.of(false, true))
        {
            for (var walk : walks())
            {
                List<StandardVariable> sqapmh = walk.apply(view(apidIsGeneral), "SQAPMH");
                assertEquals(sqap, names(sqapmh),
                        "SQAPMH, APID a general identifier: " + apidIsGeneral);
                assertInOrder(List.of("STUDYID", "RDOMAIN", "USUBJID", "APID", "IDVAR", "IDVARVAL",
                        "QNAM"), names(sqapmh), "the sqapae example");
                assertEquals(Tier.AP_IDENTIFIERS, row(sqapmh, "APID").provenance().tier());
                assertEquals(suppqual, names(walk.apply(view(apidIsGeneral), "SUPPMH")),
                        "a subject supplement is unchanged");
            }
        }
    }


    @Test
    void theSupplementPlacementsEdges()
    {
        StandardVariable apid = ap("APID");
        List<StandardVariable> noUsubjid = List.of(walkRow("STUDYID", "Identifier"),
                walkRow("RDOMAIN", "Identifier"), walkRow("IDVAR", "Identifier"));
        List<StandardVariable> placed = StoreStandardsView.placeSupplementApid(noUsubjid, apid);
        assertEquals(List.of("STUDYID", "RDOMAIN", "APID", "IDVAR"), names(placed),
                "no USUBJID: after RDOMAIN (the sqapmh example)");
        assertSame(apid, placed.get(2));
        assertEquals(List.of("STUDYID", "APID", "QNAM"),
                names(StoreStandardsView.placeSupplementApid(
                        List.of(walkRow("STUDYID", "Identifier"), walkRow("QNAM", "Topic")), apid)),
                "neither USUBJID nor RDOMAIN: after STUDYID");
        assertEquals(
                List.of("APID", "QNAM"), names(StoreStandardsView
                        .placeSupplementApid(List.of(walkRow("QNAM", "Topic")), apid)),
                "none of the three: first");
        List<StandardVariable> held = List.of(walkRow("STUDYID", "Identifier"),
                walkRow("RDOMAIN", "Identifier"), walkRow("USUBJID", "Identifier"),
                walkRow("APID", "Identifier"), walkRow("IDVAR", "Identifier"));
        assertSame(held, StoreStandardsView.placeSupplementApid(held, apid),
                "a supplement structure that lists APID keeps its own");
        assertSame(noUsubjid, StoreStandardsView.placeSupplementApid(noUsubjid, null),
                "no ASSOCIATED PERSONS class (SDTM Model 1.2 / 1.3): the supplement as it is");
    }


    /**
     * SDTMIG-AP 1.0 §2.1: "The structure of AP domains is therefore the same as those for study
     * subject domains, with the exception of variables that are only applicable to study subjects
     * (such as the identifiers USUBJID and SPDEVID)." The two it names leave every {@code AP--}
     * walk, on both algorithms, with their Core; the parent walks keep them. The identifiers the
     * guide does not name ({@code POOLID} here) stay — the {@code COREJ-SDTM-5608} reading (Q140).
     */
    @Test
    void theSubjectOnlyIdentifiersLeaveEveryApWalk()
    {
        for (boolean apidIsGeneral : List.of(false, true))
        {
            for (var walk : walks())
            {
                for (String ap : List.of("APMH", "APDM"))
                {
                    List<String> names = names(walk.apply(view(apidIsGeneral), ap));
                    assertTrue(!names.contains("USUBJID") && !names.contains("SPDEVID"),
                            ap + ": " + names);
                }
                assertTrue(names(walk.apply(view(apidIsGeneral), "APMH")).contains("POOLID"));
                List<String> mh = names(walk.apply(view(apidIsGeneral), "MH"));
                assertTrue(mh.contains("USUBJID") && mh.contains("SPDEVID"), "MH: " + mh);
            }
        }
        List<StandardVariable> sqap = view(false).standardVariables("SQAPMH",
                StoreStandardsViewApOrderTest::noClass);
        assertEquals("USUBJID", sqap.get(2).name(),
                "an AP supplement keeps USUBJID (the sqapae example prints it, null)");
    }


    /**
     * SDTMIG-AP 1.0 §2.1 names {@code USUBJID} as applicable to study subjects only, and the
     * guide's supplement examples (p. 16) bear it out: {@code sqapae.xpt} prints {@code USUBJID}
     * null, {@code sqapmh.xpt} has no such column. An {@code SQAP--} walk keeps the column with
     * Core {@code Perm}, so neither example is missing a required variable or holds a null one
     * (RV-DELTA-b M1: as Req, CG0014 / CG0014-B / SD0002 / SD0056 fired on both). A subject's
     * supplement keeps SUPPQUAL's Req.
     */
    @Test
    void anApSupplementHoldsUsubjidPermissibleOnBothAlgorithms()
    {
        for (boolean apidIsGeneral : List.of(false, true))
        {
            for (var walk : walks())
            {
                String what = ", APID a general identifier: " + apidIsGeneral;
                for (String sqap : List.of("SQAPMH", "SQAPAE"))
                {
                    List<StandardVariable> rows = walk.apply(view(apidIsGeneral), sqap);
                    assertEquals("Perm", row(rows, "USUBJID").attributes().get("core"),
                            sqap + " USUBJID" + what);
                    assertEquals(2, names(rows).indexOf("USUBJID"), sqap + " keeps the column");
                    assertEquals("Req", row(rows, "APID").attributes().get("core"),
                            sqap + " APID" + what);
                }
                assertEquals("Req", row(walk.apply(view(apidIsGeneral), "SUPPMH"), "USUBJID")
                        .attributes().get("core"), "a subject supplement keeps Req" + what);
            }
        }
        StoreStandardsView view = view(false);
        List<String> required = view.requiredVariables("SQAPMH",
                StoreStandardsViewApOrderTest::noClass);
        assertTrue(!required.contains("USUBJID") && required.contains("APID"),
                "SQAPMH requires APID, not USUBJID: " + required);
        assertTrue(view.requiredVariables("SUPPMH", StoreStandardsViewApOrderTest::noClass)
                .contains("USUBJID"), "SUPPMH requires USUBJID");
    }


    @Test
    void theSupplementPermissibleEdges()
    {
        List<StandardVariable> none = List.of(walkRow("STUDYID", "Identifier"),
                walkRow("RDOMAIN", "Identifier"), ap("APID"));
        assertSame(none, StoreStandardsView.withSubjectOnlyIdentifiersPermissible(none),
                "no subject-only identifier: the structure as it is");
        StandardVariable perm = new StandardVariable("USUBJID", Map.of("core", "Perm"),
                walkRow("USUBJID", "Identifier").provenance());
        List<StandardVariable> already = List.of(walkRow("STUDYID", "Identifier"), perm);
        assertSame(already, StoreStandardsView.withSubjectOnlyIdentifiersPermissible(already),
                "already permissible: the structure as it is");
        StandardVariable usubjid = new StandardVariable("USUBJID",
                Map.of("core", "Req", "role", "Identifier", "label", "Unique Subject Identifier"),
                walkRow("USUBJID", "Identifier").provenance());
        StandardVariable spdevid = new StandardVariable("SPDEVID", Map.of(),
                walkRow("SPDEVID", "Identifier").provenance());
        List<StandardVariable> in = List.of(walkRow("STUDYID", "Identifier"), usubjid, ap("APID"),
                spdevid);
        List<StandardVariable> out = StoreStandardsView.withSubjectOnlyIdentifiersPermissible(in);
        assertEquals(names(in), names(out), "order and columns kept");
        assertEquals(
                Map.of("core", "Perm", "role", "Identifier", "label", "Unique Subject Identifier"),
                out.get(1).attributes(), "only the Core moves");
        assertSame(usubjid.provenance(), out.get(1).provenance());
        assertEquals("Perm", out.get(3).attributes().get("core"), "SPDEVID, §2.1's other one");
        assertSame(in.get(0), out.get(0));
        assertSame(in.get(2), out.get(2));
        assertEquals("Req", usubjid.attributes().get("core"), "the input row is untouched");
    }


    /**
     * SDTMIG-AP 1.0 §2.1.1, the Core column: APID Req, RSUBJID Exp, RDEVID Perm, SREL Req. The SDTM
     * Model's ASSOCIATED PERSONS class publishes no Core, so without the guide's every AP-- walk
     * held APID / RSUBJID / SREL as variables of no Core, and FDA / PMDA-SD1076 took them for model
     * variables added to a standard domain on every conforming AP-- dataset (STORE-AP3).
     */
    @Test
    void theAssociatedPersonsVariablesCarryTheApIgCoresOnBothAlgorithms()
    {
        Map<String, String> cores = Map.of("APID", "Req", "RSUBJID", "Exp", "RDEVID", "Perm",
                "SREL", "Req");
        for (boolean apidIsGeneral : List.of(false, true))
        {
            for (var walk : walks())
            {
                for (String ap : List.of("APMH", "APDM"))
                {
                    List<StandardVariable> rows = walk.apply(view(apidIsGeneral), ap);
                    for (var e : cores.entrySet())
                    {
                        assertEquals(e.getValue(), row(rows, e.getKey()).attributes().get("core"),
                                ap + " " + e.getKey() + ", APID a general identifier: "
                                        + apidIsGeneral);
                    }
                }
                assertEquals("Req",
                        row(walk.apply(view(apidIsGeneral), "SQAPMH"), "APID").attributes()
                                .get("core"),
                        "SQAPMH APID, APID a general identifier: " + apidIsGeneral);
                if (apidIsGeneral)
                {
                    assertNull(row(walk.apply(view(true), "MH"), "APID").attributes().get("core"),
                            "a subject domain's general-identifier APID is no AP walk's");
                }
            }
        }
        StoreStandardsView view = view(false);
        List<String> required = view.requiredVariables("APMH",
                StoreStandardsViewApOrderTest::noClass);
        assertTrue(
                required.contains("APID") && required.contains("SREL")
                        && !required.contains("RSUBJID") && !required.contains("RDEVID"),
                "APID / SREL Req: " + required);
        List<String> expected = view.expectedVariables("APMH",
                StoreStandardsViewApOrderTest::noClass);
        assertTrue(expected.contains("RSUBJID") && !expected.contains("RDEVID"),
                "RSUBJID Exp, RDEVID Perm: " + expected);
    }


    @Test
    void aPublishedCoreStandsAndOtherVariablesAreUntouched()
    {
        StoredVariable published = v("APID", "1", "Identifier", "Perm");
        assertSame(published, StoreStandardsView.withAssociatedPersonsCore(published));
        StoredVariable other = v("MHTERM", "1", "Topic");
        assertSame(other, StoreStandardsView.withAssociatedPersonsCore(other));
        StoredVariable nameless = StoredVariable.builder().ordinal("1").build();
        assertSame(nameless, StoreStandardsView.withAssociatedPersonsCore(nameless));
        StoredVariable lower = StoreStandardsView
                .withAssociatedPersonsCore(v("srel", "4", "Identifier"));
        assertEquals("Req", lower.core(), "matched ignoring case");
        assertEquals("srel", lower.name());
        assertEquals("srel label", lower.label(), "every other field kept");
    }


    /**
     * SDTMIG-AP 1.0 specifies APDM and APRELSUB in full (§3.3.1, §4.1.1). Once the run's IG holds
     * them (an SDTMIG 3.2–3.4 run, BaseIgView's Associated Persons composition), the IG walk
     * answers each from its own definition, not from the DM / RELSUB walk with the Associated
     * Persons variables placed: no SUBJID / SITEID / SEX required of an APDM. The model walk keeps
     * the parent's shape — the Model has no APDM of its own, and §2.1 parallels AP domains with
     * their subject domains.
     */
    @Test
    void anApDatasetTheIgDefinesIsAnsweredByItsOwnDefinition()
    {
        StoreStandardsView view = viewWithApIg();
        List<StandardVariable> apdm = view.standardVariables("APDM",
                StoreStandardsViewApOrderTest::noClass);
        assertEquals(
                List.of("STUDYID", "DOMAIN", "APID", "RSUBJID", "RDEVID", "SREL", "AGE", "SEX"),
                names(apdm));
        assertEquals("Topic", row(apdm, "APID").role(), "APDM's APID is its Topic (§2.1.1)");
        assertEquals(Tier.IG_DATASET, row(apdm, "APID").provenance().tier());
        assertEquals(List.of("STUDYID", "DOMAIN", "APID", "SREL"),
                view.requiredVariables("APDM", StoreStandardsViewApOrderTest::noClass));
        assertEquals(List.of("STUDYID", "APID", "RSUBJID", "RDEVID", "SREL"),
                names(view.standardVariables("APRELSUB", StoreStandardsViewApOrderTest::noClass)));
        assertTrue(view.igDefinesDomain("APDM"));
        assertFalse(view.isDomainCustom("APRELSUB"));
        assertEquals("Special-Purpose", view.productClass("APDM").value().orElseThrow());
        assertEquals("Relationship", view.productClass("APRELSUB").value().orElseThrow());
        assertEquals(
                List.of("STUDYID", "DOMAIN", "APID", "RSUBJID", "RDEVID", "SREL", "SUBJID", "AGE"),
                names(view.modelVariables("APDM", StoreStandardsViewApOrderTest::noClass)),
                "the model walk: DM's with the Associated Persons variables placed");
        // the other AP-- datasets and the subject domains are unchanged by the IG's AP datasets
        for (var walk : walks())
        {
            assertEquals(APMH, names(walk.apply(view, "APMH")));
            assertEquals(List.of("STUDYID", "DOMAIN", "USUBJID", "SUBJID", "AGE"),
                    names(walk.apply(view, "DM")));
        }
    }


    private static StandardVariable sv(String aName, String aRole, Tier aTier)
    {
        return new StandardVariable(aName, Map.of("role", aRole),
                Provenance.of(aTier, Source.STORE));
    }


    private static StandardVariable ap(String aName)
    {
        return sv(aName, "Identifier", Tier.AP_IDENTIFIERS);
    }


    private static StandardVariable walkRow(String aName, String aRole)
    {
        return sv(aName, aRole, Tier.MODEL_CLASS);
    }


    @Test
    void thePlacementsEdges()
    {
        List<StandardVariable> walk = List.of(walkRow("STUDYID", "Identifier"));
        assertSame(walk, StoreStandardsView.placeAssociatedPersonsIdentifiers(walk, List.of()),
                "no AP-- dataset: the walk as it is");
        assertEquals(List.of("APID", "RSUBJID", "X"),
                names(StoreStandardsView.placeAssociatedPersonsIdentifiers(
                        List.of(walkRow("X", "Topic")), List.of(ap("APID"), ap("RSUBJID")))),
                "neither DOMAIN nor STUDYID: APID first, the rest after it");
        assertEquals(List.of("STUDYID", "DOMAIN", "MHSEQ", "RSUBJID", "SREL", "MHTERM"),
                names(StoreStandardsView.placeAssociatedPersonsIdentifiers(
                        List.of(walkRow("STUDYID", "Identifier"), walkRow("DOMAIN", "IDENTIFIER"),
                                walkRow("MHSEQ", "identifier"), walkRow("MHTERM", "Topic")),
                        List.of(ap("RSUBJID"), ap("SREL")))),
                "no APID: the rest after the last identifier, the role matched ignoring case");
        assertEquals(List.of("RSUBJID", "X"),
                names(StoreStandardsView.placeAssociatedPersonsIdentifiers(
                        List.of(walkRow("X", "Topic")), List.of(ap("RSUBJID")))),
                "no APID and no identifier: the rest first");

        StandardVariable firstApid = ap("APID");
        StandardVariable firstRsubjid = ap("RSUBJID");
        List<StandardVariable> doubled = StoreStandardsView.placeAssociatedPersonsIdentifiers(
                List.of(walkRow("STUDYID", "Identifier"), walkRow("DOMAIN", "Identifier")),
                List.of(firstApid, sv("APID", "Identifier", Tier.MODEL_DATASET), firstRsubjid,
                        sv("RSUBJID", "Identifier", Tier.MODEL_DATASET)));
        assertEquals(List.of("STUDYID", "DOMAIN", "APID", "RSUBJID"), names(doubled));
        assertSame(firstApid, doubled.get(2), "the first APID");
        assertSame(firstRsubjid, doubled.get(3), "the first RSUBJID");

        List<StandardVariable> held = StoreStandardsView.placeAssociatedPersonsIdentifiers(
                List.of(walkRow("STUDYID", "Identifier"), walkRow("DOMAIN", "Identifier"),
                        walkRow("USUBJID", "Identifier"), walkRow("APID", "Identifier"),
                        walkRow("RSUBJID", "Identifier"), walkRow("MHSEQ", "Identifier"),
                        walkRow("MHTERM", "Topic")),
                List.of(ap("APID"), ap("RSUBJID"), ap("SREL")));
        assertEquals(List.of("STUDYID", "DOMAIN", "APID", "RSUBJID", "MHSEQ", "SREL", "MHTERM"),
                names(held), "USUBJID leaves the walk");
        assertEquals(Tier.AP_IDENTIFIERS, row(held, "APID").provenance().tier(),
                "the class's APID replaces a general-identifier APID");
        assertEquals(Tier.MODEL_CLASS, row(held, "RSUBJID").provenance().tier(),
                "any other name the walk holds keeps the walk's entry and position");
    }
}
