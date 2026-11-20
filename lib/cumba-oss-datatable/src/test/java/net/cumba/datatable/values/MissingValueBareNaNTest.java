package net.cumba.datatable.values;

// OSS-IDENTITY datatable-missing-value: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The bare-NaN predicate and its uses, {@link MissingValue#isBareNaN(double)},
 * {@link MissingValue#forNaN(double)}, {@link MissingValue#normalizeBareNaN(double)} and
 * {@link MissingValue#forNonFinite(double)} (PLAN-bare-nan-is-mis). ⭐ Owner rulings, 2026-09-25:
 * <b>E5</b> <i>"NaN should get mis"</i> and <b>N1</b> <i>"SAS: canonical only"</i> &mdash; a bare
 * NaN is exactly the canonical quiet NaN of either sign, and every other payload that decodes to no
 * constant keeps {@code MIS_UNKNOWN}. ⭐ Owner ruling IF-D4, 2026-11-15
 * (PLAN-feature-infinity-missing-values): the reader of a format that holds a NaN maps a bare NaN
 * to {@code NAN} before it stores; un-mapped, it stays {@code MIS}.
 */
class MissingValueBareNaNTest
{

    /** {@link Double#NaN}'s own pattern, numpy's and pandas' {@code nan}. */
    private static final double POSITIVE_BARE = Double.longBitsToDouble(0x7FF8_0000_0000_0000L);

    /** The x86 arithmetic NaN ({@code 0.0 / 0.0}), which carries the sign bit. */
    private static final double NEGATIVE_BARE = Double.longBitsToDouble(0xFFF8_0000_0000_0000L);

    /**
     * Decodes to no constant and is not bare: it starts {@code 0xFFFF}, like an in-file SAS code.
     */
    private static final double UNRECOGNISED = Double.longBitsToDouble(0xFFFF_0000_0000_0000L);

    /** The predicate is exactly N1's two bit patterns. */
    @Test
    void isBareNaNIsTheCanonicalQuietNaNOfEitherSignAndNothingElse()
    {
        assertTrue(MissingValue.isBareNaN(Double.NaN));
        assertTrue(MissingValue.isBareNaN(0.0 / zero()), "arithmetic NaN");
        assertTrue(MissingValue.isBareNaN(POSITIVE_BARE));
        assertTrue(MissingValue.isBareNaN(NEGATIVE_BARE));
        assertTrue(MissingValue.isBareNaN(Float.NaN), "a float NaN widens to the canonical NaN");

        assertFalse(MissingValue.isBareNaN(UNRECOGNISED));
        assertFalse(MissingValue.isBareNaN(Double.longBitsToDouble(0x7FF8_0000_0000_0001L)),
                "one payload bit makes it not bare");
        assertFalse(MissingValue.isBareNaN(Double.longBitsToDouble(0x7FF0_0000_0000_0001L)),
                "a signalling NaN is not bare");
        assertFalse(MissingValue.isBareNaN(Double.longBitsToDouble(0x7FF0_0000_0000_07A2L)),
                "R's NA_real_ is not bare");
        for (MissingValue mv : MissingValue.values())
        {
            assertFalse(MissingValue.isBareNaN(mv.asDouble()), mv + "'s payload is not bare");
            assertSame(mv, MissingValue.forNaN(mv.asDouble()), mv + " decodes to itself");
        }
        assertFalse(MissingValue.isBareNaN(Double.POSITIVE_INFINITY), "infinity is not a NaN");
        assertFalse(MissingValue.isBareNaN(0.0));
    }


    @Test
    void forNaNAndNormalizeBareNaN()
    {
        assertSame(MissingValue.MIS, MissingValue.forNaN(POSITIVE_BARE));
        assertSame(MissingValue.MIS, MissingValue.forNaN(NEGATIVE_BARE));
        assertSame(MissingValue.MIS_UNKNOWN, MissingValue.forNaN(UNRECOGNISED));
        assertThrows(IllegalArgumentException.class, () -> MissingValue.forNaN(1.5));
        assertThrows(IllegalArgumentException.class,
                () -> MissingValue.forNaN(Double.NEGATIVE_INFINITY));

        long misBits = Double.doubleToRawLongBits(MissingValue.MIS.asDouble());
        assertEquals(misBits,
                Double.doubleToRawLongBits(MissingValue.normalizeBareNaN(POSITIVE_BARE)));
        assertEquals(misBits,
                Double.doubleToRawLongBits(MissingValue.normalizeBareNaN(NEGATIVE_BARE)));
        for (double kept : new double[]
        {
                UNRECOGNISED, MissingValue.MIS_UNKNOWN.asDouble(), MissingValue.MIS_A.asDouble(),
                1.5, -0.0, Double.POSITIVE_INFINITY
        })
        {
            assertEquals(Double.doubleToRawLongBits(kept),
                    Double.doubleToRawLongBits(MissingValue.normalizeBareNaN(kept)),
                    "kept as given: " + kept);
        }
        assertNotEquals(misBits, Double.doubleToRawLongBits(MissingValue.MIS_UNKNOWN.asDouble()),
                "a null's payload is not MIS's");
    }


    /**
     * One predicate, two readings of a bare NaN: {@code MIS} where it reaches a store un-mapped
     * (E5, N2), {@code NAN} where a reader maps the NaN of a format that holds one (IF-D4). An
     * unrecognised payload is {@code MIS_UNKNOWN} on both (N1), a constant's payload that constant
     * on both, and neither reading turns the other's answer into its own: the stored {@code MIS}
     * payload stays {@code MIS} for a reader too.
     */
    @Test
    void aBareNaNIsMisUnMappedAndNanForAReaderOfAFormatThatHoldsOne()
    {
        for (double bare : new double[]
        {
                POSITIVE_BARE, NEGATIVE_BARE, Double.NaN, Float.NaN, 0.0 / zero()
        })
        {
            assertSame(MissingValue.MIS, MissingValue.forNaN(bare));
            assertSame(MissingValue.NAN, MissingValue.forNonFinite(bare));
            assertEquals(Double.doubleToRawLongBits(bare),
                    Double.doubleToRawLongBits(MissingValue.canonicalAlias(bare)),
                    "canonicalAlias is no bare-NaN rule");
            assertSame(MissingValue.MIS,
                    MissingValue.forNonFinite(MissingValue.normalizeBareNaN(bare)),
                    "once stored un-mapped it is MIS for every later reading");
        }
        assertSame(MissingValue.MIS_UNKNOWN, MissingValue.forNonFinite(UNRECOGNISED));
        for (MissingValue mv : MissingValue.values())
        {
            assertSame(mv, MissingValue.forNonFinite(mv.asDouble()), mv + " decodes to itself");
        }
        assertSame(MissingValue.POS_INF, MissingValue.forNonFinite(Double.POSITIVE_INFINITY));
        assertSame(MissingValue.NEG_INF, MissingValue.forNonFinite(Double.NEGATIVE_INFINITY));
        assertNull(MissingValue.forNonFinite(1.5), "a finite number is no missing value");
    }


    /** Keeps {@code 0.0 / 0.0} from being folded into the constant {@code Double.NaN}. */
    private static double zero()
    {
        return Double.parseDouble("0");
    }
}
