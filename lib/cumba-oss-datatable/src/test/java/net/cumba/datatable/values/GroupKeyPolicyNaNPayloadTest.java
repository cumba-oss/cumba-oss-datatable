package net.cumba.datatable.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * RB1 #7 (PACK J J-b), ruling BNM N1: a NaN whose payload encodes no marker and that is not bare is
 * an unexpected state, {@link MissingValue#MIS_UNKNOWN} -- {@link MissingValue#forNaN(double)} says
 * so. The grouping key decoded it with {@code forValue(d, MIS)}, so such a cell keyed as an
 * ordinary {@code MIS} and grouped with the bare NaNs and the stored {@code MIS} cells.
 */
class GroupKeyPolicyNaNPayloadTest
{

    /** A quiet NaN with a payload byte no {@link MissingValue} encodes; built by hand. */
    private static double unrecognisedPayloadNaN()
    {
        for (int b = 1; b < 256; b++)
        {
            double d = Double.longBitsToDouble(0x7FF8_0000_0000_0000L | ((long) b << 43));
            if (MissingValue.forValue(d, null) == null)
            {
                return d;
            }
        }
        throw new AssertionError("every payload byte encodes a marker");
    }


    @Test
    void anUnrecognisedNaNPayloadKeysAsMisUnknown()
    {
        double nan = unrecognisedPayloadNaN();
        assertTrue(Double.isNaN(nan));
        assertFalse(MissingValue.isBareNaN(nan), "not the bare NaN");
        assertNull(MissingValue.forValue(nan, null), "no marker encoded");
        assertEquals(MissingValue.MIS_UNKNOWN, MissingValue.forNaN(nan), "BNM N1");

        IDataValue cell = new DataValueDouble(nan);
        GroupKeyPolicy keep = GroupKeyPolicy.KEEP_MISSING_KEYS;
        IDataValue storedUnknown = new DataValueMissing(MissingValue.MIS_UNKNOWN);
        IDataValue storedMis = new DataValueMissing(MissingValue.MIS);

        assertEquals(keep.keyPart(storedUnknown), keep.keyPart(cell));
        assertEquals(MissingValue.MIS_UNKNOWN, keep.textKeyIdentity(cell));
        assertFalse(keep.keyPart(storedMis).equals(keep.keyPart(cell)),
                "an unexpected state is not an ordinary missing");
    }


    @Test
    void aBareNaNStillKeysAsMis()
    {
        GroupKeyPolicy keep = GroupKeyPolicy.KEEP_MISSING_KEYS;
        IDataValue bare = new DataValueDouble(Double.NaN);

        assertEquals(keep.keyPart(new DataValueMissing(MissingValue.MIS)), keep.keyPart(bare));
        assertEquals(MissingValue.MIS, keep.textKeyIdentity(bare));
    }


    /**
     * A missing cell that carries neither a marker nor a NaN -- no loader's cell does; a hand-built
     * one -- is an unexpected state too, never a crash and never an ordinary {@code MIS}.
     */
    @Test
    void aMissingCellCarryingNeitherMarkerNorNaNKeysAsMisUnknown()
    {
        IDataValue odd = new IDataValue()
        {

            @Override
            public Object getValue()
            {
                return 7L;
            }


            @Override
            public DataValueType getType()
            {
                return DataValueType.LONG;
            }


            @Override
            public boolean isMissingOrInvalid()
            {
                return true;
            }
        };
        GroupKeyPolicy keep = GroupKeyPolicy.KEEP_MISSING_KEYS;

        assertEquals(keep.keyPart(new DataValueMissing(MissingValue.MIS_UNKNOWN)),
                keep.keyPart(odd));
        assertEquals(MissingValue.MIS_UNKNOWN, keep.textKeyIdentity(odd));
    }
}
