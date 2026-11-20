package net.cumba.datatable.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.databuffer.DataBufferDouble;
import net.cumba.datatable.impl.databuffer.DataBufferObject;
import net.cumba.datatable.values.DataValueDouble;
import net.cumba.datatable.values.DataValueSupport;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;

/**
 * ⭐ Owner rulings 2026-11-15 (PLAN-feature-infinity-missing-values): <b>IF-D1</b> NaN and the two
 * infinities are missing kinds of their own, <b>IF-D3</b> numpy's NaN kind was merged into
 * {@link MissingValue#NAN} (its code 21 is read, never written), <b>IF-D5</b> they are missing
 * values for comparing, keying and sorting. The reduced twin of {@code cumba-datatable}'s test of
 * the same name: this repository backs a DOUBLE column with a {@link DataBufferDouble} and never
 * swaps it (no float, factor or factor-double shape), so the rows run on ONE column shape, and the
 * object channel is a {@link DataBufferObject}.
 *
 * <ul>
 * <li>The three kinds are stored, read, hashed and keyed like every other constant.</li>
 * <li><b>One kind, one bit pattern</b>: a NaN that still carries the retired payload 21 is stored
 * as {@code NAN}'s payload ({@link DataValueDouble#normalizeForStore(double)}, byte-identical in
 * both twins), so a raw read hands out one pattern.</li>
 * <li><b>Nothing is mapped at store time</b> (coordinator call IF-C3): a bare NaN that reaches a
 * buffer is still {@code MIS} ({@code BNM N2}), and a real infinity is still a number &mdash; the
 * reader of a format that holds them maps them before it stores.</li>
 * </ul>
 *
 * <h2>How this cannot pass vacuously</h2>
 * <ul>
 * <li>Every column row asserts the <b>buffer class</b> the column finalised into.</li>
 * <li>The retired payload is asserted as <b>raw bits</b>: the typed read, the raw value and the
 * hash all answer {@code NAN} for payload 21 through the byte tables alone, so only the bits can
 * see the store-time rule. Planted control (2026-11-20, {@code MissingValue.canonicalAlias} taken
 * out of {@code normalizeForStore} in the lane copy): the stored-bits assertions of the retired
 * rows red, their typed, raw and hash assertions stay green.</li>
 * </ul>
 */
class NonFiniteKindsInBuffersTest
{

    /** A quiet NaN carrying the retired numpy code 21 where a constant's byte sits. */
    static final double RETIRED_PAYLOAD = Double.longBitsToDouble(0x7FF8_A800_0000_0000L);

    /** The same payload with the sign bit, as x86 arithmetic on it could leave it. */
    static final double RETIRED_PAYLOAD_SIGNED = Double.longBitsToDouble(0xFFF8_A800_0000_0000L);

    private static final long NAN_BITS = Double.doubleToRawLongBits(MissingValue.NAN.asDouble());

    /**
     * One cell under test and the kind every channel must answer.
     *
     * @param name
     *            the display name.
     * @param cell
     *            what is stored (a {@code Double} or a {@link MissingValue}).
     * @param kind
     *            the missing value every channel must answer.
     */
    record Probe(String name, Object cell, MissingValue kind)
    {

        @Override
        public String toString()
        {
            return name;
        }
    }

    static final List<Probe> PROBES = List.of(
            new Probe("explicit NAN", MissingValue.NAN, MissingValue.NAN),
            new Probe("explicit NEG_INF", MissingValue.NEG_INF, MissingValue.NEG_INF),
            new Probe("explicit POS_INF", MissingValue.POS_INF, MissingValue.POS_INF),
            new Probe("NAN payload", MissingValue.NAN.asDouble(), MissingValue.NAN),
            new Probe("NEG_INF payload", MissingValue.NEG_INF.asDouble(), MissingValue.NEG_INF),
            new Probe("POS_INF payload", MissingValue.POS_INF.asDouble(), MissingValue.POS_INF),
            // IF-D3: the retired numpy payload is the one NaN kind
            new Probe("retired payload 21", RETIRED_PAYLOAD, MissingValue.NAN),
            new Probe("retired payload 21, sign bit", RETIRED_PAYLOAD_SIGNED, MissingValue.NAN));

