package net.cumba.datatable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.cumba.datatable.values.DataValueString;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * {@link ColumnCachedDataTable#setRowCount(long)} refuses once the table has handed out a held
 * column's {@code DIRECT} reader ({@code PLAN-datatable-api-for-engine-mq13} T2 review L1). That
 * reader checks rows against its column, not against the table; a row count set afterwards would
 * let it answer rows the boxed read refuses — the merged-table rule (no write after the read
 * capability is published, {@code PLAN-feature-merged-table-performance} P1b).
 */
class ColumnCachedDataTableRowCountTest
{

    private static DataTableMeta meta(String aName)
    {
        DataTableColumnMeta[] columns =
        {
                DataTableColumnMeta.builder().index(0).name("C").label("C")
                        .type(DataValueType.STRING).build()
        };
        return DataTableMeta.builder().name(aName).label(aName).columns(columns).build();
    }


    /** A column answering fixed values whose reader reports the given kind. */
    private static IDataTableColumn column(IColumnReader.Kind aKind, String... aValues)
    {
        return new AbstractDataTableColumn(0)
        {

            @Override
            public long getRowCount()
            {
                return aValues.length;
            }


            @Override
            public @Nullable Object getValue(long aRow)
            {
                return aValues[(int) aRow];
            }


            @Override
            public IDataValue getDataValue(long aRow)
            {
                return new DataValueString(aValues[(int) aRow]);
            }


            @Override
            public IColumnReader reader()
            {
                return new KindReader(ColumnReaders.column(this, DataValueType.STRING), aKind);
            }
        };
    }


    @Test
    void aRowCountSetBeforeAnyReader_bindsTheReadersToTheTable()
    {
        ColumnCachedDataTable t = new ColumnCachedDataTable(meta("T"),
                column(IColumnReader.Kind.DIRECT, "a", "b", "c"));
        t.setRowCount(2);
        IColumnReader r = t.reader(0);
        assertEquals(IColumnReader.Kind.SLOW, r.kind(), "a set row count is the table's bound");
        assertEquals(2, t.getRowCount());
        assertThrows(IndexOutOfBoundsException.class, () -> r.value(2));
        t.setRowCount(3);
        assertEquals(3, t.getRowCount(), "a SLOW reader reads through the table: no refusal");
    }


    @Test
    void aDirectReaderHandedOut_refusesALaterRowCount()
    {
        ColumnCachedDataTable t = new ColumnCachedDataTable(meta("T"),
                column(IColumnReader.Kind.DIRECT, "a", "b", "c"));
        IColumnReader direct = t.reader(0);
        assertEquals(IColumnReader.Kind.DIRECT, direct.kind());
        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> t.setRowCount(2));
        assertTrue(ex.getMessage().contains("DIRECT"), ex::getMessage);
        assertEquals(3, t.getRowCount(), "the refused row count is not applied");
        assertEquals("c", direct.stringValue(2));
        assertEquals("c", t.getDataValue(2, 0).getValue(),
                "the direct reader and the boxed read keep one row bound");
    }


    @Test
    void onlySlowReadersHandedOut_allowALaterRowCount()
    {
        ColumnCachedDataTable t = new ColumnCachedDataTable(meta("T"),
                column(IColumnReader.Kind.SLOW, "a", "b", "c"));
        assertEquals(IColumnReader.Kind.SLOW, t.reader(0).kind());
        t.setRowCount(1);
        assertEquals(1, t.getRowCount());
    }


    @Test
    void aSubclassNeverHandsOutADirectReader_soItsRowCountStaysSettable()
    {
        ColumnCachedDataTable sub = new ColumnCachedDataTable(meta("S"),
                column(IColumnReader.Kind.DIRECT, "a", "b"))
        {
            // a subclass may override the reads: it reads the boxing way
        };
        assertEquals(IColumnReader.Kind.SLOW, sub.reader(0).kind());
        sub.setRowCount(1);
        assertEquals(1, sub.getRowCount());
    }

    /** Delegates every read, reporting a chosen kind. */
    private static final class KindReader implements IColumnReader
    {

        private final IColumnReader delegate;

        private final Kind kind;

        KindReader(IColumnReader aDelegate, Kind aKind)
        {
            delegate = aDelegate;
            kind = aKind;
        }


        @Override
        public DataValueType type()
        {
            return delegate.type();
        }


        @Override
        public boolean isMissing(long aRow)
        {
            return delegate.isMissing(aRow);
        }


        @Override
        public MissingValue missingValue(long aRow)
        {
            return delegate.missingValue(aRow);
        }


        @Override
        public double doubleValue(long aRow)
        {
            return delegate.doubleValue(aRow);
        }


        @Override
        public long longValue(long aRow)
        {
            return delegate.longValue(aRow);
        }


        @Override
        public String stringValue(long aRow)
        {
            return delegate.stringValue(aRow);
        }


        @Override
        public IDataValue value(long aRow)
        {
            return delegate.value(aRow);
        }


        @Override
        public Kind kind()
        {
            return kind;
        }
    }
}
