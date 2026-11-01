package net.cumba.datatable;

// OSS-IDENTITY datatable-column-reader: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import net.cumba.datatable.merge.RelrecLinks;
import net.cumba.datatable.values.DataValueBoolean;
import net.cumba.datatable.values.DataValueDouble;
import net.cumba.datatable.values.DataValueLong;
import net.cumba.datatable.values.DataValueMissing;
import net.cumba.datatable.values.DataValueString;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.GroupKeyPolicy;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The contract module's own readers ({@code PLAN-feature-merged-table-performance} P1b): the boxing
 * readers of {@link ColumnReaders} and the {@code reader} defaults answer exactly the boxed value,
 * refuse every read the contract refuses, and the key projections — and the RELREC reads through
 * readers — equal the boxed projections on a {@code SLOW} reader and on a reader that reports
 * another kind.
 */
class ColumnReadersTest
{

    private static final GroupKeyPolicy KEEP = GroupKeyPolicy.KEEP_MISSING_KEYS;

    /** 2^53 + 1: no double holds it. */
    private static final long ABOVE_2_53 = (1L << 53) + 1L;

    /** A table over literal boxes, one column per given type. */
    private static final class CellTable implements IDataTable
    {

        private final DataTableMeta meta;

        private final IDataValue[][] columns;

        CellTable(DataValueType[] aTypes, IDataValue[]... aColumns)
        {
            DataTableColumnMeta[] metas = new DataTableColumnMeta[aTypes.length];
            for (int c = 0; c < aTypes.length; c++)
            {
                metas[c] = DataTableColumnMeta.builder().index(c).name("C" + c).type(aTypes[c])
                        .build();
            }
            columns = aColumns;
            meta = DataTableMeta.builder().name("T").columns(metas).rowCount(aColumns[0].length)
                    .totalRowCount(aColumns[0].length).build();
        }


        @Override
        public DataTableMeta getMetaData()
        {
            return meta;
        }


        @Override
        public long getRowCount()
        {
            return columns[0].length;
        }


        @Override
        public @Nullable Object getValue(long aRow, int aColumn)
        {
            return getDataValue(aRow, aColumn).getValue();
        }


        @Override
        public IDataValue getDataValue(long aRow, int aColumn)
        {
            if (aRow < 0 || aRow >= getRowCount())
            {
                throw new IndexOutOfBoundsException("row " + aRow);
            }
            return columns[aColumn][(int) aRow];
        }
    }


    /** A reader answering a boxing reader's reads but reporting another kind. */
    private record AsKind(IColumnReader boxed, IColumnReader.Kind kind) implements IColumnReader
    {

        @Override
        public DataValueType type()
        {
            return boxed.type();
        }


        @Override
        public boolean isMissing(long aRow)
        {
            return boxed.isMissing(aRow);
        }


        @Override
        public MissingValue missingValue(long aRow)
        {
            return boxed.missingValue(aRow);
        }


        @Override
        public double doubleValue(long aRow)
        {
            return boxed.doubleValue(aRow);
        }


        @Override
        public long longValue(long aRow)
        {
            return boxed.longValue(aRow);
        }


        @Override
        public String stringValue(long aRow)
        {
            return boxed.stringValue(aRow);
        }


        @Override
        public IDataValue value(long aRow)
        {
            return boxed.value(aRow);
        }
    }

    private static final double UNRECOGNISED_NAN = Double.longBitsToDouble(0x7FF8_0000_0000_0123L);

