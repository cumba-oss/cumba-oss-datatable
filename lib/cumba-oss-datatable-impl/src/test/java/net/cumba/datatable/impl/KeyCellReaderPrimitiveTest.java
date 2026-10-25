package net.cumba.datatable.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.databuffer.DataBufferDouble;
import net.cumba.datatable.impl.databuffer.DataBufferInt;
import net.cumba.datatable.impl.databuffer.DataBufferLong;
import net.cumba.datatable.impl.databuffer.DataBufferObject;
import net.cumba.datatable.impl.databuffer.IDataBuffer;
import net.cumba.datatable.impl.merge.KeyCellReader;
import net.cumba.datatable.impl.view.UnionDataTable;
import net.cumba.datatable.impl.view.ViewDataTable;
import net.cumba.datatable.values.DataValueLong;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.GroupKeyPolicy;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The primitive key read of {@link KeyCellReader} — {@code type}, {@code isMissing},
 * {@code getMissingValue}, {@code getDouble}, {@code getLong}, {@code getString}
 * (PLAN-corej-memory-footprint §2.5 "Primitive key read", MO6 (b)) — against its contract, in THIS
 * twin, over every buffer class {@link CachedDataTableColumn}'s fast arm knows.
 *
 * <p>
 * The oracle is the one the interface states: for every row, {@code isMissing} is true exactly when
 * {@code KEEP_MISSING_KEYS.keyIdentity(getDataValue(row))} is a {@link MissingValue}, and then
 * {@code getMissingValue} is that constant; otherwise, by the declared type,
 * {@code numberKeyIdentity(getDouble)}, the identity of {@code new DataValueLong(getLong)} or
 * {@code getString} is that identity. Every cell is checked on the FAST reader
 * ({@link KeyCellReader.Direct}) and on the SLOW one ({@link KeyCellReader.Slow}, over a view of
 * the same table), and against {@code read}. The NaN rows hold the ruled answer, not any buffer's
 * old one: a bare NaN is {@code MIS}, a payload that encodes no marker {@code MIS_UNKNOWN} (ruling
 * BNM N1), on every buffer that can hold a NaN.
 * </p>
 *
 * <p>
 * ⚑ It lives in package {@code impl}, not beside {@code KeyCellReaderTest} in {@code impl/merge}:
 * that directory is byte-identical across the twins ({@code check_oss_identity.py}
 * {@code datatable-merge}), and this test names this twin's buffer classes. Its buffer population
 * is asserted EQUAL to {@code FAST_OBJECT_BUFFERS} ∪ {@code FAST_NUMERIC_BUFFERS}, so a new fast
 * buffer class cannot go untested.
 * </p>
 */
class KeyCellReaderPrimitiveTest
{

    private static final GroupKeyPolicy KEEP = GroupKeyPolicy.KEEP_MISSING_KEYS;

    /** Neither bare nor a marker's payload: the N1 case (MIS_UNKNOWN). */
    static final double UNRECOGNISED = Double.longBitsToDouble(0x7FF8_0000_0000_0123L);

    /** The NaN x86 arithmetic produces: bare, with the sign bit. */
    static final double NEGATIVE_BARE = Double.longBitsToDouble(0xFFF8_0000_0000_0000L);

    private static final long ABOVE_2_53 = (1L << 53) + 1L;

    /** The buffer classes outside the fast sets that the grid covers on purpose (fall-back arm). */
    private static final Set<String> SLOW_LABELS = Set.of("unanalysed subclass");

    /** The fast population of this twin, written out: a change to the sets must change it. */
    private static final Set<Class<?>> FAST_POPULATION = Set.of(DataBufferObject.class,
            DataBufferDouble.class, DataBufferLong.class, DataBufferInt.class);

    /** The buffers that can hold a NaN: each must carry the unrecognised payload. */
    private static final Set<Class<?>> NAN_CAPABLE = Set.of(DataBufferDouble.class,
            DataBufferObject.class);

    private record Case(String label, CachedDataTableColumn column)
    {
    }

    // ---- construction ------------------------------------------------------------------------

    private static CachedDataTableColumn column(DataValueType aType, @Nullable Object... aValues)
    {
        CachedDataTableColumn col = new CachedDataTableColumn(0, aType);
        for (Object v : aValues)
        {
            col.addElement(v);
        }
        col.complete();
        return col;
    }


    private static CachedDataTableColumn inject(DataValueType aType, IDataBuffer aBuffer)
    {
        CachedDataTableColumn col = new CachedDataTableColumn(0, aType);
        col.dataBuffer = aBuffer;
        col.setTableRowCount(aBuffer.size());
        return col;
    }


    private static IDataBuffer filled(IDataBuffer aBuffer, @Nullable Object... aValues)
    {
        for (int i = 0; i < aValues.length; i++)
        {
            aBuffer.setValue(i, aValues[i]);
        }
        return aBuffer;
    }


