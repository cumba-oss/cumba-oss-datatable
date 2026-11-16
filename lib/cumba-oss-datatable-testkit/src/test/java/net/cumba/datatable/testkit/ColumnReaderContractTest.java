package net.cumba.datatable.testkit;

// OSS-IDENTITY datatable-column-reader: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.cumba.datatable.AbstractDataTableColumn;
import net.cumba.datatable.ColumnReaders;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueDouble;
import net.cumba.datatable.values.DataValueMissing;
import net.cumba.datatable.values.DataValueString;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.GroupKeyPolicy;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * {@link ColumnReaderContract} holds over the boxing defaults ({@link IDataTable#reader(int)},
 * {@code IDataTableColumn.reader()}) of a {@link MockTable}, and goes red on the three readers it
 * exists to catch: an off-by-one, a {@code -0.0} fold and a sentinel answered for a missing cell.
 */
class ColumnReaderContractTest
{

    /** 2^53 + 1: no double holds it. */
    private static final long ABOVE_2_53 = (1L << 53) + 1L;

    private static IDataTable table()
    {
        return MockTable.of().col("S", "a", "", null, "b").colLong("L", 1L, ABOVE_2_53, null, -7L)
                .colDouble("D", -0.0, 2.5, null, Double.NaN)
                .colSasMissing("M", "1", ".A", "._", ".Z").build();
    }


    /** The boxing defaults satisfy the contract over every cell kind of every column type. */
    @Test
    void theBoxingDefaultsHoldTheContract()
    {
        IDataTable t = table();
        for (int c = 0; c < t.getColumnCount(); c++)
        {
            IColumnReader table = t.reader(c);
            assertEquals(IColumnReader.Kind.SLOW, table.kind());
            assertEquals(t.getMetaData().getColumn(c).getType(), table.type());
            ColumnReaderContract.checkTable(t, c);
            // the column default declares no type: OTHER, value(row) its only read
            IColumnReader column = ColumnReaders.column(t.getColumn(c));
            assertEquals(DataValueType.OTHER, column.type());
            int col = c;
            ColumnReaderContract.check(column, row -> t.getColumn(col).getDataValue(row),
                    t.getRowCount(), "column default " + c);
        }
    }


    /** The key projections of a SLOW reader are the boxed value's, by construction. */
    @Test
    void keyProjectionsOfTheBoxingReaderAreTheBoxedValues()
    {
        IDataTable t = table();
        for (int c = 0; c < t.getColumnCount(); c++)
        {
            IColumnReader r = t.reader(c);
            for (long row = 0; row < t.getRowCount(); row++)
            {
                IDataValue box = t.getDataValue(row, c);
                assertEquals(GroupKeyPolicy.KEEP_MISSING_KEYS.keyIdentity(box),
                        ColumnReaders.keyIdentity(r, row));
                assertEquals(GroupKeyPolicy.KEEP_MISSING_KEYS.textKeyIdentity(box),
                        ColumnReaders.textKeyIdentity(r, row));
            }
        }
    }


    /** Planted: the reader reads the NEXT row's cell. */
    @Test
    void control_anOffByOneRead_isRed()
    {
        IDataTable t = table();
        int s = t.getColumnIndex("S");
        IColumnReader good = t.reader(s);
        IColumnReader shifted = new Planted(good)
        {

            @Override
            public boolean isMissing(long aRow)
            {
                return good.isMissing(Math.min(aRow + 1, t.getRowCount() - 1));
            }
        };
        AssertionError red = assertThrows(AssertionError.class, () -> ColumnReaderContract
                .check(shifted, row -> t.getDataValue(row, s), t.getRowCount(), "planted"));
        assertTrue(red.getMessage().contains("isMissing"), red.getMessage());
    }

    /**
     * A column over literal cells — the boxes a loader may hand out but a {@link MockTable} does
     * not build ({@code -0.0}, every special missing).
     */
    private static class CellsColumn extends AbstractDataTableColumn
    {

        private final IDataValue[] cells;

        CellsColumn(IDataValue... aCells)
        {
            super(0);
            cells = aCells;
        }


        @Override
        public long getRowCount()
        {
            return cells.length;
        }


        @Override
        public Object getValue(long aRow)
        {
            return getDataValue(aRow).getValue();
        }


        @Override
        public IDataValue getDataValue(long aRow)
        {
            if (aRow < 0 || aRow >= cells.length)
            {
                throw new IndexOutOfBoundsException("row " + aRow);
            }
            return cells[(int) aRow];
        }
    }

    /** The contract holds over literal boxes of every special missing and a {@code -0.0}. */
    @Test
    void theBoxingReaderHoldsTheContract_overEverySpecialMissingAndNegativeZero()
    {
        MissingValue[] markers = MissingValue.values();
        IDataValue[] cells = new IDataValue[markers.length + 2];
        cells[0] = new DataValueDouble(-0.0);
        cells[1] = new DataValueDouble(0.0);
        int misZ = -1;
        for (int i = 0; i < markers.length; i++)
        {
            cells[2 + i] = new DataValueMissing(markers[i]);
            misZ = markers[i] == MissingValue.MIS_Z ? 2 + i : misZ;
        }
        CellsColumn col = new CellsColumn(cells);
        IColumnReader r = ColumnReaders.column(col, DataValueType.DOUBLE);
        ColumnReaderContract.check(r, col::getDataValue, col.getRowCount(), "cells");
        assertEquals(MissingValue.MIS_Z, r.missingValue(misZ));
        assertEquals(Long.toHexString(Double.doubleToRawLongBits(-0.0)),
                Long.toHexString(Double.doubleToRawLongBits(r.doubleValue(0))), "-0.0 is kept");
    }


    /** Planted: {@code -0.0} folded to {@code 0.0} — the key identity's rule, never the read's. */
    @Test
    void control_aNegativeZeroFold_isRed()
    {
        CellsColumn col = new CellsColumn(new DataValueDouble(1.0), new DataValueDouble(-0.0));
        IColumnReader good = ColumnReaders.column(col, DataValueType.DOUBLE);
        IColumnReader folding = new Planted(good)
        {

            @Override
            public double doubleValue(long aRow)
            {
                double v = good.doubleValue(aRow);
                return v == 0.0 ? 0.0 : v;
            }
        };
        AssertionError red = assertThrows(AssertionError.class, () -> ColumnReaderContract
                .check(folding, col::getDataValue, col.getRowCount(), "planted"));
        assertTrue(red.getMessage().contains("doubleValue"), red.getMessage());
    }


    /** Planted: a sentinel (NaN) answered for a missing cell instead of a refusal. */
    @Test
    void control_aSentinelForAMissingCell_isRed()
    {
        IDataTable t = table();
        int d = t.getColumnIndex("D");
        IColumnReader good = t.reader(d);
        IColumnReader sentinel = new Planted(good)
        {

            @Override
            public double doubleValue(long aRow)
            {
                return good.isMissing(aRow) ? Double.NaN : good.doubleValue(aRow);
            }
        };
        AssertionError red = assertThrows(AssertionError.class, () -> ColumnReaderContract
                .check(sentinel, row -> t.getDataValue(row, d), t.getRowCount(), "planted"));
        assertTrue(red.getMessage().contains("missing cell"), red.getMessage());
    }


    /** Planted: a missing cell answering the wrong marker. */
    @Test
    void control_aWrongMarker_isRed()
    {
        CellsColumn col = new CellsColumn(new DataValueDouble(1.0),
                new DataValueMissing(MissingValue.MIS_Z));
        IColumnReader good = ColumnReaders.column(col, DataValueType.DOUBLE);
        IColumnReader wrong = new Planted(good)
        {

            @Override
            public MissingValue missingValue(long aRow)
            {
                return good.missingValue(aRow) == MissingValue.MIS_Z ? MissingValue.MIS
                        : good.missingValue(aRow);
            }
        };
        AssertionError red = assertThrows(AssertionError.class, () -> ColumnReaderContract
                .check(wrong, col::getDataValue, col.getRowCount(), "planted"));
        assertTrue(red.getMessage().contains("missingValue"), red.getMessage());
    }


    /** The column check runs the column's own reader; a NaN-carried missing reads forNaN. */
    @Test
    void theColumnCheck_andANanCarriedMissing()
    {
        IDataTable t = table();
        for (int c = 0; c < t.getColumnCount(); c++)
        {
            ColumnReaderContract.checkColumn(t.getColumn(c));
        }
        CellsColumn nan = new CellsColumn(new DataValueDouble(Double.NaN),
                new DataValueDouble(1.0));
        IColumnReader r = ColumnReaders.column(nan, DataValueType.DOUBLE);
        ColumnReaderContract.check(r, nan::getDataValue, nan.getRowCount(), "nan");
        assertEquals(MissingValue.forNaN(Double.NaN), r.missingValue(0));
    }


    /** A box contradicting the declared type: the typed read must refuse, never answer. */
    @Test
    void aContradictingBox_mustBeRefused()
    {
        CellsColumn text = new CellsColumn(new DataValueString("1.5"), new DataValueDouble(2.0));
        IColumnReader refusing = ColumnReaders.column(text, DataValueType.DOUBLE);
        ColumnReaderContract.check(refusing, text::getDataValue, text.getRowCount(), "mixed");
        IColumnReader answering = new Planted(refusing)
        {

            @Override
            public double doubleValue(long aRow)
            {
                return aRow == 0 ? 1.5 : refusing.doubleValue(aRow);
            }
        };
        AssertionError red = assertThrows(AssertionError.class, () -> ColumnReaderContract
                .check(answering, text::getDataValue, text.getRowCount(), "planted"));
        assertTrue(red.getMessage().contains("box of another type"), red.getMessage());
    }


    /** Planted: value(row) answers another cell, and a typed long read answers another value. */
    @Test
    void control_aWrongValue_andAWrongLong_areRed()
    {
        IDataTable t = table();
        int l = t.getColumnIndex("L");
        IColumnReader good = t.reader(l);
        IColumnReader wrongValue = new Planted(good)
        {

            @Override
            public IDataValue value(long aRow)
            {
                return good.value(aRow == 0 ? 1 : aRow);
            }
        };
        AssertionError red = assertThrows(AssertionError.class, () -> ColumnReaderContract
                .check(wrongValue, row -> t.getDataValue(row, l), t.getRowCount(), "planted"));
        assertTrue(red.getMessage().contains("value(row)"), red.getMessage());
        IColumnReader wrongLong = new Planted(good)
        {

            @Override
            public long longValue(long aRow)
            {
                return good.longValue(aRow) + 1;
            }
        };
        red = assertThrows(AssertionError.class, () -> ColumnReaderContract.check(wrongLong,
                row -> t.getDataValue(row, l), t.getRowCount(), "planted"));
        assertTrue(red.getMessage().contains("typed read"), red.getMessage());
    }


    /**
     * Outside the source: a reader that does not refuse a row the box refuses is red; a source that
     * answers such a row is not compared there.
     */
    @Test
    void rowsOutsideTheSource()
    {
        CellsColumn col = new CellsColumn(new DataValueDouble(1.0));
        IColumnReader good = ColumnReaders.column(col, DataValueType.DOUBLE);
        IColumnReader lenient = new Planted(good)
        {

            @Override
            public boolean isMissing(long aRow)
            {
                return aRow < 0 || aRow >= col.getRowCount() || good.isMissing(aRow);
            }
        };
        AssertionError red = assertThrows(AssertionError.class, () -> ColumnReaderContract
                .check(lenient, col::getDataValue, col.getRowCount(), "planted"));
        assertTrue(red.getMessage().contains("IndexOutOfBoundsException"), red.getMessage());
        // a source that answers every row: only [0, rows) is compared
        ColumnReaderContract.check(good, row -> col.getDataValue(Math.floorMod(row, 1)), 1,
                "answering source");
    }


    /** Asserts the contract check of the planted reader goes red, naming {@code aFragment}. */
    private static void assertContractRed(IColumnReader aPlanted, IDataTable aTable, int aColumn,
            String aFragment)
    {
        AssertionError red = assertThrows(AssertionError.class,
                () -> ColumnReaderContract.check(aPlanted, row -> aTable.getDataValue(row, aColumn),
                        aTable.getRowCount(), "planted"));
        assertTrue(red.getMessage().contains(aFragment), red.getMessage());
    }


    /**
     * Planted: a typed read answering for a missing cell, per type; missingValue for a present one.
     */
    @Test
    void control_answersWhereTheContractRefuses_areRed()
    {
        IDataTable t = table();
        int l = t.getColumnIndex("L");
        int s = t.getColumnIndex("S");
        IColumnReader longs = t.reader(l);
        IColumnReader strings = t.reader(s);
        assertContractRed(new Planted(longs)
        {

            @Override
            public long longValue(long aRow)
            {
                return longs.isMissing(aRow) ? 0L : longs.longValue(aRow);
            }
        }, t, l, "longValue of a missing cell");
        assertContractRed(new Planted(strings)
        {

            @Override
            public String stringValue(long aRow)
            {
                return strings.isMissing(aRow) ? "" : strings.stringValue(aRow);
            }
        }, t, s, "stringValue of a missing cell");
        assertContractRed(new Planted(strings)
        {

            @Override
            public MissingValue missingValue(long aRow)
            {
                return strings.isMissing(aRow) ? strings.missingValue(aRow) : MissingValue.MIS;
            }
        }, t, s, "missingValue of a present cell");
        assertContractRed(new Planted(strings)
        {

            @Override
            public String stringValue(long aRow)
            {
                return strings.stringValue(aRow) + "x";
            }
        }, t, s, "typed read");
        assertContractRed(new Planted(strings)
        {

            @Override
            public double doubleValue(long aRow)
            {
                return 0.0;
            }
        }, t, s, "DOUBLE read on a STRING reader");
    }


    /** Planted: a reader lenient below the first row, then above the last, then in value(row). */
    @Test
    void control_eachSideOutsideTheSource_isChecked()
    {
        CellsColumn col = new CellsColumn(new DataValueDouble(1.0), new DataValueDouble(2.0));
        IColumnReader good = ColumnReaders.column(col, DataValueType.DOUBLE);
        for (long lenientRow : new long[]
        {
                -1, 2
        })
        {
            IColumnReader lenient = new Planted(good)
            {

                @Override
                public boolean isMissing(long aRow)
                {
                    return aRow == lenientRow || good.isMissing(aRow);
                }
            };
            AssertionError red = assertThrows(AssertionError.class, () -> ColumnReaderContract
                    .check(lenient, col::getDataValue, col.getRowCount(), "planted"));
            assertTrue(red.getMessage().contains("row " + lenientRow), red.getMessage());
        }
        IColumnReader lenientValue = new Planted(good)
        {

            @Override
            public IDataValue value(long aRow)
            {
                return aRow >= col.getRowCount() ? new DataValueDouble(0.0) : good.value(aRow);
            }
        };
        AssertionError red = assertThrows(AssertionError.class, () -> ColumnReaderContract
                .check(lenientValue, col::getDataValue, col.getRowCount(), "planted"));
        assertTrue(red.getMessage().contains("value"), red.getMessage());
    }


    /** The table and column entry points check the source's OWN reader: a planted one is red. */
    @Test
    void control_theEntryPointsCheckTheSourcesReader()
    {
        IDataTable base = table();
        int d = base.getColumnIndex("D");
        IDataTable planted = new IDataTable()
        {

            @Override
            public net.cumba.datatable.DataTableMeta getMetaData()
            {
                return base.getMetaData();
            }


            @Override
            public long getRowCount()
            {
                return base.getRowCount();
            }


            @Override
            public Object getValue(long aRow, int aColumn)
            {
                return base.getValue(aRow, aColumn);
            }


            @Override
            public IDataValue getDataValue(long aRow, int aColumn)
            {
                return base.getDataValue(aRow, aColumn);
            }


            @Override
            public IColumnReader reader(int aColumn)
            {
                IColumnReader good = base.reader(aColumn);
                return new Planted(good)
                {

                    @Override
                    public boolean isMissing(long aRow)
                    {
                        return !good.isMissing(aRow);
                    }
                };
            }
        };
        assertThrows(AssertionError.class, () -> ColumnReaderContract.checkTable(planted, d));
        CellsColumn col = new CellsColumn(new DataValueDouble(1.0))
        {

            @Override
            public IColumnReader reader()
            {
                return new Planted(ColumnReaders.column(this, DataValueType.DOUBLE))
                {

                    @Override
                    public boolean isMissing(long aRow)
                    {
                        return true;
                    }
                };
            }
        };
        assertThrows(AssertionError.class, () -> ColumnReaderContract.checkColumn(col));
    }

    /** A reader delegating every read to a good one, for a test to override one read. */
    private static class Planted implements IColumnReader
    {

        private final IColumnReader good;

        Planted(IColumnReader aGood)
        {
            good = aGood;
        }


        @Override
        public DataValueType type()
        {
            return good.type();
        }


        @Override
        public boolean isMissing(long aRow)
        {
            return good.isMissing(aRow);
        }


        @Override
        public MissingValue missingValue(long aRow)
        {
            return good.missingValue(aRow);
        }


        @Override
        public double doubleValue(long aRow)
        {
            return good.doubleValue(aRow);
        }


        @Override
        public long longValue(long aRow)
        {
            return good.longValue(aRow);
        }


        @Override
        public String stringValue(long aRow)
        {
            return good.stringValue(aRow);
        }


        @Override
        public IDataValue value(long aRow)
        {
            return good.value(aRow);
        }


        @Override
        public Kind kind()
        {
            return good.kind();
        }
    }

    /** Planted: a reader lenient outside the source in exactly one more read each, is red. */
    @Test
    void control_everyReadOutsideTheSource_isChecked()
    {
        CellsColumn col = new CellsColumn(new DataValueDouble(1.0));
        IColumnReader good = ColumnReaders.column(col, DataValueType.DOUBLE);
        long rows = col.getRowCount();
        List<IColumnReader> lenient = List.of(new Planted(good)
        {

            @Override
            public MissingValue missingValue(long aRow)
            {
                return aRow >= rows ? MissingValue.MIS : good.missingValue(aRow);
            }
        }, new Planted(good)
        {

            @Override
            public double doubleValue(long aRow)
            {
                return aRow >= rows ? 0.0 : good.doubleValue(aRow);
            }
        }, new Planted(good)
        {

            @Override
            public long longValue(long aRow)
            {
                return aRow >= rows ? 0L : good.longValue(aRow);
            }
        }, new Planted(good)
        {

            @Override
            public String stringValue(long aRow)
            {
                return aRow >= rows ? "" : good.stringValue(aRow);
            }
        });
        List<String> named = List.of("missingValue", "doubleValue", "longValue", "stringValue");
        for (int i = 0; i < lenient.size(); i++)
        {
            IColumnReader planted = lenient.get(i);
            AssertionError red = assertThrows(AssertionError.class, () -> ColumnReaderContract
                    .check(planted, col::getDataValue, col.getRowCount(), "planted"));
            assertTrue(red.getMessage().contains("row 1 outside the source: " + named.get(i)),
                    red.getMessage());
        }
    }


    /** Planted: a reader that says a present cell is missing is named with what it said. */
    @Test
    void control_aWrongMissingFlag_isNamed()
    {
        CellsColumn col = new CellsColumn(new DataValueDouble(1.0));
        IColumnReader good = ColumnReaders.column(col, DataValueType.DOUBLE);
        IColumnReader planted = new Planted(good)
        {

            @Override
            public boolean isMissing(long aRow)
            {
                return true;
            }
        };
        AssertionError red = assertThrows(AssertionError.class, () -> ColumnReaderContract
                .check(planted, col::getDataValue, col.getRowCount(), "planted"));
        assertTrue(red.getMessage().endsWith("isMissing is true"), red.getMessage());
    }


    /** A source that answers rows outside its count is not compared there, however the reader. */
    @Test
    void aReaderAnsweringLikeAnAnsweringSourceOutsideIsNotRed()
    {
        CellsColumn col = new CellsColumn(new DataValueDouble(1.0));
        IColumnReader good = ColumnReaders.column(col, DataValueType.DOUBLE);
        IColumnReader answering = new Planted(good)
        {

            @Override
            public boolean isMissing(long aRow)
            {
                return good.isMissing(Math.floorMod(aRow, 1));
            }


            @Override
            public IDataValue value(long aRow)
            {
                return good.value(Math.floorMod(aRow, 1));
            }
        };
        ColumnReaderContract.check(answering, row -> col.getDataValue(Math.floorMod(row, 1)), 1,
                "answering source and reader");
    }
}
