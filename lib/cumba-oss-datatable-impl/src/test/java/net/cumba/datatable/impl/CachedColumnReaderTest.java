package net.cumba.datatable.impl;

import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.ABOVE_2_53;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.FAST_POPULATION;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.UNRECOGNISED;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.column;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.filled;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.inject;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.ColumnReaders;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.databuffer.DataBufferObject;
import net.cumba.datatable.impl.merge.KeyCellReader;
import net.cumba.datatable.testkit.ColumnReaderContract;
import net.cumba.datatable.testkit.MockTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.GroupKeyPolicy;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import net.cumba.datatable.view.UnionDataTable;
import org.junit.jupiter.api.Test;

/**
 * The cached column's {@link IColumnReader} ({@code PLAN-feature-merged-table-performance} P1b):
 * the testkit {@link ColumnReaderContract} over every (declared type, buffer class) pair of
 * {@link KeyCellReaderPrimitiveTest#grid()} — through the captured reader of a complete column and
 * the per-call reader of a column that is not — plus the cases only this twin can state: a complete
 * column resolves a non-boxing arm for every fast buffer class, the kind agrees with
 * {@link KeyCellReader#of}'s classification, and a subclass reads {@code SLOW}.
 */
class CachedColumnReaderTest
{

    private static final GroupKeyPolicy KEEP = GroupKeyPolicy.KEEP_MISSING_KEYS;

    /** Every reader answer equals the boxed value's, and so do the two key projections. */
    private static void checkAll(IColumnReader aReader, CachedDataTableColumn aColumn,
            String aWhere)
    {
        ColumnReaderContract.check(aReader, aColumn::getDataValue, aColumn.getRowCount(), aWhere);
        for (long row = 0; row < aColumn.getRowCount(); row++)
        {
            IDataValue box = aColumn.getDataValue(row);
            assertEquals(KEEP.keyIdentity(box), ColumnReaders.keyIdentity(aReader, row),
                    aWhere + " keyIdentity row " + row);
            assertEquals(KEEP.textKeyIdentity(box), ColumnReaders.textKeyIdentity(aReader, row),
                    aWhere + " textKeyIdentity row " + row);
        }
    }


    /**
     * ⭐ The contract over the whole grid: the captured arm over the column's buffer (what a
     * complete column answers) and the column's own {@code reader()} (the per-call reader of an
     * injected column, the captured one of a loaded one) — both {@code DIRECT}.
     */
    @Test
    void theContractHoldsOverEveryTypeAndBufferClass()
    {
        for (KeyCellReaderPrimitiveTest.Case c : KeyCellReaderPrimitiveTest.grid())
        {
            CachedDataTableColumn col = c.column();
            IColumnReader captured = CachedColumnReaders.of(col, col.getDataBuffer());
            assertEquals(IColumnReader.Kind.DIRECT, captured.kind(), c.label());
            assertEquals(col.getType(), captured.type(), c.label());
            checkAll(captured, col, c.label() + " (captured)");
            IColumnReader own = col.reader();
            assertEquals(IColumnReader.Kind.DIRECT, own.kind(), c.label());
            checkAll(own, col, c.label() + " (column reader)");
            ColumnReaderContract.checkTable(table(col, "K"), 0);
        }
    }


    /**
     * ⭐ A complete column resolves the ARM for every fast buffer class of every type it can back —
     * never the boxing fallback (which answers right and allocates, so only this and the allocation
     * test can see it chosen).
     */
    @Test
    void aCompleteColumnResolvesANonBoxingReader_perFastBufferClass()
    {
        Set<Class<?>> covered = new HashSet<>();
        for (KeyCellReaderPrimitiveTest.Case c : KeyCellReaderPrimitiveTest.grid())
        {
            CachedDataTableColumn col = c.column();
            Class<?> bufferClass = col.getDataBuffer().getClass();
            DataValueType type = col.getType();
            boolean typed = type == DataValueType.STRING || type == DataValueType.DOUBLE
                    || type == DataValueType.LONG;
            if (!typed || !FAST_POPULATION.contains(bufferClass))
            {
                continue;
            }
            if (type == DataValueType.STRING
                    && !CachedDataTableColumn.FAST_OBJECT_BUFFERS.contains(bufferClass))
            {
                // this twin's STRING arm is the object buffer's alone (a numeric buffer's STRING
                // cell goes through its own createDataValue): it reads the boxing way
                continue;
            }
            String arm = CachedColumnReaders.of(col, col.getDataBuffer()).getClass()
                    .getSimpleName();
            assertNotEquals("Boxing", arm, c.label());
            assertNotEquals("PerCall", arm, c.label());
            covered.add(bufferClass);
        }
        assertEquals(FAST_POPULATION, covered, "every fast buffer class has an arm");
        // and the production path: a loaded, completed column answers its arm through reader()
        CachedDataTableColumn loaded = column(DataValueType.STRING, "a", "b", "a", null, "");
        assertNotEquals("PerCall", loaded.reader().getClass().getSimpleName());
        assertNotEquals("Boxing", loaded.reader().getClass().getSimpleName());
    }