    private static Object[] concat(Object[] aFirst, @Nullable Object... aSecond)
    {
        Object[] out = Arrays.copyOf(aFirst, aFirst.length + aSecond.length);
        System.arraycopy(aSecond, 0, out, aFirst.length, aSecond.length);
        return out;
    }


    private static Object[] repeat(int aTimes, Object... aValues)
    {
        List<Object> out = new ArrayList<>();
        for (int i = 0; i < aTimes; i++)
        {
            out.addAll(Arrays.asList(aValues));
        }
        return out.toArray();
    }


    private static Object[] everyMissingValue()
    {
        return MissingValue.values();
    }


    private static Object[] uniqueDoubles(double aStart, double aStep, int aCount)
    {
        Object[] out = new Object[aCount];
        for (int i = 0; i < aCount; i++)
        {
            out[i] = aStart + aStep * i;
        }
        return out;
    }


    static IDataTable table(CachedDataTableColumn aColumn, String aName)
    {
        DataTableColumnMeta meta = DataTableColumnMeta.builder().index(0).name(aName).label(aName)
                .type(aColumn.getType()).build();
        long rows = aColumn.getRowCount();
        DataTableMeta tm = DataTableMeta.builder().name("T").label("T")
                .columns(new DataTableColumnMeta[]
                {
                        meta
                }).rowCount(rows).totalRowCount(rows).build();
        return new ColumnCachedDataTable(tm, new CachedDataTableColumn[]
        {
                aColumn
        });
    }


