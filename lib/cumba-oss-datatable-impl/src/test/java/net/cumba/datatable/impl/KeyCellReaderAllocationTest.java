package net.cumba.datatable.impl;

import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.ABOVE_2_53;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.FAST_POPULATION;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.UNRECOGNISED;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.column;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.concat;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.filled;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.inject;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.repeat;
import static net.cumba.datatable.impl.KeyCellReaderPrimitiveTest.table;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.cumba.datatable.impl.databuffer.DataBufferDouble;
import net.cumba.datatable.impl.databuffer.DataBufferInt;
import net.cumba.datatable.impl.databuffer.DataBufferLong;
import net.cumba.datatable.impl.databuffer.DataBufferObject;
import net.cumba.datatable.impl.merge.KeyCellReader;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * ⭐ The point of MO6 (b) (PLAN-corej-memory-footprint §2.5 "Primitive key read"): on
 * {@link KeyCellReader}'s fast arm the per-cell feed {@code isMissing ? getMissingValue : getX}
 * allocates nothing — measured per thread, for every fast buffer class of this twin. The fixtures
 * and the answer contract are {@link KeyCellReaderPrimitiveTest}'s.
 *
 * <p>
 * ⚑ A class of its own because Pitest cannot run it: Pitest's line-coverage instrumentation
 * allocates inside the measured methods, so this test "fails without mutation" there. The impl pom
 * lists it in {@code pitest.excludedTestClasses}; Surefire (whose JaCoCo probes allocate nothing)
 * runs it on every build. Planted control, run by hand 2026-10-25: the DOUBLE fall-back of
 * {@code CachedDataTableColumn.keyDoubleValue} forced ⇒ red with thousands of bytes over a few
 * dozen cells.
 * </p>
 */
class KeyCellReaderAllocationTest
{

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
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory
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
}
