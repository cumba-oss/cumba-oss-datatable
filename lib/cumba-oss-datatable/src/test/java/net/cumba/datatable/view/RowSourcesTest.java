package net.cumba.datatable.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.cumba.datatable.AbstractDataTable;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.testsupport.StoredColumn;
import net.cumba.datatable.values.DataValueType;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The row source walk ({@code PLAN-feature-merge-record-numbers} MRN-D2, 3.1) and the steps of the
 * contract module's own tables: a leaf records its real row; a step's sources are followed depth
 * first in order; a negative source row is recorded, named after its source, and not followed;
 * labels compose outer first down to the step that hands on a column, a step's {@code null} column
 * inherits the outer one and adds no label; a step answering {@code false} makes the row a leaf of
 * that table; a step that cycles trips the depth bound; the {@link UnionDataTable} names its member
 * and the member's row, the {@link OverlayDataTable} its delegate's same row.
 */
class RowSourcesTest
{

    /** A one-column table named {@code aName} with {@code aRows} rows. */
    private static IDataTable table(String aName, int aRows)
    {
        StoredColumn column = new StoredColumn(0, DataValueType.STRING);
        for (int r = 0; r < aRows; r++)
        {
            column.addElement(aName + r);
        }
        column.complete();
        DataTableMeta meta = DataTableMeta.builder().name(aName).columns(new DataTableColumnMeta[]
        {
                DataTableColumnMeta.builder().index(0).name("V").type(DataValueType.STRING).build()
        }).rowCount(aRows).totalRowCount(aRows).build();
        return new ColumnCachedDataTable(meta, column);
    }

    /** A step under test: what a row reads is decided by {@link #step}. */
    @FunctionalInterface
    private interface Step
    {

        boolean step(Stepped aSelf, long aRow, RowSourced.RowSourceSink aSink);
    }


    /** A table of the given rows whose step is a lambda; its real row is {@code 100 + row}. */
    private static class Stepped extends AbstractDataTable implements RowSourced
    {

        private final long rows;

        private final Step step;

        Stepped(String aName, long aRows, Step aStep)
        {
            rows = aRows;
            step = aStep;
            setMetaData(DataTableMeta.builder().name(aName).columns(new DataTableColumnMeta[0])
                    .rowCount(aRows).totalRowCount(aRows).build());
        }


        @Override
        public long getRowCount()
        {
            return rows;
        }


        @Override
        public long getRealRowIndex(long aRowIndex)
        {
            return 100 + aRowIndex;
        }


        @Override
        public @Nullable Object getValue(long aRow, int aColumn)
        {
            return null;
        }


        @Override
        public boolean forEachSource(long aRow, RowSourceSink aSink)
        {
            return step.step(this, aRow, aSink);
        }
    }

    private static SourceRecord rec(String aDataset, @Nullable String aLabel, long aRecord,
            @Nullable String aColumn)
    {
        return new SourceRecord(aDataset, aLabel, aRecord, aColumn);
    }


    @Test
    void aTableWithoutAStep_isALeafRecordingItsRealRow()
    {
        IDataTable ae = table("AE", 3);
        assertEquals(List.of(rec("AE", null, 2, null)), RowSources.of(ae, 2));
    }


    @Test
    void stepsAreFollowedDepthFirstInOrder_negativeRowsAreRecordedNotFollowed()
    {
        IDataTable ae = table("AE", 3);
        IDataTable dm = table("DM", 2);
        IDataTable cm = table("CM", 4);
        Stepped inner = new Stepped("INNER", 3, (self, row, sink) ->
        {
            sink.accept(ae, row, null, null);
            sink.accept(dm, row == 2 ? -1 : 1 - row, "DM", null);
            return true;
        });
        Stepped outer = new Stepped("OUTER", 3, (self, row, sink) ->
        {
            sink.accept(inner, row, null, null);
            sink.accept(cm, 3 - row, "RELREC", null);
            return true;
        });
        assertEquals(List.of(rec("AE", null, 0, null), rec("DM", "DM", 1, null),
                rec("CM", "RELREC", 3, null)), RowSources.of(outer, 0));
        assertEquals(
                List.of(rec("AE", null, 2, null), rec("DM", "DM", -1, null),
                        rec("CM", "RELREC", 1, null)),
                RowSources.of(outer, 2), "the -1 names its source and is not followed");
        // a -2 alike: recorded as is, never handed to the source (whose step would throw)
        Stepped throwing = new Stepped("BAD", 1, (self, row, sink) ->
        {
            throw new AssertionError("a negative row must not be followed");
        });
        Stepped dup = new Stepped("DUP", 1, (self, row, sink) ->
        {
            sink.accept(throwing, -2, null, "Q");
            return true;
        });
        assertEquals(List.of(rec("BAD", null, -2, "Q")), RowSources.of(dup, 0));
    }