    /**
     * Every declared type crossed with every buffer class it can sit on, with awkward rows. This
     * twin's factory picks the buffer by declared type alone (STRING and OTHER: DataBufferObject,
     * LONG: DataBufferLong, DOUBLE: DataBufferDouble, BOOLEAN: DataBufferInt) and never compresses,
     * so the other pairings are injected.
     */
    private static List<Case> grid()
    {
        List<Case> g = new ArrayList<>();
        Object[] nans =
        {
                Double.NaN, NEGATIVE_BARE, UNRECOGNISED, MissingValue.MIS_B.asDouble()
        };

        // ---- STRING ---------------------------------------------------------------------------
        Object[] awkward = concat(concat(new Object[]
        {
                "", " ", ".", null, 1.5, 42L, -0.0
        }, nans), everyMissingValue());
        g.add(new Case("STRING few-distinct",
                column(DataValueType.STRING, concat(repeat(40, "A", "B"), awkward))));
        g.add(new Case("STRING single", column(DataValueType.STRING, "only", "only", "only")));
        g.add(new Case("STRING single empty", column(DataValueType.STRING, "", "")));
        g.add(new Case("STRING single number (a non-String raw value)",
                column(DataValueType.STRING, 7.5, 7.5)));
        CachedDataTableColumn shortString = column(DataValueType.STRING,
                concat(repeat(4, "A", "B"), "", MissingValue.MIS));
        shortString.setTableRowCount(shortString.getDataBuffer().size() + 3L);
        g.add(new Case("STRING short buffer", shortString));
        g.add(new Case("STRING on DataBufferLong",
                inject(DataValueType.STRING, filled(new DataBufferLong(), 1L, null, 3L))));
        g.add(new Case("STRING on DataBufferDouble", inject(DataValueType.STRING,
                filled(new DataBufferDouble(), 1.5, MissingValue.MIS, UNRECOGNISED))));

        // ---- LONG -----------------------------------------------------------------------------
        // DataBufferLong refuses a fractional, infinite or NaN number, so those only reach a LONG
        // column on an injected object buffer below.
        Object[] awkwardLong = concat(new Object[]
        {
                Long.MAX_VALUE, Long.MIN_VALUE + 1, ABOVE_2_53, -ABOVE_2_53, 0L, 3.0, -0.0, 0.0,
                null
        }, everyMissingValue());
        g.add(new Case("LONG few-distinct",
                column(DataValueType.LONG, concat(repeat(25, 1L, 2L), awkwardLong))));
        g.add(new Case("LONG single above 2^53",
                column(DataValueType.LONG, ABOVE_2_53, ABOVE_2_53)));
        g.add(new Case("LONG sentinel and special missings",
                column(DataValueType.LONG, Long.MIN_VALUE, null, MissingValue.MIS,
                        MissingValue.MIS_A, MissingValue.MIS_ERROR, Long.MIN_VALUE, 2L)));
        CachedDataTableColumn shortLong = column(DataValueType.LONG, repeat(4, 1L, 2L));
        shortLong.setTableRowCount(shortLong.getDataBuffer().size() + 3L);
        g.add(new Case("LONG short buffer", shortLong));
        g.add(new Case("LONG on DataBufferObject (NaN in a LONG column)",
                inject(DataValueType.LONG,
                        filled(new DataBufferObject(), 7L, 2.5, -0.0, Double.POSITIVE_INFINITY,
                                UNRECOGNISED, Double.NaN, NEGATIVE_BARE, null, MissingValue.MIS_K,
                                "", "12", Long.MAX_VALUE, Long.MIN_VALUE, ABOVE_2_53))));
        g.add(new Case("LONG on DataBufferInt",
                inject(DataValueType.LONG,
                        filled(new DataBufferInt(), 0L, -1L, (long) Integer.MAX_VALUE,
                                Integer.MIN_VALUE + 1L, (long) Integer.MIN_VALUE, null,
                                MissingValue.MIS_H, 4.0))));
        g.add(new Case("LONG on DataBufferDouble (NaN in a LONG column)",
                inject(DataValueType.LONG,
                        filled(new DataBufferDouble(), 3.0, 3.5, -0.0, UNRECOGNISED, Double.NaN,
                                MissingValue.MIS_E, Double.POSITIVE_INFINITY,
                                (double) ABOVE_2_53))));

        // ---- DOUBLE ---------------------------------------------------------------------------
        // DataBufferDouble refuses null and a long it cannot hold exactly.
        Object[] awkwardDouble = concat(concat(new Object[]
        {
                -0.0, 0.0, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 1e300,
                (double) ABOVE_2_53, Long.MAX_VALUE, 7L
        }, nans), everyMissingValue());
        g.add(new Case("DOUBLE few-distinct",
                column(DataValueType.DOUBLE, concat(repeat(40, 1.5, 2.5), awkwardDouble))));
        g.add(new Case("DOUBLE all-unique",
                column(DataValueType.DOUBLE, concat(uniqueDoubles(0.1, 0.1, 8), awkwardDouble))));
        g.add(new Case("DOUBLE single negative zero", column(DataValueType.DOUBLE, -0.0, -0.0)));
        g.add(new Case("DOUBLE single unrecognised NaN",
                column(DataValueType.DOUBLE, UNRECOGNISED, UNRECOGNISED)));
        CachedDataTableColumn shortDouble = column(DataValueType.DOUBLE, repeat(4, 1.5, 2.5));
        shortDouble.setTableRowCount(shortDouble.getDataBuffer().size() + 3L);
        g.add(new Case("DOUBLE short buffer", shortDouble));
        // the integer-sentinel arm: a present MIN_VALUE and the missing sentinel side by side
        g.add(new Case("DOUBLE on DataBufferLong (integer sentinel)",
                inject(DataValueType.DOUBLE, filled(new DataBufferLong(), 0L, -1L, Long.MAX_VALUE,
                        Long.MIN_VALUE, ABOVE_2_53, null, MissingValue.MIS_T))));
        g.add(new Case("DOUBLE on DataBufferInt (integer sentinel)",
                inject(DataValueType.DOUBLE, filled(new DataBufferInt(), 0L, 17L, -5L,
                        (long) Integer.MIN_VALUE, null, MissingValue.MIS_U))));
        g.add(new Case("DOUBLE on DataBufferObject",
                inject(DataValueType.DOUBLE,
                        filled(new DataBufferObject(), 1.5, 2L, "x", "", null, MissingValue.MIS_Q,
                                UNRECOGNISED, Double.NaN, NEGATIVE_BARE, -0.0,
                                Double.NEGATIVE_INFINITY, ABOVE_2_53))));
        g.add(new Case("DOUBLE on an unanalysed subclass",
                inject(DataValueType.DOUBLE, filled(new DataBufferObject()
                {
                    // exact-class dispatch must NOT treat it as handled
                }, 1.5, UNRECOGNISED, MissingValue.MIS_C))));
        g.add(new Case("LONG on an unanalysed subclass",
                inject(DataValueType.LONG, filled(new DataBufferObject()
                {
                    // the typed reads' fall-back answers a present long
                }, 4L, ABOVE_2_53, UNRECOGNISED, MissingValue.MIS_C))));
        g.add(new Case("STRING on an unanalysed subclass",
                inject(DataValueType.STRING, filled(new DataBufferObject()
                {
                    // the typed reads' fall-back answers a present string
                }, "s", "", null, MissingValue.MIS_C))));

        // ---- other declared types: isMissing / getMissingValue only -----------------------------
        g.add(new Case("OTHER few-distinct",
                column(DataValueType.OTHER, concat(repeat(10, Locale.ENGLISH, "text", 4.5, 3L), "",
                        null, MissingValue.MIS, UNRECOGNISED, -0.0))));
        g.add(new Case("BOOLEAN few-distinct",
                column(DataValueType.BOOLEAN, concat(repeat(10, true, false), MissingValue.MIS))));
        return g;
    }

    // ---- the oracle
    // ------------------------------------------------------------------------------


