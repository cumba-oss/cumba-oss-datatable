package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static net.cumba.datatable.impl.merge.MergeFixtures.UNSUPPLIED;
import static net.cumba.datatable.impl.merge.MergeFixtures.request;
import static net.cumba.datatable.impl.merge.MergeFixtures.table;
import static net.cumba.datatable.impl.merge.MergeFixtures.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.databuffer.DataBufferFactory;
import net.cumba.datatable.impl.databuffer.IDataBufferNumeric;
import net.cumba.datatable.impl.view.DataTableViewBuffer;
import net.cumba.datatable.impl.view.MergeDataTable;
import net.cumba.datatable.impl.view.ViewDataTable;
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
import org.junit.jupiter.api.Test;

/**
 * {@link MergedTable#partRowOf} and {@link MergedPart#tableIndex()}
 * ({@code PLAN-feature-finding-merge-view} FMV-T4, FMV-T21 (L8)): the source row a part reads for a
 * merged row equals, cell by cell, the source record the part's columns show, on inner, left,
 * expanding, sorted-partner, RELREC and {@code Child} merges; a SUPP part and a flag-only part
 * answer {@code -1}; part 0 answers {@link MergedTable#primaryRowOf}. Plus the merge identity the
 * parts record on their columns (FMV-D9).
 */
class MergedTablePartRowTest
{

    private static IDataTable ae(String... aRows)
    {
        return table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AETERM", aRows);
    }


    private static IDataTable dm(String... aRows)
    {
        return table("DM", "STUDYID,USUBJID,AGE:N,SEX", aRows);
    }


    private static KeyedMergeSpec.KeyedMergeSpecBuilder dmJoin()
    {
        return KeyedMergeSpec.builder().qualifier("DM").key(KeyColumn.of("STUDYID"))
                .key(KeyColumn.of("USUBJID"));
    }


    private static int part(MergedTable aTable, String aQualifier, MergeKind aKind)
    {
        List<MergedPart> parts = aTable.parts();
        for (int p = 0; p < parts.size(); p++)
        {
            if (parts.get(p).qualifier().equals(aQualifier) && parts.get(p).kind() == aKind)
            {
                return p;
            }
        }
        throw new AssertionError("no " + aKind + " part " + aQualifier + " in " + parts);
    }


    /**
     * Every merged row's cells of the part equal the part source's cells at {@code partRowOf}, and
     * a row the part does not supply answers {@code -1}.
     */
    private static void assertPartReadsItsRow(MergedTable aTable, int aPart, IDataTable aSource)
    {
        MergedPart part = aTable.parts().get(aPart);
        for (long r = 0; r < aTable.getRowCount(); r++)
        {
            long source = aTable.partRowOf(aPart, r);
            for (int c = part.firstColumn(); c < part.firstColumn() + part.columnCount(); c++)
            {
                if (c == part.matchedColumn())
                {
                    assertEquals(source >= 0, aTable.getDataValue(r, c).getValue(),
                            "flag of row " + r);
                    continue;
                }
                DataTableColumnMeta cm = aTable.getMetaData().getColumn(c);
                String column = cm.getName();
                if (source < 0)
                {
                    assertEquals(UNSUPPLIED, text(aTable, r, column), column + " row " + r);
                    continue;
                }
                String sourceColumn = String
                        .valueOf(cm.getMetaData(MergeMeta.MERGED_SOURCE_COLUMN));
                assertEquals(text(aSource, source, sourceColumn), text(aTable, r, column),
                        column + " row " + r + " reads " + aSource.getMetaData().getName() + " row "
                                + source);
            }
        }
    }


    private static void assertPrimaryPart(MergedTable aTable)
    {
        for (long r = 0; r < aTable.getRowCount(); r++)
        {
            assertEquals(aTable.primaryRowOf(r), aTable.partRowOf(0, r), "part 0, row " + r);
        }
    }


    /** Every part's table index names the table the part's first column is read from. */
    private static void assertTableIndices(MergedTable aTable)
    {
        MergeDataTable merge = (MergeDataTable) aTable;
        for (MergedPart p : aTable.parts())
        {
            assertEquals(merge.partOfColumn(p.firstColumn()), p.tableIndex(), p.toString());
        }
        assertEquals(0, aTable.parts().get(0).tableIndex());
    }


