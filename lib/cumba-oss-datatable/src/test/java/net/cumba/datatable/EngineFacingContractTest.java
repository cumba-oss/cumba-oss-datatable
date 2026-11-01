package net.cumba.datatable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.cumba.datatable.merge.KeyMatchIndex;
import net.cumba.datatable.values.DataValueDouble;
import net.cumba.datatable.values.DataValueString;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.view.OverlayDataTable;
import net.cumba.datatable.view.UnionDataTable;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The engine-facing datatable classes are reachable from the CONTRACT module alone
 * ({@code PLAN-datatable-api-for-engine-mq13} R1–R5): this test lives in the contract module, whose
 * test classpath does not hold {@code cumba-datatable-impl}, and builds every class the conformance
 * engine constructs or extends — {@link AbstractDataTable}, {@link ColumnCachedDataTable},
 * {@link OverlayDataTable}, {@link UnionDataTable}, {@link KeyMatchIndex} — and reads them as the
 * engine does. The moves are byte-for-byte, so every answer here is today's. (This twin's
 * {@code AbstractDataTable} carries no formatter, so no formatted read is asserted.)
 */
class EngineFacingContractTest
{

    private static DataTableMeta meta(String aName, DataTableColumnMeta... aColumns)
    {
        return DataTableMeta.builder().name(aName).label(aName).columns(aColumns).build();
    }


    private static DataTableMeta meta(String aName, int aRows, DataTableColumnMeta... aColumns)
    {
        return DataTableMeta.builder().name(aName).label(aName).rowCount(aRows).totalRowCount(aRows)
                .columns(aColumns).build();
    }


    private static DataTableColumnMeta column(int aIndex, String aName, DataValueType aType,
            @Nullable String aFormat)
    {
        return DataTableColumnMeta.builder().index(aIndex).name(aName).label(aName).type(aType)
                .displayFormat(aFormat).build();
    }


    /** A column answering fixed values, built on the contract's own column base. */
    private static IDataTableColumn fixedColumn(int aIndex, IDataValue... aValues)
    {
        return new AbstractDataTableColumn(aIndex)
        {

            @Override
            public long getRowCount()
            {
                return aValues.length;
            }


            @Override
            public @Nullable Object getValue(long aRow)
            {
                return aValues[(int) aRow].getValue();
            }


            @Override
            public IDataValue getDataValue(long aRow)
            {
                return aValues[(int) aRow];
            }
        };
    }

    /** The minimal subclass the engine's GroupReadTable / RowMappedTable are. */
    private static final class TwoRowTable extends AbstractDataTable
    {

        private final Object[][] cells;

        private long sourceGeneration;

        TwoRowTable(DataTableMeta aMeta, Object[]... aRows)
        {
            setMetaData(aMeta);
            cells = aRows;
        }


        @Override
        public long getRowCount()
        {
            return cells.length;
        }


        @Override
        public @Nullable Object getValue(long aRow, int aColumn)
        {
            return cells[(int) ensureValidRow(aRow)][aColumn];
        }


        @Override
        protected long sourceContentGeneration()
        {
            return sourceGeneration;
        }


        void touchSource()
        {
            sourceGeneration++;
        }
    }

    @Test
    void abstractDataTable_metadataGenerationAndContentCache()
    {
        TwoRowTable t = new TwoRowTable(meta("T", column(0, "NAME", DataValueType.STRING, null),
                column(1, "DT", DataValueType.DOUBLE, "DATE9.")), new Object[]
        {
                "a", 0.0
        }, new Object[]
        {
                "", 365.0
        });
        assertEquals("T", t.getMetaData().getName());
        assertEquals(2, t.getColumnCount());
        long g0 = t.contentGeneration();
        ColumnContent first = t.getColumnContent(0);
        assertSame(first, t.getColumnContent(0), "the content is cached per generation");
        t.touchSource();
        assertNotEquals(g0, t.contentGeneration(), "a source change moves the generation");
        assertEquals(365.0, t.getValue(1, 1));
    }


