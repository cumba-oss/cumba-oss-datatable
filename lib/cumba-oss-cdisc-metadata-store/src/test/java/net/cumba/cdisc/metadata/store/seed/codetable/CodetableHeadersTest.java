package net.cumba.cdisc.metadata.store.seed.codetable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.cumba.cdisc.metadata.store.CodetableRole;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableHeaders.Header;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableHeaders.Kind;
import org.junit.jupiter.api.Test;

/** {@link CodetableHeaders} and {@link CodetableRoles} on the header spellings the files use. */
class CodetableHeadersTest
{

    @Test
    void keyBlocksAreToldByTheirWording()
    {
        assertEquals(new Header(Kind.CATEGORY_KEY, "C124298", "ONCRSCAT"),
                CodetableHeaders.classify(
                        "Category of Oncology Response Assessment (ONCRSCAT)\n(codelist code = C124298)"));
        assertEquals(new Header(Kind.TEST_CODE_KEY, "C106479", "RPTESTCD"),
                CodetableHeaders.classify(
                        "Reproductive System Findings Test Code \n(RPTESTCD)\n(codelist code =C106479)"));
        assertEquals(new Header(Kind.TEST_NAME, "C96781", "ONCRTS"), CodetableHeaders.classify(
                "Oncology Response Assessment Test Name\n(ONCRTS)\n(codelist code = C96781)"));
    }


    @Test
    void codelistColumnsNameTheirSubmissionValueAndCode()
    {
        assertEquals(new Header(Kind.CODELIST, "C71620", "UNIT"),
                CodetableHeaders.classify("Unit  \n(UNIT)\n(codelist code = C71620 )"));
        assertEquals(new Header(Kind.CODELIST, "C66742", "NY"),
                CodetableHeaders.classify("No Yes Response (NY) \n(codelist code = C66742)"));
        assertEquals(new Header(Kind.ADDITIONAL, null, null),
                CodetableHeaders.classify("Additional Response Codelists\n(Concept Code)"));
        assertEquals(new Header(Kind.C_CODE, null, null),
                CodetableHeaders.classify("C-code\n(Concept Code)"));
        assertEquals(new Header(Kind.OTHER, null, null), CodetableHeaders.classify("Notes"));
        assertEquals(new Header(Kind.OTHER, null, null), CodetableHeaders.classify(""));
    }


    @Test
    void anAdditionalCellNamesOneOrMoreWholeCodelists()
    {
        assertEquals(List.of(new CodetableHeaders.WholeCodelist("SETTING", "C127262")),
                CodetableHeaders.additionalCodelists("SETTING (C127262)"));
        assertEquals(
                List.of(new CodetableHeaders.WholeCodelist("FRM", "C66726"),
                        new CodetableHeaders.WholeCodelist("UNIT", "C71620")),
                CodetableHeaders.additionalCodelists("FRM (C66726); UNIT ( C71620 )"));
        assertEquals(List.of(), CodetableHeaders.additionalCodelists(""));
    }


    @Test
    void theRoleRosterIsDisjointSortedAndFailsTowardSilence()
    {
        Set<String> all = new HashSet<>();
        for (List<String> list : List.of(CodetableRoles.UNIT, CodetableRoles.UNCLASSIFIED,
                CodetableRoles.RESULT))
        {
            List<String> sorted = new ArrayList<>(list);
            sorted.sort(null);
            assertEquals(sorted, list, "each roster list is sorted");
            for (String sv : list)
            {
                assertTrue(all.add(sv), sv + " is on two roster lists");
            }
        }
        assertEquals(CodetableRole.UNIT, CodetableRoles.roleOf("AGEU"));
        assertEquals(CodetableRole.UNCLASSIFIED, CodetableRoles.roleOf("GFTSDTL"));
        assertEquals(CodetableRole.RESULT, CodetableRoles.roleOf("SEX"));
        assertEquals(CodetableRole.UNCLASSIFIED, CodetableRoles.roleOf("NOTONTHEROSTER"));
        assertEquals(CodetableRole.UNCLASSIFIED, CodetableRoles.roleOf(null));
    }


    @Test
    void theKnownIdsAreSortedAndHoldTheRuleConsumers()
    {
        List<String> sorted = new ArrayList<>(CodetableIds.KNOWN);
        sorted.sort(null);
        assertEquals(sorted, CodetableIds.KNOWN);
        assertTrue(CodetableIds.KNOWN.containsAll(List.of("DD", "ONCOLOGY", "RP", "SC", "SS")));
        assertEquals("TSPARMCD", CodetableIds.testCodeVariable("TS"));
        assertEquals("RSTESTCD", CodetableIds.testCodeVariable("RS"));
        assertEquals("FA", CodetableIds.domainOfSheetPrefix("FACV").orElseThrow());
        assertEquals("EG", CodetableIds.domainOfSheetPrefix("HE").orElseThrow());
    }
}