    /**
     * Checks one reader against the identity of one cell: the contract of the interface.
     *
     * @return whether the cell was missing
     */
    private static boolean checkCell(KeyCellReader aReader, DataValueType aType, long aRow,
            Object aIdentity, @Nullable Object aRawString, String aWhere)
    {
        assertEquals(aType, aReader.type(), aWhere + ": type()");
        assertEquals(aIdentity, aReader.read(aRow), aWhere + ": read");
        boolean missing = aIdentity instanceof MissingValue;
        assertEquals(missing, aReader.isMissing(aRow), aWhere + ": isMissing");
        if (missing)
        {
            assertSame(aIdentity, aReader.getMissingValue(aRow), aWhere + ": getMissingValue");
            return true;
        }
        assertThrows(IllegalStateException.class, () -> aReader.getMissingValue(aRow),
                aWhere + ": getMissingValue on a present cell");
        switch (aType)
        {
        case DOUBLE ->
        {
            if (aIdentity instanceof Double)
            {
                Object fromPrimitive = GroupKeyPolicy.numberKeyIdentity(aReader.getDouble(aRow));
                assertEquals(aIdentity, fromPrimitive, aWhere + ": getDouble");
            }
            else
            {
                assertThrows(IllegalStateException.class, () -> aReader.getDouble(aRow),
                        aWhere + ": a DOUBLE cell keyed " + aIdentity);
            }
            assertThrows(IllegalStateException.class, () -> aReader.getLong(aRow), aWhere);
            assertThrows(IllegalStateException.class, () -> aReader.getString(aRow), aWhere);
        }
        case LONG ->
        {
            if (aIdentity instanceof Long || aIdentity instanceof Double)
            {
                Object fromPrimitive = KEEP.keyIdentity(new DataValueLong(aReader.getLong(aRow)));
                assertEquals(aIdentity, fromPrimitive, aWhere + ": getLong");
                assertEquals(aIdentity.getClass(), fromPrimitive.getClass(), aWhere + ": getLong");
            }
            else
            {
                assertThrows(IllegalStateException.class, () -> aReader.getLong(aRow),
                        aWhere + ": a LONG cell keyed " + aIdentity);
            }
            assertThrows(IllegalStateException.class, () -> aReader.getDouble(aRow), aWhere);
            assertThrows(IllegalStateException.class, () -> aReader.getString(aRow), aWhere);
        }
        case STRING ->
        {
            if (aIdentity instanceof String)
            {
                String s = aReader.getString(aRow);
                assertEquals(aIdentity, s, aWhere + ": getString");
                if (aRawString != null)
                {
                    assertSame(aRawString, s, aWhere + ": getString is the buffer's own instance");
                }
            }
            else
            {
                assertThrows(IllegalStateException.class, () -> aReader.getString(aRow),
                        aWhere + ": a STRING cell keyed " + aIdentity);
            }
            assertThrows(IllegalStateException.class, () -> aReader.getDouble(aRow), aWhere);
            assertThrows(IllegalStateException.class, () -> aReader.getLong(aRow), aWhere);
        }
        default ->
        {
            assertThrows(IllegalStateException.class, () -> aReader.getDouble(aRow), aWhere);
            assertThrows(IllegalStateException.class, () -> aReader.getLong(aRow), aWhere);
            assertThrows(IllegalStateException.class, () -> aReader.getString(aRow), aWhere);
        }
        }
        return false;
    }