    @Test
    void innerMergeDroppingARecord_partRowsReadTheirCells()
    {
        IDataTable ae = ae("S1,AE,01-001,1,HEADACHE", "S1,AE,01-009,1,COUGH",
                "S1,AE,01-002,1,RASH");
        IDataTable dm = dm("S1,01-002,61,F", "S1,01-001,54,M");
        MergedTable t = MergedTables
                .build(request(ae, dm).keyed(dmJoin().build()).matchedFlags(true).build());
        assertTrue(t.isRowMapped());
        assertEquals(2, t.getRowCount());
        int dmPart = part(t, "DM", MergeKind.KEYED);
        assertEquals(List.of(1L, 0L), List.of(t.partRowOf(dmPart, 0), t.partRowOf(dmPart, 1)));
        assertPartReadsItsRow(t, dmPart, dm);
        assertPrimaryPart(t);
        assertEquals(List.of(0L, 2L), List.of(t.partRowOf(0, 0), t.partRowOf(0, 1)));
        assertTableIndices(t);
    }


    @Test
    void leftMerge_anUnmatchedRowAnswersMinusOne()
    {
        IDataTable ae = ae("S1,AE,01-001,1,HEADACHE", "S1,AE,01-009,1,COUGH");
        IDataTable dm = dm("S1,01-001,54,M");
        MergedTable t = MergedTables.build(request(ae, dm)
                .keyed(dmJoin().joinType(JoinType.LEFT).build()).matchedFlags(true).build());
        assertFalse(t.isRowMapped());
        int dmPart = part(t, "DM", MergeKind.KEYED);
        assertEquals(0L, t.partRowOf(dmPart, 0));
        assertEquals(-1L, t.partRowOf(dmPart, 1));
        MergedPart dmMeta = t.parts().get(dmPart);
        int flagTable = ((MergeDataTable) t).partOfColumn(dmMeta.matchedColumn());
        assertEquals(dmMeta.tableIndex() + 1, flagTable, "the flag is a table of its own");
        assertEquals(-1L, ((MergeDataTable) t).partSourceRowOf(flagTable, 0),
                "a _matched_ flag reads no source row");
        assertPartReadsItsRow(t, dmPart, dm);
        assertPrimaryPart(t);
        assertTableIndices(t);
    }


    @Test
    void expandingMerge_eachMergedRowReadsItsOwnPartnerRecord()
    {
        IDataTable ae = ae("S1,AE,01-001,1,HEADACHE", "S1,AE,01-002,1,RASH");
        IDataTable cm = table("CM", "STUDYID,USUBJID,CMSEQ:N,CMTRT", "S1,01-001,1,ASPIRIN",
                "S1,01-002,1,IBUPROFEN", "S1,01-001,2,PARACETAMOL");
        MergedTable t = MergedTables.build(request(ae, cm)
                .keyed(KeyedMergeSpec.builder().qualifier("CM").key(KeyColumn.of("STUDYID"))
                        .key(KeyColumn.of("USUBJID")).cardinality(Cardinality.ONE_TO_MANY).build())
                .build());
        assertEquals(3, t.getRowCount());
        int cmPart = part(t, "CM", MergeKind.KEYED);
        List<Long> rows = new ArrayList<>();
        for (long r = 0; r < 3; r++)
        {
            rows.add(t.partRowOf(cmPart, r));
        }
        assertEquals(List.of(0L, 2L, 1L), rows, "01-001 expands to CM rows 0 and 2");
        assertEquals(List.of(0L, 0L, 1L),
                List.of(t.partRowOf(0, 0), t.partRowOf(0, 1), t.partRowOf(0, 2)));
        assertPartReadsItsRow(t, cmPart, cm);
        assertPrimaryPart(t);
        assertTableIndices(t);
    }


    @Test
    void sortedPartner_thePartRowIsAPositionInTheSourceTheMergeRead()
    {
        IDataTable ae = ae("S1,AE,01-001,1,HEADACHE", "S1,AE,01-002,1,RASH");
        IDataTable dm = dm("S1,01-001,54,M", "S1,01-002,61,F", "S1,01-003,70,F");
        IDataBufferNumeric reversed = DataBufferFactory.get().createForRange(0, 2);
        reversed.addValue(2);
        reversed.addValue(1);
        reversed.addValue(0);
        IDataTable sortedDm = new ViewDataTable(dm, new DataTableViewBuffer(reversed), null);
        MergedTable t = MergedTables
                .build(request(ae, sortedDm).keyed(dmJoin().build()).matchedFlags(true).build());
        int dmPart = part(t, "DM", MergeKind.KEYED);
        assertEquals(List.of(2L, 1L), List.of(t.partRowOf(dmPart, 0), t.partRowOf(dmPart, 1)),
                "positions in the sorted view");
        assertEquals(List.of(0L, 1L),
                List.of(sortedDm.getRealRowIndex(t.partRowOf(dmPart, 0)),
                        sortedDm.getRealRowIndex(t.partRowOf(dmPart, 1))),
                "the records behind them");
        assertPartReadsItsRow(t, dmPart, sortedDm);
        assertSame(sortedDm, ((MergeDataTable) t).partSource(t.parts().get(dmPart).tableIndex()));
    }