    @Test
    void columnCachedDataTable_readsItsColumns()
    {
        ColumnCachedDataTable t = new ColumnCachedDataTable(
                meta("C", column(0, "S", DataValueType.STRING, null),
                        column(1, "N", DataValueType.DOUBLE, null)),
                fixedColumn(0, new DataValueString("x"), new DataValueString("")),
                fixedColumn(1, new DataValueDouble(1.5), new DataValueDouble(2.0)));
        assertEquals(2, t.getRowCount());
        assertEquals("x", t.getValue(0, 0));
        assertEquals(2.0, t.getValue(1, 1));
        assertFalse(t.isMissingOrNull(0, 1));
        assertEquals(t.getColumn(0).hashCodeAt(0), t.hashCodeAt(0, 0));
        assertEquals(IColumnReader.Kind.SLOW, t.reader(1).kind(),
                "a contract column does not read directly");
        assertEquals(1.5, t.reader(1).doubleValue(0));
        ColumnCachedDataTable list = new ColumnCachedDataTable(t.getMetaData(),
                List.of(t.getColumn(0), t.getColumn(1)));
        assertEquals("", list.getValue(1, 0));
    }


    @Test
    void overlayDataTable_emptyAndOverAnotherTable()
    {
        OverlayDataTable empty = OverlayDataTable.empty("SS", null, 3);
        assertEquals("SS", empty.getMetaData().getName());
        assertEquals(3, empty.getRowCount());
        int c = empty.addColumn("V", DataValueType.STRING, "V label");
        empty.setValue(1, c, "B");
        empty.setTableMetaData("KEY", "VALUE");
        assertEquals("B", empty.getValue(1, c));
        assertNull(empty.getValue(0, c));
        assertEquals("VALUE", empty.getMetaData().getMetaData("KEY"));

        ColumnCachedDataTable base = new ColumnCachedDataTable(
                meta("B", column(0, "S", DataValueType.STRING, null)),
                fixedColumn(0, new DataValueString("p"), new DataValueString("q")));
        OverlayDataTable over = new OverlayDataTable(base);
        over.setValue(0, 0, "P!");
        assertEquals("P!", over.getValue(0, 0));
        assertEquals("q", over.getValue(1, 0), "an unset cell reads through");
        assertEquals("p", base.getValue(0, 0), "the delegate is not modified");
    }


    @Test
    void unionDataTable_stacksMembers()
    {
        OverlayDataTable a = OverlayDataTable.empty("LB", null, 2);
        int ac = a.addColumn("LBTESTCD", DataValueType.STRING, "Test");
        a.setValue(0, ac, "ALB");
        a.setValue(1, ac, "GLUC");
        OverlayDataTable b = OverlayDataTable.empty("LB", null, 1);
        int bc = b.addColumn("LBTESTCD", DataValueType.STRING, "Test");
        b.setValue(0, bc, "HGB");
        UnionDataTable u = new UnionDataTable("LB", a, b);
        assertEquals(3, u.getRowCount());
        assertEquals("HGB", u.getValue(2, 0));
        assertEquals(1, u.memberOf(2));
        assertEquals(2, u.memberRowStart(1));
        assertEquals(2, u.memberCount());
        assertEquals(IColumnReader.Kind.SLOW, u.reader(0).kind(),
                "every member reads slowly (overlays), so the union's reader is SLOW");
        assertEquals("HGB", u.reader(0).value(2).getValue());
        assertEquals(DataValueType.STRING, UnionDataTable.resolvedColumnType(new IDataTable[]
        {
                a, b
        }, "LBTESTCD"));
    }


    @Test
    void unionDataTable_keepsTheAgreedEncoding()
    {
        OverlayDataTable a = OverlayDataTable.empty("LB", null, 1);
        a.addColumn("X");
        a.setTableMetaData(DataTableMetaEncodings.META_KEY_ENCODING, "UTF-8");
        a.setTableMetaData(DataTableMetaEncodings.META_KEY_ENCODING_SOURCE,
                DataTableMetaEncodings.ENCODING_SOURCE_DECLARED);
        OverlayDataTable b = OverlayDataTable.empty("LB", null, 1);
        b.addColumn("X");
        b.setTableMetaData(DataTableMetaEncodings.META_KEY_ENCODING, "UTF-8");
        b.setTableMetaData(DataTableMetaEncodings.META_KEY_ENCODING_SOURCE,
                DataTableMetaEncodings.ENCODING_SOURCE_DEFAULT);
        UnionDataTable agreed = new UnionDataTable("LB", a, b);
        assertEquals("UTF-8",
                agreed.getMetaData().getMetaData(DataTableMetaEncodings.META_KEY_ENCODING));
        assertEquals(DataTableMetaEncodings.ENCODING_SOURCE_DEFAULT,
                agreed.getMetaData().getMetaData(DataTableMetaEncodings.META_KEY_ENCODING_SOURCE),
                "the least certain source");
        OverlayDataTable none = OverlayDataTable.empty("LB", null, 1);
        none.addColumn("X");
        UnionDataTable dropped = new UnionDataTable("LB", a, none);
        assertNull(dropped.getMetaData().getMetaData(DataTableMetaEncodings.META_KEY_ENCODING),
                "a member without an encoding drops the pair");
    }