    /** STRING, DOUBLE, LONG, BOOLEAN, and a DOUBLE column whose box contradicts its type. */
    private static CellTable table()
    {
        return new CellTable(new DataValueType[]
        {
                DataValueType.STRING, DataValueType.DOUBLE, DataValueType.LONG,
                DataValueType.BOOLEAN, DataValueType.DOUBLE
        }, new IDataValue[]
        {
                new DataValueString("a"), new DataValueString(""),
                new DataValueMissing(MissingValue.MIS_A), new DataValueString("1234567890123"),
                new DataValueMissing(MissingValue.MIS)
        }, new IDataValue[]
        {
                new DataValueDouble(-0.0), new DataValueDouble(4.9999999999994),
                new DataValueMissing(MissingValue.MIS_Z), new DataValueDouble(UNRECOGNISED_NAN),
                new DataValueDouble(2.5)
        }, new IDataValue[]
        {
                new DataValueLong(7L), new DataValueLong(ABOVE_2_53), new DataValueLong(-3L),
                new DataValueMissing(MissingValue.MIS__), new DataValueLong(1234567890123L)
        }, new IDataValue[]
        {
                new DataValueBoolean(true), new DataValueBoolean(false),
                new DataValueMissing(MissingValue.MIS), new DataValueBoolean(true),
                new DataValueBoolean(false)
        }, new IDataValue[]
        {
                new DataValueString("1.5"), new DataValueDouble(1.0),
                new DataValueMissing(MissingValue.MIS_B), new DataValueString("x"),
                new DataValueDouble(-1.0)
        });
    }


    /** Every read of the table's boxing reader, against the box. */
    @Test
    void theTableReaderAnswersTheBox_andRefusesWhatTheContractRefuses()
    {
        CellTable t = table();
        for (int c = 0; c < t.getColumnCount(); c++)
        {
            IColumnReader r = t.reader(c);
            assertEquals(IColumnReader.Kind.SLOW, r.kind());
            assertEquals(t.getMetaData().getColumn(c).getType(), r.type());
            for (long row = 0; row < t.getRowCount(); row++)
            {
                IDataValue box = t.getDataValue(row, c);
                long at = row;
                assertSame(box, r.value(row));
                assertEquals(box.isMissingOrInvalid(), r.isMissing(row));
                Object raw = box.getValue();
                if (box.isMissingOrInvalid())
                {
                    MissingValue expected = raw instanceof MissingValue mv ? mv
                            : MissingValue.forNaN(box.getValueAsDouble());
                    assertSame(expected, r.missingValue(row));
                    assertThrows(IllegalStateException.class, () -> r.doubleValue(at));
                    assertThrows(IllegalStateException.class, () -> r.longValue(at));
                    assertThrows(IllegalStateException.class, () -> r.stringValue(at));
                    continue;
                }
                assertThrows(IllegalStateException.class, () -> r.missingValue(at));
                switch (r.type())
                {
                case DOUBLE ->
                {
                    if (raw instanceof Double d)
                    {
                        assertEquals(Double.doubleToRawLongBits(d),
                                Double.doubleToRawLongBits(r.doubleValue(row)));
                    }
                    else
                    {
                        assertThrows(IllegalStateException.class, () -> r.doubleValue(at));
                    }
                    assertThrows(IllegalStateException.class, () -> r.longValue(at));
                }
                case LONG ->
                {
                    assertEquals(raw, r.longValue(row));
                    assertThrows(IllegalStateException.class, () -> r.doubleValue(at));
                }
                case STRING ->
                {
                    assertEquals(raw, r.stringValue(row));
                    assertThrows(IllegalStateException.class, () -> r.doubleValue(at));
                }
                default ->
                {
                    assertThrows(IllegalStateException.class, () -> r.doubleValue(at));
                    assertThrows(IllegalStateException.class, () -> r.longValue(at));
                    assertThrows(IllegalStateException.class, () -> r.stringValue(at));
                }
                }
            }
            assertThrows(IndexOutOfBoundsException.class, () -> r.isMissing(5));
        }
        assertThrows(IndexOutOfBoundsException.class, () -> t.reader(9),
                "a column outside the metadata throws when the reader is built");
        assertEquals("-0.0", Double.toString(t.reader(1).doubleValue(0)), "-0.0 is kept");
        assertEquals(ABOVE_2_53, t.reader(2).longValue(1), "a long beyond 2^53 is exact");
    }


