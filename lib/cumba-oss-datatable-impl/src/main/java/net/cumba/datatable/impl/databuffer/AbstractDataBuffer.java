package net.cumba.datatable.impl.databuffer;

import net.cumba.datatable.values.DataValueBoolean;
import net.cumba.datatable.values.DataValueDouble;
import net.cumba.datatable.values.DataValueLong;
import net.cumba.datatable.values.DataValueMissing;
import net.cumba.datatable.values.DataValueOther;
import net.cumba.datatable.values.DataValueString;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * Abstract implementation of a IDataBuffer.
 *
 */
public abstract class AbstractDataBuffer implements IDataBuffer
{

    /**
     * The is a soft maximum length. It is near the absolute technical maximum of a single array
     * length what is 2^31 {@link Integer#MAX_VALUE}.
     */
    public static final int SOFT_MAX_ARRAY_LENGTH = Integer.MAX_VALUE - 8;

    /**
     * Determine the next length of the array if it needs to grow above the current size. This
     * method is taken from jdk.internal.util.ArraysSupport#newLength.
     *
     * @param oldLength
     *            the old length of the array.
     * @param minGrowth
     *            the minimum size to grow for.
     * @param prefGrowth
     *            the preferred size to grow to.
     * @return the new target size of the array.
     */
    protected int newLength(int oldLength, int minGrowth, int prefGrowth)
    {
        int prefLength = oldLength + Math.max(minGrowth, prefGrowth); // might overflow
        if (0 < prefLength && prefLength <= SOFT_MAX_ARRAY_LENGTH)
        {
            return prefLength;
        }
        else if (oldLength < SOFT_MAX_ARRAY_LENGTH)
        {
            return SOFT_MAX_ARRAY_LENGTH;
        }
        throw new OutOfMemoryError("Required length is too large");
    }

    /**
     * The current number of elements in the buffer. This might be less then the size of the value
     * array.<br/>
     * This value should be updates in {@link #setValue(int, Object)}
     */
    protected int size;

    @Override
    public int size()
    {
        return size;
    }


    @Override
    public void addValue(@Nullable Object aElement)
    {
        setValue(size(), aElement);
    }


    @Override
    public IDataValue getDataValue(int aIndex, DataValueType aType)
    {
        if (aIndex >= size())
        {
            return new DataValueMissing(MissingValue.MIS_ERROR);
        }
        return createDataValue(aIndex, aType);
    }


    /**
     * Create an {@link IDataValue} for the value at the given index. This method is called by
     * {@link #getDataValue(int, DataValueType)} after the bounds check. Subclasses can override
     * this to provide optimized implementations.
     *
     * @param aIndex
     *            the index of the value.
     * @param aType
     *            the expected type of the value.
     * @return the data value.
     */
    protected IDataValue createDataValue(int aIndex, DataValueType aType)
    {
        Object val = getValue(aIndex);
        if (val instanceof MissingValue mv)
        {
            return new DataValueMissing(mv);
        }

        return switch (aType)
        {
        case BOOLEAN ->
        {
            if (val instanceof Boolean bv)
            {
                yield new DataValueBoolean(bv);
            }
            yield new DataValueMissing(MissingValue.MIS_ERROR);
        }
        case DOUBLE ->
        {
            if (val instanceof Number num)
            {
                double d = num.doubleValue();
                if (Double.isNaN(d))
                {
                    // A boxed NaN is a missing carrier, never a present number: decoded as the LONG
                    // arm below and AbstractNumericDataBuffer decode it (forNaN: MIS for a bare
                    // NaN, MIS_UNKNOWN for an unrecognised payload, BNM N1). It answered a present
                    // DataValueDouble(NaN) until DL2 (PACK J 2026-10-25), which GroupKeyPolicy
                    // keyed
                    // as MIS while DataValueSupport.getMissingValue read MIS_UNKNOWN -- one cell,
                    // two missing values, depending on the buffer that held it. Ported from
                    // cumba-datatable.
                    yield new DataValueMissing(MissingValue.forNaN(d));
                }
                yield new DataValueDouble(d);
            }
            yield new DataValueMissing(MissingValue.MIS_ERROR);
        }
        case LONG ->
        {
            if (val instanceof Number num)
            {
                double nan = num.doubleValue();
                if (Double.isNaN(nan))
                {
                    // ⛔ A boxed NaN used to read back as a PRESENT DataValueLong(0): (long) NaN is
                    // 0 and DataValueLong has no isMissingOrInvalid override, so a missing cell
                    // became a plausible clinical number. Latent here -- DataBufferLong refuses a
                    // NaN, so only a DataBufferObject behind a custom factory or a direct typed
                    // call can hold one -- and ported from cumba-datatable. Decoded with forNaN:
                    // the payload's constant, MIS for a BARE NaN (owner ruling E5, "NaN should get
                    // mis"), MIS_UNKNOWN for an unrecognised payload (ruling N1).
                    yield new DataValueMissing(MissingValue.forNaN(nan));
                }
                yield new DataValueLong(num.longValue());
            }
            yield new DataValueMissing(MissingValue.MIS_ERROR);
        }
        case MISSING ->
        {
            // missing is already handled before so if we are here this is an error
            yield new DataValueMissing(MissingValue.MIS_ERROR);
        }
        case STRING ->
        {
            if (val == null)
            {
                // ⭐ Owner ruling 2026-09-18: "null char cell is MissingValue.MIS". A null cell
                // carries no value, and whether a cell is missing cannot depend on the column's
                // type — the same principle as the MissingValue check above this switch. This arm
                // used to answer DataValueString(""), so the SAME null read as missing through
                // IDataTable's default wrap (DataValueSupport.getAsDataValue(null, STRING) ->
                // DataValueMissing(MIS)) and as a blank non-missing string through a buffer-backed
                // column.
                //
                // ⚠ This is NOT "a blank character cell is missing". A stored "" stays
                // DataValueString("") and stays non-missing: the formats that cannot express a
                // character null — CSV, CDT, XLSX, SAS7BDAT, XPT — deliberately store "" for a
                // blank field, and those providers are unchanged. Only a raw null is affected,
                // and the formats that CAN express one (Dataset-JSON, Parquet) already store
                // MissingValue.MIS themselves.
                yield new DataValueMissing(MissingValue.MIS);
            }
            if (val instanceof Number num && Double.isNaN(num.doubleValue()))
            {
                // ⛔ A boxed NaN used to read back as a PRESENT DataValueString("NaN"). Decoded as
                // the LONG arm decodes it (MissingValue.forNaN; a BARE NaN is MIS by ruling E5).
                // Ported from cumba-datatable.
                yield new DataValueMissing(MissingValue.forNaN(num.doubleValue()));
            }
            yield new DataValueString(val.toString());
        }
        case OTHER ->
        {
            if (val == null)
            {
                yield new DataValueMissing(MissingValue.MIS_ERROR);
            }
            if (val instanceof Number num && Double.isNaN(num.doubleValue()))
            {
                // ⛔ DataValueOther(boxedNaN) answers isMissingOrInvalid() == false. Decoded as the
                // LONG arm decodes it (MissingValue.forNaN; a BARE NaN is MIS by ruling E5).
                // Ported from cumba-datatable.
                yield new DataValueMissing(MissingValue.forNaN(num.doubleValue()));
            }
            yield new DataValueOther(val);
        }
        };
    }

}
