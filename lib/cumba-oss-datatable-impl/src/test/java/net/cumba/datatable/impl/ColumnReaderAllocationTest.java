package net.cumba.datatable.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.cumba.datatable.ColumnReaders;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.databuffer.DataBufferDouble;
import net.cumba.datatable.impl.databuffer.DataBufferLong;
import net.cumba.datatable.impl.databuffer.DataBufferObject;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * ⭐ The point of the resolved reader ({@code PLAN-feature-merged-table-performance} P1b, MP-D2):
 * through the reader a complete column answers per cell {@code isMissing ? missingValue : typed
 * read} allocating NOTHING — no data value, no {@code DataValueMissing}, no boxed number — for
 * every fast buffer class of every type it can back, whether taken from the column or from its
 * table; and so does the text-join key identity of a STRING cell (the RELREC link read). Measured
 * per thread ({@code getCurrentThreadAllocatedBytes}) over a second pass, after a warm-up pass has
 * loaded every class; a reader that silently boxes allocates at least one data value per cell and
 * reds here though every answer stays right.
 *
 * <p>
 * ⚑ A class of its own, in its own fresh-JVM Surefire execution and in
 * {@code pitest.excludedTestClasses} (the impl pom), for the reasons
 * {@code KeyCellReaderAllocationTest} records: Pitest's coverage instrumentation allocates inside
 * the measured methods, and a mock maker that rewrote a read-path class earlier in a shared fork
 * would make the path allocate.
 * </p>
 */
class ColumnReaderAllocationTest
{

    /**
     * Columns loaded the production way (addElement + complete), one per fast buffer it reaches.
     */
    private static List<CachedDataTableColumn> completedColumns()
    {
        List<CachedDataTableColumn> cols = new ArrayList<>();
        Object[] lowCardStrings = new Object[64];
        Object[] highCardStrings = new Object[64];
        Object[] lowCardDoubles = new Object[64];
        Object[] highCardDoubles = new Object[64];
        Object[] longs = new Object[64];
        MissingValue[] specials =
        {
                MissingValue.MIS, MissingValue.MIS__, MissingValue.MIS_A, MissingValue.MIS_Z
        };
        for (int i = 0; i < 64; i++)
        {
            boolean missing = i % 16 == 15;
            MissingValue mv = specials[i / 16 % specials.length];
            lowCardStrings[i] = missing ? mv : (i % 3 == 0 ? "" : "w" + (i % 4));
            highCardStrings[i] = missing ? null : "S" + i;
            lowCardDoubles[i] = missing ? mv : (double) (i % 4);
            highCardDoubles[i] = missing ? mv : i * 0.37;
            longs[i] = missing ? mv : i * 7919L;
        }
        cols.add(KeyCellReaderPrimitiveTest.column(DataValueType.STRING, lowCardStrings));
        cols.add(KeyCellReaderPrimitiveTest.column(DataValueType.STRING, highCardStrings));
        cols.add(KeyCellReaderPrimitiveTest.column(DataValueType.DOUBLE, lowCardDoubles));
        cols.add(KeyCellReaderPrimitiveTest.column(DataValueType.DOUBLE, highCardDoubles));
        cols.add(KeyCellReaderPrimitiveTest.column(DataValueType.LONG, longs));
        cols.add(KeyCellReaderPrimitiveTest.column(DataValueType.DOUBLE, 3.25, 3.25, 3.25));
        return cols;
    }


    /** One pass of the per-cell feed over every row; returns a checksum. */
    private static long feed(IColumnReader aReader, long aRows)
    {
        long h = 0;
        for (long r = 0; r < aRows; r++)
        {
            if (aReader.isMissing(r))
            {
                h += System.identityHashCode(aReader.missingValue(r));
                continue;
            }
            h += switch (aReader.type())
            {
            case DOUBLE -> Double.doubleToRawLongBits(aReader.doubleValue(r));
            case LONG -> aReader.longValue(r);
            default -> System.identityHashCode(aReader.stringValue(r))
                    + System.identityHashCode(ColumnReaders.textKeyIdentity(aReader, r));
            };
        }
        return h;
    }


    private static long measure(com.sun.management.ThreadMXBean aMx, IColumnReader aReader,
            long aRows, long[] aSink)
    {
        aSink[0] += feed(aReader, aRows); // warm-up: class loading, first-call paths
        // The least of a few passes: a one-off JIT event (a deoptimisation re-materialising a
        // scalar-replaced object) can land a few dozen bytes in one pass; a reader that boxes per
        // cell allocates at least 16 B per cell in EVERY pass, so the minimum still sees it.
        long least = Long.MAX_VALUE;
        for (int pass = 0; pass < 5 && least > 0; pass++)
        {
            long before = aMx.getCurrentThreadAllocatedBytes();
            aSink[0] += feed(aReader, aRows);
            least = Math.min(least, aMx.getCurrentThreadAllocatedBytes() - before);
        }
        return least;
    }


    /**
     * ⭐ Zero bytes per cell through the column's reader and the table's, for the captured arm of a
     * loaded column — and for the captured arm over every fast buffer class of
     * {@code KeyCellReaderAllocationTest}'s injected columns.
     */
    @Test
    void theResolvedReaderAllocatesNothingPerCell()
    {
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory
                .getThreadMXBean();
        assertTrue(mx.isThreadAllocatedMemorySupported() && mx.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation: the test would prove nothing");
        long[] sink = new long[1];
        Set<Class<?>> covered = new HashSet<>();
        for (CachedDataTableColumn col : completedColumns())
        {
            String where = col.getType() + " on " + col.getDataBuffer().getClass().getSimpleName();
            IColumnReader fromColumn = col.reader();
            assertEquals(IColumnReader.Kind.DIRECT, fromColumn.kind(), where);
            assertEquals(0L, measure(mx, fromColumn, col.getRowCount(), sink),
                    where + " (column reader): bytes over " + col.getRowCount() + " cells");
            IDataTable table = KeyCellReaderPrimitiveTest.table(col, "K");
            IColumnReader fromTable = table.reader(0);
            assertEquals(IColumnReader.Kind.DIRECT, fromTable.kind(), where);
            assertEquals(0L, measure(mx, fromTable, col.getRowCount(), sink),
                    where + " (table reader): bytes over " + col.getRowCount() + " cells");
            covered.add(col.getDataBuffer().getClass());
        }
        assertEquals(Set.of(DataBufferDouble.class, DataBufferLong.class, DataBufferObject.class),
                covered, "the buffer classes complete() chooses for the loaded fixtures");
        for (CachedDataTableColumn col : KeyCellReaderAllocationTest.allocationFreeColumns())
        {
            String where = col.getType() + " on " + col.getDataBuffer().getClass().getSimpleName();
            IColumnReader captured = CachedColumnReaders.of(col, col.getDataBuffer());
            if (col.getType() == DataValueType.STRING && !CachedDataTableColumn.FAST_OBJECT_BUFFERS
                    .contains(col.getDataBuffer().getClass()))
            {
                continue; // a numeric buffer boxes in getValue: no STRING column sits on one
            }
            assertEquals(0L, measure(mx, captured, col.getRowCount(), sink),
                    where + " (captured arm): bytes over " + col.getRowCount() + " cells");
        }
        assertTrue(sink[0] != 42, "keeps the feed observable");
    }
}
