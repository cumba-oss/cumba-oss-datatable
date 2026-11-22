package net.cumba.datatable.study;

import static net.cumba.datatable.study.StudyTables.row;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.cumba.datatable.IDataTable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * {@link DomainOfHead}: the CDISC domain of a data set's head. The first block is the engine's
 * {@code CdiscDomainResolverTest} (Fix #59) over real tables instead of Mockito stubs; the second
 * pins the declared-domain step the engine's inventory form adds ({@code PLAN-bugfix-engine-
 * leftovers} EB2, ruling EB-Q2 (c); the engine's {@code SplitMemberDeclaredDomainTest} exercises
 * the same step through a real Define).
 *
 * <p>
 * Resolution order under test:
 * </p>
 * <ol>
 * <li>{@code DOMAIN} column on row 0 wins.</li>
 * <li>Otherwise the declared domain, never for a supplemental or relationship data set.</li>
 * <li>Otherwise {@link SplitDatasets#unsplitName} of the member name for digit / SUPP / AP splits,
 * else the raw member name.</li>
 * </ol>
 */
class DomainOfHeadTest
{

    /** A head with a {@code DOMAIN} column, or none; {@code aRows} rows all carrying the value. */
    private static IDataTable head(@Nullable String aMemberName, boolean aHasDomainColumn,
            @Nullable String aDomainValue, int aRows)
    {
        List<String> columns = aHasDomainColumn ? List.of("STUDYID", "DOMAIN", "USUBJID")
                : List.of("STUDYID", "USUBJID");
        List<List<@Nullable String>> rows = new ArrayList<>();
        for (int r = 0; r < aRows; r++)
        {
            rows.add(
                    aHasDomainColumn ? row("S1", aDomainValue, "S1-0" + r) : row("S1", "S1-0" + r));
        }
        return StudyTables.table(aMemberName, true, columns, rows);
    }

    /**
     * A declaration that answers {@code aDomain} for every member and records whom it was asked.
     */
    private static final class Declared implements Function<String, @Nullable String>
    {

        private final @Nullable String domain;

        private final List<String> asked = new ArrayList<>();

        Declared(@Nullable String aDomain)
        {
            domain = aDomain;
        }


        @Override
        public @Nullable String apply(String aMemberName)
        {
            asked.add(aMemberName);
            return domain;
        }
    }

    // ------------------------------------------------------------------
    // Without a declaration (the engine's one-argument form)
    // ------------------------------------------------------------------

    @Test
    void domainColumnPresentWithValue_returnsColumnValue()
    {
        // Member name LBHE, DOMAIN column says LB → LB wins. This is the LBHE bug regression.
        assertEquals("LB", DomainOfHead.of(head("LBHE", true, "LB", 1), null));
    }


    @Test
    void lbheStyleSplit_withoutDomainColumn_returnsMemberName()
    {
        // LBHE-style suffix isn't recognised by SplitDatasets.unsplitName (it's not digit-suffix
        // and not SUPP/AP-prefix). Without a DOMAIN column, the member name is returned.
        assertEquals("LBHE", DomainOfHead.of(head("LBHE", false, null, 0), null));
    }


    @Test
    void digitSuffixSplit_withoutDomainColumn_unsplits()
    {
        assertEquals("LB", DomainOfHead.of(head("LB1", false, null, 0), null));
    }


    @Test
    void suppLetterSplit_withoutDomainColumn_unsplits()
    {
        // SUPPLBHM → SUPPLBH (SUPP letter-suffix split rule).
        assertEquals("SUPPLBH", DomainOfHead.of(head("SUPPLBHM", false, null, 0), null));
    }


    @Test
    void domainColumnPresentButRowCountZero_fallsBackToMemberName()
    {
        // DOMAIN column exists but the table has zero rows → cannot read row 0 → falls back.
        assertEquals("AE", DomainOfHead.of(head("AE", true, "XX", 0), null));
    }


    @Test
    void domainColumnValueMissing_fallsBackToMemberName()
    {
        // Row 0 has DOMAIN as missing → falls back. Mirrors a malformed dataset.
        assertEquals("AE", DomainOfHead.of(head("AE", true, null, 1), null));
    }


    @Test
    void domainColumnEmptyString_fallsBackToMemberName()
    {
        assertEquals("AE", DomainOfHead.of(head("AE", true, "", 1), null));
    }


    @Test
    void nonSplitDatasetWithoutDomainColumn_returnsMemberName()
    {
        assertEquals("AE", DomainOfHead.of(head("AE", false, null, 0), null));
    }


    @Test
    void nullTable_returnsEmptyString()
    {
        assertEquals("", DomainOfHead.of(null, null));
        assertEquals("", DomainOfHead.of(null, new Declared("FA")));
    }


    @Test
    void nullMemberName_returnsEmptyString()
    {
        Declared declared = new Declared("FA");
        assertEquals("", DomainOfHead.of(head(null, false, null, 0), null));
        assertEquals("", DomainOfHead.of(head(null, false, null, 0), declared));
        assertEquals(List.of(), declared.asked, "a nameless head is never looked up");
    }


    @Test
    void emptyMemberName_returnsEmptyString()
    {
        Declared declared = new Declared("FA");
        assertEquals("", DomainOfHead.of(head("", false, null, 0), null));
        assertEquals("", DomainOfHead.of(head("", false, null, 0), declared));
        assertEquals(List.of(), declared.asked, "a nameless head is never looked up");
    }


    @Test
    void domainColumnValueDifferentFromMember_columnWins()
    {
        // Defensive: DOMAIN column says XX even though member name is LBHE. Column wins.
        assertEquals("XX", DomainOfHead.of(head("LBHE", true, "XX", 1), null));
    }


    /** Only row 0 is read: a later row's {@code DOMAIN} never decides. */
    @Test
    void onlyRowZeroIsRead()
    {
        IDataTable lb = StudyTables.table("LBHE", true, List.of("DOMAIN"),
                List.of(row("LB"), row("XX")));
        assertEquals("LB", DomainOfHead.of(lb, null));
        IDataTable blankFirst = StudyTables.table("LB1", true, List.of("DOMAIN"),
                List.of(row(""), row("XX")));
        assertEquals("LB", DomainOfHead.of(blankFirst, null), "row 0 blank ⇒ the name, not row 1");
    }

    // ------------------------------------------------------------------
    // With a declaration (the engine's inventory form)
    // ------------------------------------------------------------------


    /** A zero-row {@code FACE} the Define declares as {@code Domain="FA"} is part of FA. */
    @Test
    void theDeclarationNamesTheDomainOfAZeroRowMember()
    {
        Declared declared = new Declared("FA");
        assertEquals("FA", DomainOfHead.of(head("FACE", true, "FA", 0), declared));
        assertEquals(List.of("FACE"), declared.asked, "asked with the member name as it is");
    }


    @Test
    void withoutADeclarationTheMemberStaysWhatItsNameSays()
    {
        assertEquals("FACE", DomainOfHead.of(head("FACE", false, null, 0), new Declared(null)));
        assertEquals("FACE", DomainOfHead.of(head("FACE", false, null, 0), new Declared("")));
        assertEquals("FACE", DomainOfHead.of(head("FACE", false, null, 0), new Declared("  ")));
        assertEquals("LB", DomainOfHead.of(head("LB1", false, null, 0), new Declared(null)),
                "no declaration ⇒ the name heuristic, split digits included");
    }


    @Test
    void aDomainLessOrBlankDomainMemberReadsTheDeclarationToo()
    {
        assertEquals("FA", DomainOfHead.of(head("FACE", false, null, 3), new Declared("FA")));
        assertEquals("FA", DomainOfHead.of(head("FACE", true, "", 3), new Declared("FA")));
        assertEquals("FA", DomainOfHead.of(head("FACE", true, null, 3), new Declared("FA")));
    }


    @Test
    void theDomainCellWinsOverTheDeclaration()
    {
        Declared declared = new Declared("FA");
        assertEquals("XX", DomainOfHead.of(head("FACE", true, "XX", 1), declared));
        assertEquals(List.of(), declared.asked, "a DOMAIN cell answers before any declaration");
    }


    /**
     * Define-XML 2.1 gives a supplemental data set its PARENT's {@code Domain}: reading it would
     * make {@code SUPPFA} a member of FA. Named {@code SUPP…} / {@code SQ…} in any case, or
     * carrying {@code RDOMAIN}, the head never reads the declaration.
     */
    @Test
    void aSupplementalOrRelationshipDatasetNeverJoinsTheDeclaredDomain()
    {
        Declared declared = new Declared("FA");
        assertEquals("SUPPFA", DomainOfHead.of(head("SUPPFA", false, null, 0), declared));
        assertEquals("suppfa", DomainOfHead.of(head("suppfa", false, null, 0), declared));
        assertEquals("SQAPDM", DomainOfHead.of(head("SQAPDM", false, null, 0), declared));
        assertEquals("sqfa", DomainOfHead.of(head("sqfa", false, null, 0), declared));
        IDataTable relrec = StudyTables.table("RELREC", true, List.of("STUDYID", "RDOMAIN"),
                List.of());
        assertEquals("RELREC", DomainOfHead.of(relrec, declared));
        assertEquals(List.of(), declared.asked, "never asked for a supplemental or relationship");
        IDataTable rdomainLower = StudyTables.table("FACE", false, List.of("rdomain"), List.of());
        assertEquals("FACE", DomainOfHead.of(rdomainLower, declared),
                "RDOMAIN is found as the table resolves names (here case-insensitively)");
    }


    /**
     * {@code PLAN-engine-gap-model-column-order-supp-relrec} MCO-T3: a data set the SDTM Model
     * names has no {@code DOMAIN} variable at any version, so its {@code DOMAIN} cell is an extra
     * variable and never its domain — it stays what its (unsplit) name says. A data set the Model
     * does not name keeps the cell (DR lists {@code DOMAIN}; a sponsor dataset with both
     * {@code RDOMAIN} and {@code DOMAIN} is read by its cell, MCO-D5).
     */
    @Test
    void aDatasetTheModelNamesIsNeverReIdentifiedByADomainCell()
    {
        for (String name : List.of("RELREC", "RELSUB", "RELSPEC", "RELREF", "POOLDEF", "APRELSUB",
                "SUPPAE", "SQAPAE"))
        {
            assertEquals(name, DomainOfHead.of(head(name, true, "X", 1), null), name);
            assertEquals(name, DomainOfHead.of(head(name, true, "AE", 1), new Declared("AE")),
                    name + " with a declaration");
        }
        assertEquals("SUPPLBH", DomainOfHead.of(head("SUPPLBHM", true, "X", 1), null),
                "a split supplemental: its unsplit name");
        assertEquals("RELREC", DomainOfHead.of(head("RELREC1", true, "X", 1), null));
        assertEquals("relrec", DomainOfHead.of(head("relrec", true, "X", 1), null),
                "any case; the member keeps its own spelling");
        assertEquals("XX", DomainOfHead.of(head("DR", true, "XX", 1), null),
                "DR lists DOMAIN: not Model-named");
        assertEquals("LB", DomainOfHead.of(head("LBHE", true, "LB", 1), null));
        assertEquals("XX", DomainOfHead.of(head("AE", true, "XX", 1), null));
        IDataTable sponsor = StudyTables.table("XX", true, List.of("STUDYID", "RDOMAIN", "DOMAIN"),
                List.of(row("S1", "AE", "XX")));
        assertEquals("XX", DomainOfHead.of(sponsor, null), "MCO-D5: the name decides, not RDOMAIN");
    }


    /** MCO-T3: the exported predicate both cell readers ask. */
    @Test
    void theModelNamedPredicate()
    {
        for (String name : List.of("RELREC", "relsub", "RELSPEC1", "RELREF", "POOLDEF", "APRELSUB",
                "SUPPAE", "suppqual", "SQAPAE"))
        {
            assertTrue(DomainOfHead.namedByTheModel(name), name);
        }
        for (String name : List.of("DR", "AE", "LBHE", "APDM", "RELRECX", "XX"))
        {
            assertFalse(DomainOfHead.namedByTheModel(name), name);
        }
        assertFalse(DomainOfHead.namedByTheModel(null));
        assertFalse(DomainOfHead.namedByTheModel(""));
    }
}
