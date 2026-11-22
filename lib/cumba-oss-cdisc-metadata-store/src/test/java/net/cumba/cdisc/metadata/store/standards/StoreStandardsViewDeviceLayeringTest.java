package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-engine-gap-adam-products-codelists-domain-wildcard} EGA-T1 (EG-CG-AR8-3, EGA-D8 /
 * D10): a medical-device structure's governing chain is followed by its parent structure's chain,
 * so an MDBDS / MDOCCDS dataset keeps the BDS / OCCDS variables (ADaMIG-MD 1.0 §3.1.2 p. 9:31–35,
 * §3.1.3 p. 9:73–76: <i>"The rest of BDS, including the standard BDS variables, can be used as
 * documented in the ADaMIG"</i>), the device tier governing the names it publishes. Real store
 * records, the shapes {@code adam-md-1-0} publishes (MDBDS = {@code SPDEVID} Req, {@code USUBJID}
 * Cond, {@code ASEQ} Perm; MDOCCDS = {@code SPDEVID} Req, {@code USUBJID} Cond; MDTTE a subclass).
 */
class StoreStandardsViewDeviceLayeringTest
{

    private static final String ADAMIG = "standards/adam/adamig-1-3";

    private static final String OCCDS = "standards/adam/adam-occds-1-1";

    private static final String MD = "standards/adam/adam-md-1-0";

    private static final String MDBDS = AdamDataStructureDetector.MEDICAL_DEVICE_BDS;

    private static final String MDOCCDS = AdamDataStructureDetector.MEDICAL_DEVICE_OCCDS;

    private static StoredVariable v(String aName, String aOrdinal, String aCore, String aType,
            String aLabel)
    {
        return StoredVariable.builder().name(aName).ordinal(aOrdinal).label(aLabel).core(aCore)
                .simpleDatatype(aType).build();
    }


    private static StoredDataStructure structure(String aName, String aClass,
            @Nullable String aSubClass, StoredVariable... aVars)
    {
        return new StoredDataStructure(aName, aName, "1", aClass, aSubClass,
                List.of(new StoredVariableSet("A", "A", "1", List.of(aVars), null)), null);
    }


    private static StoredProduct adamig()
    {
        return StoredProduct.builder().key(ADAMIG).version("1-3")
                .dataStructures(List.of(
                        structure("ADSL", AdamDataStructureDetector.ADSL, null,
                                v("STUDYID", "1", "Req", "Char", "Study Identifier")),
                        structure("BDS", AdamDataStructureDetector.BDS, null,
                                v("STUDYID", "1", "Req", "Char", "Study Identifier"),
                                v("USUBJID", "2", "Req", "Char", "Unique Subject Identifier"),
                                v("PARAM", "3", "Req", "Char", "Parameter"),
                                v("PARAMCD", "4", "Req", "Char", "Parameter Code"),
                                v("AVAL", "5", "Cond", "Num", "Analysis Value")),
                        structure("TTE", AdamDataStructureDetector.BDS,
                                AdamSubclassDetector.TIME_TO_EVENT,
                                v("CNSR", "1", "Req", "Num", "Censor"))))
                .build();
    }


    private static StoredProduct occds()
    {
        return StoredProduct.builder().key(OCCDS).version("1-1")
                .dataStructures(List.of(
                        structure("OCCDS", AdamDataStructureDetector.OCCDS, null,
                                v("STUDYID", "1", "Req", "Char", "Study Identifier"),
                                v("USUBJID", "2", "Req", "Char", "Unique Subject Identifier"),
                                v("ASTDT", "3", "Perm", "Num", "Analysis Start Date")),
                        structure("ADAE", AdamDataStructureDetector.OCCDS,
                                AdamSubclassDetector.ADVERSE_EVENT,
                                v("AEDECOD", "1", "Req", "Char", "Dictionary-Derived Term"))))
                .build();
    }


    private static StoredProduct md()
    {
        return StoredProduct.builder().key(MD).version("1-0")
                .dataStructures(List.of(
                        structure("MDOCCDS", MDOCCDS, null,
                                v("SPDEVID", "1", "Req", "Char", "Sponsor Device Identifier"),
                                v("USUBJID", "2", "Cond", "Char", "Unique Subject Identifier")),
                        structure("MDBDS", MDBDS, null,
                                v("SPDEVID", "1", "Req", "Char", "Sponsor Device Identifier"),
                                v("USUBJID", "2", "Cond", "Char", "Unique Subject Identifier"),
                                v("ASEQ", "3", "Perm", "Num", "Analysis Sequence Number")),
                        structure("MDTTE", MDBDS,
                                AdamSubclassDetector.MEDICAL_DEVICE_TIME_TO_EVENT)))
                .build();
    }


    private static StoreStandardsView view(StoredProduct... aOthers)
    {
        List<DeclaredAdamProduct> declared = new ArrayList<>();
        declared.add(new DeclaredAdamProduct(ADAMIG, adamig()));
        for (StoredProduct p : aOthers)
        {
            declared.add(new DeclaredAdamProduct(p.key(), p));
        }
        return new StoreStandardsView("adamig", "1-3", null, null, declared, null, null, null);
    }


    private static List<String> described(List<GoverningTier> aChain)
    {
        List<String> out = new ArrayList<>();
        aChain.forEach(t -> t.structures().forEach(s -> out.add(s.describe())));
        return out;
    }


    private static Map<String, String> resolve(StoreStandardsView aView, List<String> aTokens,
            String aColumn)
    {
        return LibraryTemplates.resolve(aColumn, aView.templateCandidates(aTokens, List.of(),
                s -> LibraryTemplates.storedEntries(s.structure())));
    }


    @Test
    void anMdbdsChainIsTheDeviceTierThenTheBdsTier()
    {
        StoreStandardsView view = view(occds(), md());
        assertEquals(List.of("MDBDS@" + MD, "BDS@" + ADAMIG),
                described(view.governingTiers(MDBDS, List.of())));
        // the device tier governs USUBJID (Cond there), BDS supplies the rest of its Req names
        assertEquals(List.of("SPDEVID", "STUDYID", "PARAM", "PARAMCD"),
                view.requiredForStructure(MDBDS, List.of()));
        List<String> tokens = AdamDataStructureDetector.structureSet(MDBDS);
        assertEquals("Num", resolve(view, tokens, "AVAL").get("simpleDatatype"),
                "AVAL typed from BDS");
        assertEquals("Analysis Value", resolve(view, tokens, "AVAL").get("label"));
        assertEquals("Sponsor Device Identifier", resolve(view, tokens, "SPDEVID").get("label"));
        assertEquals("Cond", resolve(view, tokens, "USUBJID").get("core"),
                "USUBJID governed by the device tier");
        assertEquals(List.of("SPDEVID", "USUBJID", "ASEQ", "STUDYID", "PARAM", "PARAMCD", "AVAL"),
                view.governingStructures(tokens, List.of()).stream()
                        .flatMap(s -> LibraryTemplates.storedEntries(s.structure()).stream())
                        .map(LibraryTemplates.Entry::name).distinct().toList(),
                "the column order: the device structure's names, then the parent's");
    }


    @Test
    void aDeviceSubclassChainKeepsTheSubclassOrderOverBothStructures()
    {
        StoreStandardsView view = view(occds(), md());
        assertEquals(List.of("MDTTE@" + MD, "MDBDS@" + MD, "TTE@" + ADAMIG, "BDS@" + ADAMIG),
                described(view.governingTiers(MDBDS,
                        List.of(AdamSubclassDetector.MEDICAL_DEVICE_TIME_TO_EVENT,
                                AdamSubclassDetector.TIME_TO_EVENT))));
        assertEquals(List.of("SPDEVID", "CNSR", "STUDYID", "PARAM", "PARAMCD"),
                view.requiredForStructure(MDBDS,
                        List.of(AdamSubclassDetector.MEDICAL_DEVICE_TIME_TO_EVENT,
                                AdamSubclassDetector.TIME_TO_EVENT)));
    }


    @Test
    void anMdoccdsChainIsTheDeviceTierThenTheOccdsChain()
    {
        StoreStandardsView view = view(occds(), md());
        assertEquals(List.of("MDOCCDS@" + MD, "ADAE@" + OCCDS, "OCCDS@" + OCCDS), described(
                view.governingTiers(MDOCCDS, List.of(AdamSubclassDetector.ADVERSE_EVENT))));
        assertEquals(List.of("SPDEVID", "STUDYID"), view.requiredForStructure(MDOCCDS, List.of()));
        assertEquals("Num", resolve(view, AdamDataStructureDetector.structureSet(MDOCCDS), "ASTDT")
                .get("simpleDatatype"), "ASTDT typed from OCCDS");
    }


    @Test
    void theClassKeyedWalkOfADeviceClassReachesTheParentStructure()
    {
        StoreStandardsView view = view(occds(), md());
        List<String> names = view.adamVariables("ADDV", _ -> MDBDS, _ -> List.of()).stream()
                .map(StandardVariable::name).toList();
        assertEquals(List.of("SPDEVID", "USUBJID", "ASEQ", "STUDYID", "PARAM", "PARAMCD", "AVAL"),
                names);
        assertEquals("Cond", view.adamVariables("ADDV", _ -> MDBDS, _ -> List.of()).get(1)
                .attributes().get("core"), "the device tier's USUBJID is the one reported");
    }


    @Test
    void withoutTheDeviceProductEveryReaderAnswersAsBefore()
    {
        StoreStandardsView view = view(occds());
        assertEquals(List.of(), view.governingTiers(MDBDS, List.of()));
        assertNull(view.requiredForStructure(MDBDS, List.of()));
        assertEquals(List.of(), view.governingTiers(MDOCCDS, List.of()));
        List<String> tokens = AdamDataStructureDetector.structureSet(MDBDS);
        // the callers' token loop reaches the parent token, as before the layering
        assertEquals(List.of("BDS@" + ADAMIG), view.governingStructures(tokens, List.of()).stream()
                .map(SourcedStructure::describe).toList());
        assertEquals("Num", resolve(view, tokens, "AVAL").get("simpleDatatype"));
        assertEquals("Req", resolve(view, tokens, "USUBJID").get("core"));
        assertEquals(List.of("STUDYID", "USUBJID", "PARAM", "PARAMCD"),
                view.requiredForStructure(AdamDataStructureDetector.BDS, List.of()));
    }


    @Test
    void aRootTokenIsNotLayered()
    {
        StoreStandardsView view = view(occds(), md());
        assertEquals(List.of("BDS@" + ADAMIG),
                described(view.governingTiers(AdamDataStructureDetector.BDS, List.of())));
        assertEquals(List.of("OCCDS@" + OCCDS),
                described(view.governingTiers(AdamDataStructureDetector.OCCDS, List.of())));
        assertTrue(view
                .governingTiers(AdamDataStructureDetector.DEVICE_LEVEL_ANALYSIS_DATASET, List.of())
                .isEmpty(), "no ADDL published here; ADDL has no supertype");
    }
}