    /** Every row of the case, plus invalid ones, through the fast and the slow reader. */
    private static void checkCase(Case aCase, Set<Class<?>> aSeen, List<String> aMisUnknownSeen)
    {
        CachedDataTableColumn col = aCase.column();
        IDataTable table = table(col, "K");
        KeyCellReader fast = KeyCellReader.of(table, 0);
        assertInstanceOf(KeyCellReader.Direct.class, fast, aCase.label());
        IDataTable view = new ViewDataTable(table, null, null);
        KeyCellReader slow = KeyCellReader.of(view, 0);
        assertInstanceOf(KeyCellReader.Slow.class, slow, aCase.label());
        IDataBuffer buffer = col.getDataBuffer();
        aSeen.add(buffer.getClass());
        boolean fastBuffer = CachedDataTableColumn.FAST_OBJECT_BUFFERS.contains(buffer.getClass())
                || CachedDataTableColumn.FAST_NUMERIC_BUFFERS.contains(buffer.getClass());
        DataValueType type = col.getType();
        long rows = col.getRowCount();
        assertTrue(rows > 0, aCase.label());
        for (long r = 0; r < rows; r++)
        {
            String where = aCase.label() + " [" + buffer.getClass().getSimpleName() + "] row " + r;
            Object identity = KEEP.keyIdentity(col.getDataValue(r));
            // the fast arm hands out the buffer's own String instance
            Object raw = fastBuffer && r < buffer.size()
                    && buffer.getValue((int) r) instanceof String s ? s : null;
            checkCell(fast, type, r, identity, raw, where + " (fast)");
            Object viewIdentity = KEEP.keyIdentity(view.getColumn(0).getDataValue(r));
            assertEquals(identity, viewIdentity, where + ": the view reads the same cell");
            checkCell(slow, type, r, viewIdentity, null, where + " (slow)");
            if (identity == MissingValue.MIS_UNKNOWN)
            {
                aMisUnknownSeen.add(buffer.getClass().getSimpleName() + "x" + type);
            }
        }
        for (long r : new long[]
        {
                rows, rows + 7, -1L
        })
        {
            // a bad row throws exactly as getDataValue does, message included
            IndexOutOfBoundsException expected = assertThrows(IndexOutOfBoundsException.class,
                    () -> col.getDataValue(r), aCase.label());
            IndexOutOfBoundsException actual = assertThrows(IndexOutOfBoundsException.class,
                    () -> fast.isMissing(r), aCase.label() + " row " + r);
            assertEquals(expected.getMessage(), actual.getMessage(), aCase.label());
            assertThrows(IndexOutOfBoundsException.class, () -> fast.getMissingValue(r));
            RuntimeException viewExpected = assertThrows(RuntimeException.class,
                    () -> view.getColumn(0).getDataValue(r), aCase.label());
            RuntimeException viewActual = assertThrows(RuntimeException.class,
                    () -> slow.isMissing(r), aCase.label() + " slow row " + r);
            assertEquals(viewExpected.getClass(), viewActual.getClass(), aCase.label());
        }
    }

    // ---- the tests
    // -------------------------------------------------------------------------------


    @Test
    void everyCellAgreesWithItsKeyIdentityOnTheFastAndTheSlowReader()
    {
        Set<Class<?>> seen = new HashSet<>();
        List<String> misUnknown = new ArrayList<>();
        for (Case c : grid())
        {
            checkCase(c, seen, misUnknown);
        }
        assertFalse(misUnknown.isEmpty(), "the grid never keyed an unrecognised payload");
    }


    @Test
    void theGridPopulationIsExactlyTheFastBufferSets()
    {
        Set<Class<? extends IDataBuffer>> fastSets = new LinkedHashSet<>(
                CachedDataTableColumn.FAST_OBJECT_BUFFERS);
        fastSets.addAll(CachedDataTableColumn.FAST_NUMERIC_BUFFERS);
        assertEquals(FAST_POPULATION, fastSets,
                "the fast sets changed: extend this test's grid and FAST_POPULATION together");
        assertEquals(4, fastSets.size());

        Set<Class<?>> seenFast = new HashSet<>();
        Set<String> seenSlow = new HashSet<>();
        for (Case c : grid())
        {
            Class<?> bc = c.column().getDataBuffer().getClass();
            if (fastSets.contains(bc))
            {
                seenFast.add(bc);
            }
            else
            {
                seenSlow.add(bc.isAnonymousClass() ? "unanalysed subclass" : bc.getSimpleName());
            }
        }
        assertEquals(fastSets, seenFast, "the grid must reach every fast buffer class");
        assertEquals(SLOW_LABELS, seenSlow, "the fall-back classes the grid covers");
    }


    /**
     * BNM N1 on every buffer that can hold a NaN, in each column type: the unrecognised payload
     * keys as {@code MIS_UNKNOWN}, a bare NaN of either sign as {@code MIS} — the ruled answer, on
     * the fast reader, read through the primitive path.
     */
    @Test
    void anUnrecognisedPayloadIsMisUnknownOnEveryNanCapableBuffer()
    {
        Set<Class<?>> covered = new HashSet<>();
        for (DataValueType type : List.of(DataValueType.DOUBLE, DataValueType.LONG,
                DataValueType.STRING))
        {
            List<IDataBuffer> buffers = List.of(
                    filled(new DataBufferDouble(), 1.5, UNRECOGNISED, NEGATIVE_BARE),
                    filled(new DataBufferObject(), 1.5, UNRECOGNISED, NEGATIVE_BARE));
            for (IDataBuffer buf : buffers)
            {
                String where = buf.getClass().getSimpleName() + " in a " + type + " column";
                KeyCellReader reader = KeyCellReader.of(table(inject(type, buf), "K"), 0);
                assertInstanceOf(KeyCellReader.Direct.class, reader, where);
                assertTrue(reader.isMissing(1), where + ": the unrecognised payload is missing");
                assertSame(MissingValue.MIS_UNKNOWN, reader.getMissingValue(1),
                        where + ": BNM N1, other payloads keep MIS_UNKNOWN");
                assertTrue(reader.isMissing(2), where + ": a bare NaN is missing");
                assertSame(MissingValue.MIS, reader.getMissingValue(2),
                        where + ": BNM E5, a bare NaN is MIS");
                covered.add(buf.getClass());
            }
        }
        assertEquals(NAN_CAPABLE, covered);
    }


