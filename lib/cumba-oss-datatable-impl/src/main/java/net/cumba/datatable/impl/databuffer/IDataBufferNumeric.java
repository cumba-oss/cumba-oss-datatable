package net.cumba.datatable.impl.databuffer;

import net.cumba.datatable.INumericBuffer;

/**
 * A {@link IDataBuffer} for numeric values. This defines some extra conversion methods and allows
 * to set and restore values without boxing.
 *
 * <p>
 * Every reader of a numeric buffer — the primitive reads here and {@link #getValue(int)},
 * {@link #isMissing(int)}, {@link #hashCodeAt(int)} — throws an {@link IndexOutOfBoundsException}
 * for an index at or past {@link #size()}: the storage behind a buffer may be longer than its
 * element count (growth by {@code addValue}, bit packing), and what lies there is padding, not a
 * value (owner ruling DL-Q1 (a), 2026-10-24; both twins).
 * </p>
 *
 * <p>
 * Every numeric buffer is an {@link INumericBuffer}, the contract's view of it that the engine
 * names ({@code PLAN-datatable-api-for-engine-mq13} R8).
 * </p>
 */
public interface IDataBufferNumeric extends IDataBuffer, INumericBuffer
{

    /**
     * {@inheritDoc}
     *
     * <p>
     * {@link IDataBuffer}'s default; re-declared because {@link INumericBuffer} declares the method
     * abstract (JLS 9.4.1.3).
     * </p>
     */
    @Override
    default void addValue(long aValue)
    {
        IDataBuffer.super.addValue(aValue);
    }


    /**
     * {@inheritDoc}
     *
     * <p>
     * {@link IDataBuffer}'s default; re-declared because {@link INumericBuffer} declares the method
     * abstract (JLS 9.4.1.3).
     * </p>
     */
    @Override
    default long getEstimatedMemoryBytes()
    {
        return IDataBuffer.super.getEstimatedMemoryBytes();
    }


    /**
     * Check if this data buffer can store the given double value in a way, that the same value is
     * retrieved by {@link #getValueAsDouble(int)}.
     *
     * @param aValue
     *            the value to be stored.
     * @return true if the value can be stored.
     */
    boolean canStoreDouble(double aValue);


    /**
     * Check if this data buffer can store the given value in a way, that the same value is
     * retrieved by {@link #getValueAsLong(int)}.
     *
     * @param aValue
     *            the value to be stored.
     * @return true if the value can be stored.
     */
    boolean canStoreLong(long aValue);


    /**
     * Set the given double as value at the given position.
     *
     * @param aIndex
     *            the index to set the given value at.
     * @param aValue
     *            the value to set.
     * @throws IllegalArgumentException
     *             in case the given value can not be stored in this buffer.
     */
    void setDoubleValue(int aIndex, double aValue) throws IllegalArgumentException;


    /**
     * Set the given long as value at the given position.
     *
     * @param aIndex
     *            the index to set the given value at.
     * @param aValue
     *            the value to set.
     * @throws IllegalArgumentException
     *             in case the given value can not be stored in this buffer.
     */
    void setLongValue(int aIndex, long aValue) throws IllegalArgumentException;


    /**
     * Retrieve the value at the given position as a double.
     *
     * @param aIndex
     *            the index to retrieve the value from.
     * @return the value currently stored at the given position as a primitive double.
     * @throws IndexOutOfBoundsException
     *             if {@code aIndex} is negative or not below {@link #size()}: a read past the last
     *             element is a caller bug, never a value (owner ruling DL-Q1 (a), 2026-10-24).
     */
    double getValueAsDouble(int aIndex);


    /**
     * Retrieve the value at the given position as a long.
     *
     * @param aIndex
     *            the index to retrieve the value from.
     * @return the value currently stored at the given position as a primitive long.
     * @throws IndexOutOfBoundsException
     *             if {@code aIndex} is negative or not below {@link #size()}: a read past the last
     *             element is a caller bug, never a value (owner ruling DL-Q1 (a), 2026-10-24).
     */
    @Override
    long getValueAsLong(int aIndex);


    /**
     * Retrieve the value at the given position as a int.
     *
     * @param aIndex
     *            the index to retrieve the value from.
     * @return the value currently stored at the given position as a primitive int.
     * @throws IndexOutOfBoundsException
     *             if {@code aIndex} is negative or not below {@link #size()}: a read past the last
     *             element is a caller bug, never a value (owner ruling DL-Q1 (a), 2026-10-24).
     */
    default int getValueAsInt(int aIndex)
    {
        return (int) getValueAsDouble(aIndex);
    }


    /**
     * Retrieve the value at the given position as a short.
     *
     * @param aIndex
     *            the index to retrieve the value from.
     * @return the value currently stored at the given position as a primitive short.
     * @throws IndexOutOfBoundsException
     *             if {@code aIndex} is negative or not below {@link #size()}: a read past the last
     *             element is a caller bug, never a value (owner ruling DL-Q1 (a), 2026-10-24).
     */
    default short getValueAsShort(int aIndex)
    {
        return (short) getValueAsDouble(aIndex);
    }


    /**
     * Retrieve the value at the given position as a byte.
     *
     * @param aIndex
     *            the index to retrieve the value from.
     * @return the value currently stored at the given position as a primitive byte.
     * @throws IndexOutOfBoundsException
     *             if {@code aIndex} is negative or not below {@link #size()}: a read past the last
     *             element is a caller bug, never a value (owner ruling DL-Q1 (a), 2026-10-24).
     */
    default byte getValueAsByte(int aIndex)
    {
        return (byte) getValueAsDouble(aIndex);
    }


    /**
     * Retrieve multiple values of the buffer as an array of int.
     *
     * @param aStart
     *            the index of the first value to include in the result.
     * @param aEnd
     *            the index of the first value to not include in the result anymore.
     * @return an array with the requested values.
     */
    default int[] getValuesAsInt(int aStart, int aEnd)
    {
        int start = Math.max(0, aStart);
        int size = size();
        int end = aEnd < 0 ? size : Math.min(aEnd, size);
        int count = end - start;
        if (count < 1)
        {
            return new int[0];
        }

        int[] res = new int[count];
        for (int i = 0; i < count; i++)
        {
            res[i] = getValueAsInt(i + start);
        }
        return res;
    }


    /**
     * Retrieve multiple values of the buffer as an array of long.
     *
     * @param aStart
     *            the index of the first value to include in the result.
     * @param aEnd
     *            the index of the first value to not include in the result anymore.
     * @return an array with the requested values.
     */
    default long[] getValuesAsLong(int aStart, int aEnd)
    {
        int start = Math.max(0, aStart);
        int size = size();
        int end = aEnd < 0 ? size : Math.min(aEnd, size);
        int count = end - start;
        if (count < 1)
        {
            return new long[0];
        }
        long[] res = new long[count];
        for (int i = 0; i < count; i++)
        {
            res[i] = getValueAsLong(i + start);
        }
        return res;
    }


    /**
     * Retrieve multiple values of the buffer as an array of double.
     *
     * @param aStart
     *            the index of the first value to include in the result.
     * @param aEnd
     *            the index of the first value to not include in the result anymore.
     * @return an array with the requested values.
     */
    default double[] getValuesAsDouble(int aStart, int aEnd)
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
        for (int i = 0; i < count; i++)
        {
            res[i] = getValueAsDouble(i + start);
        }
        return res;
    }
}
