package net.cumba.datatable.impl.databuffer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * DL8 (OP-20 / C133, owner ruling DL-Q1 (a), 2026-10-24): a numeric read past {@code size()} throws
 * an {@link IndexOutOfBoundsException} in every numeric buffer — it is a caller bug, never a value.
 *
 * <p>
 * Every buffer here is filled by <b>growth</b> ({@code addValue} past the initial capacity), so its
 * array is longer than {@code size()}: before the check, {@code DataBufferInt} / {@code Long} /
 * {@code Double} answered the array's zero padding ({@code 0} / {@code 0.0}) at {@code size()},
 * silently. (The buffer {@code DataBufferFactory.createForRange} hands out is trimmed to its
 * expected size, which is why a read past it threw already — the array, not a check.)
 * </p>
 */
class DataBufferOutOfRangeReadTest
{

    /** Past the initial capacity of 512 of the array buffers. */
    private static final int N = 600;

    static Stream<Arguments> buffers()
    {
        DataBufferInt ints = new DataBufferInt();
        DataBufferLong longs = new DataBufferLong();
        DataBufferDouble doubles = new DataBufferDouble();
        for (int i = 0; i < N; i++)
        {
            ints.addValue(i);
            longs.addValue((long) i);
            doubles.addValue(i + 0.5);
        }
        return Stream.of(Arguments.of(Named.of("DataBufferInt", ints)),
                Arguments.of(Named.of("DataBufferLong", longs)),
                Arguments.of(Named.of("DataBufferDouble", doubles)));
    }


    @ParameterizedTest
    @MethodSource("buffers")
    void aReadAtSizeThrows(IDataBufferNumeric aBuffer)
    {
        int size = aBuffer.size();
        assertTrue(size == N, "filled by growth to " + N + ", size is " + size);
        // the control: the last element reads
        assertDoesNotThrow(() -> aBuffer.getValue(size - 1));
        assertDoesNotThrow(() -> aBuffer.isMissing(size - 1));
        assertDoesNotThrow(() -> aBuffer.hashCodeAt(size - 1));
        assertDoesNotThrow(() -> aBuffer.getValueAsLong(size - 1));

        for (int past : List.of(size, size + 1, size + 100))
        {
            assertThrows(IndexOutOfBoundsException.class, () -> aBuffer.getValue(past),
                    "getValue(" + past + ")");
            assertThrows(IndexOutOfBoundsException.class, () -> aBuffer.isMissing(past),
                    "isMissing(" + past + ")");
            assertThrows(IndexOutOfBoundsException.class, () -> aBuffer.hashCodeAt(past),
                    "hashCodeAt(" + past + ")");
            assertThrows(IndexOutOfBoundsException.class, () -> aBuffer.getValueAsLong(past),
                    "getValueAsLong(" + past + ")");
            assertThrows(IndexOutOfBoundsException.class, () -> aBuffer.getValueAsDouble(past),
                    "getValueAsDouble(" + past + ")");
            assertThrows(IndexOutOfBoundsException.class, () -> aBuffer.getValueAsInt(past),
                    "getValueAsInt(" + past + ")");
            assertThrows(IndexOutOfBoundsException.class, () -> aBuffer.getValueAsShort(past),
                    "getValueAsShort(" + past + ")");
            assertThrows(IndexOutOfBoundsException.class, () -> aBuffer.getValueAsByte(past),
                    "getValueAsByte(" + past + ")");
        }
        // a negative index is out of range the same way
        assertThrows(IndexOutOfBoundsException.class, () -> aBuffer.getValue(-1));
    }
}
