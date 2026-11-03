package net.cumba.datatable.study;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.cumba.cdisc.metadata.store.standards.AssociatedPersons;
import net.cumba.cdisc.metadata.store.standards.HeadFacts;
import org.junit.jupiter.api.Test;

/** {@link HeadFactsOf#of}: the head facts the store's standards API reads from a table. */
class HeadFactsOfTest
{

    @Test
    void aHeadCarriesItsDomainCellMemberNameAndColumnsInOrder()
    {
        HeadFacts head = HeadFactsOf.of(StudyTables.table("LBHE", false,
                List.of("STUDYID", "DOMAIN", "USUBJID", "LBTESTCD"),
                List.of(List.of("S1", "LB", "U1", "HGB"))));
        assertEquals("LB", head.cdiscDomain(), "the DOMAIN cell, not the member name");
        assertEquals("LBHE", head.memberName());
        assertEquals(List.of("STUDYID", "DOMAIN", "USUBJID", "LBTESTCD"), head.columns());
        assertFalse(head.caseSensitiveColumns());
    }


    @Test
    void anUnresolvableDomainIsNull()
    {
        HeadFacts head = HeadFactsOf.of(StudyTables.table(null, false, List.of("X"), List.of()));
        assertNull(head.cdiscDomain(), "no DOMAIN cell and no name: nothing to resolve");
        assertNull(head.memberName());
    }


    @Test
    void theCallersDomainWins()
    {
        HeadFacts head = HeadFactsOf.of(
                StudyTables.table("XX1", false, List.of("DOMAIN"), List.of(List.of("XX"))), "YY");
        assertEquals("YY", head.cdiscDomain());
    }


    /**
     * The table's own name matching travels: the {@code AP--} predicate reads {@code APID} the way
     * {@code DataTableMeta.getColumnIndex} reads it — ignoring case by default, exactly on a
     * case-sensitive table.
     */
    @Test
    void theColumnCaseSettingTravelsToTheApPredicate()
    {
        List<String> columns = List.of("STUDYID", "domain", "apid", "RSUBJID");
        List<List<String>> rows = List.of(List.of("S1", "APLB", "A1", "U1"));
        HeadFacts insensitive = HeadFactsOf.of(StudyTables.table("APLB", false, columns, rows));
        HeadFacts sensitive = HeadFactsOf.of(StudyTables.table("APLB", true, columns, rows));
        assertTrue(sensitive.caseSensitiveColumns());
        assertEquals("APLB", insensitive.cdiscDomain(),
                "the DOMAIN cell is found ignoring case on a default table");
        assertTrue(AssociatedPersons.isAssociatedPersons(insensitive));
        assertFalse(AssociatedPersons.isAssociatedPersons(sensitive),
                "a case-sensitive table has no APID column, only apid");
    }
}
