package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

/**
 * A growable buffer of non-negative whole numbers in a range known up front — the row maps and
 * level codes the conformance engine builds (row indexes, factor codes) — read back by position
 * without boxing ({@code PLAN-datatable-api-for-engine-mq13} R6). It is the engine's view of the
 * implementation's numeric buffers: each datatable twin's numeric buffer interface extends it, and
 * {@link #forRange(long, long)} builds the contract's own bit-packed buffer, so an engine names no
 * implementation class.
 */
public interface INumericBuffer
{

    /**
     * A new, empty buffer for values in {@code [aMin, aMax]}, packed into as few bits per value as
     * the range needs (the rule of the implementation's bit-packed buffer: one bit for one or two
     * distinct values, else {@code ceil(log2(aMax - aMin + 1))}), offset by {@code aMin}. As in the
     * implementation buffer, {@link #addValue(long)} checks the packed width, not {@code aMax}: a
     * value up to {@code aMin + 2^bits - 1} is accepted too.
     *
     * @param aMin
     *            the smallest value the buffer accepts.
     * @param aMax
     *            the largest value the buffer accepts.
     * @return the empty buffer.
     * @throws IllegalArgumentException
     *             when {@code aMax < aMin}, or when the range holds more than
     *             {@link Long#MAX_VALUE} values.
     */
    static INumericBuffer forRange(long aMin, long aMax)
    {
        return PackedNumericBuffer.forRange(aMin, aMax);
    }


    /**
     * The number of values held.
     *
     * @return the size.
     */
    int size();


    /**
     * Reserves room for the given number of values, so adding up to that many grows nothing.
     *
     * @param aLength
     *            the expected number of values.
     */
    void setExpectedSize(int aLength);


    /**
     * Adds a value at the end (position {@link #size()}).
     *
     * @param aValue
     *            the value.
     * @throws IllegalArgumentException
     *             when the value is below the range's minimum or past the packed width.
     */
    void addValue(long aValue);


    /**
     * The value at a position.
     *
     * @param aIndex
     *            the position, {@code 0 <= aIndex < size()}.
     * @return the value.
     * @throws IndexOutOfBoundsException
     *             when the position is not below {@link #size()}.
     */
    long getValueAsLong(int aIndex);


    /**
     * The estimated heap footprint of the buffer's storage, in bytes — an estimate for cache
     * admission and diagnostics, not a JVM measurement.
     *
     * @return the estimate.
     */
    long getEstimatedMemoryBytes();
}