    @ParameterizedTest(name = "{0}")
    @FieldSource("PROBES")
    void everyChannelReadsTheKind(Probe aProbe)
    {
        CachedDataTableColumn col = BareNanIsMisTest.column(aProbe.cell());

        // non-vacuity: the column really is in the one shape this repository has
        DataBufferDouble buf = assertInstanceOf(DataBufferDouble.class, col.getDataBuffer(),
                aProbe + ": buffer");

        // typed channel
        IDataValue typed = col.getDataValue(0);
        assertTrue(typed.isMissingOrInvalid(), aProbe + ": typed read must be missing");
        assertSame(aProbe.kind(), DataValueSupport.getMissingValue(typed), aProbe + ": typed");

        // default wrap: IDataTable's default getDataValue over the raw value (views, overlays)
        IDataValue wrapped = DataValueSupport.getAsDataValue(col.getValue(0), DataValueType.DOUBLE);
        assertSame(aProbe.kind(), DataValueSupport.getMissingValue(wrapped),
                aProbe + ": default wrap");

        // raw and hash channels
        assertSame(aProbe.kind(), col.getValue(0), aProbe + ": raw value");
        assertEquals(aProbe.kind().hashCodeStable(), col.hashCodeAt(0),
                aProbe + ": the hash channel keys the kind the raw value is");
        assertTrue(col.isMissingOrNull(0), aProbe + ": isMissingOrNull");

        // the carrier: the kind's own payload
        assertEquals(Double.doubleToRawLongBits(aProbe.kind().asDouble()),
                Double.doubleToRawLongBits(buf.getValueAsDouble(0)),
                aProbe + ": the stored bits are the kind's payload");
    }


    /**
     * IF-D3, the store-time half (the plan's IF-R3 (ii)): a NaN that carries the retired payload is
     * held as {@code NAN}'s exact bits by the buffer itself, not only decoded as {@code NAN}.
     */
    @Test
    void theRetiredPayloadIsStoredAsNansBits()
    {
        for (double retired : new double[]
        {
                RETIRED_PAYLOAD, RETIRED_PAYLOAD_SIGNED
        })
        {
            CachedDataTableColumn col = BareNanIsMisTest.column(retired);
            DataBufferDouble buf = assertInstanceOf(DataBufferDouble.class, col.getDataBuffer());
            assertEquals(NAN_BITS, Double.doubleToRawLongBits(buf.getValueAsDouble(0)),
                    "raw bits of a stored payload-21 NaN, through the column");
        }

        // the buffer by itself, without a column's loading path
        DataBufferDouble plain = new DataBufferDouble();
        plain.setDoubleValue(0, RETIRED_PAYLOAD);
        plain.setValue(1, (Object) RETIRED_PAYLOAD_SIGNED);
        assertEquals(NAN_BITS, Double.doubleToRawLongBits(plain.getValueAsDouble(0)));
        assertEquals(NAN_BITS, Double.doubleToRawLongBits(plain.getValueAsDouble(1)));
    }


    /**
     * The channel the store does not touch: an object buffer hands a boxed NaN out undecoded
     * ({@code BareNanIsMisTest}), so its typed arms decode the retired payload themselves &mdash;
     * through the decode table's alias slot, as {@code NAN}, on every arm.
     */
    @Test
    void anObjectBufferDecodesABoxedRetiredPayloadAsNan()
    {
        DataBufferObject buf = new DataBufferObject();
        // a Float too: boxed through an Object variable, since a float argument would widen to
        // the double overload and arrive as a Double
        Object narrowed = (float) RETIRED_PAYLOAD;
        buf.setValue(0, (Object) RETIRED_PAYLOAD);
        buf.setValue(1, (Object) MissingValue.NAN.asDouble());
        buf.setValue(2, narrowed);
        for (int row = 0; row < 3; row++)
        {
            for (DataValueType type : List.of(DataValueType.DOUBLE, DataValueType.LONG,
                    DataValueType.STRING, DataValueType.OTHER))
            {
                assertSame(MissingValue.NAN, buf.getDataValue(row, type).getValue(),
                        "row " + row + " / " + type);
            }
        }
    }


