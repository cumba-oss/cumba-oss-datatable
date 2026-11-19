package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static net.cumba.datatable.impl.merge.MergeFixtures.UNSUPPLIED;
import static net.cumba.datatable.impl.merge.MergeFixtures.request;
import static net.cumba.datatable.impl.merge.MergeFixtures.table;
import static net.cumba.datatable.impl.merge.MergeFixtures.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.view.MergeDataTable;
import net.cumba.datatable.merge.Cardinality;
import net.cumba.datatable.merge.ChildMergeSpec;
import net.cumba.datatable.merge.JoinType;
import net.cumba.datatable.merge.KeyColumn;
import net.cumba.datatable.merge.KeyedMergeSpec;
import net.cumba.datatable.merge.MergeKind;
import net.cumba.datatable.merge.MergeMeta;
import net.cumba.datatable.merge.MergedPart;
import net.cumba.datatable.merge.MergedTable;
import net.cumba.datatable.merge.MergedTables;
import net.cumba.datatable.merge.RelrecPartSpec;
import net.cumba.datatable.merge.SuppMergeSpec;
import net.cumba.datatable.view.RowSourced;
import net.cumba.datatable.view.RowSources;
import net.cumba.datatable.view.SourceRecord;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The row sources of a {@link MergedTable} ({@code PLAN-feature-merge-record-numbers} MRN-T2,
 * MRN-T3, MRN-T5): a RELREC n:m expansion lists the same primary record with each related record; a
 * SUPP part lists one record per {@code QNAM} — the SUPP row whose {@code QVAL} the cell shows,
 * {@code -1} where no SUPP row qualifies the record, {@code -2} where several do or a subject- and
 * a record-level row conflict, per row on one column; a split SUPP names the member; and on every
 * merge the step agrees with {@link MergedTable#partRowOf} part by part.
 */
class MergedTableRowSourcesTest
{

    private static final String SUPP_HEADER = "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,QNAM,QLABEL,QVAL";

    private static SourceRecord rec(String aDataset, @Nullable String aLabel, long aRecord)
    {
        return new SourceRecord(aDataset, aLabel, aRecord, null);
    }


    private static SourceRecord rec(String aDataset, @Nullable String aLabel, long aRecord,
            String aColumn)
    {
        return new SourceRecord(aDataset, aLabel, aRecord, aColumn);
    }


    private static List<List<SourceRecord>> allRows(IDataTable aTable)
    {
        List<List<SourceRecord>> out = new ArrayList<>();
        for (long r = 0; r < aTable.getRowCount(); r++)
        {
            out.add(RowSources.of(aTable, r));
        }
        return out;
    }


    private static KeyedMergeSpec.KeyedMergeSpecBuilder dmJoin()
    {
        return KeyedMergeSpec.builder().qualifier("DM").key(KeyColumn.of("STUDYID"))
                .key(KeyColumn.of("USUBJID"));
    }

    /** One call of a step's sink. */
    private record Call(IDataTable source, long row, @Nullable String label,
            @Nullable String column)
    {
    }

    private static List<Call> step(IDataTable aTable, long aRow)
    {
        List<Call> calls = new ArrayList<>();
        assertTrue(((RowSourced) aTable).forEachSource(aRow,
                (source, row, label, column) -> calls.add(new Call(source, row, label, column))));
        return calls;
    }


    /**
     * MRN-T5: on every row, the step's call for each part is {@code (partSource(tableIndex),
     * partRowOf(p, row))} — part 0 {@code primaryRowOf} — and a SUPP or flag part steps into its
     * own table at the merged row; every record the walk lists for a SUPP column is the SUPP row
     * whose {@code QVAL} the cell shows.
     */
    private static void assertStepAgreesWithPartRows(MergedTable aTable)
    {
        MergeDataTable merge = (MergeDataTable) aTable;
        List<MergedPart> parts = aTable.parts();
        for (long r = 0; r < aTable.getRowCount(); r++)
        {
            List<Call> calls = step(aTable, r);
            assertEquals(parts.size(), calls.size(), "one call per part, row " + r);
            for (int p = 0; p < parts.size(); p++)
            {
                MergedPart part = parts.get(p);
                IDataTable table = merge.part(part.tableIndex());
                Call call = calls.get(p);
                if (part.kind() == MergeKind.SUPP || table instanceof MatchedFlagTable)
                {
                    assertSame(table, call.source(), part.toString());
                    assertEquals(r, call.row(), part.toString());
                    assertEquals(-1L, aTable.partRowOf(p, r), "FMV-R10 " + part);
                    continue;
                }
                assertSame(merge.partSource(part.tableIndex()), call.source(), part.toString());
                assertEquals(aTable.partRowOf(p, r), call.row(), part + " row " + r);
                if (p == 0)
                {
                    assertEquals(aTable.primaryRowOf(r), call.row(), "the primary, row " + r);
                }
            }
            for (SourceRecord record : RowSources.of(aTable, r))
            {
                if (record.column() == null)
                {
                    continue;
                }
                String column = record.column();
                String cell = text(aTable, r, column);
                // every SUPP record names a loaded data set, never a split part's stacked union
                IDataTable supp = suppSource(aTable, record.dataset());
                if (record.record() < 0)
                {
                    assertEquals(UNSUPPLIED, cell, column + " row " + r);
                    continue;
                }
                assertEquals(column, text(supp, record.record(), "QNAM"), record.toString());
                assertEquals(cell, text(supp, record.record(), "QVAL"), record.toString());
            }
        }
    }


    /**
     * The loaded SUPP data set of the given name (a split SUPP's member); a split part's stacked
     * union is not one.
     */
    private static IDataTable suppSource(MergedTable aTable, String aName)
    {
        MergeDataTable merge = (MergeDataTable) aTable;
        for (MergedPart part : aTable.parts())
        {
            if (part.kind() != MergeKind.SUPP)
            {
                continue;
            }
            // the step hands the stack for a supplied cell, each member for a code
            List<IDataTable> found = new ArrayList<>();
            ((RowSourced) merge.part(part.tableIndex())).forEachSource(0,
                    (source, row, label, column) -> found.add(source));
            for (IDataTable supp : found)
            {
                if (supp instanceof net.cumba.datatable.view.UnionDataTable union)
                {
                    for (int m = 0; m < union.memberCount(); m++)
                    {
                        if (aName.equals(union.member(m).getMetaData().getName()))
                        {
                            return union.member(m);
                        }
                    }
                }
                else if (aName.equals(supp.getMetaData().getName()))
                {
                    return supp;
                }
            }
        }
        throw new AssertionError("no SUPP source " + aName);
    }


    /** MRN-T2: an AE record related to two LB records gives two rows of one AE record. */
    @Test
    void relrecNtoM_oneAeRecordWithEachRelatedRecord_theFlagAddsNothing()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AETERM",
                "S1,AE,01-001,1,HEADACHE", "S1,AE,01-001,2,NAUSEA");
        IDataTable cm = table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMTRT",
                "S1,CM,01-001,1,ASPIRIN", "S1,CM,01-001,2,PARACETAMOL");
        IDataTable lb = table("LB", "STUDYID,DOMAIN,USUBJID,LBSEQ:N,LBTESTCD", "S1,LB,01-001,1,ALT",
                "S1,LB,01-001,2,AST", "S1,LB,01-001,3,BILI");
        IDataTable rr = table("RELREC", "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,RELID",
                "S1,AE,01-001,AESEQ,1,R1", "S1,CM,01-001,CMSEQ,2,R1", "S1,LB,01-001,LBSEQ,1,R1",
                "S1,LB,01-001,LBSEQ,3,R1");
        MergedTable t = MergedTables.build(request(ae, rr, cm, lb)
                .relrec(RelrecPartSpec.builder().joinType(JoinType.LEFT).build()).matchedFlags(true)
                .build());
        // from the fixture: AE 1 (row 0) is related to CM 2 (row 1), LB 1 and LB 3 (rows 0, 2)
        assertEquals(List.of(
                List.of(rec("AE", null, 0), rec("CM", "RELREC", 1), rec("LB", "RELREC", 0)),
                List.of(rec("AE", null, 0), rec("CM", "RELREC", 1), rec("LB", "RELREC", 2)),
                List.of(rec("AE", null, 1), rec("CM", "RELREC", -1), rec("LB", "RELREC", -1))),
                allRows(t));
        // the key cells of each record are the related ones: CMSEQ / LBSEQ = the RELREC IDVARVAL
        assertEquals("2", text(cm, 1, "CMSEQ"));
        assertEquals(List.of("1", "3"), List.of(text(lb, 0, "LBSEQ"), text(lb, 2, "LBSEQ")));
        assertStepAgreesWithPartRows(t);
    }


    /**
     * MRN-T3: one record per QNAM, the SUPP row serving the cell; the supplemental part sits on a
     * row-mapped primary (an INNER keyed part drops a record), so its base map moves the records.
     */
    @Test
    void supp_oneRecordPerQnam_throughTheBaseMapOfARowMappedPrimary()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AETERM",
                "S1,AE,01-001,1,HEADACHE", "S1,AE,01-009,1,COUGH", "S1,AE,01-002,1,RASH");
        IDataTable dm = table("DM", "STUDYID,USUBJID,AGE:N", "S1,01-002,61", "S1,01-001,54");
        IDataTable suppae = table("SUPPAE", SUPP_HEADER, "S1,AE,01-002,AESEQ,1,AETRTEM,TE,Y",
                "S1,AE,01-001,AESEQ,1,AETRTEM,TE,N", "S1,AE,01-001,AESEQ,1,AESOSP,Other,X",
                "S1,AE,01-009,AESEQ,1,AESOSP,Other,Z");
        MergedTable t = MergedTables.build(request(ae, dm, suppae).keyed(dmJoin().build())
                .supp(SuppMergeSpec.builder().build()).build());
        assertTrue(t.isRowMapped(), "the primary is row-mapped: the SUPP part has a base map");
        assertEquals(2, t.getRowCount());
        assertEquals(List.of(
                List.of(rec("AE", null, 0), rec("DM", "DM", 1), rec("SUPPAE", "AE", 1, "AETRTEM"),
                        rec("SUPPAE", "AE", 2, "AESOSP")),
                List.of(rec("AE", null, 2), rec("DM", "DM", 0), rec("SUPPAE", "AE", 0, "AETRTEM"),
                        rec("SUPPAE", "AE", -1, "AESOSP"))),
                allRows(t));
        assertStepAgreesWithPartRows(t);
    }


    /**
     * MRN-T3 (confirmation look H1): on ONE QNAM column a record two SUPP rows qualify reads
     * {@code -2}, a record none qualifies {@code -1}, a record one qualifies that row — so a
     * per-column flag cannot pass; a subject- and a record-level row of one subject read {@code -2}
     * on every record of the subject.
     */
    @Test
    void supp_theCodeIsPerRow_duplicateMinusTwo_noneMinusOne()
    {
        IDataTable ae3 = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N", "S1,AE,01-001,1",
                "S1,AE,01-001,2", "S1,AE,01-001,3");
        IDataTable dup = table("SUPPAE", SUPP_HEADER, "S1,AE,01-001,AESEQ,1,AETRTEM,TE,Y",
                "S1,AE,01-001,AESEQ,1,AETRTEM,TE,N", "S1,AE,01-001,AESEQ,3,AETRTEM,TE,Y");
        MergedTable t = MergedTables
                .build(request(ae3, dup).supp(SuppMergeSpec.builder().build()).build());
        assertTrue(t.getMetaData().getColumn("AETRTEM").getMetaData(MergeMeta.MERGE_ERROR) != null,
                "the column carries the duplicate as its error");
        assertEquals(
                List.of(List.of(rec("AE", null, 0), rec("SUPPAE", "AE", -2, "AETRTEM")),
                        List.of(rec("AE", null, 1), rec("SUPPAE", "AE", -1, "AETRTEM")),
                        List.of(rec("AE", null, 2), rec("SUPPAE", "AE", 2, "AETRTEM"))),
                allRows(t));
        assertStepAgreesWithPartRows(t);

        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N", "S1,AE,01-001,1",
                "S1,AE,01-002,1");
        IDataTable conflict = table("SUPPAE", SUPP_HEADER, "S1,AE,01-001,,,AETRTEM,TE,N",
                "S1,AE,01-001,AESEQ,1,AETRTEM,TE,Y", "S1,AE,01-002,,,AETRTEM,TE,N");
        MergedTable c = MergedTables
                .build(request(ae, conflict).supp(SuppMergeSpec.builder().build()).build());
        assertEquals(
                List.of(List.of(rec("AE", null, 0), rec("SUPPAE", "AE", -2, "AETRTEM")),
                        List.of(rec("AE", null, 1), rec("SUPPAE", "AE", 2, "AETRTEM"))),
                allRows(c));
        // the cells read as before: a negative code is unsupplied
        assertEquals(List.of(UNSUPPLIED, "N"), MergeFixtures.column(c, "AETRTEM"));
    }


    /**
     * MRN-T3, a split SUPP (R-MRN-a M1, MRN-R2, MRN-D12): a supplied record names the member and
     * the member's row, and keeps the QNAM of the column it serves (confirmation look L2); a
     * {@code -1} names every member and a {@code -2} each member holding its rows, never the
     * stacked union; every record of the part carries the part's label, so a reader groups the
     * part's records into one line.
     */
    @Test
    void splitSupp_namesTheMemberAndItsRow_andKeepsTheQnam()
    {
        IDataTable qs36 = table("QS36", "STUDYID,DOMAIN,USUBJID,QSSEQ:N", "S1,QS,01-001,1",
                "S1,QS,01-001,2");
        IDataTable suppqs36 = table("SUPPQS36", SUPP_HEADER, "S1,QS,01-001,QSSEQ,2,QX,x,split",
                "S1,QS,01-001,QSSEQ,2,QSSTRF,Start,BEFORE");
        IDataTable suppqs = table("SUPPQS", SUPP_HEADER, "S1,QS,01-001,QSSEQ,1,QX,x,domain");
        MergedTable t = MergedTables.build(
                request(qs36, suppqs36, suppqs).supp(SuppMergeSpec.builder().build()).build());
        assertEquals(List.of(
                List.of(rec("QS36", null, 0), rec("SUPPQS", "QS36", 0, "QX"),
                        rec("SUPPQS36", "QS36", -1, "QSSTRF"), rec("SUPPQS", "QS36", -1, "QSSTRF")),
                List.of(rec("QS36", null, 1), rec("SUPPQS36", "QS36", 0, "QX"),
                        rec("SUPPQS36", "QS36", 1, "QSSTRF"))),
                allRows(t));
        assertStepAgreesWithPartRows(t);

        // a QNAM qualified by a row in each member is a duplicate held by both: -2 on each member
        IDataTable twice = table("SUPPQS36", SUPP_HEADER, "S1,QS,01-001,QSSEQ,1,QX,x,split",
                "S1,QS,01-001,QSSEQ,2,QSSTRF,Start,BEFORE");
        MergedTable d = MergedTables
                .build(request(qs36, twice, suppqs).supp(SuppMergeSpec.builder().build()).build());
        assertEquals(
                List.of(List.of(rec("QS36", null, 0), rec("SUPPQS36", "QS36", -2, "QX"),
                        rec("SUPPQS", "QS36", -2, "QX"), rec("SUPPQS36", "QS36", -1, "QSSTRF"),
                        rec("SUPPQS", "QS36", -1, "QSSTRF")),
                        List.of(rec("QS36", null, 1), rec("SUPPQS36", "QS36", -1, "QX"),
                                rec("SUPPQS", "QS36", -1, "QX"),
                                rec("SUPPQS36", "QS36", 1, "QSSTRF"))),
                allRows(d));
        assertStepAgreesWithPartRows(d);
    }


    /**
     * MRN-R2 "a split SUPP names the member" for a {@code -2} too (RV-DBFOLD L1): a duplicate or a
     * subject-/record-level conflict held by rows of ONE member names that member only, so a reader
     * shows it under the member that holds it; {@code -1} still names every member.
     */
    @Test
    void splitSupp_aCodeHeldByOneMember_namesOnlyThatMember()
    {
        IDataTable qs36 = table("QS36", "STUDYID,DOMAIN,USUBJID,QSSEQ:N", "S1,QS,01-001,1",
                "S1,QS,01-001,2");
        IDataTable suppqs36 = table("SUPPQS36", SUPP_HEADER, "S1,QS,01-001,QSSEQ,2,QX,x,split",
                "S1,QS,01-001,QSSEQ,2,QSSTRF,Start,BEFORE");
        // QX qualifies QS36 row 0 twice, both rows in SUPPQS
        IDataTable suppqs = table("SUPPQS", SUPP_HEADER, "S1,QS,01-001,QSSEQ,1,QX,x,domain",
                "S1,QS,01-001,QSSEQ,1,QX,y,again");
        MergedTable t = MergedTables.build(
                request(qs36, suppqs36, suppqs).supp(SuppMergeSpec.builder().build()).build());
        assertEquals(List.of(
                List.of(rec("QS36", null, 0), rec("SUPPQS", "QS36", -2, "QX"),
                        rec("SUPPQS36", "QS36", -1, "QSSTRF"), rec("SUPPQS", "QS36", -1, "QSSTRF")),
                List.of(rec("QS36", null, 1), rec("SUPPQS36", "QS36", 0, "QX"),
                        rec("SUPPQS36", "QS36", 1, "QSSTRF"))),
                allRows(t));
        assertStepAgreesWithPartRows(t);

        // a subject-level and a record-level row of one subject, both in SUPPQS: every record of
        // the subject reads -2, named under SUPPQS only
        IDataTable qxOnly = table("SUPPQS36", SUPP_HEADER, "S1,QS,01-001,QSSEQ,2,QX,x,split");
        IDataTable conflict = table("SUPPQS", SUPP_HEADER, "S1,QS,01-001,,,QSSTRF,Start,AFTER",
                "S1,QS,01-001,QSSEQ,1,QSSTRF,Start,BEFORE");
        MergedTable c = MergedTables.build(
                request(qs36, qxOnly, conflict).supp(SuppMergeSpec.builder().build()).build());
        assertEquals(List.of(
                List.of(rec("QS36", null, 0), rec("SUPPQS36", "QS36", -1, "QX"),
                        rec("SUPPQS", "QS36", -1, "QX"), rec("SUPPQS", "QS36", -2, "QSSTRF")),
                List.of(rec("QS36", null, 1), rec("SUPPQS36", "QS36", 0, "QX"),
                        rec("SUPPQS", "QS36", -2, "QSSTRF"))),
                allRows(c));
        assertStepAgreesWithPartRows(c);
    }


    /**
     * Case 3 across two stacked members — the subject-level row in SUPPQS, the record-level row in
     * SUPPQS36: every record of the subject reads -2, held by both members (the conflict's member
     * marking covers record-level rows as well as subject-level ones).
     */
    @Test
    void case3_splitSupp_namesBothMembersForTheSubjectsRows()
    {
        IDataTable qs36 = table("QS36", "STUDYID,DOMAIN,USUBJID,QSSEQ:N", "S1,QS,01-001,1",
                "S1,QS,01-001,2");
        IDataTable recordLevel = table("SUPPQS36", SUPP_HEADER,
                "S1,QS,01-001,QSSEQ,1,QSSTRF,Start,BEFORE");
        IDataTable subjectLevel = table("SUPPQS", SUPP_HEADER, "S1,QS,01-001,,,QSSTRF,Start,AFTER");
        MergedTable c = MergedTables.build(request(qs36, recordLevel, subjectLevel)
                .supp(SuppMergeSpec.builder().build()).build());
        assertEquals(List.of(
                List.of(rec("QS36", null, 0), rec("SUPPQS36", "QS36", -2, "QSSTRF"),
                        rec("SUPPQS", "QS36", -2, "QSSTRF")),
                List.of(rec("QS36", null, 1), rec("SUPPQS36", "QS36", -2, "QSSTRF"),
                        rec("SUPPQS", "QS36", -2, "QSSTRF"))),
                allRows(c));
        assertStepAgreesWithPartRows(c);
    }


    /** MRN-T5 over the merge test set: keyed inner / left / n:m, child and the RELREC set above. */
    @Test
    void theStepAgreesWithPartRowOf_onEveryKindOfMerge()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AETERM",
                "S1,AE,01-001,1,HEADACHE", "S1,AE,01-009,1,COUGH", "S1,AE,01-002,1,RASH");
        IDataTable dm = table("DM", "STUDYID,USUBJID,AGE:N", "S1,01-002,61", "S1,01-001,54");
        IDataTable cm = table("CM", "STUDYID,USUBJID,CMSEQ:N,CMTRT", "S1,01-001,1,ASPIRIN",
                "S1,01-002,1,IBUPROFEN", "S1,01-001,2,PARACETAMOL");
        MergedTable inner = MergedTables
                .build(request(ae, dm).keyed(dmJoin().build()).matchedFlags(true).build());
        MergedTable left = MergedTables.build(request(ae, dm)
                .keyed(dmJoin().joinType(JoinType.LEFT).build()).matchedFlags(true).build());
        MergedTable many = MergedTables.build(request(ae, cm).keyed(KeyedMergeSpec.builder()
                .qualifier("CM").key(KeyColumn.of("STUDYID")).key(KeyColumn.of("USUBJID"))
                .cardinality(Cardinality.ONE_TO_MANY).joinType(JoinType.LEFT).build()).build());
        IDataTable supp = table("SUPPX", "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,QNAM,QVAL",
                "S1,AE,01-001,AESEQ,2,Q,a", "S1,CM,01-001,CMSEQ,4,Q,b");
        IDataTable childAe = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AESMIE",
                "S1,AE,01-001,1,N", "S1,AE,01-001,2,Y");
        IDataTable childCm = table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMTRT",
                "S1,CM,01-001,4,ASPIRIN");
        MergedTable child = MergedTables.build(request(supp, childAe, childCm)
                .child(ChildMergeSpec.builder().build()).matchedFlags(true).build());
        for (MergedTable t : List.of(inner, left, many, child))
        {
            assertStepAgreesWithPartRows(t);
        }
        assertEquals(List.of(rec("AE", null, 0), rec("CM", "CM", 0)), RowSources.of(many, 0));
        assertEquals(List.of(rec("AE", null, 0), rec("CM", "CM", 2)), RowSources.of(many, 1),
                "01-001 expands to CM rows 0 and 2");
        assertEquals(List.of(rec("AE", null, 1), rec("CM", "CM", -1)), RowSources.of(many, 2));
        assertEquals(List.of(rec("SUPPX", null, 0), rec("AE", "AE", 1), rec("CM", "CM", -1)),
                RowSources.of(child, 0), "a Child part is labelled with its parent domain");
        assertEquals(List.of(rec("AE", null, 1), rec("DM", "DM", -1)), RowSources.of(left, 1));
    }


    @Test
    void anInvalidRow_throws()
    {
        MergedTable t = MergedTables
                .build(request(table("AE", "STUDYID,USUBJID,AETERM", "S1,01-001,HEADACHE"),
                        table("SUPPAE", SUPP_HEADER, "S1,AE,01-001,,,AETRTEM,TE,Y"))
                                .supp(SuppMergeSpec.builder().build()).build());
        assertThrows(IndexOutOfBoundsException.class, () -> RowSources.of(t, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> RowSources.of(t, -1));
        DataTableColumnMeta cm = t.getMetaData().getColumn("AETRTEM");
        assertEquals("AETRTEM", cm.getMetaData(MergeMeta.MERGED_SOURCE_COLUMN));
        IDataTable suppPart = ((MergeDataTable) t).part(t.parts().get(1).tableIndex());
        assertThrows(IndexOutOfBoundsException.class,
                () -> ((RowSourced) suppPart).forEachSource(1, (s, r, l, c) ->
                {
                }));
    }
}