    @Test
    void negativeZeroAndBigLongsReadExactly()
    {
        KeyCellReader dbl = KeyCellReader.of(
                table(inject(DataValueType.DOUBLE, filled(new DataBufferObject(), -0.0, 0.0)), "K"),
                0);
        assertEquals(GroupKeyPolicy.numberKeyIdentity(dbl.getDouble(0)), dbl.read(0),
                "an object buffer's -0.0 keys as 0.0");
        Double zero = assertInstanceOf(Double.class, dbl.read(0));
        assertEquals(0L, Double.doubleToRawLongBits(zero), "+0.0, not -0.0");

        KeyCellReader lng = KeyCellReader.of(table(column(DataValueType.LONG, ABOVE_2_53,
                -ABOVE_2_53, Long.MAX_VALUE, Long.MIN_VALUE + 1), "K"), 0);
        assertEquals(ABOVE_2_53, lng.getLong(0), "beyond 2^53, exact");
        assertEquals(-ABOVE_2_53, lng.getLong(1));
        assertEquals(Long.MAX_VALUE, lng.getLong(2));
        assertEquals(Long.MIN_VALUE + 1, lng.getLong(3));
        assertEquals(ABOVE_2_53, assertInstanceOf(Long.class, lng.read(0)).longValue(),
                "the identity is the exact Long");
    }


    @Test
    void wrongTypeCallsThrowOnEveryReader()
    {
        IDataTable strings = table(column(DataValueType.STRING, "a", "b"), "K");
        for (KeyCellReader r : List.of(KeyCellReader.of(strings, 0),
                KeyCellReader.of(new ViewDataTable(strings, null, null), 0),
                KeyCellReader.of(new UnionDataTable("LB", strings, strings), 0)))
        {
            assertEquals(DataValueType.STRING, r.type());
            assertThrows(IllegalStateException.class, () -> r.getDouble(0), r.toString());
            assertThrows(IllegalStateException.class, () -> r.getLong(0), r.toString());
            assertEquals("a", r.getString(0));
        }
        IDataTable doubles = table(column(DataValueType.DOUBLE, 1.5, 2.5), "K");
        for (KeyCellReader r : List.of(KeyCellReader.of(doubles, 0),
                KeyCellReader.of(new ViewDataTable(doubles, null, null), 0)))
        {
            assertThrows(IllegalStateException.class, () -> r.getString(0), r.toString());
            assertThrows(IllegalStateException.class, () -> r.getLong(0), r.toString());
            assertEquals(1.5, r.getDouble(0));
        }
    }


    /** A one-column table "OTHER" — a member that lacks the key column K. */
    private static IDataTable lacksK()
    {
        return table(column(DataValueType.STRING, "x", "y"), "OTHER");
    }


    @Test
    void aUnionAnswersTheAbsentDefaultForAMemberThatLacksTheColumn()
    {
        // STRING: an absent cell is the present empty string
        UnionDataTable strings = new UnionDataTable("LB",
                table(column(DataValueType.STRING, "U1", "", null), "K"), lacksK(),
                table(column(DataValueType.STRING, "U3", MissingValue.MIS_A), "K"));
        checkUnion(strings, DataValueType.STRING);
        KeyCellReader sr = KeyCellReader.of(strings, strings.getMetaData().getColumnIndex("K"));
        assertFalse(sr.isMissing(3), "an absent STRING cell is present");
        assertEquals("", sr.getString(3));

        // LONG: an absent cell is MIS
        UnionDataTable longs = new UnionDataTable("LB",
                table(column(DataValueType.LONG, 1L, ABOVE_2_53, MissingValue.MIS_A), "K"),
                lacksK(),
                // a LONG DataBufferLong refuses a NaN here: the NaN member is an object buffer
                table(inject(DataValueType.LONG, filled(new DataBufferObject(), 7L, UNRECOGNISED)),
                        "K"));
        checkUnion(longs, DataValueType.LONG);
        KeyCellReader lr = KeyCellReader.of(longs, longs.getMetaData().getColumnIndex("K"));
        assertTrue(lr.isMissing(3), "an absent LONG cell is missing");
        assertSame(MissingValue.MIS, lr.getMissingValue(3));
        assertSame(MissingValue.MIS_UNKNOWN, lr.getMissingValue(6), "BNM N1 through a member");
        assertEquals(ABOVE_2_53, lr.getLong(1));

        // DOUBLE: an absent cell is MIS, a member's -0.0 keys as 0.0
        UnionDataTable doubles = new UnionDataTable("LB",
                table(column(DataValueType.DOUBLE, 1.5, -0.0, MissingValue.MIS_B), "K"), lacksK(),
                table(inject(DataValueType.DOUBLE,
                        filled(new DataBufferObject(), 2.5, UNRECOGNISED)), "K"));
        checkUnion(doubles, DataValueType.DOUBLE);
        KeyCellReader dr = KeyCellReader.of(doubles, doubles.getMetaData().getColumnIndex("K"));
        assertEquals(1.5, dr.getDouble(0));
        assertSame(MissingValue.MIS, dr.getMissingValue(3));
        assertSame(MissingValue.MIS_UNKNOWN, dr.getMissingValue(6));
    }


