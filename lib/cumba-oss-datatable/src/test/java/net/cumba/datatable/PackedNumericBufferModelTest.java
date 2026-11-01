package net.cumba.datatable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * The contract's bit-packed {@link INumericBuffer#forRange(long, long)} buffer against a plain
 * model ({@code PLAN-datatable-api-for-engine-mq13} T2: the implementation module's differential
 * test cannot run in this module, whose Pitest sees only its own tests): random ranges and value
 * sequences read back exactly — every earlier value too, since a value is written into words shared
 * with its neighbours — refusals agree with the packed width, and the memory estimate follows the
 * implementation's growth law (start at 512 values, grow by half the array, at least to what the
 * next value needs).
 */
class PackedNumericBufferModelTest
{

    private static final int INITIAL_VALUES = 512;

    @Test
    void randomRangesAndSequences_readBackAsTheModel()
    {
        Random random = new Random(20261101L);
        for (int round = 0; round < 300; round++)
        {
            int bits = 1 + random.nextInt(62);
            long width = (1L << bits) - 1 - (bits > 1 ? random.nextInt(2) : 0);
            long min = round % 4 == 0 ? random.nextInt(1000) - 500 : 0;
            long max = min + width;
            INumericBuffer buffer = INumericBuffer.forRange(min, max);
            int packed = width + 1 <= 2 ? 1 : 64 - Long.numberOfLeadingZeros(width);
            List<Long> model = new ArrayList<>();
            int n = random.nextInt(1500);
            for (int i = 0; i < n; i++)
            {
                long v = switch (i % 7)
                {
                case 0 -> min;
                case 1 -> max;
                default -> min + Math.floorMod(random.nextLong(), width + 1);
                };
                buffer.addValue(v);
                model.add(v);
            }
            assertEquals(model.size(), buffer.size(), "size, round " + round);
            for (int i = 0; i < n; i++)
            {
                assertEquals(model.get(i), buffer.getValueAsLong(i),
                        "round " + round + " value " + i + " of " + n);
            }
            assertEquals(expectedBytes(packed, n), buffer.getEstimatedMemoryBytes(),
                    "estimate after " + n + " values at " + packed + " bits, round " + round);
            long beyond = min + (1L << packed);
            assertThrows(IllegalArgumentException.class, () -> buffer.addValue(min - 1));
            if (beyond > min)
            {
                assertThrows(IllegalArgumentException.class, () -> buffer.addValue(beyond));
            }
            assertEquals(n, buffer.size(), "a refused value adds nothing");
        }
    }


    /**
     * A value that ends exactly at the end of the last array word reads from that word alone: at 32
     * bits the 512 initial values fill the initial array, and the last one ends at its last bit.
     */
    @Test
    void aValueEndingAtTheLastWordsLastBit_readsWithinTheArray()
    {
        INumericBuffer b = INumericBuffer.forRange(0, (1L << 32) - 1);
        for (int i = 0; i < INITIAL_VALUES; i++)
        {
            b.addValue(i % 2 == 0 ? (1L << 32) - 1 : i);
        }
        assertEquals(INITIAL_VALUES / 2L * Long.BYTES, b.getEstimatedMemoryBytes(),
                "the initial array, not grown");
        assertEquals((1L << 32) - 1, b.getValueAsLong(INITIAL_VALUES - 2));
        assertEquals(INITIAL_VALUES - 1L, b.getValueAsLong(INITIAL_VALUES - 1));
    }


    /** Values straddling two words keep both parts and leave the neighbours intact. */
    @Test
    void straddlingValues_keepTheirNeighbours()
    {
        INumericBuffer b = INumericBuffer.forRange(0, (1L << 7) - 1); // 7 bits: straddles at 9
        long[] values = new long[200];
        for (int i = 0; i < values.length; i++)
        {
            values[i] = (i * 37L + 11) & 127;
            b.addValue(values[i]);
        }
        for (int i = 0; i < values.length; i++)
        {
            assertEquals(values[i], b.getValueAsLong(i), "value " + i);
        }
    }


    private static long expectedBytes(int aBits, int aValues)
    {
        long length = arrayLength(INITIAL_VALUES, aBits);
        for (int i = 0; i < aValues; i++)
        {
            long need = arrayLength(i + 1, aBits);
            if (length < need)
            {
                length += Math.max(need - length, length >> 1);
            }
        }
        return length * Long.BYTES;
    }


    private static long arrayLength(int aValues, int aBits)
    {
        return ((long) aValues * aBits + 63) / 64;
    }
}
