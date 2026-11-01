package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static net.cumba.datatable.impl.merge.MergeFixtures.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.merge.MergeStandard;
import net.cumba.datatable.merge.RelrecLinks;
import net.cumba.datatable.values.IDataValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The RELREC reads through column readers ({@code PLAN-feature-merged-table-performance} P1b): the
 * reader forms of {@link RelrecLinks#cell} / {@link RelrecLinks#keyCell} answer exactly what the
 * boxed forms answer, on a column-backed table (a {@code DIRECT} reader) and on a wrapper (a
 * {@code SLOW} one), every missing marker included; the pairing a scan builds through readers is
 * the pairing of the boxed path; and the per-table link index is built once per (table, IDVAR,
 * subject columns) within one resolution, however many links use it.
 */
class RelrecReaderPathTest
{

    /** A wrapper whose reads are the base's, through the boxing defaults — a SLOW reader. */
    private static final class Boxed implements IDataTable
    {

        private final IDataTable base;

        private final int[] reads;

        Boxed(IDataTable aBase)
        {
            base = aBase;
            reads = new int[aBase.getColumnCount()];
        }


        @Override
        public DataTableMeta getMetaData()
        {
            return base.getMetaData();
        }


        @Override
        public long getRowCount()
        {
            return base.getRowCount();
        }


        @Override
        public @Nullable Object getValue(long aRow, int aColumn)
        {
            return base.getValue(aRow, aColumn);
        }


        @Override
        public IDataValue getDataValue(long aRow, int aColumn)
        {
            reads[aColumn]++;
            return base.getDataValue(aRow, aColumn);
        }


        /** How many cells of the column were read since the last call; resets. */
        int readsOf(String aColumn)
        {
            int c = getColumnIndex(aColumn);
            int n = reads[c];
            reads[c] = 0;
            return n;
        }
    }

    private static IDataTable cells()
    {
        return table("X", "S,N:N,L:L", "a,1.5,1", ",-0,9007199254740993", "<MIS>,<MIS_A>,<MIS__>",
                "<MIS_Z>,<MIS_UNKNOWN>,<MIS_ERROR>", "1234567890123,4.9999999999994,-7");
    }


    /** The reader forms equal the boxed forms on every row of every column, absent included. */
    @Test
    void theReaderFormsAnswerTheBoxedForms()
    {
        IDataTable direct = cells();
        for (IDataTable t : List.of(direct, new Boxed(direct)))
        {
            for (int c = 0; c < t.getColumnCount(); c++)
            {
                IColumnReader r = RelrecLinks.reader(t, c);
                for (long row = 0; row < t.getRowCount(); row++)
                {
                    String where = t.getClass().getSimpleName() + " column " + c + " row " + row;
                    assertEquals(RelrecLinks.cell(t, c, row), RelrecLinks.cell(r, row), where);
                    assertEquals(RelrecLinks.keyCell(t, c, row), RelrecLinks.keyCell(r, row),
                            where);
                }
            }
            assertNull(RelrecLinks.reader(t, -1));
            assertNull(RelrecLinks.cell(null, 0));
            assertEquals("", RelrecLinks.keyCell(null, 0));
        }
        assertEquals(IColumnReader.Kind.DIRECT, RelrecLinks.reader(direct, 0).kind());
        assertEquals(IColumnReader.Kind.SLOW, RelrecLinks.reader(new Boxed(direct), 0).kind());
    }


    private static IDataTable relrec(String... aRows)
    {
        return table("RELREC", "STUDYID,RDOMAIN,USUBJID,IDVAR,IDVARVAL,RELTYPE,RELID", aRows);
    }


    private static IDataTable ae()
    {
        return table("AE", "STUDYID,USUBJID,AELNKID", "S1,U1,L1", "S1,U2,L2", "S1,U3,L1",
                "S1,U2,<MIS_A>", "S1,U1,");
    }


    private static IDataTable ds()
    {
        return table("DS", "STUDYID,USUBJID,DSLNKID", "S1,U1,L1", "S1,U2,L2", "S1,U3,L9",
                "S1,U2,<MIS_A>");
    }


    private static RelrecPairer.Pairing pair(IDataTable aRelrec, IDataTable aPrimary,
            IDataTable aRelated)
    {
        RelrecLinks.Links links = RelrecLinks.collect(aRelrec, "AE", null, MergeStandard.SDTM);
        return RelrecPairer.resolve(links, aPrimary, Map.of("DS", aRelated)::get);
    }


    /**
     * ⭐ The scans (a subject-scoped dataset-level link, the shape of the sdtm-big RELREC; a
     * record-level link with a blank subject) pair exactly as through the boxed path: the same
     * table read through readers (column-backed) and through the boxing defaults (a wrapper).
     */
    @Test
    void aScanPairsAsTheBoxedPathDoes()
    {
        IDataTable subjectScoped = relrec("S1,AE,U1,AELNKID,,ONE,R1", "S1,DS,U1,DSLNKID,,ONE,R1",
                "S1,AE,U2,AELNKID,,ONE,R1", "S1,DS,U2,DSLNKID,,ONE,R1");
        IDataTable recordLevelBlankSubject = relrec("S1,AE,,AELNKID,L1,ONE,R2",
                "S1,DS,,DSLNKID,L1,ONE,R2");
        for (IDataTable rr : List.of(subjectScoped, recordLevelBlankSubject))
        {
            RelrecPairer.Pairing direct = pair(rr, ae(), ds());
            RelrecPairer.Pairing boxed = pair(rr, new Boxed(ae()), new Boxed(ds()));
            assertTrue(!direct.pairs().isEmpty(), "the fixture pairs something");
            assertEquals(boxed.pairs(), direct.pairs());
            assertEquals(boxed.addressed(), direct.addressed());
            assertEquals(boxed.issues(), direct.issues());
        }
    }


    /**
     * The counter: within one resolution the primary's link index for (IDVAR, subject columns) is
     * built ONCE — every cell of the IDVAR column read once — however many links use it (two
     * relationships here, each marking its addressed rows and joining); a second resolution builds
     * its own (the index lives for one resolution: no hold across merged views, whose index builds
     * carried no measurable weight in the sdtm-big run).
     */
    @Test
    void theLinkIndexIsBuiltOncePerResolution()
    {
        IDataTable rr = relrec("S1,AE,,AELNKID,,ONE,R1", "S1,DS,,DSLNKID,,ONE,R1",
                "S1,AE,,AELNKID,,ONE,R2", "S1,DS,,DSLNKID,,ONE,R2");
        Boxed primary = new Boxed(ae());
        Boxed related = new Boxed(ds());
        RelrecPairer.Pairing first = pair(rr, primary, related);
        assertTrue(!first.pairs().isEmpty(), "the fixture pairs something");
        assertEquals(primary.getRowCount(), primary.readsOf("AELNKID"),
                "one index build over the primary's IDVAR column for two relationships");
        assertEquals(related.getRowCount(), related.readsOf("DSLNKID"),
                "one index build over the related IDVAR column");
        pair(rr, primary, related);
        assertEquals(primary.getRowCount(), primary.readsOf("AELNKID"),
                "a second resolution builds its own index");
    }
}
