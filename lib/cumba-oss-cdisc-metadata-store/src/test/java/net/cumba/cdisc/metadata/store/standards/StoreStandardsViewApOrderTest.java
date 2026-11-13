package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

    /** The APMH walk both algorithms answer over the fixture. */
    private static final List<String> APMH = List.of("STUDYID", "DOMAIN", "APID", "USUBJID",
            "POOLID", "SPDEVID", "MHSEQ", "MHGRPID", "RSUBJID", "RDEVID", "SREL", "MHTERM",
            "MHPRESP", "MHOCCUR", "MHDTC");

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
        return StoredProduct.builder().key("standards/sdtmig/3-4").version("3-4")
                .modelHref("/mdr/sdtm/2-0").classes(List.of(cls("Events", List.of(), List.of(mh)),
                        cls("Special-Purpose", List.of(), List.of(dm))))
                .build();
    }


    private static StoreStandardsView view(boolean aApidIsAGeneralIdentifier)
    {
        return new StoreStandardsView("sdtmig", "3-4", ig(), model(aApidIsAGeneralIdentifier),
                List.of(), null, null, null);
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
            assertEquals(List.of("STUDYID", "DOMAIN", "APID", "USUBJID", "RSUBJID", "RDEVID",
                    "SREL", "SUBJID", "AGE"), names(apdm));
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
        assertEquals(List.of("STUDYID", "DOMAIN", "APID", "USUBJID", "RSUBJID", "MHSEQ", "SREL",
                "MHTERM"), names(held));
        assertEquals(Tier.AP_IDENTIFIERS, row(held, "APID").provenance().tier(),
                "the class's APID replaces a general-identifier APID");
        assertEquals(Tier.MODEL_CLASS, row(held, "RSUBJID").provenance().tier(),
                "any other name the walk holds keeps the walk's entry and position");
    }
}
