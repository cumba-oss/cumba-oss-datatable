package net.cumba.datatable.values;

// OSS-IDENTITY datatable-missing-value: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class MissingValueTest
{

    @Test
    void testGetValue()
    {
        assertEquals(64, MissingValue.MIS.getValue());
        assertEquals(65, MissingValue.MIS_A.getValue());
        assertEquals(10, MissingValue.NA.getValue());
    }


    @Test
    void testGetDisplayString()
    {
        assertEquals(".", MissingValue.MIS.getDisplayString());
        assertEquals(".A", MissingValue.MIS_A.getDisplayString());
        assertEquals("NA", MissingValue.NA.getDisplayString());
        assertEquals("None", MissingValue.None.getDisplayString());
        assertEquals("._", MissingValue.MIS__.getDisplayString());
    }


    @Test
    void testGetDescription()
    {
        assertEquals("SAS Missing .", MissingValue.MIS.getDescription());
        assertEquals("R NA (Not Available)", MissingValue.NA.getDescription());
        assertEquals("Python None", MissingValue.None.getDescription());
    }


    @Test
    void testToString()
    {
        assertEquals(".", MissingValue.MIS.toString());
        assertEquals(".Z", MissingValue.MIS_Z.toString());
        assertEquals("NA", MissingValue.NA.toString());
    }


    /**
     * {@link MissingValue#NAN}: the one NaN kind &mdash; R's {@code NaN}, numpy's {@code nan} and
     * every source's plain NaN (owner rulings IF-D1 to IF-D3, 2026-11-15), a missing kind of its
     * own beside {@code NA}. Id 11, so its NaN payload is the byte 11 in bits [50:43] of the quiet
     * NaN.
     */
    @Test
    void testNan()
    {
        MissingValue nan = MissingValue.NAN;
        assertEquals(11, nan.getValue());
        assertEquals("NaN", nan.getDisplayString());
        assertEquals("NaN", nan.toString());
        assertEquals("NaN (Not a Number)", nan.getDescription());

        assertEquals(0x7FF8_5800_0000_0000L, Double.doubleToRawLongBits(nan.asDouble()));
        assertSame(nan, MissingValue.forValue(11));
        assertSame(nan, MissingValue.forValue("NaN"));
        assertNull(MissingValue.forValue("nan", null), "the display string is case-sensitive");
        assertSame(nan, MissingValue.forNaN(nan.asDouble()));
        assertSame(nan, MissingValue.forNaN((float) nan.asDouble()));
    }


    /**
     * {@link MissingValue#NAN} is a coded missing, never a bare NaN: a store keeps it as it is, and
     * it stays apart from {@code NA} and from {@code MIS}. The other side of the same rule: a raw
     * {@code NaN} that reaches a store un-mapped reads as {@code MIS}, not {@code NAN}, which is
     * why a reader maps a source's NaN to the kind before it stores.
     */
    @Test
    void testNanIsCodedNotBare()
    {
        double nan = MissingValue.NAN.asDouble();
        assertFalse(MissingValue.isBareNaN(nan), "NAN must not read as a bare NaN");
        assertEquals(Double.doubleToRawLongBits(nan),
                Double.doubleToRawLongBits(MissingValue.normalizeBareNaN(nan)));
        assertNotEquals(MissingValue.NA.hashCodeStable(), MissingValue.NAN.hashCodeStable());
        assertNotEquals(MissingValue.MIS.hashCodeStable(), MissingValue.NAN.hashCodeStable());
        assertSame(MissingValue.MIS, MissingValue.forNaN(Double.NaN));
    }


    @Test
    void testAsDouble()
    {
        double misDouble = MissingValue.MIS.asDouble();
        assertTrue(Double.isNaN(misDouble));

        double misADouble = MissingValue.MIS_A.asDouble();
        assertTrue(Double.isNaN(misADouble));

        // Different missing values should produce different NaN bit patterns
        long misBits = Double.doubleToRawLongBits(misDouble);
        long misABits = Double.doubleToRawLongBits(misADouble);
        assertNotEquals(misBits, misABits);
    }


    @Test
    void testForValueInt()
    {
        assertSame(MissingValue.MIS, MissingValue.forValue(64));
        assertSame(MissingValue.MIS_A, MissingValue.forValue(65));
        assertSame(MissingValue.NA, MissingValue.forValue(10));
        assertSame(MissingValue.MIS_Z, MissingValue.forValue(90));
    }


    @Test
    void testForValueIntReturnsErrorForInvalidValue()
    {
        assertSame(MissingValue.MIS_ERROR, MissingValue.forValue(999));
        assertSame(MissingValue.MIS_ERROR, MissingValue.forValue(-1));
        assertSame(MissingValue.MIS_ERROR, MissingValue.forValue(0));
    }


    @Test
    void testForValueIntWithDefault()
    {
        assertSame(MissingValue.MIS, MissingValue.forValue(64, MissingValue.MIS_UNKNOWN));
        assertSame(MissingValue.MIS_UNKNOWN, MissingValue.forValue(999, MissingValue.MIS_UNKNOWN));
        assertNull(MissingValue.forValue(999, null));
    }


    @Test
    void testForValueDouble()
    {
        // Convert to double and back
        double misDouble = MissingValue.MIS.asDouble();
        MissingValue recovered = MissingValue.forValue(misDouble, null);
        assertSame(MissingValue.MIS, recovered);

        double misADouble = MissingValue.MIS_A.asDouble();
        MissingValue recoveredA = MissingValue.forValue(misADouble, null);
        assertSame(MissingValue.MIS_A, recoveredA);
    }


    @Test
    void testForValueDoubleWithNonNaN()
    {
        // Non-NaN values should return the default
        assertSame(MissingValue.MIS_ERROR, MissingValue.forValue(1.0, MissingValue.MIS_ERROR));
        assertSame(MissingValue.MIS_ERROR, MissingValue.forValue(0.0, MissingValue.MIS_ERROR));
        assertSame(MissingValue.MIS_ERROR, MissingValue.forValue(-123.456, MissingValue.MIS_ERROR));
        assertNull(MissingValue.forValue(42.0, null));
    }


    @Test
    void testAllSasMissingValues()
    {
        // Verify all SAS A-Z missing values exist
        String[] letters =
        {
                "A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N", "O", "P", "Q",
                "R", "S", "T", "U", "V", "W", "X", "Y", "Z"
        };

        for (int i = 0; i < letters.length; i++)
        {
            MissingValue mv = MissingValue.forValue(65 + i);
            assertNotNull(mv);
            assertEquals("." + letters[i], mv.getDisplayString());
        }
    }


    @Test
    void testRoundTripAllMissingValues()
    {
        // Test that all missing values can be converted to double and back
        for (MissingValue mv : MissingValue.values())
        {
            double asDouble = mv.asDouble();
            assertTrue(Double.isNaN(asDouble), "asDouble() should return NaN for " + mv);

            MissingValue recovered = MissingValue.forValue(asDouble, null);
            assertSame(mv, recovered, "Round trip failed for " + mv);
        }
    }


    @Test
    void testFloatRoundTripAllMissingValues()
    {
        // The NaN payload is shifted to bits [50:43] so it survives double→float→double
        for (MissingValue mv : MissingValue.values())
        {
            double asDouble = mv.asDouble();
            float asFloat = (float) asDouble;
            double backToDouble = asFloat;

            assertTrue(Double.isNaN(backToDouble),
                    "float round-trip should preserve NaN for " + mv);

            MissingValue recovered = MissingValue.forValue(backToDouble, null);
            assertSame(mv, recovered, "float round-trip failed for " + mv);
        }
    }


    @Test
    void testAllNanEncodingsUnique()
    {
        // Each missing value should encode to a unique NaN bit pattern
        MissingValue[] all = MissingValue.values();
        for (int i = 0; i < all.length; i++)
        {
            long bitsI = Double.doubleToRawLongBits(all[i].asDouble());
            for (int j = i + 1; j < all.length; j++)
            {
                long bitsJ = Double.doubleToRawLongBits(all[j].asDouble());
                assertNotEquals(bitsI, bitsJ,
                        "NaN encodings must be unique: " + all[i] + " vs " + all[j]);
            }
        }
    }


    @Test
    void testForValueString()
    {
        assertSame(MissingValue.MIS, MissingValue.forValue("."));
        assertSame(MissingValue.MIS_A, MissingValue.forValue(".A"));
        assertSame(MissingValue.NA, MissingValue.forValue("NA"));
        assertSame(MissingValue.None, MissingValue.forValue("None"));
    }


    @Test
    void testForValueStringNotFound()
    {
        assertSame(MissingValue.MIS_ERROR, MissingValue.forValue("UNKNOWN_VALUE"));
    }


    @Test
    void testForValueStringWithDefault()
    {
        assertSame(MissingValue.MIS, MissingValue.forValue(".", MissingValue.MIS_UNKNOWN));
        assertSame(MissingValue.MIS_UNKNOWN,
                MissingValue.forValue("nope", MissingValue.MIS_UNKNOWN));
        assertNull(MissingValue.forValue("nope", null));
    }


    @Test
    void testHashCodeStableIsNonZeroForAllConstants()
    {
        // The zero sentinel used by HASHES_BY_BYTE relies on no constant producing 0.
        for (MissingValue mv : MissingValue.values())
        {
            assertNotEquals(0, mv.hashCodeStable(), "hashCodeStable must not be 0 for " + mv);
        }
    }


    @Test
    void testHashCodeStableAllUnique()
    {
        // Distinct constants must produce distinct hashes to avoid lookup collisions.
        Set<Integer> seen = new HashSet<>();
        for (MissingValue mv : MissingValue.values())
        {
            assertTrue(seen.add(mv.hashCodeStable()),
                    "hashCodeStable must be unique per constant: collision at " + mv);
        }
    }


    @Test
    void testHashCodeForNanRoundTrip()
    {
        // asDouble -> hashCodeForNan should equal the instance's hashCodeStable.
        for (MissingValue mv : MissingValue.values())
        {
            double asDouble = mv.asDouble();
            assertEquals(mv.hashCodeStable(), MissingValue.hashCodeForNan(asDouble),
                    "hashCodeForNan must round-trip for " + mv);
        }
    }


    @Test
    void testHashCodeForNanFloatRoundTrip()
    {
        // NaN-payload double<->float round-trip preserves the encoded byte,
        // so the stable hash must also survive it.
        for (MissingValue mv : MissingValue.values())
        {
            double asDouble = mv.asDouble();
            double afterFloat = (float) asDouble;
            assertEquals(mv.hashCodeStable(), MissingValue.hashCodeForNan(afterFloat),
                    "hashCodeForNan must survive float round-trip for " + mv);
        }
    }


    @Test
    void testHashCodeForNanReturnsZeroForUnknownPayload()
    {
        // A quiet NaN with a payload byte that is not a known missing value should
        // return the 0 sentinel so callers can fall through to the numeric hash path.
        // Use a byte (e.g. 1) that is NOT assigned to any MissingValue constant.
        long unknownBits = 0x7f_f8_00_00_00_00_00_00L | (1L << 43);
        double unknownNan = Double.longBitsToDouble(unknownBits);

        assertTrue(Double.isNaN(unknownNan));
        assertEquals(0, MissingValue.hashCodeForNan(unknownNan));
    }


    @Test
    void testHashesByByteMatchesHashCodeStable()
    {
        // Every known missing has its slot in HASHES_BY_BYTE filled with hashCodeStable().
        for (MissingValue mv : MissingValue.values())
        {
            assertEquals(mv.hashCodeStable(), MissingValue.HASHES_BY_BYTE[mv.getValue() & 0xFF],
                    "HASHES_BY_BYTE slot mismatch for " + mv);
        }
    }


    /**
     * {@link MissingValue#compareTotal}: the SAS order (D34 #5 / #5-1, the owner's BF-Q4 (b)) —
     * missings by byte, every missing below a present value, two present values refused.
     */
    @Test
    void compareTotalIsTheSasOrder()
    {
        MissingValue[] ascending =
        {
                MissingValue.MIS__, MissingValue.MIS, MissingValue.MIS_A, MissingValue.MIS_Z,
                MissingValue.MIS_ERROR
        };
        for (int i = 0; i < ascending.length; i++)
        {
            assertEquals(0, MissingValue.compareTotal(ascending[i], ascending[i]));
            assertTrue(MissingValue.compareTotal(ascending[i], null) < 0, ascending[i].name());
            assertTrue(MissingValue.compareTotal(null, ascending[i]) > 0, ascending[i].name());
            for (int j = i + 1; j < ascending.length; j++)
            {
                assertTrue(MissingValue.compareTotal(ascending[i], ascending[j]) < 0,
                        ascending[i] + " < " + ascending[j]);
                assertTrue(MissingValue.compareTotal(ascending[j], ascending[i]) > 0,
                        ascending[j] + " > " + ascending[i]);
            }
        }
        assertThrows(NullPointerException.class, () -> MissingValue.compareTotal(null, null));
    }


    /**
     * The declaration order equals the byte order (PLAN-bugfix-vlm-matcher-missing-ne P0 M9), so
     * the enum's own {@code compareTo} and {@link MissingValue#compareTotal} agree on every pair.
     */
    @Test
    void theDeclarationOrderIsTheByteOrder()
    {
        MissingValue[] all = MissingValue.values();
        for (MissingValue a : all)
        {
            for (MissingValue b : all)
            {
                assertEquals(Integer.signum(a.compareTo(b)),
                        Integer.signum(MissingValue.compareTotal(a, b)), a + " vs " + b);
            }
        }
    }
}
