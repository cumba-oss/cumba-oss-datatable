package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link INumericBuffer#forRange(long, long)} — the contract's bit-packed buffer
 * ({@code PLAN-datatable-api-for-engine-mq13} R6/R7): every value of the range round-trips at every
 * packing width, including values that span two words, values past the packed width are refused, a
 * range not starting at zero is offset, and the memory estimate is the packed word count.
 */
class INumericBufferTest
{

    /** Round trip at a width: the range [0, 2^bits - 1] packs into exactly {@code bits} bits. */
    @ParameterizedTest
    @ValueSource(ints =
    {
            1, 2, 7, 8, 9, 31, 32, 33, 63
    })
    void roundTripsAtEveryWidth(int aBits)
    {
        long max = aBits == 63 ? Long.MAX_VALUE - 1 : (1L << aBits) - 1;
        INumericBuffer b = INumericBuffer.forRange(0, max);
        Random random = new Random(aBits);
        int n = 1500; // past the first 512-value capacity: the buffer grows
        long[] expected = new long[n];
        for (int i = 0; i < n; i++)
        {
            long v = i % 3 == 0 ? max : i % 3 == 1 ? 0 : Math.floorMod(random.nextLong(), max + 1);
            expected[i] = v;
            b.addValue(v);
        }
        assertEquals(n, b.size());
        for (int i = 0; i < n; i++)
        {
            assertEquals(expected[i], b.getValueAsLong(i), "value " + i + " at " + aBits + " bits");
        }
        // the estimate is the packed words: ceil(capacity * bits / 64) longs
        long words = b.getEstimatedMemoryBytes() / Long.BYTES;
        assertEquals(0, b.getEstimatedMemoryBytes() % Long.BYTES);
        assertTrue(words * 64 >= (long) n * aBits, "holds n values of " + aBits + " bits");
        assertTrue(words * 64 < (long) n * 2 * aBits + 64 * 2, "packed, not one long per value");
    }


    @Test
    void singleValueRange_usesOneBit()
    {
        INumericBuffer b = INumericBuffer.forRange(0, 0);
        assertEquals(0, b.size());
        assertEquals(64, b.getEstimatedMemoryBytes(), "512 values of 1 bit = 8 longs");
        b.addValue(0);
        b.addValue(0);
        assertEquals(2, b.size());
        assertEquals(0, b.getValueAsLong(1));
        // the check is the packed width, as in the implementation buffer: one bit holds 1 too
        b.addValue(1);
        assertEquals(1, b.getValueAsLong(2));
        assertThrows(IllegalArgumentException.class, () -> b.addValue(2));
        assertThrows(IllegalArgumentException.class, () -> b.addValue(-1));
    }


    @Test
    void outOfRangeValues_areRefused_andReadsPastSizeThrow()
    {
        INumericBuffer b = INumericBuffer.forRange(0, 9); // 4 bits: 16 is past the packed width
        b.addValue(9);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> b.addValue(16));
        assertEquals("Invalid value: 16", e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> b.addValue(-1));
        assertEquals(1, b.size(), "a refused value adds nothing");
        assertThrows(IndexOutOfBoundsException.class, () -> b.getValueAsLong(1));
        assertThrows(IndexOutOfBoundsException.class, () -> b.getValueAsLong(-1));
    }


    @Test
    void nonZeroMinimum_isOffset()
    {
        INumericBuffer b = INumericBuffer.forRange(-5, 2); // 8 values: 3 bits
        for (long v = -5; v <= 2; v++)
        {
            b.addValue(v);
        }
        for (int i = 0; i < 8; i++)
        {
            assertEquals(i - 5L, b.getValueAsLong(i));
        }
        assertThrows(IllegalArgumentException.class, () -> b.addValue(-6));
        assertThrows(IllegalArgumentException.class, () -> b.addValue(3));
        assertEquals(24L * Long.BYTES, INumericBuffer.forRange(-5, 2).getEstimatedMemoryBytes(),
                "512 values of 3 bits = 24 longs");
    }


    @Test
    void invalidRanges_areRefusedWithTheImplementationsMessages()
    {
        IllegalArgumentException inverted = assertThrows(IllegalArgumentException.class,
                () -> INumericBuffer.forRange(3, 2));
        assertEquals("aMax (2) must be >= aMin (3)", inverted.getMessage());
        IllegalArgumentException wide = assertThrows(IllegalArgumentException.class,
                () -> INumericBuffer.forRange(Long.MIN_VALUE, Long.MAX_VALUE));
        assertEquals(
                "Range [" + Long.MIN_VALUE + ", " + Long.MAX_VALUE + "] exceeds Long.MAX_VALUE",
                wide.getMessage());
    }


    @Test
    void setExpectedSize_reservesWithoutAddingValues()
    {
        INumericBuffer b = INumericBuffer.forRange(0, 255); // 8 bits
        b.setExpectedSize(4096);
        assertEquals(0, b.size());
        assertEquals(4096L, b.getEstimatedMemoryBytes(), "4096 bytes of 8-bit values");
        b.setExpectedSize(10);
        assertEquals(4096L, b.getEstimatedMemoryBytes(), "never shrinks");
    }
}
