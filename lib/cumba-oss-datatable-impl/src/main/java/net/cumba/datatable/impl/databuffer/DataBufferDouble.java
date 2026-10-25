package net.cumba.datatable.impl.databuffer;

import java.util.Arrays;
import java.util.Objects;

import net.cumba.datatable.values.DataValueDouble;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * A numeric data buffer that stores values in an internal {@code double[]}. This is the primary
 * buffer for floating-point data. {@link Double#NaN} is reserved as the missing-value encoding; the
 * specific {@link MissingValue} variant is recovered from the NaN payload via
 * {@link MissingValue#forValue(double, MissingValue)}.
 */
public class DataBufferDouble extends AbstractNumericDataBuffer
{

    private double[] values = new double[500];

    protected void ensureCapacity(int aValueCount)
    {
        int oldLen = values.length;

        if (oldLen >= aValueCount)
        {
            // array is big enough
            return;
        }
        int newCapacity = newLength(oldLen, aValueCount - oldLen, oldLen >> 1);

        values = Arrays.copyOf(values, newCapacity);

    }


    @Override
    public boolean canStore(@Nullable Object aValue)
    {
        if (aValue instanceof MissingValue)
        {
            return true;
        }

        if (!(aValue instanceof Number num))
        {
            return false;
        }

        if (aValue instanceof Long)
        {
            // we can't store all long values so we need to check.
            // ⚠ The round trip has to come back through long: comparing the double against the
            // long promotes the long to double first, so `dblVal == longVal` is the tautology
            // `(double) v == (double) v` and was true for EVERY long - including the ones the
            // check exists to reject. 2^53+1 was accepted and read back as 2^53. Same predicate
            // as canStoreLong below, which always had it right.
            return canStoreLong(num.longValue());
        }
        // we can store all other numbers (expecting only primitive type numbers are used)
        return true;
    }


    @Override
    public boolean canStoreDouble(double aValue)
    {
        return true;
    }


    @Override
    public boolean canStoreLong(long aValue)
    {
        double dblVal = aValue;
        return aValue == (long) dblVal;
    }


    @Override
    public void setExpectedSize(int aLength)
    {
        values = Arrays.copyOf(values, aLength);
    }


    /**
     * Store a double, as {@link DataValueDouble#normalizeForStore(double)} answers it. ⭐ A
     * {@code -0.0} is stored as {@code 0.0} &mdash; owner direction {@code NZL O1}
     * (PLAN-negative-zero-on-load, <i>"a -0.0 gets read as 0.0"</i>). ⭐ A bare NaN
     * ({@link MissingValue#isBareNaN(double)}) is stored as {@link MissingValue#MIS}'s payload
     * &mdash; owner rulings E5 (<i>"NaN should get mis"</i>) and N2 (b), store time &mdash; so
     * {@link #getValue(int)}, {@link #hashCodeAt(int)} and the typed read agree on {@code MIS} by
     * construction. Every other value, every other NaN included, is stored as given.
     * {@link #setValue(int, Object)} and {@link #setLongValue(int, long)} route here.
     */
    @Override
    public void setDoubleValue(int aIndex, double aValue)
    {
        int newSize = aIndex + 1;
        ensureCapacity(newSize);
        values[aIndex] = DataValueDouble.normalizeForStore(aValue);
        size = Math.max(size, newSize);
    }


    @Override
    public void setLongValue(int aIndex, long aValue) throws IllegalArgumentException
    {
        if (!canStoreLong(aValue))
        {
            throw new IllegalArgumentException("Invalid value: " + aValue);
        }
        setDoubleValue(aIndex, (double) aValue);
    }


    @Override
    public void setValue(int aIndex, @Nullable Object aValue)
    {
        if (!canStore(aValue))
        {
            throw new IllegalArgumentException("Invalid value: " + aValue);
        }

        if (aValue instanceof MissingValue mv)
        {
            setDoubleValue(aIndex, mv.asDouble());
        }
        else if (aValue instanceof Number num)
        {
            setDoubleValue(aIndex, num.doubleValue());
        }
        else
        {
            // canStore already rejected null and non-Number values above.
            throw new IllegalArgumentException("Invalid value: " + aValue);
        }
    }


    @Override
    public Object getValue(int aIndex)
    {
        double dblVal = getValueAsDouble(aIndex);
        if (Double.isNaN(dblVal))
        {
            MissingValue mis = MissingValue.forValue(dblVal, null);
            if (mis != null)
            {
                return mis;
            }
        }
        return dblVal;
    }


    @Override
    public boolean isMissing(int aIndex)
    {
        return Double.isNaN(values[Objects.checkIndex(aIndex, size)]);
    }


    @Override
    public int hashCodeAt(int aIndex)
    {
        double v = values[Objects.checkIndex(aIndex, size)];
        if (Double.isNaN(v))
        {
            int h = MissingValue.hashCodeForNan(v);
            if (h != 0)
            {
                return h;
            }
            // unknown NaN payload — fall through to the numeric hash
        }
        return Double.hashCode(v);
    }


    @Override
    public double getValueAsDouble(int aIndex)
    {
        return values[Objects.checkIndex(aIndex, size)];
    }


    @Override
    public long getValueAsLong(int aIndex)
    {
        return (long) values[Objects.checkIndex(aIndex, size)];
    }


    @Override
    public int getValueAsInt(int aIndex)
    {
        return (int) values[Objects.checkIndex(aIndex, size)];
    }


    @Override
    public byte getValueAsByte(int aIndex)
    {
        return (byte) values[Objects.checkIndex(aIndex, size)];
    }


    @Override
    public short getValueAsShort(int aIndex)
    {
        return (short) values[Objects.checkIndex(aIndex, size)];
    }


    @Override
    public double[] getValuesAsDouble(int aStart, int aEnd)
    {
        int start = Math.max(0, aStart);
        int size = size();
        int end = aEnd < 0 ? size : Math.min(aEnd, size);
        int count = end - start;
        if (count < 1)
        {
            return new double[0];
        }
        double[] res = new double[count];
        System.arraycopy(values, start, res, 0, count);
        return res;
    }


    @Override
    public void trimToSize()
    {
        if (values.length > size)
        {
            values = Arrays.copyOf(values, size);
        }
    }


    @Override
    public long getEstimatedMemoryBytes()
    {
        return (long) size * Double.BYTES;
    }
}
