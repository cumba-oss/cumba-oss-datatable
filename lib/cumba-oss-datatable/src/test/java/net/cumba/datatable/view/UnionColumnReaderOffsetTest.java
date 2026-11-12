package net.cumba.datatable.view;

// OSS-IDENTITY datatable-union: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.testsupport.StoredColumn;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * A union's column reader reads a later member's row at the row's offset within that member: a
 * missing cell, its missing value and a long are each the member's own.
 */
class UnionColumnReaderOffsetTest
{

    private static ColumnCachedDataTable longs(String aName, Object... aValues)
    {
        DataTableMeta meta = DataTableMeta.builder().name(aName).label(aName)
                .rowCount(aValues.length).totalRowCount(aValues.length)
                .setColumns(DataTableColumnMeta.builder().index(0).name("N").label("N")
                        .type(DataValueType.LONG).build())
                .build();
        return new ColumnCachedDataTable(meta, StoredColumn.of(0, DataValueType.LONG, aValues));
    }


    @Test
    void aLaterMembersRowsAreReadAtTheirOffset()
    {
        UnionDataTable u = new UnionDataTable("U", longs("M1", 7L),
                longs("M2", MissingValue.MIS_A, 9L, MissingValue.MIS_B));
        IColumnReader n = u.reader(0);
        assertEquals(4, u.getRowCount());
        assertFalse(n.isMissing(0));
        assertEquals(7L, n.longValue(0));
        assertTrue(n.isMissing(1), "the second member's first row");
        assertEquals(MissingValue.MIS_A, n.missingValue(1));
        assertFalse(n.isMissing(2));
        assertEquals(9L, n.longValue(2));
        assertTrue(n.isMissing(3));
        assertEquals(MissingValue.MIS_B, n.missingValue(3));
    }
}
