package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The ADaM template side of the standards view: the governing structures a dataset is ordered by,
 * and the template candidates a column resolves against — the own chain, the ADSL chain (D9) and
 * the stems pooled across every declared product — over {@link LibraryTemplates#storedEntries}.
 */
class StoreStandardsViewTemplatesTest
{

    private static final String ADAMIG = "standards/adam/adamig-1-3";

    private static final String OCCDS = "standards/adam/adam-occds-1-1";

    private static StoredVariable v(String aName, String aOrdinal, String aLabel)
    {
        return StoredVariable.builder().name(aName).ordinal(aOrdinal).label(aLabel).core("Req")
                .role("Identifier").simpleDatatype("Char").build();
    }


    private static StoredDataStructure structure(String aName, String aClass,
            @Nullable String aSubClass, StoredVariable... aVars)
    {
        // two variable sets, so the stored entries are flattened and ordered by ordinal
        int half = aVars.length / 2;
        return new StoredDataStructure(aName, aName, "1", aClass, aSubClass,
                List.of(new StoredVariableSet("B", "B", "2",
                        List.of(Arrays.copyOfRange(aVars, half, aVars.length)), null),
                        new StoredVariableSet("A", "A", "1",
                                List.of(Arrays.copyOfRange(aVars, 0, half)), null)),
                null);
    }


    private static StoredProduct adamig()
    {
        return StoredProduct.builder().key(ADAMIG).version("1-3")
                .dataStructures(List.of(
                        structure("ADSL", AdamDataStructureDetector.ADSL, null,
                                v("USUBJID", "1", "Unique Subject Identifier"),
                                v("TRTxxP", "2", "Planned Treatment for Period xx")),
                        structure("BDS", AdamDataStructureDetector.BDS, null,
                                v("PARAMCD", "1", "Parameter Code"),
                                v("AVALCATy", "2", "Analysis Value Category y"),
                                v("*SDT", "3", "{Start Date}"), v("", "4", "nameless"))))
                .build();
    }


    private static StoredProduct occds()
    {
        return StoredProduct.builder().key(OCCDS).version("1-1").dataStructures(List.of(
                structure("OCCDS", AdamDataStructureDetector.OCCDS, null,
                        v("USUBJID", "1", "Unique Subject Identifier"), v("*DT", "2", "{Date}")),
                structure("ADAE", AdamDataStructureDetector.OCCDS,
                        AdamSubclassDetector.ADVERSE_EVENT, v("AEDECOD", "1", "Dictionary Term"),
                        v("AOCCzzFL", "2", "Occurrence zz Flag"))))
                .build();
    }


    private static StoreStandardsView view()
    {
        return new StoreStandardsView("adamig", "1-3", null, null,
                List.of(new DeclaredAdamProduct(ADAMIG, adamig()),
                        new DeclaredAdamProduct(OCCDS, occds())),
                null, null, null);
    }


    private static List<String> names(List<LibraryTemplates.Entry> aEntries)
    {
        List<String> out = new ArrayList<>();
        aEntries.forEach(e -> out.add(e.name()));
        return out;
    }


    @Test
    void theStoredEntriesAreOrderedByOrdinalWithoutRole()
    {
        StoredDataStructure bds = adamig().dataStructures().get(1);
        List<LibraryTemplates.Entry> entries = LibraryTemplates.storedEntries(bds);
        assertEquals(List.of("PARAMCD", "AVALCATy", "*SDT"), names(entries), "nameless skipped");
        Map<String, String> paramcd = entries.get(0).attributes();
        assertEquals("Parameter Code", paramcd.get("label"));
        assertEquals("Req", paramcd.get("core"));
        assertFalse(paramcd.containsKey("role"), "ADaM publishes no role");
        StoredDataStructure described = new StoredDataStructure("OCCDS", "OCCDS", "1",
                AdamDataStructureDetector.OCCDS, null,
                List.of(new StoredVariableSet("A", "A", "1", List
                        .of(StoredVariable.builder().name("cmtrt").description("CM.CMTRT").build(),
                                StoredVariable.builder().name("CMTRT").description("second")
                                        .build(),
                                StoredVariable.builder().name("CMDECOD").build(),
                                StoredVariable.builder().description("nameless").build()),
                        null)),
                null);
        assertEquals(Map.of("CMTRT", "CM.CMTRT"), LibraryTemplates.storedDescriptions(described),
                "upper-cased names, the first description of a name kept");
    }


    @Test
    void theGoverningStructuresAreTheFirstTokenWithAChain()
    {
        StoreStandardsView view = view();
        List<String> blankFirst = new ArrayList<>(Arrays.asList(null, " ", "NO SUCH STRUCTURE",
                AdamDataStructureDetector.BDS, AdamDataStructureDetector.ADSL));
        assertEquals(List.of("BDS@" + ADAMIG), view.governingStructures(blankFirst, List.of())
                .stream().map(SourcedStructure::describe).toList());
        // a subclass tier first, then its base
        assertEquals(List.of("ADAE@" + OCCDS, "OCCDS@" + OCCDS),
                view.governingStructures(List.of(AdamDataStructureDetector.OCCDS),
                        List.of(AdamSubclassDetector.ADVERSE_EVENT)).stream()
                        .map(SourcedStructure::describe).toList());
        assertEquals(List.of(), view.governingStructures(List.of("NONE"), List.of()));
    }


    @Test
    void aColumnResolvesThroughItsChainThenAdslThenTheStems()
    {
        StoreStandardsView view = view();
        LibraryTemplates.Candidates bds = view.templateCandidates(
                List.of(AdamDataStructureDetector.BDS), List.of(),
                s -> LibraryTemplates.storedEntries(s.structure()));
        assertEquals("Analysis Value Category 3",
                LibraryTemplates.resolve("AVALCAT3", bds).get("label"), "own index template");
        assertEquals("Planned Treatment for Period 01",
                LibraryTemplates.resolve("TRT01P", bds).get("label"), "D9: the ADSL chain");
        Map<String, String> stem = LibraryTemplates.resolve("LBSDT", bds);
        assertEquals("*SDT", stem.get("name"), "the longest stem, pooled across the products");
        assertEquals("{Date}", stem.get(LibraryTemplates.stemKey("*DT")));
        assertTrue(LibraryTemplates.resolve("XYZ", bds).isEmpty());
        // an ADSL dataset has no ADSL chain beside its own
        LibraryTemplates.Candidates adsl = view.templateCandidates(
                List.of(AdamDataStructureDetector.ADSL), List.of(),
                s -> LibraryTemplates.storedEntries(s.structure()));
        assertEquals("Planned Treatment for Period 02",
                LibraryTemplates.resolve("TRT02P", adsl).get("label"));
        assertTrue(LibraryTemplates.resolve("PARAMCD", adsl).isEmpty());
        // the subclass tier governs its base
        LibraryTemplates.Candidates ae = view.templateCandidates(
                List.of(AdamDataStructureDetector.OCCDS),
                List.of(AdamSubclassDetector.ADVERSE_EVENT),
                s -> LibraryTemplates.storedEntries(s.structure()));
        assertEquals("Occurrence 01 Flag", LibraryTemplates.resolve("AOCC01FL", ae).get("label"));
        assertEquals("Unique Subject Identifier",
                LibraryTemplates.resolve("USUBJID", ae).get("label"));
        // no token with a chain: only ADSL and the stems remain
        LibraryTemplates.Candidates none = view.templateCandidates(List.of("NONE"), List.of(),
                s -> LibraryTemplates.storedEntries(s.structure()));
        assertEquals("Unique Subject Identifier",
                LibraryTemplates.resolve("USUBJID", none).get("label"));
    }
}
