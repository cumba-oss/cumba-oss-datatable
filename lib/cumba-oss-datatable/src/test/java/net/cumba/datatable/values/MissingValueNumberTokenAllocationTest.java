package net.cumba.datatable.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * {@link MissingValue#forNumberToken(CharSequence)} allocates nothing, on a hit or a miss
 * (PLAN-feature-infinity-missing-values, IF-C2 / IF-C6): a text reader asks it once per numeric
 * cell, before its number parse, so an allocation there is paid on every number of every text file.
 * Measured per thread ({@code getCurrentThreadAllocatedBytes}) over later passes, after a warm-up
 * pass has loaded the classes and initialised the coverage probes.
 *
 * <p>
 * ⚑ A class of its own, in {@code pitest.excludedTestClasses} (the module's pom), as the impl
 * module's {@code ColumnReaderAllocationTest} is: Pitest's own line-coverage instrumentation
 * allocates inside the measured method, so the suite would not be green under it.
 * </p>
 */
class MissingValueNumberTokenAllocationTest
{

    /** Hits in several spellings and the misses a numeric column holds: numbers, blanks, text. */
    private static final String[] CELLS =
    {
            "NaN", "nan", "Inf", "-Inf", "+inf", "Infinity", "-INFINITY", " Infinity ", "1.5",
            "-42", "1e400", "", " ", ".", ".A", "NA", "Info", "infinit", "infinityy", "+NaN", "abc",
            "0.001", "123456789.123456789"
    };

    private static long feed(long aRounds)
    {
        long h = 0;
        for (long r = 0; r < aRounds; r++)
        {
            for (String cell : CELLS)
            {
                h += System.identityHashCode(MissingValue.forNumberToken(cell));
            }
        }
        return h;
    }


    /** What a reader would otherwise do per cell; the instrument's positive control. */
    private static long feedAllocating(long aRounds)
    {
        long h = 0;
        for (long r = 0; r < aRounds; r++)
        {
            for (String cell : CELLS)
            {
                h += System.identityHashCode((" " + cell).trim().toLowerCase(Locale.ROOT));
            }
        }
        return h;
    }


    @Test
    void forNumberTokenAllocatesNothingOnAHitOrAMiss()
    {
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory
                .getThreadMXBean();
        assertTrue(mx.isThreadAllocatedMemorySupported() && mx.isThreadAllocatedMemoryEnabled(),
                "this JVM cannot measure per-thread allocation: the test would prove nothing");
        long rounds = 2_000;
        long[] sink = new long[1];
        sink[0] += feed(rounds); // warm-up: class loading, the probe arrays, first-call paths
        sink[0] += feedAllocating(rounds);

        // The least of a few passes: a one-off JIT event can land a few dozen bytes in one pass; a
        // lookup that allocates per cell does so in EVERY pass, so the minimum still sees it.
        long least = Long.MAX_VALUE;
        for (int pass = 0; pass < 5 && least > 0; pass++)
        {
            long before = mx.getCurrentThreadAllocatedBytes();
            sink[0] += feed(rounds);
            least = Math.min(least, mx.getCurrentThreadAllocatedBytes() - before);
        }
        assertEquals(0L, least, "bytes over " + rounds * CELLS.length + " cells");

        // the control: the same measurement sees a loop that does allocate per cell
        long leastAllocating = Long.MAX_VALUE;
        for (int pass = 0; pass < 5; pass++)
        {
            long before = mx.getCurrentThreadAllocatedBytes();
            sink[0] += feedAllocating(rounds);
            leastAllocating = Math.min(leastAllocating,
                    mx.getCurrentThreadAllocatedBytes() - before);
        }
        assertTrue(leastAllocating >= 16L * rounds * CELLS.length,
                "the instrument must see an allocating loop, saw " + leastAllocating + " bytes");
        assertTrue(sink[0] != Long.MIN_VALUE, "keeps the checksum live");
    }
}