    /** A reader taken before {@code complete()} is the per-call one, and still right after it. */
    @Test
    void aReaderTakenBeforeComplete_readsPerCall_andStaysRight()
    {
        CachedDataTableColumn col = new CachedDataTableColumn(0, DataValueType.DOUBLE);
        for (Object v : new Object[]
        {
                1.5, 2.5, MissingValue.MIS_A, 1.5, -0.0
        })
        {
            col.addElement(v);
        }
        IColumnReader early = col.reader();
        assertEquals("PerCall", early.getClass().getSimpleName());
        checkAll(early, col, "before complete");
        col.complete(); // replaces the buffer
        checkAll(early, col, "the early reader after complete");
        IColumnReader late = col.reader();
        assertNotEquals("PerCall", late.getClass().getSimpleName());
        checkAll(late, col, "after complete");
    }


    /**
     * Rows past the stored values (a raised table row count) read {@code MIS_ERROR}, captured too.
     */
    @Test
    void rowsPastTheBuffer_readMisError()
    {
        CachedDataTableColumn col = column(DataValueType.LONG, 1L, ABOVE_2_53);
        IColumnReader captured = col.reader();
        col.setTableRowCount(4);
        assertTrue(captured.isMissing(3));
        assertSame(MissingValue.MIS_ERROR, captured.missingValue(3));
        assertThrows(IllegalStateException.class, () -> captured.longValue(2));
        assertEquals(ABOVE_2_53, captured.longValue(1));
        checkAll(captured, col, "short buffer");
        assertThrows(IndexOutOfBoundsException.class, () -> captured.isMissing(4));
    }


    /**
     * A column built without a declared type (this twin's buffer factory accepts one; a type-less
     * metadata column reaches one through CdtWriterTest's direct table) completes, and its reader
     * boxes, typed OTHER: building the reader in complete() must never make loading throw.
     */
    @Test
    void aColumnWithoutAType_completes_andReadsBoxed()
    {
        @SuppressWarnings("NullAway")
        CachedDataTableColumn col = new CachedDataTableColumn(0, null);
        col.addElement("raw");
        col.addElement(MissingValue.MIS_C);
        col.complete();
        IColumnReader r = col.reader();
        assertEquals(DataValueType.OTHER, r.type());
        assertEquals(IColumnReader.Kind.DIRECT, r.kind());
        assertEquals("raw", col.getValue(0), "the raw value, which is all such a column serves");
        assertThrows(IndexOutOfBoundsException.class, () -> r.stringValue(2));
    }


    /**
     * Review L1: the table's row bound is the table's. A column longer than the table (a ragged
     * table) and a table whose row count was set below its columns' read through the table's own
     * boxed read ({@code SLOW}), so a row past the table throws exactly as {@code getDataValue}
     * does.
     */
    @Test
    void aTableWhoseRowBoundIsNotTheColumns_readsSlow()
    {
        CachedDataTableColumn shortColumn = column(DataValueType.STRING, "a", "b");
        CachedDataTableColumn longColumn = column(DataValueType.STRING, "w", "x", "y", "z");
        DataTableMeta twoColumns = meta("K", "L");
        ColumnCachedDataTable ragged = new ColumnCachedDataTable(twoColumns, shortColumn,
                longColumn);
        assertEquals(IColumnReader.Kind.DIRECT, ragged.reader(0).kind());
        assertEquals(IColumnReader.Kind.SLOW, ragged.reader(1).kind());
        ColumnReaderContract.checkTable(ragged, 0);
        ColumnReaderContract.checkTable(ragged, 1);
        ColumnCachedDataTable cut = new ColumnCachedDataTable(meta("K"),
                column(DataValueType.STRING, "a", "b", "c"));
        cut.setRowCount(2);
        assertEquals(IColumnReader.Kind.SLOW, cut.reader(0).kind());
        ColumnReaderContract.checkTable(cut, 0);
    }


