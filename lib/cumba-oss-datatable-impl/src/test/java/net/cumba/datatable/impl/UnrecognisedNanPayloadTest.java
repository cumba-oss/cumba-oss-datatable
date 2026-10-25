package net.cumba.datatable.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.impl.databuffer.DataBufferDouble;
import net.cumba.datatable.impl.databuffer.DataBufferObject;
import net.cumba.datatable.impl.databuffer.IDataBuffer;
import net.cumba.datatable.values.DataValueMissing;
import net.cumba.datatable.values.DataValueSupport;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.GroupKeyPolicy;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * DL2 (PLAN-bugfix-datatable-formats-leftovers) and the object-arm decode of MO6
 * (PLAN-corej-memory-footprint §2.5): a NaN whose payload decodes to no {@link MissingValue} and is
 * not bare is {@link MissingValue#MIS_UNKNOWN} — ruling BNM N1, <i>"other payloads keep
 * MIS_UNKNOWN"</i> — on EVERY channel and in EVERY buffer that can hold one: the raw
 * {@code getValue} of the double-storing buffers, the typed {@code getDataValue} of every buffer
 * (the object arm included, which used to answer a present {@code DataValueDouble(NaN)}), the key
 * identity, and the stable hash.
 *
 * <p>
 * Before the fix the same cell answered three ways: {@code DataBufferDouble} handed out the raw NaN
 * from {@code getValue} ({@code MissingValue.forValue(v, null)} is null for such a payload), the
 * numeric typed arm answered {@code MIS_UNKNOWN}, and the object typed arm a present
 * {@code DataValueDouble(NaN)} that {@code GroupKeyPolicy} keyed as {@code MIS} — so one source
 * value keyed differently depending on the buffer that held it.
 * </p>
 */
class UnrecognisedNanPayloadTest
{

    /**
     * Neither bare nor a payload any MissingValue encodes (the payload byte, bits 50..43, is 0).
     */
    static final double UNRECOGNISED = Double.longBitsToDouble(0x7FF8_0000_0000_0123L);

    private record Shape(String label, IDataBuffer buffer, boolean decodesRaw)
    {
    }

    private static IDataBuffer filled(IDataBuffer aBuffer, Object... aValues)
    {
        for (int i = 0; i < aValues.length; i++)
        {
            aBuffer.setValue(i, aValues[i]);
        }
        return aBuffer;
    }


    /** Every buffer that can hold a NaN, each with the unrecognised payload at row 1. */
    private static List<Shape> shapes()
    {
        List<Shape> s = new ArrayList<>();
        s.add(new Shape("DataBufferDouble", filled(new DataBufferDouble(), 1.5, UNRECOGNISED),
                true));
        // the object-holding buffer hands a stored object out as it is (raw channel): only the
        // typed read, the key identity and the column's missing tests decode it
        s.add(new Shape("DataBufferObject", filled(new DataBufferObject(), 1.5, UNRECOGNISED),
                false));
        return s;
    }


    private static CachedDataTableColumn inject(DataValueType aType, IDataBuffer aBuffer)
    {
        CachedDataTableColumn col = new CachedDataTableColumn(0, aType);
        col.dataBuffer = aBuffer;
        col.setTableRowCount(aBuffer.size());
        return col;
    }


    @Test
    void thePayloadIsUnrecognisedAndNotBare()
    {
        // a vacuity guard: the probe must be the N1 case, not a marker or a bare NaN
        assertNull(MissingValue.forValue(UNRECOGNISED, null), "must be unrecognised");
        assertTrue(!MissingValue.isBareNaN(UNRECOGNISED), "must not be bare");
    }


    @Test
    void everyChannelOfEveryBufferAnswersMisUnknown()
    {
        List<String> failures = new ArrayList<>();
        for (Shape shape : shapes())
        {
            IDataBuffer buf = shape.buffer();
            int row = buf.size() - 1;
            if (shape.decodesRaw())
            {
                Object raw = buf.getValue(row);
                if (raw != MissingValue.MIS_UNKNOWN)
                {
                    failures.add(shape.label() + ": getValue answered " + raw);
                }
                if (buf.hashCodeAt(row) != MissingValue.MIS_UNKNOWN.hashCodeStable())
                {
                    failures.add(shape.label() + ": hashCodeAt is not MIS_UNKNOWN's stable hash");
                }
            }
            for (DataValueType type : List.of(DataValueType.DOUBLE, DataValueType.LONG,
                    DataValueType.STRING))
            {
                String where = shape.label() + " in a " + type + " column";
                CachedDataTableColumn col = inject(type, buf);
                IDataValue dv = col.getDataValue(row);
                if (!(dv instanceof DataValueMissing m && m.getValue() == MissingValue.MIS_UNKNOWN))
                {
                    failures.add(where + ": getDataValue answered " + dv.getClass().getSimpleName()
                            + " " + dv);
                }
                Object identity = GroupKeyPolicy.KEEP_MISSING_KEYS.keyIdentity(dv);
                if (identity != MissingValue.MIS_UNKNOWN)
                {
                    failures.add(where + ": key identity " + identity);
                }
                if (DataValueSupport.getMissingValue(dv) != MissingValue.MIS_UNKNOWN)
                {
                    failures.add(where + ": DataValueSupport.getMissingValue "
                            + DataValueSupport.getMissingValue(dv));
                }
                if (!col.isMissingOrNull(row) || !col.isEmptyOrMissing(row))
                {
                    failures.add(where + ": the column's missing tests call it present");
                }
                if (shape.decodesRaw() && col.getValue(row) != MissingValue.MIS_UNKNOWN)
                {
                    failures.add(where + ": the column's getValue answered " + col.getValue(row));
                }
            }
        }
        assertEquals(List.of(), failures);
    }


    @Test
    void theRawAnswerOfADoubleStoringBufferIsTheTypedAnswer()
    {
        // DL2's own assertion: getValue equals getDataValue's missing, per double-storing buffer
        for (Shape shape : shapes())
        {
            if (!shape.decodesRaw())
            {
                continue;
            }
            IDataBuffer buf = shape.buffer();
            int row = buf.size() - 1;
            DataValueMissing typed = assertInstanceOf(DataValueMissing.class,
                    buf.getDataValue(row, DataValueType.DOUBLE), shape.label());
            assertSame(typed.getValue(), buf.getValue(row), shape.label());
        }
    }
}
