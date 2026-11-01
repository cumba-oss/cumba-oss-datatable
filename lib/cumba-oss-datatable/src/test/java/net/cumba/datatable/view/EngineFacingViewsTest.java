package net.cumba.datatable.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.testsupport.StoredColumn;
import net.cumba.datatable.values.DataValueString;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * The split-domain union's column reader, the not-supplied marker through the overlay and the
 * union, and the content generations of both views — the parts of the moved views
 * ({@code PLAN-datatable-api-for-engine-mq13} T2) the implementation module's tests used to cover
 * through its own column and wrapper classes, now proven with contract-only tables.
 */
class EngineFacingViewsTest
{

    private static DataTableColumnMeta col(int aIndex, String aName, DataValueType aType)
    {
        return DataTableColumnMeta.builder().index(aIndex).name(aName).label(aName).type(aType)
                .build();
    }


    /** {@code KEY} (STRING), {@code VAL} (DOUBLE), {@code TXT} (STRING): three rows. */
    private static ColumnCachedDataTable full(String aName)
    {
        DataTableMeta meta = DataTableMeta.builder().name(aName).label(aName).rowCount(3)
                .totalRowCount(3)
                .setColumns(col(0, "KEY", DataValueType.STRING),
                        col(1, "VAL", DataValueType.DOUBLE), col(2, "TXT", DataValueType.STRING))
                .build();
        return new ColumnCachedDataTable(meta,
                StoredColumn.of(0, DataValueType.STRING, "a", "b", "c"),
                StoredColumn.of(1, DataValueType.DOUBLE, 1.5, MissingValue.MIS_A, 3.0),
                StoredColumn.of(2, DataValueType.STRING, "x", "", "z"));
    }


    /** {@code KEY} only: two rows — it lacks {@code VAL} and {@code TXT}. */
    private static ColumnCachedDataTable keyOnly(String aName)
    {
        DataTableMeta meta = DataTableMeta.builder().name(aName).label(aName).rowCount(2)
                .totalRowCount(2).setColumns(col(0, "KEY", DataValueType.STRING)).build();
        return new ColumnCachedDataTable(meta, StoredColumn.of(0, DataValueType.STRING, "d", "e"));
    }


    @Test
    void theSplitDomainReader_readsTheMembersAndTheAbsentDefaults()
    {
        UnionDataTable u = new UnionDataTable("U", full("M1"), keyOnly("M2"));
        assertEquals(5, u.getRowCount());
        int val = u.getMetaData().getColumnIndex("VAL");
        int txt = u.getMetaData().getColumnIndex("TXT");
        IColumnReader v = u.reader(val);
        IColumnReader t = u.reader(txt);
        IColumnReader k = u.reader(0);
        assertEquals(IColumnReader.Kind.UNION, v.kind(), "a DIRECT member makes it UNION");
        assertEquals(IColumnReader.Kind.UNION, k.kind());
        assertEquals(DataValueType.DOUBLE, v.type());
        for (long row = 0; row < u.getRowCount(); row++)
        {
            assertEquals(u.getDataValue(row, val), v.value(row), "value row " + row);
            assertEquals(u.getDataValue(row, txt), t.value(row), "text row " + row);
            assertEquals(u.getDataValue(row, 0), k.value(row), "key row " + row);
            assertEquals(u.getDataValue(row, val).isMissingOrInvalid(), v.isMissing(row),
                    "missing row " + row);
        }
        assertEquals("d", k.stringValue(3), "the second member's rows are offset");
        assertEquals("e", k.stringValue(4));
        assertEquals(3.0, v.doubleValue(2));
        assertEquals(MissingValue.MIS_A, v.missingValue(1));
        // rows of the member lacking the column: the absent defaults
        assertTrue(v.isMissing(3));
        assertEquals(MissingValue.MIS, v.missingValue(4));
        assertFalse(t.isMissing(3), "a STRING column's absent default is the present \"\"");
        assertEquals("", t.stringValue(4));
        assertEquals("", t.stringValue(1), "a member's own empty string");
        IllegalStateException missing = assertThrows(IllegalStateException.class,
                () -> v.doubleValue(3));
        assertTrue(missing.getMessage().contains("is missing"), missing::getMessage);
        IllegalStateException typed = assertThrows(IllegalStateException.class,
                () -> v.longValue(4));
        assertTrue(typed.getMessage().contains("LONG read on a DOUBLE"), typed::getMessage);
        IllegalStateException text = assertThrows(IllegalStateException.class,
                () -> v.stringValue(3));
        assertTrue(text.getMessage().contains("STRING read on a DOUBLE"), text::getMessage);
        IllegalStateException present = assertThrows(IllegalStateException.class,
                () -> t.missingValue(3));
        assertTrue(present.getMessage().contains("is present"), present::getMessage);
        assertThrows(IllegalStateException.class, () -> t.doubleValue(3));
        assertThrows(IndexOutOfBoundsException.class, () -> v.isMissing(5));
        assertThrows(IndexOutOfBoundsException.class, () -> v.value(-1));
    }