    /**
     * IF-D3 as the join it changes (the register's {@code D11} row of the plan): an R NaN and a
     * numpy NaN are one key now. A cell holding the retired payload matches an explicit {@code NAN}
     * and hashes like it in the merge / index channel; the three kinds, {@code NA} and {@code MIS}
     * are five distinct keys ({@code JKM R5}).
     */
    @Test
    void theKindsKeyAsThemselvesAndTheRetiredPayloadKeysAsNan()
    {
        int[] key =
        {
                0
        };
        List<Probe> probes = new ArrayList<>(PROBES);
        probes.add(new Probe("explicit NA", MissingValue.NA, MissingValue.NA));
        probes.add(new Probe("explicit MIS", MissingValue.MIS, MissingValue.MIS));
        for (MissingValue anchor : List.of(MissingValue.NAN, MissingValue.NEG_INF,
                MissingValue.POS_INF))
        {
            IDataTable anchorSide = table(BareNanIsMisTest.column(anchor));
            for (Probe p : probes)
            {
                IDataTable probeSide = table(BareNanIsMisTest.column(p.cell()));
                boolean sameKey = p.kind() == anchor;
                String where = anchor.name() + " against " + p;
                KeyHashSupport.KeyColumnMatcher matcher = new KeyHashSupport.KeyColumnMatcher(
                        probeSide, key, anchorSide, key);
                assertEquals(sameKey, matcher.matches(0, 0), where + ": key match");
                if (sameKey)
                {
                    assertEquals(KeyHashSupport.computeKeyHash(anchorSide, 0, key),
                            KeyHashSupport.computeKeyHash(probeSide, 0, key), where + ": key hash");
                }
            }
        }
    }


    /**
     * Coordinator call IF-C3, the pins (the plan's IF-R4): the store maps nothing. A bare NaN of
     * either sign that reaches the buffer is {@code MIS} ({@code BNM N2}), never {@code NAN}; a
     * real infinity is the number it is &mdash; present, not missing, its bits kept. A reader of a
     * format that holds them maps them to the kinds before it stores.
     */
    @Test
    void aBareNaNStaysMisAndARealInfinityStaysANumber()
    {
        for (double bare : new double[]
        {
                Double.longBitsToDouble(0x7FF8_0000_0000_0000L),
                Double.longBitsToDouble(0xFFF8_0000_0000_0000L)
        })
        {
            CachedDataTableColumn col = BareNanIsMisTest.column(bare);
            assertInstanceOf(DataBufferDouble.class, col.getDataBuffer(), "buffer");
            assertSame(MissingValue.MIS, col.getValue(0), "a stored bare NaN");
        }

        for (double infinity : new double[]
        {
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY
        })
        {
            CachedDataTableColumn col = BareNanIsMisTest.column(infinity);
            String where = String.valueOf(infinity);
            DataBufferDouble buf = assertInstanceOf(DataBufferDouble.class, col.getDataBuffer(),
                    where + ": buffer");
            assertEquals(infinity, col.getValue(0), where + ": the raw value is the number");
            assertFalse(col.isMissingOrNull(0), where + ": present");
            IDataValue typed = col.getDataValue(0);
            assertInstanceOf(DataValueDouble.class, typed, where + ": typed read");
            assertFalse(typed.isMissingOrInvalid(), where + ": typed read is present");
            assertNull(DataValueSupport.getMissingValue(typed), where + ": no missing kind");
            assertEquals(Double.doubleToRawLongBits(infinity),
                    Double.doubleToRawLongBits(buf.getValueAsDouble(0)), where + ": bits kept");
        }
    }


    private static IDataTable table(CachedDataTableColumn aColumn)
    {
        DataTableColumnMeta c = DataTableColumnMeta.builder().index(0).name("X")
                .type(DataValueType.DOUBLE).build();
        long rows = aColumn.getRowCount();
        DataTableMeta meta = DataTableMeta.builder().name("T").columns(new DataTableColumnMeta[]
        {
                c
        }).rowCount(rows).totalRowCount(rows).build();
        return new ColumnCachedDataTable(meta, aColumn);
    }
}
