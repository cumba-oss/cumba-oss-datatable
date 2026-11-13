package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static net.cumba.datatable.impl.merge.MergeFixtures.resolver;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.merge.Cardinality;
import net.cumba.datatable.merge.CardinalityViolationException;
import net.cumba.datatable.merge.ChildMergeSpec;
import net.cumba.datatable.merge.DatasetResolver;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-corej-sdtm-big-hotspots} HS-1: the child parent index holds only the keys the primary
 * rows probe ({@code ChildMatcher.ParentIndex}), and it answers exactly as the full build over
 * every parent row — the oracle kept behind {@link ChildMatcher#ofFullIndex}. Compared per primary
 * row: {@code ordinalOf}, {@code matchesOf} (rows and their order), {@code issues()}, and the
 * authored cardinality check (its message included), over named fixtures and seeded random rounds.
 */
class ChildMatcherProbeIndexTest
{

    private static final int ROUNDS = 300;

    private static final String SUPP_HEADER = "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL";

    private static final String AE_HEADER = "STUDYID,DOMAIN,USUBJID,AESEQ:N,AEGRPID";

    /**
     * The retention measure: a large parent and three pointers. The full build indexes every parent
     * row (2 000 keys); the probe-filtered build only the three keys the primary rows probe.
     */
    @Test
    void theIndex_holdsOnlyTheKeysThePrimaryRowsProbe()
    {
        List<String[]> ae = new ArrayList<>();
        for (int s = 0; s < 400; s++)
        {
            for (int q = 1; q <= 5; q++)
            {
                ae.add(cells("S1", "AE", "01-" + s, String.valueOf(q), "G" + q));
            }
        }
        IDataTable parent = raw("AE", AE_HEADER, ae);
        IDataTable supp = raw("SUPPAE", SUPP_HEADER,
                rows(cells("S1", "AE", "01-7", "AESEQ", "3"),
                        cells("S1", "AE", "01-399", "AESEQ", "5"),
                        cells("S1", "AE", "01-0", "AESEQ", "1")));
        ChildMatcher m = ChildMatcher.of(supp, ChildMergeSpec.builder().build(), resolver(parent),
                false);
        List<String> matches = new ArrayList<>();
        for (int r = 0; r < supp.getRowCount(); r++)
        {
            matches.add(matchesOf(m, r));
        }
        assertEquals(List.of("[37]", "[1999]", "[0]"), matches);
        assertTrue(m.indexedKeys() <= supp.getRowCount(), "the index holds " + m.indexedKeys()
                + " keys for " + supp.getRowCount() + " primary rows");
    }


    /** SUPP with a numeric and a character pointer, padded and case-varied {@code IDVAR}. */
    @Test
    void supp_numericAndCharacterPointers_paddedText_idvarCase()
    {
        IDataTable ae = raw("AE", AE_HEADER,
                rows(cells("S1", "AE", "01-001", "1", "G1"), cells("S1", "AE", "01-001", "2", "G1"),
                        cells("S1", "AE", "01-002", "1", " G2"),
                        cells("S1", "AE", "01-002", "", "G2")));
        IDataTable supp = raw("SUPPAE", SUPP_HEADER,
                rows(cells("S1", "AE", "01-001", "AESEQ", "1"),
                        cells("S1", "AE", "01-001", "aeseq", " 2"),
                        cells("S1", "AE", "01-001", " AEGRPID ", "G1"),
                        cells("S1", "AE", "01-002", "AEGRPID", " G2"),
                        cells("S1", "AE", "01-002", "AEGRPID", "G2"),
                        cells("S1", "AE", "01-002", "AESEQ", "01.0"),
                        cells("S1", "AE", "01-002", "AESEQ", "")));
        assertSameAnswers("supp", supp, ChildMergeSpec.builder().build(), false, ae);
    }


    /** An absent pointer column, an unresolved parent, blank pointers, several parents. */
    @Test
    void absentPointerColumn_unresolvedParent_blankPointer_severalParents()
    {
        IDataTable ae = raw("AE", AE_HEADER, rows(cells("S1", "AE", "01-001", "1", "G1")));
        IDataTable cm = raw("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N",
                rows(cells("S1", "CM", "01-001", "4"), cells("S1", "CM", "01-001", "4")));
        IDataTable supp = raw("SUPPQUAL", SUPP_HEADER,
                rows(cells("S1", "AE", "01-001", "AESPID", "1"),
                        cells("S1", "LB", "01-001", "LBSEQ", "1"),
                        cells("S1", "", "01-001", "", ""),
                        cells("S1", "AE", "01-001", "AESEQ", " "),
                        cells("S1", "CM", "01-001", "CMSEQ", "4"),
                        cells("S1", "AE", "01-001", "AESEQ", "1"),
                        cells("S1", "AE", "01-001", "AESPID", "2")));
        String answers = assertSameAnswers("several", supp, ChildMergeSpec.builder().build(), false,
                ae, cm);
        assertTrue(answers.contains("pointer column AESPID is not a column of parent AE"), answers);
    }


    /**
     * JKM R5: {@code MIS} ≠ {@code MIS_A} ≠ {@code ""} on the parent and on the primary side; each
     * matches exactly its own identity, never another one and never "no key".
     */
    @Test
    void missingKeyIdentities_matchOnlyThemselves_onBothSides()
    {
        IDataTable ae = raw("AE", AE_HEADER,
                rows(cells("S1", "AE", "<MIS>", "1", "G1"), cells("S1", "AE", "<MIS_A>", "1", "G1"),
                        cells("S1", "AE", "", "1", "G1"), cells("S1", "AE", "01-001", "1", "G1")));
        IDataTable supp = raw("SUPPAE", SUPP_HEADER,
                rows(cells("S1", "AE", "", "AESEQ", "1"),
                        cells("S1", "AE", "<MIS_A>", "AESEQ", "1"),
                        cells("S1", "AE", "<MIS>", "AESEQ", "1"),
                        cells("S1", "AE", "<MIS_B>", "AESEQ", "1")));
        assertSameAnswers("missing", supp, ChildMergeSpec.builder().build(), false, ae);
        ChildMatcher m = ChildMatcher.of(supp, ChildMergeSpec.builder().build(), resolver(ae),
                false);
        assertEquals(List.of("[2]", "[1]", "[0]", "[]"),
                List.of(matchesOf(m, 0), matchesOf(m, 1), matchesOf(m, 2), matchesOf(m, 3)));
    }


    /**
     * SEND: a study-wide row (blank subject and pool) probes the plain postings, a pool row its
     * pool's record only; the same rows read under SDTM match blank subjects only.
     */
    @Test
    void send_studyWideAndPoolRows_andTheSdtmControl()
    {
        IDataTable cl = raw("CL", "STUDYID,DOMAIN,USUBJID,POOLID,CLSEQ:N",
                rows(cells("S1", "CL", "A1", "", "1"), cells("S1", "CL", "A2", "", "1"),
                        cells("S1", "CL", "", "P1", "1"), cells("S1", "CL", "", "P2", "1"),
                        cells("S1", "CL", "A1", "", "2"), cells("S2", "CL", "A9", "", "1")));
        IDataTable supp = raw("SUPPCL", "STUDYID,RDOMAIN,USUBJID,POOLID,IDVAR,IDVARVAL",
                rows(cells("S1", "CL", "", "", "CLSEQ", "1"),
                        cells("S1", "CL", "", "P1", "CLSEQ", "1"),
                        cells("S1", "CL", "A1", "", "CLSEQ", "2"),
                        cells("S2", "CL", "<MIS>", "", "CLSEQ", "1")));
        for (List<String> keys : List.of(List.of("STUDYID", "USUBJID", "POOLID"),
                List.of("USUBJID"), List.of("STUDYID")))
        {
            ChildMergeSpec spec = ChildMergeSpec.builder().subjectKeys(keys).build();
            assertSameAnswers("send " + keys, supp, spec, true, cl);
            assertSameAnswers("sdtm " + keys, supp, spec, false, cl);
        }
        ChildMatcher m = ChildMatcher.of(supp, ChildMergeSpec.builder().build(), resolver(cl),
                true);
        assertEquals("[0, 1, 2, 3]", matchesOf(m, 0), "study-wide: every CLSEQ 1 record of S1");
        assertEquals("[2]", matchesOf(m, 1), "pool P1's record only");
    }


    /** Authored cardinalities: the right-unique ones keep the full build; every message agrees. */
    @Test
    void authoredCardinality_sameVerdictAndMessage()
    {
        IDataTable ae = raw("AE", AE_HEADER, rows(cells("S1", "AE", "01-001", "1", "G1"),
                cells("S1", "AE", "01-001", "2", "G1"), cells("S1", "AE", "01-002", "1", "G2")));
        IDataTable supp = raw("SUPPAE", SUPP_HEADER,
                rows(cells("S1", "AE", "01-001", "AEGRPID", "G1"),
                        cells("S1", "AE", "01-002", "AESEQ", "1"),
                        cells("S1", "AE", "01-002", "AESEQ", "1")));
        for (Cardinality c : Cardinality.values())
        {
            String answers = assertSameAnswers("cardinality " + c, supp,
                    ChildMergeSpec.builder().cardinality(c).build(), false, ae);
            assertEquals(c == Cardinality.MANY_TO_MANY, answers.startsWith("ok"), answers);
        }
        IDataTable unique = raw("SUPPAE", SUPP_HEADER,
                rows(cells("S1", "AE", "01-002", "AESEQ", "1")));
        assertTrue(assertSameAnswers("1:1 clean", unique,
                ChildMergeSpec.builder().cardinality(Cardinality.ONE_TO_ONE).build(), false, ae)
                        .startsWith("ok"));
    }


    /**
     * Seeded random rounds over every arm at once: the probe-filtered build answers as the full.
     */
    @Test
    void randomRounds_probeFilteredBuild_answersAsTheFullBuild()
    {
        for (int round = 0; round < ROUNDS; round++)
        {
            Random rnd = new Random(0x5DB16L * 31 + round);
            boolean send = rnd.nextBoolean();
            boolean pool = rnd.nextBoolean();
            List<String[]> ae = new ArrayList<>();
            int aeRows = rnd.nextInt(40);
            for (int r = 0; r < aeRows; r++)
            {
                ae.add(pool
                        ? cells(pick(rnd, STUDY), "AE", pick(rnd, SUBJECT), pick(rnd, POOL),
                                pick(rnd, SEQ), pick(rnd, GROUP))
                        : cells(pick(rnd, STUDY), "AE", pick(rnd, SUBJECT), pick(rnd, SEQ),
                                pick(rnd, GROUP)));
            }
            List<String[]> cm = new ArrayList<>();
            int cmRows = rnd.nextInt(12);
            for (int r = 0; r < cmRows; r++)
            {
                cm.add(cells(pick(rnd, STUDY), "CM", pick(rnd, SUBJECT), pick(rnd, SEQ)));
            }
            List<String[]> supp = new ArrayList<>();
            int suppRows = rnd.nextInt(20);
            for (int r = 0; r < suppRows; r++)
            {
                supp.add(pool
                        ? cells(pick(rnd, STUDY), pick(rnd, RDOMAIN), pick(rnd, SUBJECT),
                                pick(rnd, POOL), pick(rnd, IDVAR), pick(rnd, IDVARVAL))
                        : cells(pick(rnd, STUDY), pick(rnd, RDOMAIN), pick(rnd, SUBJECT),
                                pick(rnd, IDVAR), pick(rnd, IDVARVAL)));
            }
            IDataTable aeTable = raw("AE",
                    pool ? "STUDYID,DOMAIN,USUBJID,POOLID,AESEQ:N,AEGRPID" : AE_HEADER, ae);
            IDataTable cmTable = raw("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N", cm);
            IDataTable suppTable = raw("SUPPQUAL",
                    pool ? "STUDYID,RDOMAIN,USUBJID,POOLID,IDVAR,IDVARVAL" : SUPP_HEADER, supp);
            ChildMergeSpec.ChildMergeSpecBuilder spec = ChildMergeSpec.builder();
            switch (rnd.nextInt(4))
            {
            case 1 -> spec.subjectKeys(List.of("USUBJID"));
            case 2 -> spec.subjectKeys(List.of("STUDYID"));
            case 3 -> spec.parentDataset(rnd.nextBoolean() ? "AE" : "cm");
            default ->
            {
                // the default subject keys
            }
            }
            switch (rnd.nextInt(6))
            {
            case 0 -> spec.cardinality(Cardinality.ONE_TO_ONE);
            case 1 -> spec.cardinality(Cardinality.ONE_TO_MANY);
            case 2 -> spec.cardinality(Cardinality.MANY_TO_ONE);
            case 3 -> spec.cardinality(Cardinality.MANY_TO_MANY);
            default ->
            {
                // unauthored
            }
            }
            assertSameAnswers("round " + round, suppTable, spec.build(), send, aeTable, cmTable);
        }
    }

    private static final String[] STUDY =
    {
            "S1", "S1", "S1", "S2", ""
    };

    private static final String[] SUBJECT =
    {
            "01-001", "01-002", "01-002", "", "<MIS>", "<MIS_A>"
    };

    private static final String[] POOL =
    {
            "", "", "P1", "P2", "<MIS>"
    };

    private static final String[] SEQ =
    {
            "1", "1", "2", "3", "", "<MIS_A>"
    };

    private static final String[] GROUP =
    {
            "G1", "G1", "G2", " G1", "", "<MIS>"
    };

    private static final String[] RDOMAIN =
    {
            "AE", "AE", "AE", "ae", "CM", "LB", "", "<MIS>"
    };

    private static final String[] IDVAR =
    {
            "AESEQ", "AESEQ", "aeseq", " AESEQ ", "AEGRPID", "AEGRPID", "CMSEQ", "CMSEQ", "LBSEQ",
            "AESPID", "", "<MIS>"
    };

    private static final String[] IDVARVAL =
    {
            "1", "1", "2", "3", " 1", "1 ", "01.0", "1.5", "G1", " G1", "G2", "", " ", "<MIS>",
            "<MIS_A>"
    };

    private static String pick(Random aRnd, String[] aPool)
    {
        return aPool[aRnd.nextInt(aPool.length)];
    }


    /**
     * Runs the probe-filtered and the full build in {@code MergeBuilder}'s order (cardinality
     * check, then {@code matchesOf} per primary row, then the issues) and asserts the two answers
     * equal.
     *
     * @return the answer, for further assertions.
     */
    private static String assertSameAnswers(String aCase, IDataTable aPrimary, ChildMergeSpec aSpec,
            boolean aSend, IDataTable... aParents)
    {
        DatasetResolver res = resolver(aParents);
        String full = answers(ChildMatcher.ofFullIndex(aPrimary, aSpec, res, aSend), aPrimary);
        ChildMatcher probed = ChildMatcher.of(aPrimary, aSpec, res, aSend);
        String filtered = answers(probed, aPrimary);
        assertEquals(full, filtered, aCase);
        Cardinality c = aSpec.getCardinality();
        if (c == null || !c.rightUnique())
        {
            assertTrue(probed.indexedKeys() <= aPrimary.getRowCount(),
                    aCase + ": " + probed.indexedKeys() + " keys for " + aPrimary.getRowCount()
                            + " primary rows");
        }
        return full;
    }


    private static String answers(ChildMatcher aMatcher, IDataTable aPrimary)
    {
        StringBuilder out = new StringBuilder();
        try
        {
            aMatcher.checkCardinality();
            out.append("ok");
        }
        catch (CardinalityViolationException ex)
        {
            out.append(ex.getMessage());
        }
        out.append('\n').append(aMatcher.parentNames()).append(aMatcher.unresolved());
        for (int r = 0; r < aPrimary.getRowCount(); r++)
        {
            out.append('\n').append(r).append(": ").append(aMatcher.ordinalOf(r)).append(' ')
                    .append(matchesOf(aMatcher, r));
        }
        for (ChildMatcher.Issue i : aMatcher.issues())
        {
            out.append('\n').append(i);
        }
        return out.toString();
    }


    private static String matchesOf(ChildMatcher aMatcher, int aRow)
    {
        IntList rows = new IntList(4);
        aMatcher.matchesOf(aRow, rows);
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++)
        {
            out.add(rows.get(i));
        }
        return out.toString();
    }


    private static String[] cells(String... aCells)
    {
        return aCells;
    }


    private static List<String[]> rows(String[]... aRows)
    {
        return List.of(aRows);
    }


    /**
     * A table as {@link MergeFixtures#table} builds it, but from cells taken verbatim (padding
     * kept): {@code :N} makes a DOUBLE column, {@code <MIS>} / {@code <MIS_A>} / {@code <MIS_B>}
     * are missing values, an empty numeric cell is {@code MIS}.
     */
    private static IDataTable raw(String aName, String aHeader, List<String[]> aRows)
    {
        String[] heads = aHeader.split(",", -1);
        CachedDataTableColumn[] columns = new CachedDataTableColumn[heads.length];
        DataTableColumnMeta[] metas = new DataTableColumnMeta[heads.length];
        DataValueType[] types = new DataValueType[heads.length];
        for (int c = 0; c < heads.length; c++)
        {
            boolean numeric = heads[c].endsWith(":N");
            String name = numeric ? heads[c].substring(0, heads[c].length() - 2) : heads[c];
            types[c] = numeric ? DataValueType.DOUBLE : DataValueType.STRING;
            columns[c] = new CachedDataTableColumn(c, types[c]);
            metas[c] = DataTableColumnMeta.builder().index(c).name(name).label(name).type(types[c])
                    .length(numeric ? 8 : 40).build();
        }
        for (String[] row : aRows)
        {
            for (int c = 0; c < heads.length; c++)
            {
                columns[c].addElement(value(row[c], types[c]));
            }
        }
        for (CachedDataTableColumn col : columns)
        {
            col.complete();
        }
        DataTableMeta meta = DataTableMeta.builder().name(aName).columns(metas)
                .rowCount(aRows.size()).totalRowCount(aRows.size()).build();
        return new ColumnCachedDataTable(meta, columns);
    }


    private static @Nullable Object value(String aText, DataValueType aType)
    {
        if (aText.startsWith("<") && aText.endsWith(">"))
        {
            return MissingValue.valueOf(aText.substring(1, aText.length() - 1));
        }
        if (aType == DataValueType.STRING)
        {
            return aText;
        }
        return aText.isBlank() ? MissingValue.MIS : (Object) Double.valueOf(aText.strip());
    }
}