    @Test
    void relrec_eachRelatedDomainReadsItsRecord_theEntryFlagPartReadsNone()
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
        int cmPart = part(t, "CM", MergeKind.RELREC);
        int lbPart = part(t, "LB", MergeKind.RELREC);
        int flagPart = part(t, "RELREC", MergeKind.RELREC);
        assertPartReadsItsRow(t, cmPart, cm);
        assertPartReadsItsRow(t, lbPart, lb);
        List<Long> lbRows = new ArrayList<>();
        for (long r = 0; r < t.getRowCount(); r++)
        {
            lbRows.add(t.partRowOf(lbPart, r));
            assertEquals(-1L, t.partRowOf(flagPart, r), "the RELREC entry flag reads no row");
        }
        assertEquals(List.of(0L, 2L, -1L), lbRows, "AE 1 expands to LB 1 and 3; AE 2 has none");
        assertPrimaryPart(t);
        assertTableIndices(t);
    }


    @Test
    void child_theParentPartReadsTheParentRecord()
    {
        IDataTable supp = table("SUPPX", "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,QNAM,QVAL",
                "S1,AE,01-001,AESEQ,2,Q,a", "S1,CM,01-001,CMSEQ,4,Q,b");
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AESMIE", "S1,AE,01-001,1,N",
                "S1,AE,01-001,2,Y");
        IDataTable cm = table("CM", "STUDYID,DOMAIN,USUBJID,CMSEQ:N,CMTRT",
                "S1,CM,01-001,4,ASPIRIN");
        MergedTable t = MergedTables.build(request(supp, ae, cm)
                .child(ChildMergeSpec.builder().build()).matchedFlags(true).build());
        int aePart = part(t, "AE", MergeKind.CHILD);
        int cmPart = part(t, "CM", MergeKind.CHILD);
        assertEquals(List.of(1L, -1L), List.of(t.partRowOf(aePart, 0), t.partRowOf(aePart, 1)));
        assertEquals(List.of(-1L, 0L), List.of(t.partRowOf(cmPart, 0), t.partRowOf(cmPart, 1)));
        assertPartReadsItsRow(t, aePart, ae);
        assertPartReadsItsRow(t, cmPart, cm);
        assertTableIndices(t);
        assertEquals("STUDYID=STUDYID, USUBJID=USUBJID, POOLID=POOLID",
                t.getMetaData().getColumn("AE.AESMIE").getMetaData(MergeMeta.MERGE_KEYS),
                "a Child part's subject keys");
    }


    @Test
    void suppPart_answersMinusOneOnEveryRow_matchedOrNot()
    {
        IDataTable ae = table("AE", "STUDYID,DOMAIN,USUBJID,AESEQ:N,AESPID", "S1,AE,01-001,1,A1",
                "S1,AE,01-001,2,A2");
        IDataTable suppae = table("SUPPAE",
                "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,QNAM,QLABEL,QVAL",
                "S1,AE,01-001,AESEQ,1,AETRTEM,Treatment Emergent,Y");
        MergedTable t = MergedTables.build(request(ae, suppae).supp(SuppMergeSpec.builder().build())
                .matchedFlags(true).build());
        int suppPart = part(t, "AE", MergeKind.SUPP);
        assertEquals("Y", text(t, 0, "AETRTEM"), "row 0 is qualified");
        assertEquals(UNSUPPLIED, text(t, 1, "AETRTEM"), "row 1 is not");
        assertEquals(-1L, t.partRowOf(suppPart, 0), "FMV-R10: no single source row");
        assertEquals(-1L, t.partRowOf(suppPart, 1));
        assertTableIndices(t);
        assertEquals(-1L,
                ((MergeDataTable) t).partSourceRowOf(t.parts().get(suppPart).tableIndex(), 0));
        DataTableColumnMeta cm = t.getMetaData().getColumn("AETRTEM");
        assertEquals(MergeMeta.renderKeys(SuppMergeSpec.DEFAULT_KEYS),
                cm.getMetaData(MergeMeta.MERGE_KEYS));
        assertEquals("false", cm.getMetaData(MergeMeta.MERGE_JOIN_AS_STRING));
    }


    @Test
    void invalidPartOrRow_throws()
    {
        MergedTable t = MergedTables
                .build(request(ae("S1,AE,01-001,1,HEADACHE"), dm("S1,01-001,54,M"))
                        .keyed(dmJoin().build()).build());
        assertThrows(IndexOutOfBoundsException.class, () -> t.partRowOf(-1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> t.partRowOf(t.parts().size(), 0));
        assertThrows(IndexOutOfBoundsException.class, () -> t.partRowOf(1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> t.partRowOf(1, -1));
    }


    @Test
    void keyedPart_recordsItsKeyJoinAsStringAndSourceUri_onEveryColumnAndItsFlag()
    {
        URI uri = URI.create("file:/study/dm.xpt");
        ColumnCachedDataTable plain = (ColumnCachedDataTable) dm("S1,01-001,54,M");
        IDataTable dm = plain
                .withMetadata(DataTableMeta.builderFrom(plain.getMetaData()).tableURI(uri).build());
        MergedTable t = MergedTables.build(request(ae("S1,AE,01-001,1,HEADACHE"), dm)
                .keyed(dmJoin().joinAsString(true).build()).matchedFlags(true).build());
        for (String column : List.of("DM.AGE", "DM.SEX", "DM._matched_"))
        {
            DataTableColumnMeta cm = t.getMetaData().getColumn(column);
            assertEquals("STUDYID=STUDYID, USUBJID=USUBJID", cm.getMetaData(MergeMeta.MERGE_KEYS),
                    column);
            assertEquals("true", cm.getMetaData(MergeMeta.MERGE_JOIN_AS_STRING), column);
            assertEquals(uri.toString(), cm.getMetaData(MergeMeta.MERGED_SOURCE_URI), column);
        }
        DataTableColumnMeta own = t.getMetaData().getColumn("AETERM");
        assertNull(own.getMetaData(MergeMeta.MERGE_KEYS), "a primary column records no merge");
        MergedTable noUri = MergedTables
                .build(request(ae("S1,AE,01-001,1,HEADACHE"), dm("S1,01-001,54,M"))
                        .keyed(dmJoin().build()).build());
        assertNull(noUri.getMetaData().getColumn("DM.AGE").getMetaData(MergeMeta.MERGED_SOURCE_URI),
                "a source without a URI records none");
        assertEquals("false", noUri.getMetaData().getColumn("DM.AGE")
                .getMetaData(MergeMeta.MERGE_JOIN_AS_STRING));
    }


    /** A table with a URI, as a loaded data set has. */
    static IDataTable withUri(IDataTable aTable, String aUri)
    {
        ColumnCachedDataTable plain = (ColumnCachedDataTable) aTable;
        return plain.withMetadata(
                DataTableMeta.builderFrom(plain.getMetaData()).tableURI(URI.create(aUri)).build());
    }


    /** How often a column's metadata carries a key (a reader sees only the first). */
    static int entries(DataTableColumnMeta aColumn, String aKey)
    {
        Object[] table = aColumn.getMetaTable();
        int n = 0;
        for (int i = 0; table != null && i < table.length; i += 2)
        {
            n += aKey.equals(table[i]) ? 1 : 0;
        }
        return n;
    }


    /**
     * R-FMV-a L2: DM merged with SUPPDM, then used as AE's key table: a copied SUPPDM column
     * records the outer part's merge identity once, never the inner SUPP merge's (a reader takes
     * the first).
     */
    @Test
    void aMergedKeyTable_recordsTheOuterPartsIdentity_once()
    {
        IDataTable dm = withUri(dm("S1,01-001,54,M"), "file:/study/dm.xpt");
        IDataTable suppdm = withUri(
                table("SUPPDM", "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,QNAM,QLABEL,QVAL",
                        "S1,DM,01-001,,,RACEOTH,Other race,ASIAN"),
                "file:/study/suppdm.xpt");
        MergedTable dmSupp = MergedTables
                .build(request(dm, suppdm).supp(SuppMergeSpec.builder().build()).build());
        DataTableColumnMeta inner = dmSupp.getMetaData().getColumn("RACEOTH");
        assertEquals("file:/study/suppdm.xpt", inner.getMetaData(MergeMeta.MERGED_SOURCE_URI));
        URI keyUri = dmSupp.getMetaData().getTableURI();
        MergedTable t = MergedTables.build(net.cumba.datatable.merge.MergeRequest.builder()
                .primary(ae("S1,AE,01-001,1,HEADACHE"))
                .resolver(n -> "DM".equalsIgnoreCase(n) ? dmSupp : null)
                .keyed(dmJoin().joinAsString(true).build()).build());
        DataTableColumnMeta outer = t.getMetaData().getColumn("DM.RACEOTH");
        assertEquals("ASIAN", text(t, 0, "DM.RACEOTH"));
        assertEquals("STUDYID=STUDYID, USUBJID=USUBJID", outer.getMetaData(MergeMeta.MERGE_KEYS));
        assertEquals("true", outer.getMetaData(MergeMeta.MERGE_JOIN_AS_STRING));
        assertEquals(keyUri == null ? null : keyUri.toString(),
                outer.getMetaData(MergeMeta.MERGED_SOURCE_URI));
        for (String key : List.of(MergeMeta.MERGE_KEYS, MergeMeta.MERGE_JOIN_AS_STRING,
                MergeMeta.MERGED_SOURCE_URI))
        {
            assertEquals(1, entries(outer, key), key);
        }
    }
}