    /**
     * Review L2: once complete, the column refuses every write that would change what its reader
     * captured — an added or replaced value, a buffer swap, a truncation; a larger expected size
     * changes no value and is allowed.
     */
    @Test
    void aCompleteColumn_refusesWrites()
    {
        CachedDataTableColumn col = column(DataValueType.DOUBLE, 1.5, 2.5);
        assertThrows(IllegalStateException.class, () -> col.addElement((Object) 3.5));
        assertThrows(IllegalStateException.class, () -> col.addElement(3.5));
        assertThrows(IllegalStateException.class, () -> col.addElement(3L));
        assertThrows(IllegalStateException.class, () -> col.setElement(0, (Object) 3.5));
        assertThrows(IllegalStateException.class, () -> col.setElement(0, 3.5));
        assertThrows(IllegalStateException.class, () -> col.setElement(0, 3L));
        assertThrows(IllegalStateException.class, () -> col.setExpectedSize(1));
        col.setExpectedSize(100);
        assertEquals(1.5, col.reader().doubleValue(0));
        assertEquals(2, col.getRowCount());
    }


    /** A subclass of the column may override the reads: it reads the boxing way, {@code SLOW}. */
    @Test
    void aColumnSubclass_readsSlow()
    {
        CachedDataTableColumn sub = new CachedDataTableColumn(0, DataValueType.STRING)
        {
            // an override of any read would make a buffer arm wrong
        };
        sub.addElement("x");
        sub.addElement(MissingValue.MIS_B);
        sub.complete();
        IColumnReader r = sub.reader();
        assertEquals(IColumnReader.Kind.SLOW, r.kind());
        assertEquals(DataValueType.STRING, r.type());
        ColumnReaderContract.checkColumn(sub);
    }


    private static DataTableMeta meta(String... aNames)
    {
        DataTableColumnMeta[] cols = new DataTableColumnMeta[aNames.length];
        for (int i = 0; i < aNames.length; i++)
        {
            cols[i] = DataTableColumnMeta.builder().index(i).name(aNames[i]).label(aNames[i])
                    .type(DataValueType.STRING).build();
        }
        return DataTableMeta.builder().name("T").label("T").columns(cols).rowCount(2)
                .totalRowCount(2).build();
    }

    /** A table subclass, as {@code UnionDataTableBlankMemberColumnTest.CountingTable}. */
    private static final class SubTable extends ColumnCachedDataTable
    {

        SubTable(DataTableMeta aMeta, CachedDataTableColumn... aColumns)
        {
            super(aMeta, aColumns);
        }
    }

    /** A one-column table subclass over the column: it reads {@code SLOW}. */
    private static IDataTable slow(CachedDataTableColumn aColumn, String aName)
    {
        return new SubTable(table(aColumn, aName).getMetaData(), aColumn);
    }


    /** Whether {@link KeyCellReader#of} classifies the column as its direct arm. */
    private static boolean keyDirect(IDataTable aTable, int aColumn)
    {
        return KeyCellReader.of(aTable, aColumn) instanceof KeyCellReader.Direct;
    }


    /**
     * ⭐ The kind agrees with {@link KeyCellReader#of}'s classification for every non-union table:
     * the exact table over an exact column is {@code DIRECT}; a table subclass, a column index the
     * metadata names but the held columns lack, a column subclass and a {@link MockTable} are
     * {@code SLOW}. For unions the rule is asserted literally ({@code KeyCellReader.of} answers its
     * union arm for every union, and {@code isSlow} lives in the engine): a fast holding member ⇒
     * {@code UNION}; every holding member slow ⇒ {@code SLOW}; a lacking member is ignored.
     */
    @Test
    void theKindMatchesKeyCellReader()
    {
        CachedDataTableColumn a = column(DataValueType.STRING, "x", "y");
        IDataTable exact = new ColumnCachedDataTable(meta("K"), a);
        IDataTable sub = new SubTable(meta("K"), column(DataValueType.STRING, "x", "y"));
        IDataTable lacking = new ColumnCachedDataTable(meta("K", "GONE"),
                column(DataValueType.STRING, "x", "y"));
        CachedDataTableColumn subColumn = new CachedDataTableColumn(0, DataValueType.STRING)
        {
            // a column subclass
        };
        subColumn.addElement("x");
        subColumn.addElement("y");
        subColumn.complete();
        IDataTable subColumnTable = new ColumnCachedDataTable(meta("K"), subColumn);
        IDataTable mock = MockTable.of().col("K", "x", "y").build();
        for (Object[] t : List.of(new Object[]
        {
                exact, 0, IColumnReader.Kind.DIRECT
        }, new Object[]
        {
                sub, 0, IColumnReader.Kind.SLOW
        }, new Object[]
        {
                lacking, 1, IColumnReader.Kind.SLOW
        }, new Object[]
        {
                subColumnTable, 0, IColumnReader.Kind.SLOW
        }, new Object[]
        {
                mock, 0, IColumnReader.Kind.SLOW
        }))
        {
            IDataTable table = (IDataTable) t[0];
            int c = (Integer) t[1];
            IColumnReader r = table.reader(c);
            assertEquals(t[2], r.kind(), table.getClass().getSimpleName() + " column " + c);
            assertEquals(keyDirect(table, c), r.kind() == IColumnReader.Kind.DIRECT,
                    "agrees with KeyCellReader.of: " + table.getClass().getSimpleName());
        }
        // the forwarding view: a DefaultDataTableColumn answers its table's reader
        assertEquals(IColumnReader.Kind.SLOW, mock.getColumn(0).reader().kind());
        assertEquals(IColumnReader.Kind.DIRECT, exact.getColumn(0).reader().kind());

        IDataTable fastK = table(column(DataValueType.STRING, "U1", ""), "K");
        IDataTable slowK = slow(column(DataValueType.STRING, "U2", "U3"), "K");
        IDataTable noK = table(column(DataValueType.STRING, "o"), "OTHER");
        UnionDataTable mixed = new UnionDataTable("LB", fastK, slowK, noK);
        UnionDataTable allSlow = new UnionDataTable("LB", slowK, noK);
        int k = mixed.getMetaData().getColumnIndex("K");
        assertEquals(IColumnReader.Kind.UNION, mixed.reader(k).kind(), "a fast holding member");
        assertEquals(IColumnReader.Kind.SLOW,
                allSlow.reader(allSlow.getMetaData().getColumnIndex("K")).kind(),
                "every holding member slow; the lacking one ignored");
        UnionDataTable onlyLacking = new UnionDataTable("LB", noK, slowK);
        int other = onlyLacking.getMetaData().getColumnIndex("OTHER");
        assertEquals(IColumnReader.Kind.UNION, onlyLacking.reader(other).kind(),
                "the one holding member is fast");
    }