    @Test
    void labelsComposeOuterFirst_aNullColumnInheritsTheOuterOne()
    {
        IDataTable member = table("SUPPQS36", 2);
        Stepped union = new Stepped("U", 2, (self, row, sink) ->
        {
            sink.accept(member, row, "SUPPQS36", null);
            return true;
        });
        Stepped same = new Stepped("S", 2, (self, row, sink) ->
        {
            sink.accept(union, row, "SUPPQS36", "QX");
            return true;
        });
        Stepped supp = new Stepped("P", 2, (self, row, sink) ->
        {
            sink.accept(union, row, null, "QX");
            return true;
        });
        Stepped merge = new Stepped("M", 2, (self, row, sink) ->
        {
            sink.accept(supp, row, "QS", null);
            sink.accept(same, row, null, "QY");
            return true;
        });
        assertEquals(List.of(rec("SUPPQS36", "QS", 1, "QX"), rec("SUPPQS36", "SUPPQS36", 1, "QX")),
                RowSources.of(merge, 1),
                "the step handing on a column fixes the label (a SUPP part's own), deeper steps"
                        + " serving that column add none; an equal inner label is not repeated;"
                        + " an inner column wins over the outer one");
    }


    @Test
    void aStepAnsweringFalse_isALeafOfThatTable_trueWithoutSourcesListsNothing()
    {
        IDataTable ae = table("AE", 2);
        Stepped editor = new Stepped("AE", 2, (self, row, sink) ->
        {
            if (row == 1)
            {
                return false;
            }
            sink.accept(ae, row, null, null);
            return true;
        });
        assertEquals(List.of(rec("AE", null, 0, null)), RowSources.of(editor, 0));
        assertEquals(List.of(rec("AE", null, 101, null)), RowSources.of(editor, 1),
                "the editor's own real row (an added row's synthetic id)");
        Stepped flag = new Stepped("F", 1, (self, row, sink) -> true);
        assertTrue(RowSources.of(flag, 0).isEmpty());
    }


    @Test
    void aStepThatCycles_tripsTheDepthBound()
    {
        Stepped cycle = new Stepped("C", 1, (self, row, sink) ->
        {
            sink.accept(self, row, null, null);
            return true;
        });
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> RowSources.of(cycle, 0));
        assertTrue(ex.getMessage().contains("deeper than " + RowSources.MAX_DEPTH),
                ex.getMessage());
        // exactly MAX_DEPTH nested steps still walk
        Stepped bottom = new Stepped("B", 1, (self, row, sink) -> false);
        IDataTable top = bottom;
        for (int d = 0; d < RowSources.MAX_DEPTH; d++)
        {
            IDataTable below = top;
            top = new Stepped("L" + d, 1, (self, row, sink) ->
            {
                sink.accept(below, row, null, null);
                return true;
            });
        }
        assertEquals(List.of(rec("B", null, 100, null)), RowSources.of(top, 0));
    }


    @Test
    void aTableWithoutAName_isNamedEmpty()
    {
        IDataTable unnamed = new Stepped("X", 1, (self, row, sink) -> false)
        {

            @Override
            public DataTableMeta getMetaData()
            {
                return DataTableMeta.builder().columns(new DataTableColumnMeta[0]).build();
            }
        };
        assertEquals(List.of(rec("", null, 100, null)), RowSources.of(unnamed, 0));
        Stepped toUnnamed = new Stepped("T", 1, (self, row, sink) ->
        {
            sink.accept(unnamed, -1, null, null);
            return true;
        });
        assertEquals(List.of(rec("", null, -1, null)), RowSources.of(toUnnamed, 0));
    }


    @Test
    void union_namesTheMemberAndItsRow()
    {
        IDataTable suppqs36 = table("SUPPQS36", 2);
        IDataTable suppqs = table("SUPPQS", 3);
        UnionDataTable union = new UnionDataTable("SUPPQS36+SUPPQS", suppqs36, suppqs);
        assertEquals(List.of(rec("SUPPQS36", "SUPPQS36", 1, null)), RowSources.of(union, 1));
        assertEquals(List.of(rec("SUPPQS", "SUPPQS", 0, null)), RowSources.of(union, 2));
        assertEquals(List.of(rec("SUPPQS", "SUPPQS", 2, null)), RowSources.of(union, 4));
        assertThrows(IndexOutOfBoundsException.class, () -> RowSources.of(union, 5));
    }


    @Test
    void overlay_isRowTransparent()
    {
        IDataTable ae = table("AE", 3);
        Stepped reversed = new Stepped("V", 3, (self, row, sink) ->
        {
            sink.accept(ae, 2 - row, null, null);
            return true;
        });
        OverlayDataTable overlay = new OverlayDataTable(reversed);
        assertEquals(List.of(rec("AE", null, 2, null)), RowSources.of(overlay, 0));
        assertEquals(List.of(rec("AE", null, 0, null)), RowSources.of(overlay, 2));
        assertThrows(IndexOutOfBoundsException.class, () -> RowSources.of(overlay, 3));
        assertThrows(IndexOutOfBoundsException.class, () -> RowSources.of(overlay, -1));
    }
}