    @Test
    void keyMatchIndex_findsRowsByKey()
    {
        String[] keys =
        {
                "A", "B", "A", null, "C"
        };
        KeyMatchIndex idx = KeyMatchIndex.build(keys.length, r -> keys[r]);
        int a = idx.find("A");
        assertTrue(a >= 0);
        assertEquals(2, idx.end(a) - idx.start(a));
        assertEquals(0, idx.row(idx.start(a)));
        assertEquals(2, idx.row(idx.start(a) + 1));
        assertEquals(KeyMatchIndex.NOT_FOUND, idx.find("Z"));
    }


    /** The overlay mutations the rule-test harness builds its scenario tables with. */
    @Test
    void overlayDataTable_harnessMutations()
    {
        OverlayDataTable t = OverlayDataTable.empty("DM", "Demographics", 2);
        int a = t.addColumn("USUBJID", DataValueType.STRING, "Subject");
        int b = t.addColumn("AGE", DataValueType.DOUBLE, "Age");
        int c = t.addColumn("EXTRA");
        t.setValue(0, "USUBJID", "S1");
        t.setDataValue(0, b, new DataValueDouble(42.0));
        t.setDataValue(1, b, new DataValueDouble(7.0));
        assertEquals("S1", t.getDataValue(0, a).getValue());
        assertEquals(42.0, t.getValue(0, b));
        assertEquals(7.0, t.getDataValue(1, b).getValue());
        assertTrue(t.isSupplied(0, a), "an overridden cell is a stored value");
        t.setTableName("DM2");
        t.setTableLabel("Demo 2");
        t.setTableURI(java.net.URI.create("file:///tmp/dm.xpt"));
        t.setColumnLabel("AGE", "Age (years)");
        t.setColumnFormat("AGE", "8.1");
        t.setColumnLength("USUBJID", 20);
        t.setColumnType("EXTRA", DataValueType.LONG);
        DataTableMeta m = t.getMetaData();
        assertEquals("DM2", m.getName());
        assertEquals("Demo 2", m.getLabel());
        assertEquals(java.net.URI.create("file:///tmp/dm.xpt"), m.getTableURI());
        assertEquals("Age (years)", m.getColumn(b).getLabel());
        assertEquals("8.1", m.getColumn(b).getDisplayFormat());
        assertEquals(20, m.getColumn(a).getLength());
        assertEquals(DataValueType.LONG, m.getColumn(c).getType());
        assertTrue(t.renameColumn("EXTRA", "MORE"));
        assertEquals(c, t.getColumnIndex("MORE"));
        assertFalse(t.renameColumn("NOPE", "X"));
        assertTrue(t.removeColumn("USUBJID"));
        assertFalse(t.removeColumn("USUBJID"));
        assertEquals(2, t.getColumnCount());
        assertEquals(42.0, t.getValue(0, t.getColumnIndex("AGE")),
                "overrides move with their column");
        assertEquals(7.0, t.getDataValue(1, t.getColumnIndex("AGE")).getValue());
    }


