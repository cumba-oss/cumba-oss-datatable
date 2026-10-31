package net.cumba.datatable.impl.databuffer;

import net.cumba.datatable.values.DataValueType;

/**
 * Default {@link DataBufferFactory}. Returns plain-array buffers — no compression, no factor
 * coding. Mapping (v1):
 * <ul>
 * <li>{@link DataValueType#DOUBLE} → {@link DataBufferDouble} (double[], NaN missing)</li>
 * <li>{@link DataValueType#LONG} → {@link DataBufferLong} (long[], MIN_VALUE sentinel plus a lazy
 * per-row code table)</li>
 * <li>everything else → {@link DataBufferObject} (Object[], null missing) —
 * {@link DataValueType#BOOLEAN} included: it stores the {@code Boolean} it is given (and the
 * {@code MissingValue} of a missing cell), so {@code getValue} answers the {@code Boolean} and
 * {@code hashCodeAt} its hash, as the internal twin's factor buffer does (FL-b W1 A6-5; a
 * {@code DataBufferInt} answered {@code Long} 1 / 0)</li>
 * </ul>
 * Range-backed buffers ({@link #createForRange(long, long)}) pick int- vs long-backed storage from
 * the value range.
 */
public final class DefaultDataBufferFactory implements DataBufferFactory
{

    public static final DefaultDataBufferFactory INSTANCE = new DefaultDataBufferFactory();

    private DefaultDataBufferFactory()
    {
    }


    @Override
    public IDataBuffer createColumnBuffer(DataValueType aType)
    {
        if (aType == null)
        {
            return new DataBufferObject();
        }
        return switch (aType)
        {
        case DOUBLE -> new DataBufferDouble();
        case LONG -> new DataBufferLong();
        default -> new DataBufferObject();
        };
    }


    @Override
    public IDataBufferNumeric createForRange(long aMin, long aMax)
    {
        if (aMax < aMin)
        {
            throw new IllegalArgumentException(
                    "aMax (" + aMax + ") must be >= aMin (" + aMin + ")");
        }
        // int[] suffices when both endpoints fit in int (above MIN_VALUE, which is the raw
        // missing sentinel and would cost the code table, and at or below MAX_VALUE).
        if (aMin > Integer.MIN_VALUE && aMax <= Integer.MAX_VALUE)
        {
            return new DataBufferInt();
        }
        return new DataBufferLong();
    }
}
