package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.Arrays;
import java.util.Objects;

/**
 * The contract's bit-packed {@link INumericBuffer} ({@code PLAN-datatable-api-for-engine-mq13} R7,
 * D-6): the packing rule of the internal datatable's bit-packed numeric buffer — the bits per value
 * a value count needs, values laid end to end over a {@code long[]} (a value may span two words),
 * room for 512 values at first and growth by half the length — with the offset of its adjusting
 * buffer for a range not starting at zero. Same values, same memory as the internal buffer; no
 * datatable storage class is involved.
 */
final class PackedNumericBuffer implements INumericBuffer
{

    private static final int BITS_PER_LONG = 64;

    private static final int INITIAL_VALUES = 512;

    /** The soft maximum array length the implementation's buffers grow to. */
    private static final int SOFT_MAX_ARRAY_LENGTH = Integer.MAX_VALUE - 8;

    private final long offset;

    private final int bitsPerValue;

    private final long valueMask;

    private long[] values;

    private int size;

    private PackedNumericBuffer(long aOffset, int aBitsPerValue)
    {
        offset = aOffset;
        bitsPerValue = aBitsPerValue;
        valueMask = (1L << aBitsPerValue) - 1L;
        values = new long[arrayLengthFor(INITIAL_VALUES)];
    }


    /**
     * The buffer for {@code [aMin, aMax]} (see {@link INumericBuffer#forRange(long, long)}).
     *
     * @param aMin
     *            the smallest value.
     * @param aMax
     *            the largest value.
     * @return the empty buffer.
     */
    static PackedNumericBuffer forRange(long aMin, long aMax)
    {
        if (aMax < aMin)
        {
            throw new IllegalArgumentException(
                    "aMax (" + aMax + ") must be >= aMin (" + aMin + ")");
        }
        long valueCount;
        try
        {
            valueCount = Math.incrementExact(Math.subtractExact(aMax, aMin));
        }
        catch (ArithmeticException e)
        {
            throw new IllegalArgumentException(
                    "Range [" + aMin + ", " + aMax + "] exceeds Long.MAX_VALUE", e);
        }
        // ceil(log2(valueCount)), one bit at least; valueCount <= Long.MAX_VALUE keeps it <= 63
        int bits = valueCount <= 2 ? 1 : BITS_PER_LONG - Long.numberOfLeadingZeros(valueCount - 1);
        return new PackedNumericBuffer(aMin, bits);
    }


    private int arrayLengthFor(int aValueCount)
    {
        long totalBits = (long) aValueCount * bitsPerValue;
        return (int) ((totalBits + BITS_PER_LONG - 1) / BITS_PER_LONG);
    }


    private static int newLength(int aOldLength, int aMinGrowth, int aPrefGrowth)
    {
        int prefLength = aOldLength + Math.max(aMinGrowth, aPrefGrowth); // might overflow
        if (0 < prefLength && prefLength <= SOFT_MAX_ARRAY_LENGTH)
        {
            return prefLength;
        }
        if (aOldLength < SOFT_MAX_ARRAY_LENGTH)
        {
            return SOFT_MAX_ARRAY_LENGTH;
        }
        throw new OutOfMemoryError("Required length is too large");
    }


    @Override
    public int size()
    {
        return size;
    }


    @Override
    public void setExpectedSize(int aLength)
    {
        int len = arrayLengthFor(aLength);
        if (values.length < len)
        {
            values = Arrays.copyOf(values, len);
        }
    }


    @Override
    public void addValue(long aValue)
    {
        long stored = aValue - offset;
        if (stored < 0 || stored > valueMask)
        {
            throw new IllegalArgumentException("Invalid value: " + aValue);
        }
        int index = size;
        int len = arrayLengthFor(index + 1);
        if (values.length < len)
        {
            int oldLen = values.length;
            values = Arrays.copyOf(values, newLength(oldLen, len - oldLen, oldLen >> 1));
        }
        long bitOffset = (long) index * bitsPerValue;
        int longIndex = (int) (bitOffset >>> 6);
        int bitPos = (int) (bitOffset & 63);
        values[longIndex] = (values[longIndex] & ~(valueMask << bitPos))
                | ((stored & valueMask) << bitPos);
        if (bitPos + bitsPerValue > BITS_PER_LONG)
        {
            int bitsInFirst = BITS_PER_LONG - bitPos;
            long secondMask = (1L << (bitsPerValue - bitsInFirst)) - 1;
            values[longIndex + 1] = (values[longIndex + 1] & ~secondMask)
                    | ((stored >>> bitsInFirst) & secondMask);
        }
        size = index + 1;
    }


    @Override
    public long getValueAsLong(int aIndex)
    {
        Objects.checkIndex(aIndex, size);
        long bitOffset = (long) aIndex * bitsPerValue;
        int longIndex = (int) (bitOffset >>> 6);
        int bitPos = (int) (bitOffset & 63);
        long stored;
        if (bitPos + bitsPerValue <= BITS_PER_LONG)
        {
            stored = (values[longIndex] >>> bitPos) & valueMask;
        }
        else
        {
            int bitsInFirst = BITS_PER_LONG - bitPos;
            long firstPart = values[longIndex] >>> bitPos;
            long secondPart = values[longIndex + 1] & ((1L << (bitsPerValue - bitsInFirst)) - 1);
            stored = firstPart | (secondPart << bitsInFirst);
        }
        return stored + offset;
    }


    @Override
    public long getEstimatedMemoryBytes()
    {
        return (long) values.length * Long.BYTES;
    }
}
