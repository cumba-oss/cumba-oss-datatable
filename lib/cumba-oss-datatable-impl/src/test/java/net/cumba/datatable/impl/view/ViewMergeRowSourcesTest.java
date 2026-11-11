package net.cumba.datatable.impl.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.impl.databuffer.DataBufferFactory;
import net.cumba.datatable.impl.databuffer.IDataBufferNumeric;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.view.RowSources;
import net.cumba.datatable.view.SourceRecord;
import net.cumba.datatable.view.UnionDataTable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The OSS twin's own steps ({@code PLAN-feature-merge-record-numbers} P5, MRN-D5): the OSS
 * {@link ViewDataTable} and {@link MergeDataTable} are reimplementations, so their steps are tested
 * here rather than by the internal key-table and nesting tests (the OSS has no key-table merge, no
 * filter and no sort). A view steps to its base row ({@code -1} where it maps none), a merge to
 * every part in order, labelled with the part's {@code MERGED_FROM} name, and the walk flattens a
 * merge over a view over a union down to the member's record.
 */
class ViewMergeRowSourcesTest
{

    /** A one-column table named {@code aName} with {@code aRows} rows. */
    private static IDataTable table(String aName, int aRows)
    {
        CachedDataTableColumn column = new CachedDataTableColumn(0, DataValueType.STRING);
        for (int r = 0; r < aRows; r++)
        {
            column.addElement(aName + r);
        }
        column.complete();
        DataTableMeta meta = DataTableMeta.builder().name(aName).columns(new DataTableColumnMeta[]
        {
                DataTableColumnMeta.builder().index(0).name(aName + "V").type(DataValueType.STRING)
                        .build()
        }).rowCount(aRows).totalRowCount(aRows).build();
        return new ColumnCachedDataTable(meta, column);
    }


    /** A view of {@code aTable} whose row {@code i} reads base row {@code aRows[i]}. */
    private static ViewDataTable view(IDataTable aTable, long... aRows)
    {
        IDataBufferNumeric map = DataBufferFactory.get().createForRange(-1, aTable.getRowCount());
        for (long r : aRows)
        {
            map.addValue(r);
        }
        return new ViewDataTable(aTable, new DataTableViewBuffer(map), null);
    }


    private static SourceRecord rec(String aDataset, @Nullable String aLabel, long aRecord)
    {
        return new SourceRecord(aDataset, aLabel, aRecord, null);
    }


    @Test
    void view_stepsToItsBaseRow_minusOneWhereItMapsNone()
    {
        IDataTable dm = table("DM", 3);
        ViewDataTable sorted = view(dm, 2, -1, 0);
        assertEquals(List.of(rec("DM", null, 2)), RowSources.of(sorted, 0));
        assertEquals(List.of(rec("DM", null, -1)), RowSources.of(sorted, 1));
        assertEquals(List.of(rec("DM", null, 0)), RowSources.of(sorted, 2));
        assertThrows(IndexOutOfBoundsException.class, () -> RowSources.of(sorted, 3));
        assertThrows(IndexOutOfBoundsException.class, () -> RowSources.of(sorted, -1));
    }


    @Test
    void merge_everyPartInOrder_labelledWithItsMergedFromName_aViewPartAtItsBaseRow()
    {
        IDataTable ae = table("AE", 2);
        IDataTable dm = table("DM", 3);
        IDataTable ex = table("EX", 2);
        MergeDataTable merge = new MergeDataTable(ae, view(dm, 2, 0), ex);
        assertEquals(List.of(rec("AE", null, 0), rec("DM", "DM", 2), rec("EX", "EX", 0)),
                RowSources.of(merge, 0));
        assertEquals(List.of(rec("AE", null, 1), rec("DM", "DM", 0), rec("EX", "EX", 1)),
                RowSources.of(merge, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> RowSources.of(merge, 2));
    }


    @Test
    void mergeOverAViewOfAUnion_flattensToTheMemberRecord()
    {
        IDataTable suppqs36 = table("SUPPQS36", 2);
        IDataTable suppqs = table("SUPPQS", 3);
        UnionDataTable union = new UnionDataTable("SUPPQS36+SUPPQS", suppqs36, suppqs);
        IDataTable qs = table("QS", 2);
        MergeDataTable merge = new MergeDataTable(qs, view(union, 3, 1));
        assertEquals(List.of(rec("QS", null, 0), rec("SUPPQS", "SUPPQS36+SUPPQS / SUPPQS", 1)),
                RowSources.of(merge, 0));
        assertEquals(List.of(rec("QS", null, 1), rec("SUPPQS36", "SUPPQS36+SUPPQS / SUPPQS36", 1)),
                RowSources.of(merge, 1));
    }
}