    /**
     * The column defaults: a column that declares no type reads OTHER (no typed read); the
     * table-backed column answers its table's reader, typed by the metadata.
     */
    @Test
    void theColumnDefaults()
    {
        CellTable t = table();
        IDataTableColumn backed = t.getColumn(2);
        IColumnReader viaTable = backed.reader();
        assertEquals(IColumnReader.Kind.SLOW, viaTable.kind());
        assertEquals(DataValueType.LONG, viaTable.type(), "the table's reader, typed by metadata");
        assertEquals(7L, viaTable.longValue(0));

        IDataTableColumn untyped = new AbstractDataTableColumn(0)
        {

            @Override
            public long getRowCount()
            {
                return 1;
            }


            @Override
            public @Nullable Object getValue(long aRow)
            {
                return getDataValue(aRow).getValue();
            }


            @Override
            public IDataValue getDataValue(long aRow)
            {
                return new DataValueDouble(1.5);
            }
        };
        IColumnReader r = untyped.reader();
        assertEquals(DataValueType.OTHER, r.type());
        assertEquals(IColumnReader.Kind.SLOW, r.kind());
        assertEquals(1.5, r.value(0).getValue());
        assertThrows(IllegalStateException.class, () -> r.doubleValue(0));
        IColumnReader typed = ColumnReaders.column(untyped, DataValueType.DOUBLE);
        assertEquals(1.5, typed.doubleValue(0));
        assertFalse(typed.isMissing(0));
    }


    /**
     * The key projections equal the boxed projections on the SLOW reader and on a reader that
     * reports another kind (the primitive path: -0.0 folded, a number's cleaned text, a LONG beyond
     * 2^53 and a type without a typed read through the box, a contradicting box through the box).
     */
    @Test
    void theKeyProjectionsAreTheBoxedProjections()
    {
        CellTable t = table();
        for (int c = 0; c < t.getColumnCount(); c++)
        {
            IColumnReader slow = t.reader(c);
            for (IColumnReader r : new IColumnReader[]
            {
                    slow, new AsKind(slow, IColumnReader.Kind.DIRECT),
                    new AsKind(slow, IColumnReader.Kind.UNION)
            })
            {
                for (long row = 0; row < t.getRowCount(); row++)
                {
                    IDataValue box = t.getDataValue(row, c);
                    String where = r.kind() + " column " + c + " row " + row;
                    assertEquals(KEEP.keyIdentity(box), ColumnReaders.keyIdentity(r, row), where);
                    assertEquals(KEEP.textKeyIdentity(box), ColumnReaders.textKeyIdentity(r, row),
                            where);
                }
            }
        }
        IColumnReader direct = new AsKind(t.reader(1), IColumnReader.Kind.DIRECT);
        assertEquals(0.0, ColumnReaders.keyIdentity(direct, 0), "-0.0 keys as 0.0");
        assertEquals("5", ColumnReaders.textKeyIdentity(direct, 1), "the cleaned text");
        IColumnReader longs = new AsKind(t.reader(2), IColumnReader.Kind.DIRECT);
        assertEquals(ABOVE_2_53, ColumnReaders.keyIdentity(longs, 1), "the exact Long");
        assertEquals(Long.toString(ABOVE_2_53), ColumnReaders.textKeyIdentity(longs, 1));
        assertEquals("1234567890123", ColumnReaders.textKeyIdentity(longs, 4));
    }


    /** The RELREC reads through readers equal the boxed forms; an absent column reads absent. */
    @Test
    void theRelrecReadsThroughReadersAreTheBoxedReads()
    {
        CellTable t = table();
        for (int c = 0; c < t.getColumnCount(); c++)
        {
            for (IColumnReader r : new IColumnReader[]
            {
                    RelrecLinks.reader(t, c), new AsKind(t.reader(c), IColumnReader.Kind.DIRECT)
            })
            {
                for (long row = 0; row < t.getRowCount(); row++)
                {
                    String where = r.kind() + " column " + c + " row " + row;
                    assertEquals(RelrecLinks.cell(t, c, row), RelrecLinks.cell(r, row), where);
                    assertEquals(RelrecLinks.keyCell(t, c, row), RelrecLinks.keyCell(r, row),
                            where);
                }
            }
        }
        assertNull(RelrecLinks.reader(t, -1));
        assertNull(RelrecLinks.cell(null, 0));
        assertEquals("", RelrecLinks.keyCell(null, 0));
        assertNotNull(RelrecLinks.reader(t, 0));
        assertNull(RelrecLinks.cell(RelrecLinks.reader(t, 0), 2), "a missing cell has no text");
        assertEquals("", RelrecLinks.cell(RelrecLinks.reader(t, 0), 1), "\"\" is present text");
    }
}
