package net.cumba.datatable.impl.databuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;
import net.cumba.datatable.INumericBuffer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The contract's {@link INumericBuffer#forRange(long, long)} against this twin's own
 * {@code DataBufferFactory.get().createForRange} ({@code PLAN-datatable-api-for-engine-mq13} R7,
 * D-6): random ranges and in-range value sequences give identical values and sizes. Per twin, not
 * pinned: this twin's range buffers are {@code int[]} / {@code long[]} backed and check no packed
 * width, so the refusals are the contract's own ({@code INumericBufferTest}), and the contract's
 * bit-packed estimate is <b>at most</b> this twin's for the engine's row maps beyond the smallest
 * (the D-6 memory difference the release note records), where the internal twin's are equal.
 */
class PackedNumericBufferDifferentialTest
{

    @Test
    void randomRangesAndSequences_readAsTheImplementationBuffer()
    {
        Random random = new Random(20261101L);
        for (int round = 0; round < 400; round++)
        {
            int bits = 1 + random.nextInt(62);
            long width = (1L << bits) - 1 - (bits > 1 ? random.nextInt(2) : 0);
            long min = round % 4 == 0 ? random.nextInt(1000) - 500 : 0;
            long max = min + width;
            INumericBuffer contract = INumericBuffer.forRange(min, max);
            IDataBufferNumeric impl = DataBufferFactory.get().createForRange(min, max);
            INumericBuffer implAsContract = impl; // R8: the twin's buffer IS a contract buffer
            int expected = random.nextInt(3) == 0 ? random.nextInt(5000) : 0;
            contract.setExpectedSize(expected);
            implAsContract.setExpectedSize(expected);
            int n = random.nextInt(2000);
            for (int i = 0; i < n; i++)
            {
                long v = min + Math.floorMod(random.nextLong(), width + 1);
                contract.addValue(v);
                implAsContract.addValue(v);
            }
            assertEquals(impl.size(), contract.size(), "size, round " + round);
            for (int i = 0; i < n; i++)
            {
                assertEquals(impl.getValueAsLong(i), contract.getValueAsLong(i),
                        "round " + round + " value " + i);
            }
        }
    }


    /**
     * The engine's row map: {@code forRange(0, n - 1)}, sized up front, filled with every row
     * index. The packed buffer needs {@code ceil(log2(n))} bits a value where this twin's buffer
     * stores 32. Below ~110 rows the packed buffer's initial block (512 values, the internal
     * buffer's) outweighs that — {@code 64 * bits} bytes, 448 at 7 bits — so the claim starts at
     * 128 rows.
     */
    @ParameterizedTest
    @ValueSource(ints =
    {
            128, 1000, 65_537, 250_000
    })
    void engineRowMap_estimatesNoMoreThanTheImplementation(int aRows)
    {
        INumericBuffer contract = INumericBuffer.forRange(0, aRows - 1L);
        IDataBufferNumeric impl = DataBufferFactory.get().createForRange(0, aRows - 1L);
        contract.setExpectedSize(aRows);
        impl.setExpectedSize(aRows);
        for (int i = 0; i < aRows; i++)
        {
            contract.addValue(i);
            impl.addValue((long) i);
        }
        assertEquals(impl.size(), contract.size());
        assertEquals(impl.getValueAsLong(aRows - 1), contract.getValueAsLong(aRows - 1));
        assertTrue(contract.getEstimatedMemoryBytes() <= impl.getEstimatedMemoryBytes(),
                () -> aRows + " rows: packed " + contract.getEstimatedMemoryBytes() + " > "
                        + impl.getEstimatedMemoryBytes());
    }


    @Test
    void singleValueRange_readsAsTheImplementation()
    {
        INumericBuffer contract = INumericBuffer.forRange(0, 0);
        IDataBufferNumeric impl = DataBufferFactory.get().createForRange(0, 0);
        contract.addValue(0);
        impl.addValue(0L);
        assertEquals(impl.size(), contract.size());
        assertEquals(impl.getValueAsLong(0), contract.getValueAsLong(0));
    }
}