    private static void checkUnion(UnionDataTable aUnion, DataValueType aType)
    {
        int k = aUnion.getMetaData().getColumnIndex("K");
        KeyCellReader reader = KeyCellReader.of(aUnion, k);
        assertInstanceOf(KeyCellReader.Union.class, reader);
        long rows = aUnion.getRowCount();
        for (long r = 0; r < rows; r++)
        {
            Object identity = KEEP.keyIdentity(aUnion.getDataValue(r, k));
            checkCell(reader, aType, r, identity, null, "union row " + r);
        }
        assertThrows(IndexOutOfBoundsException.class, () -> reader.isMissing(rows));
    }

    // ---- the fast arm allocates nothing per cell
    // ---------------------------------------------------


    /** Columns of the fast buffers with ordinary content: present cells and missing ones. */
    private static List<CachedDataTableColumn> allocationFreeColumns()
    {
        List<CachedDataTableColumn> cols = new ArrayList<>();
        cols.add(column(DataValueType.STRING,
                concat(repeat(20, "A", "B", ""), MissingValue.MIS, null, "C")));
        cols.add(inject(DataValueType.STRING, filled(new DataBufferObject(), "x", "", null)));
        Object[] longs =
        {
                1L, -2L, ABOVE_2_53, Long.MAX_VALUE, MissingValue.MIS, MissingValue.MIS_A
        };
        cols.add(inject(DataValueType.LONG, filled(new DataBufferLong(), longs)));
        cols.add(inject(DataValueType.LONG,
                filled(new DataBufferInt(), 1L, -2L, 17L, MissingValue.MIS, MissingValue.MIS_A)));
        cols.add(inject(DataValueType.LONG,
                filled(new DataBufferDouble(), 3.0, 4.0, UNRECOGNISED, MissingValue.MIS)));
        cols.add(inject(DataValueType.LONG, filled(new DataBufferObject(), longs)));
        Object[] doubles =
        {
                1.5, 2.5, 0.0, UNRECOGNISED, Double.NaN, MissingValue.MIS_B, 1e300
        };
        cols.add(column(DataValueType.DOUBLE, concat(repeat(20, 1.5, 2.5), doubles)));
        cols.add(inject(DataValueType.DOUBLE, filled(new DataBufferObject(), doubles)));
        cols.add(inject(DataValueType.DOUBLE, filled(new DataBufferLong(), longs)));
        cols.add(inject(DataValueType.DOUBLE,
                filled(new DataBufferInt(), 1L, (long) Integer.MIN_VALUE, MissingValue.MIS)));
        return cols;
    }


    /** One pass of the engine's per-cell feed over every row; returns a checksum. */
    private static long feed(KeyCellReader aReader, DataValueType aType, long aRows)
    {
        long h = 0;
        for (long r = 0; r < aRows; r++)
        {
            if (aReader.isMissing(r))
            {
                h += System.identityHashCode(aReader.getMissingValue(r));
                continue;
            }
            h += switch (aType)
            {
            case DOUBLE -> Double.doubleToRawLongBits(aReader.getDouble(r));
            case LONG -> aReader.getLong(r);
            default -> System.identityHashCode(aReader.getString(r));
            };
        }
        return h;
    }