    @Test
    void aLongReadOfAnAbsentLongColumn_isAMissingCell()
    {
        DataTableMeta meta = DataTableMeta.builder().name("L").label("L").rowCount(1)
                .totalRowCount(1)
                .setColumns(col(0, "KEY", DataValueType.STRING), col(1, "N", DataValueType.LONG))
                .build();
        ColumnCachedDataTable longs = new ColumnCachedDataTable(meta,
                StoredColumn.of(0, DataValueType.STRING, "a"),
                StoredColumn.of(1, DataValueType.LONG, 7L));
        UnionDataTable u = new UnionDataTable("U", longs, keyOnly("M2"));
        IColumnReader n = u.reader(1);
        assertEquals(7L, n.longValue(0));
        IllegalStateException missing = assertThrows(IllegalStateException.class,
                () -> n.longValue(1));
        assertTrue(missing.getMessage().contains("is missing"), missing::getMessage);
    }


    @Test
    void slowMembersOnly_giveASlowReader()
    {
        ColumnCachedDataTable slow = new ColumnCachedDataTable(full("S").getMetaData(),
                new StoredColumn(0, DataValueType.STRING)
                {
                    // a subclass reads SLOW
                }, StoredColumn.of(1, DataValueType.DOUBLE),
                StoredColumn.of(2, DataValueType.STRING))
        {
            // a subclass of the table answers the boxing reader
        };
        UnionDataTable u = new UnionDataTable("U", slow, keyOnly("M2"));
        assertEquals(IColumnReader.Kind.UNION, u.reader(0).kind(), "the second member is DIRECT");
        UnionDataTable onlySlow = new UnionDataTable("U2", slow, slow);
        assertEquals(IColumnReader.Kind.SLOW, onlySlow.reader(0).kind());
    }


    /** Not supplied: column {@code KEY}, row 1 — a stand-in for a merge's marker. */
    private static ColumnCachedDataTable marked(String aName)
    {
        ColumnCachedDataTable base = full(aName);
        return new ColumnCachedDataTable(base.getMetaData(), base.getColumn(0), base.getColumn(1),
                base.getColumn(2))
        {

            @Override
            public boolean isSupplied(long aRow, int aColumn)
            {
                return !(aRow == 1 && aColumn == 0);
            }
        };
    }


    @Test
    void theOverlay_passesTheMarkerThrough_untilACellIsOverridden()
    {
        OverlayDataTable o = new OverlayDataTable(marked("M"));
        assertFalse(o.isSupplied(1, 0), "the delegate's marker, column 0 included");
        assertTrue(o.isSupplied(0, 0));
        assertTrue(o.isSupplied(1, 1));
        int added = o.addColumn("NEW", DataValueType.STRING, "New");
        assertTrue(o.isSupplied(1, added), "an added column is a stored value");
        o.setValue(1, 0, "q");
        assertTrue(o.isSupplied(1, 0), "an overridden cell is a stored value");
        OverlayDataTable o2 = new OverlayDataTable(marked("M"));
        o2.setDataValue(1, 0, new DataValueString("q"));
        assertTrue(o2.isSupplied(1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> o2.isSupplied(3, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> o2.isSupplied(0, 9));
    }


    @Test
    void theUnion_passesAMembersMarkerThrough_atTheMembersOwnRow()
    {
        UnionDataTable u = new UnionDataTable("U", full("M1"), marked("M2"));
        assertFalse(u.isSupplied(4, 0), "member 2's row 1 is union row 4");
        assertTrue(u.isSupplied(1, 0), "member 1 has no marker");
        assertTrue(u.isSupplied(3, 0));
        UnionDataTable split = new UnionDataTable("S", keyOnly("K"), marked("M2"));
        int val = split.getMetaData().getColumnIndex("VAL");
        assertTrue(split.isSupplied(0, val), "an absent column's default is supplied");
        assertFalse(split.isSupplied(3, 0));
    }


    @Test
    void everyOverlayEdit_movesTheContentGeneration_andTheViewsSeeTheirSources()
    {
        OverlayDataTable inner = new OverlayDataTable(full("M"));
        OverlayDataTable outer = new OverlayDataTable(inner);
        UnionDataTable union = new UnionDataTable("U", full("A"), inner);
        long g = outer.contentGeneration();
        long u = union.contentGeneration();
        inner.setValue(0, 0, "q");
        assertTrue(outer.contentGeneration() > g, "the overlay sees its delegate's edit");
        assertTrue(union.contentGeneration() > u, "the union sees its member's edit");
        assertEquals(inner.contentGeneration(), outer.contentGeneration(),
                "an unedited overlay is its delegate's generation");
        g = outer.contentGeneration();
        outer.setValue(0, 1, 9.0);
        assertTrue(outer.contentGeneration() > g, "setValue");
        assertEquals(inner.contentGeneration() + 1, outer.contentGeneration(),
                "own plus source generation");
        g = outer.contentGeneration();
        outer.setDataValue(0, 0, new DataValueString("r"));
        assertTrue(outer.contentGeneration() > g, "setDataValue");
        g = outer.contentGeneration();
        assertTrue(outer.renameColumn("KEY", "KEY2"));
        assertTrue(outer.contentGeneration() > g, "renameColumn");
        g = outer.contentGeneration();
        outer.setColumnType("TXT", DataValueType.DOUBLE);
        assertTrue(outer.contentGeneration() > g, "setColumnType");
        g = outer.contentGeneration();
        outer.addColumn("NEW");
        assertTrue(outer.contentGeneration() > g, "addColumn");
        g = outer.contentGeneration();
        assertTrue(outer.removeColumn("NEW"));
        assertTrue(outer.contentGeneration() > g, "removeColumn");
    }
}