    /** A column removed from an overlay over a delegate keeps the remaining mapping. */
    @Test
    void overlayDataTable_overADelegate_removeAndRename()
    {
        ColumnCachedDataTable base = new ColumnCachedDataTable(
                meta("B", column(0, "A", DataValueType.STRING, null),
                        column(1, "N", DataValueType.DOUBLE, null),
                        column(2, "Z", DataValueType.STRING, null)),
                fixedColumn(0, new DataValueString("a0"), new DataValueString("a1")),
                fixedColumn(1, new DataValueDouble(1.0), new DataValueDouble(2.0)),
                fixedColumn(2, new DataValueString("z0"), new DataValueString("z1")));
        OverlayDataTable over = new OverlayDataTable(base);
        over.setValue(1, 2, "Z1!");
        assertTrue(over.removeColumn("A"));
        assertEquals(2.0, over.getValue(1, 0));
        assertEquals("Z1!", over.getValue(1, 1));
        assertEquals("z0", over.getDataValue(0, 1).getValue());
        assertTrue(over.renameColumn("N", "NUM"));
        assertEquals("NUM", over.getMetaData().getColumn(0).getName());
        assertTrue(over.isSupplied(0, 0), "a delegate cell is the delegate's answer");
    }


    /**
     * Members with identical columns stack (this twin's union is the split-domain family only, so a
     * member lacking a column is not refused — see the next test — but a type clash is).
     */
    @Test
    void unionDataTable_identicalMembers()
    {
        ColumnCachedDataTable a = new ColumnCachedDataTable(
                meta("X", 1, column(0, "V", DataValueType.DOUBLE, null)),
                fixedColumn(0, new DataValueDouble(1.0)));
        ColumnCachedDataTable b = new ColumnCachedDataTable(
                meta("X", 2, column(0, "V", DataValueType.DOUBLE, null)),
                fixedColumn(0, new DataValueDouble(2.0), new DataValueDouble(3.0)));
        UnionDataTable u = new UnionDataTable("X", a, b);
        assertEquals(3, u.getRowCount());
        assertEquals(3.0, u.getValue(2, 0));
        assertEquals(2.0, u.getDataValue(1, 0).getValue());
        assertEquals(1, u.memberOf(1));
        assertSame(b, u.member(1));
        assertEquals(0, u.memberColumnOf(1, 0));
        assertTrue(u.isSupplied(0, 0));
        IColumnReader r = u.reader(0);
        assertEquals(DataValueType.DOUBLE, r.type());
        assertEquals(3.0, r.doubleValue(2));
        assertFalse(r.isMissing(0));
        ColumnCachedDataTable otherType = new ColumnCachedDataTable(
                meta("X", 1, column(0, "V", DataValueType.STRING, null)),
                fixedColumn(0, new DataValueString("1")));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new UnionDataTable("X", a, otherType), "another column type is refused");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new UnionDataTable("X"));
    }


    /**
     * The split-domain family: a member lacking a column reads the column type's absent-column
     * default ({@code ""} for STRING, {@code MIS} otherwise), supplied, on every channel — the
     * reader included; a member whose column holds no value defers to the valued members' type.
     */
    @Test
    void unionDataTable_splitDomainAbsentColumns()
    {
        OverlayDataTable a = OverlayDataTable.empty("QS", null, 1);
        int as = a.addColumn("QSTESTCD", DataValueType.STRING, "Test");
        int an = a.addColumn("QSSTRESN", DataValueType.DOUBLE, "Result");
        int al = a.addColumn("QSSEQ", DataValueType.LONG, "Seq");
        a.setValue(0, as, "T1");
        a.setValue(0, an, 3.5);
        a.setValue(0, al, 7L);
        OverlayDataTable b = OverlayDataTable.empty("QS", null, 1);
        int bs = b.addColumn("QSTESTCD", DataValueType.STRING, "Test");
        int bblank = b.addColumn("QSSTRESN", DataValueType.STRING, "Result");
        b.setValue(0, bs, "T2");
        b.setValue(0, bblank, "");
        assertEquals(DataValueType.DOUBLE, UnionDataTable.resolvedColumnType(new IDataTable[]
        {
                a, b
        }, "QSSTRESN"), "a blank member column defers to the valued member's type");
        assertNull(UnionDataTable.resolvedColumnType(new IDataTable[]
        {
                a, b
        }, "NOPE"));
        UnionDataTable u = new UnionDataTable("QS", a, b);
        int n = u.getColumnIndex("QSSTRESN");
        int l = u.getColumnIndex("QSSEQ");
        int t = u.getColumnIndex("QSTESTCD");
        assertEquals(net.cumba.datatable.values.MissingValue.MIS, u.getValue(1, n));
        assertEquals(net.cumba.datatable.values.MissingValue.MIS, u.getDataValue(1, l).getValue());
        assertTrue(u.isSupplied(1, l), "the absent-column default is supplied");
        assertEquals(-1, u.memberColumnOf(1, l));
        IColumnReader rn = u.reader(n);
        assertTrue(rn.isMissing(1));
        assertEquals(net.cumba.datatable.values.MissingValue.MIS, rn.missingValue(1));
        assertEquals(3.5, rn.doubleValue(0));
        IColumnReader rl = u.reader(l);
        assertEquals(7L, rl.longValue(0));
        assertTrue(rl.isMissing(1));
        IColumnReader rt = u.reader(t);
        assertEquals("T2", rt.stringValue(1));
        assertEquals("T1", rt.value(0).getValue());
        OverlayDataTable c = OverlayDataTable.empty("QS", null, 1);
        c.addColumn("QSTESTCD", DataValueType.STRING, "Test");
        int cn = c.addColumn("QSSTRESN", DataValueType.STRING, "Result");
        c.setValue(0, cn, "x");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new UnionDataTable("QS", a, c), "two valued types for one column clash");
    }


    /** The column-backed table's bounds and explicit row count. */
    @Test
    void columnCachedDataTable_boundsAndRowCount()
    {
        ColumnCachedDataTable t = new ColumnCachedDataTable(
                meta("C", column(0, "S", DataValueType.STRING, "$8.")),
                fixedColumn(0, new DataValueString("x"), new DataValueString("")));
        org.junit.jupiter.api.Assertions.assertThrows(IndexOutOfBoundsException.class,
                () -> t.getColumn(1));
        org.junit.jupiter.api.Assertions.assertThrows(IndexOutOfBoundsException.class,
                () -> t.getValue(2, 0));
        org.junit.jupiter.api.Assertions.assertThrows(IndexOutOfBoundsException.class,
                () -> t.isMissingOrNull(-1, 0));
        org.junit.jupiter.api.Assertions.assertThrows(IndexOutOfBoundsException.class,
                () -> t.isEmptyOrMissing(2, 0));
        org.junit.jupiter.api.Assertions.assertThrows(IndexOutOfBoundsException.class,
                () -> t.hashCodeAt(2, 0));
        org.junit.jupiter.api.Assertions.assertThrows(IndexOutOfBoundsException.class,
                () -> t.getDataValue(2, 0));
        assertTrue(t.isEmptyOrMissing(1, 0));
        t.setRowCount(1);
        assertEquals(1, t.getRowCount(), "the explicit row count wins over the columns'");
        assertEquals(0, new ColumnCachedDataTable(meta("E")).getRowCount());
    }


    /** Composite keys: a multi-component key is found from a scratch array of its parts. */
    @Test
    void keyMatchIndex_compositeKeys()
    {
        Object[][] parts =
        {
                {
                        "S1", 1.0
                },
                {
                        "S1", 2.0
                },
                {
                        "S1", 1.0
                }
        };
        KeyMatchIndex idx = KeyMatchIndex.build(parts.length,
                r -> new KeyMatchIndex.CompositeKey(parts[r].clone()));
        assertEquals(2, idx.keyCount());
        assertEquals(3, idx.rowCount());
        int id = idx.findComposite(new Object[]
        {
                "S1", 1.0
        });
        assertTrue(id >= 0);
        assertEquals(2, idx.end(id) - idx.start(id));
        Object stored = idx.key(id);
        assertTrue(stored instanceof KeyMatchIndex.CompositeKey);
        KeyMatchIndex.CompositeKey key = (KeyMatchIndex.CompositeKey) stored;
        assertEquals(List.of("S1", 1.0), List.of(key.parts()));
        assertEquals(new KeyMatchIndex.CompositeKey(new Object[]
        {
                "S1", 1.0
        }), key);
        assertEquals(new KeyMatchIndex.CompositeKey(new Object[]
        {
                "S1", 1.0
        }).hashCode(), key.hashCode());
        assertFalse(key.toString().isEmpty());
        assertEquals(KeyMatchIndex.NOT_FOUND, idx.findComposite(new Object[]
        {
                "S2", 1.0
        }));
    }
}