    /**
     * The union reader equals the union's boxed value over every member shape, the absent default
     * included ({@code ""}, present, for STRING; {@code MIS} otherwise); a bad row throws.
     */
    @Test
    void theUnionReaderHoldsTheContract_theAbsentDefaultIncluded()
    {
        IDataTable noK = table(column(DataValueType.STRING, "x", "y"), "OTHER");
        List<UnionDataTable> unions = List.of(
                new UnionDataTable("LB", table(column(DataValueType.STRING, "U1", "", null), "K"),
                        noK, table(column(DataValueType.STRING, "U3", MissingValue.MIS_A), "K")),
                new UnionDataTable("LB",
                        table(column(DataValueType.LONG, 1L, ABOVE_2_53, MissingValue.MIS_A), "K"),
                        noK,
                        // a LONG DataBufferLong refuses a NaN here: the NaN member is an object
                        // buffer
                        table(inject(DataValueType.LONG,
                                filled(new DataBufferObject(), 7L, UNRECOGNISED)), "K")),
                new UnionDataTable("LB",
                        table(column(DataValueType.DOUBLE, 1.5, -0.0, MissingValue.MIS_B), "K"),
                        noK, slow(column(DataValueType.DOUBLE, 2.5, MissingValue.MIS_C), "K")));
        for (UnionDataTable u : unions)
        {
            for (int c = 0; c < u.getColumnCount(); c++)
            {
                ColumnReaderContract.checkTable(u, c);
                IColumnReader r = u.reader(c);
                for (long row = 0; row < u.getRowCount(); row++)
                {
                    IDataValue box = u.getDataValue(row, c);
                    assertEquals(KEEP.keyIdentity(box), ColumnReaders.keyIdentity(r, row));
                    assertEquals(KEEP.textKeyIdentity(box), ColumnReaders.textKeyIdentity(r, row));
                }
            }
        }
        UnionDataTable strings = unions.get(0);
        IColumnReader sr = strings.reader(strings.getMetaData().getColumnIndex("K"));
        assertFalse(sr.isMissing(3), "an absent STRING cell is present");
        assertEquals("", sr.stringValue(3));
        UnionDataTable longs = unions.get(1);
        IColumnReader lr = longs.reader(longs.getMetaData().getColumnIndex("K"));
        assertSame(MissingValue.MIS, lr.missingValue(3), "an absent LONG cell is MIS");
        IllegalStateException missing = assertThrows(IllegalStateException.class,
                () -> lr.longValue(3));
        assertTrue(missing.getMessage().contains("missing"), missing.getMessage());
        IllegalStateException wrongType = assertThrows(IllegalStateException.class,
                () -> lr.doubleValue(3));
        assertTrue(wrongType.getMessage().contains("DOUBLE read on a LONG"),
                wrongType.getMessage());
        assertThrows(IllegalStateException.class, () -> lr.stringValue(3));
        assertThrows(IllegalStateException.class, () -> sr.missingValue(3),
                "an absent STRING cell is present");
        assertSame(MissingValue.MIS_UNKNOWN, lr.missingValue(6), "BNM N1 through a member");
    }
}