    /**
     * ⭐ The point of MO6 (b): on the fast arm the per-cell feed {@code isMissing ? getMissingValue
     * : getX} allocates NOTHING — no data value, no {@code DataValueMissing}, no boxed number — for
     * every fast buffer class in each column type it can back (a STRING column on a numeric buffer
     * reads {@code getDataValue} in this twin and is left out). Measured per thread
     * ({@code getCurrentThreadAllocatedBytes}) over a second pass, after a warm-up pass has loaded
     * every class; a fall-back to {@code getDataValue} allocates at least one data value per cell,
     * so a fast path that silently stops being taken reds here even though every answer stays
     * right.
     */
    @Test
    void theFastArmAllocatesNothingPerCell()
    {
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory
                .getThreadMXBean();
        assertTrue(mx.isThreadAllocatedMemorySupported() && mx.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation: the test would prove nothing");
        Set<Class<?>> covered = new HashSet<>();
        long sink = 0;
        for (CachedDataTableColumn col : allocationFreeColumns())
        {
            KeyCellReader reader = KeyCellReader.of(table(col, "K"), 0);
            assertInstanceOf(KeyCellReader.Direct.class, reader);
            DataValueType type = col.getType();
            long rows = col.getRowCount();
            sink += feed(reader, type, rows); // warm-up: class loading, first-call paths
            long before = mx.getCurrentThreadAllocatedBytes();
            sink += feed(reader, type, rows);
            long allocated = mx.getCurrentThreadAllocatedBytes() - before;
            String where = type + " on " + col.getDataBuffer().getClass().getSimpleName();
            assertEquals(0L, allocated, where + ": bytes allocated over " + rows + " cells");
            covered.add(col.getDataBuffer().getClass());
        }
        assertEquals(FAST_POPULATION, covered, "every fast buffer class is measured");
        assertTrue(sink != 42, "keeps the feed observable");
    }

    // ---- the slow reader's typed getters over a table that contradicts its declared type
    // -----------

    /** A one-column table whose LONG / DOUBLE / STRING column answers the given data values. */
    private record FakeTable(DataTableMeta meta,
            List<net.cumba.datatable.values.IDataValue> cells) implements IDataTable
    {

        static FakeTable of(DataValueType aType, net.cumba.datatable.values.IDataValue... aCells)
        {
            DataTableColumnMeta cm = DataTableColumnMeta.builder().index(0).name("K").label("K")
                    .type(aType).build();
            return new FakeTable(
                    DataTableMeta.builder().name("F").label("F").columns(new DataTableColumnMeta[]
                    {
                            cm
                    }).rowCount(aCells.length).totalRowCount(aCells.length).build(),
                    List.of(aCells));
        }


        @Override
        public DataTableMeta getMetaData()
        {
            return meta;
        }


        @Override
        public long getRowCount()
        {
            return cells.size();
        }


        @Override
        public Object getValue(long aRow, int aColumn)
        {
            return cells.get(Math.toIntExact(aRow)).getValue();
        }


        @Override
        public net.cumba.datatable.values.IDataValue getDataValue(long aRow, int aColumn)
        {
            return cells.get(Math.toIntExact(aRow));
        }
    }

    /**
     * {@link KeyCellReader.Slow} answers a typed getter from the cell's key identity, and refuses
     * (IllegalStateException) a cell whose identity is not of the declared type rather than answer
     * a key {@code read} would not: a LONG column holding a {@code DataValueDouble} is a long only
     * when the double is an integer in {@code [-2^63, 2^63)}.
     */
    @Test
    void theSlowReaderRefusesACellThatContradictsTheDeclaredType()
    {
        FakeTable longs = FakeTable.of(DataValueType.LONG,
                new net.cumba.datatable.values.DataValueDouble(2.0),
                new net.cumba.datatable.values.DataValueDouble(2.5),
                new net.cumba.datatable.values.DataValueDouble(0x1p63),
                new net.cumba.datatable.values.DataValueDouble(-0x1p63),
                new net.cumba.datatable.values.DataValueString("7"), new DataValueLong(ABOVE_2_53));
        KeyCellReader r = KeyCellReader.of(longs, 0);
        assertInstanceOf(KeyCellReader.Slow.class, r);
        assertEquals(DataValueType.LONG, r.type());
        assertEquals(2L, r.getLong(0));
        assertThrows(IllegalStateException.class, () -> r.getLong(1), "2.5 is no long");
        assertThrows(IllegalStateException.class, () -> r.getLong(2), "2^63 is beyond a long");
        assertEquals(Long.MIN_VALUE, r.getLong(3), "-2^63 is Long.MIN_VALUE, exactly");
        assertThrows(IllegalStateException.class, () -> r.getLong(4), "text is no long");
        assertEquals(ABOVE_2_53, r.getLong(5));

        FakeTable doubles = FakeTable.of(DataValueType.DOUBLE, new DataValueLong(ABOVE_2_53),
                new net.cumba.datatable.values.DataValueString("x"), new DataValueLong(3L));
        KeyCellReader d = KeyCellReader.of(doubles, 0);
        assertThrows(IllegalStateException.class, () -> d.getDouble(0),
                "a long no double holds keys as a Long");
        assertThrows(IllegalStateException.class, () -> d.getDouble(1), "text is no number");
        assertEquals(3.0, d.getDouble(2));
        assertThrows(IllegalStateException.class, () -> d.getMissingValue(2));

        FakeTable strings = FakeTable.of(DataValueType.STRING, new DataValueLong(3L),
                new net.cumba.datatable.values.DataValueString("t"));
        KeyCellReader s = KeyCellReader.of(strings, 0);
        assertThrows(IllegalStateException.class, () -> s.getString(0), "a number is no text");
        assertEquals("t", s.getString(1));
    }
}
