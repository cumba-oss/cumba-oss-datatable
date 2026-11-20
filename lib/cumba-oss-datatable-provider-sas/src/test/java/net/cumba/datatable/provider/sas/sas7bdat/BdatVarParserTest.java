package net.cumba.datatable.provider.sas.sas7bdat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import net.cumba.datatable.testkit.LoggerCapture;
import net.cumba.datatable.values.MissingValue;
import net.cumba.sasutils.VariableType;
import net.cumba.sasutils.bdat.VariableBdat;
import org.junit.jupiter.api.Test;

class BdatVarParserTest
{

    // --- parseDouble ---

    @Test
    void testParseDoubleBigEndianOne()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        // IEEE 754 1.0 in big-endian: 0x3FF0000000000000
        byte[] buf =
        {
                0x3F, (byte) 0xF0, 0, 0, 0, 0, 0, 0
        };
        assertEquals(1.0, parser.parseDouble(buf), 1e-10);
    }


    @Test
    void testParseDoubleLittleEndianOne()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.LITTLE_ENDIAN);
        // IEEE 754 1.0 in little-endian: 0x000000000000F03F
        byte[] buf =
        {
                0, 0, 0, 0, 0, 0, (byte) 0xF0, 0x3F
        };
        assertEquals(1.0, parser.parseDouble(buf), 1e-10);
    }


    @Test
    void testParseDoubleBigEndianNegative()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        // IEEE 754 -1.0 in big-endian: 0xBFF0000000000000
        byte[] buf =
        {
                (byte) 0xBF, (byte) 0xF0, 0, 0, 0, 0, 0, 0
        };
        assertEquals(-1.0, parser.parseDouble(buf), 1e-10);
    }


    @Test
    void testParseDoubleZero()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        byte[] buf = new byte[8];
        assertEquals(0.0, parser.parseDouble(buf), 1e-10);
    }


    @Test
    void testParseDoubleWithOffset()
    {
        BdatVarParser parser = createNumericParser(4, 8, ByteOrder.BIG_ENDIAN);
        // IEEE 754 1.0 at offset 4
        byte[] buf = new byte[12];
        buf[4] = 0x3F;
        buf[5] = (byte) 0xF0;
        assertEquals(1.0, parser.parseDouble(buf), 1e-10);
    }


    @Test
    void testParseDoubleNaNMissing()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        // Standard quiet NaN: 0x7FF8000000000000
        byte[] buf =
        {
                0x7F, (byte) 0xF8, 0, 0, 0, 0, 0, 0
        };
        double result = parser.parseDouble(buf);
        assertTrue(Double.isNaN(result));
        // ⭐ Owner rulings E5 ("NaN should get mis") and N1 ("SAS: canonical only"): a NaN with no
        // SAS code is MIS's payload; it was MIS_UNKNOWN's until PLAN-bare-nan-is-mis.
        assertEquals(Double.doubleToRawLongBits(MissingValue.MIS.asDouble()),
                Double.doubleToRawLongBits(result));
    }


    /**
     * N1's predicate is tested on the FULL bits, before {@code parseDouble}'s tag mask
     * ({@code & 0x7F}), which folds tag bytes {@code 0x00} and {@code 0x80} together. So the
     * arithmetic NaN (sign bit set) is bare, while an in-file code ({@code 0xFFFF} prefix) with the
     * bare NaN's tag byte, or with its {@code 0x80} alias, is an unrecognised code and stays
     * {@code MIS_UNKNOWN}; SAS {@code .} decodes as ever.
     */
    @Test
    void theBareNaNPredicateReadsTheFullBitsBeforeTheTagMask()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        assertEquals(bits(MissingValue.MIS.asDouble()),
                bits(parser.parseDouble(bytes(0xFFF8_0000_0000_0000L))),
                "the arithmetic NaN is bare");
        assertEquals(bits(MissingValue.MIS_UNKNOWN.asDouble()),
                bits(parser.parseDouble(bytes(0xFFFF_0000_0000_0000L))),
                "an unrecognised code with the bare NaN's tag byte");
        assertEquals(bits(MissingValue.MIS_UNKNOWN.asDouble()),
                bits(parser.parseDouble(bytes(0xFFFF_8000_0000_0000L))), "and with its 0x80 alias");
        assertEquals(bits(MissingValue.MIS.asDouble()),
                bits(parser.parseDouble(bytes(0xFFFF_FE00_0000_0000L))), "SAS '.' is MIS as ever");
    }


    /**
     * ReadStat's tag scheme (the library behind R's {@code haven}): the tag byte is the complement
     * of the missing's ASCII character &mdash; {@code ~'.'} = {@code 0xD1}, {@code ~'_'} =
     * {@code 0xA0}, {@code ~'A'}..{@code ~'Z'} = {@code 0xBE}..{@code 0xA5} &mdash; where SAS
     * writes the complement of 1, 0, 2..27. {@code 0x7FF8D10000000000} is what
     * {@code haven::write_sas} stores for every {@code NA} (measured, haven 2.5.5); it read
     * {@code MIS_UNKNOWN} until 2026-11-19, so every missing cell of a haven-written file showed
     * {@code <UKN>}. The neighbours of each tag are no tag of either scheme and stay unknown.
     */
    @Test
    void readStatsAsciiTagSchemeIsDecoded()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        assertEquals(bits(MissingValue.MIS.asDouble()),
                bits(parser.parseDouble(bytes(0x7FF8_D100_0000_0000L))), "haven's '.'");
        assertEquals(bits(MissingValue.MIS__.asDouble()),
                bits(parser.parseDouble(bytes(0x7FF8_A000_0000_0000L))), "~'_'");
        assertEquals(bits(MissingValue.MIS_A.asDouble()),
                bits(parser.parseDouble(bytes(0x7FF8_BE00_0000_0000L))), "~'A'");
        assertEquals(bits(MissingValue.MIS_B.asDouble()),
                bits(parser.parseDouble(bytes(0x7FF8_BD00_0000_0000L))), "~'B'");
        assertEquals(bits(MissingValue.MIS_Z.asDouble()),
                bits(parser.parseDouble(bytes(0x7FF8_A500_0000_0000L))), "~'Z'");
        assertEquals(bits(MissingValue.MIS.asDouble()),
                bits(parser.parseDouble(bytes(0xFFFF_D100_0000_0000L))),
                "on SAS's own prefix too: only the tag byte names the missing");
        for (long neighbour : new long[]
        {
                0x7FF8_D000_0000_0000L, 0x7FF8_D200_0000_0000L, 0x7FF8_A100_0000_0000L,
                0x7FF8_9F00_0000_0000L, 0x7FF8_BF00_0000_0000L, 0x7FF8_A400_0000_0000L
        })
        {
            assertEquals(bits(MissingValue.MIS_UNKNOWN.asDouble()),
                    bits(parser.parseDouble(bytes(neighbour))), Long.toHexString(neighbour));
        }
    }


    /**
     * An IEEE infinity is the payload of its kind (owner rulings IF-D4 / IF-D6, 2026-11-15; it was
     * {@code MIS_ERROR}'s under B2-Q1), which both store sites decode with
     * {@code MissingValue.forNaN}; the largest finite doubles stay numbers.
     */
    @Test
    void anInfinityIsThePayloadOfItsKind()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        double positive = parser.parseDouble(bytes(0x7FF0_0000_0000_0000L));
        double negative = parser.parseDouble(bytes(0xFFF0_0000_0000_0000L));
        assertEquals(bits(MissingValue.POS_INF.asDouble()), bits(positive));
        assertEquals(bits(MissingValue.NEG_INF.asDouble()), bits(negative));
        assertSame(MissingValue.POS_INF, MissingValue.forNaN(positive));
        assertSame(MissingValue.NEG_INF, MissingValue.forNaN(negative));
        assertEquals(Double.MAX_VALUE, parser.parseDouble(bytes(bits(Double.MAX_VALUE))));
        assertEquals(-Double.MAX_VALUE, parser.parseDouble(bytes(bits(-Double.MAX_VALUE))));
    }


    /**
     * A cell that cannot be parsed is {@code MIS_ERROR}'s payload, never a bare NaN (which is
     * {@code MIS} since PLAN-bare-nan-is-mis, owner ruling E5, and would pass for an ordinary SAS
     * {@code "."}). ⚑ Unreachable from a real file &mdash; {@code unpackRaw64} over the fresh
     * 8-byte scratch buffer cannot throw &mdash; so it is driven through the protected
     * {@code unpackFloat64} seam; the failure is still logged.
     */
    @Test
    void aParseFailureIsMisErrorNotABareNaN()
    {
        BdatVarParser failing = new BdatVarParser(testVar(VariableType.NUMERIC, 8, 0L),
                StandardCharsets.UTF_8, ByteOrder.BIG_ENDIAN)
        {

            @Override
            protected double unpackFloat64(byte[] aVal, int aOffset, int aLength)
            {
                throw new IllegalStateException("unpack failed on purpose");
            }
        };
        try (LoggerCapture log = LoggerCapture.attach(BdatVarParser.class.getName()))
        {
            assertEquals(bits(MissingValue.MIS_ERROR.asDouble()),
                    bits(failing.parseDouble(new byte[8])));
            assertTrue(log.containsMessageContaining("unpack failed on purpose"),
                    "the failure is logged");
        }
    }


    private static long bits(double aValue)
    {
        return Double.doubleToRawLongBits(aValue);
    }


    /** The big-endian bytes of a raw 64-bit pattern. */
    private static byte[] bytes(long aBits)
    {
        return ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).putLong(aBits).array();
    }


    @Test
    void testParseDoubleShortLength()
    {
        // Variable length < 8: remaining bytes should be zero-padded
        BdatVarParser parser = createNumericParser(0, 4, ByteOrder.BIG_ENDIAN);
        // IEEE 754: 0x3FF00000_00000000 — only first 4 bytes
        byte[] buf =
        {
                0x3F, (byte) 0xF0, 0, 0, 0, 0, 0, 0, 0, 0
        };
        double result = parser.parseDouble(buf);
        assertEquals(1.0, result, 1e-10);
    }

    // --- parseString ---


    @Test
    void testParseString()
    {
        BdatVarParser parser = createStringParser(0, 5, ByteOrder.BIG_ENDIAN);
        byte[] buf = "Hello".getBytes(StandardCharsets.UTF_8);
        assertEquals("Hello", parser.parseString(buf));
    }


    @Test
    void testParseStringWithOffset()
    {
        BdatVarParser parser = createStringParser(3, 4, ByteOrder.BIG_ENDIAN);
        byte[] buf = new byte[7];
        System.arraycopy("Test".getBytes(StandardCharsets.UTF_8), 0, buf, 3, 4);
        assertEquals("Test", parser.parseString(buf));
    }

    // --- getValue dispatch ---


    @Test
    void testGetValueNumeric()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        byte[] buf =
        {
                0x3F, (byte) 0xF0, 0, 0, 0, 0, 0, 0
        };
        Object val = parser.getValue(buf);
        assertTrue(val instanceof Double);
        assertEquals(1.0, (Double) val, 1e-10);
    }


    @Test
    void testGetValueCharacter()
    {
        BdatVarParser parser = createStringParser(0, 4, ByteOrder.BIG_ENDIAN);
        byte[] buf = "Test".getBytes(StandardCharsets.UTF_8);
        Object val = parser.getValue(buf);
        assertTrue(val instanceof String);
        assertEquals("Test", val);
    }

    // --- unpackRaw64 / unpackFloat64 ---


    /**
     * F-prov-06 pin: a short numeric must be promoted to the high end of the 64-bit word by
     * {@code (8 - aLength) * 8} BITS (the value is accumulated one byte at a time), matching the
     * sibling decoder {@code XptVarParser.ibmToIeee}. The old code shifted by {@code 8 - aLength},
     * i.e. by bytes-as-bits, leaving the value six orders of magnitude wrong.
     *
     * <p>
     * No production caller reaches {@code aLength < 8} — {@code parseDouble} right-pads the short
     * numeric itself and always calls with 8 — so this direct call IS the pin; do not replace it
     * with a {@code .sas7bdat} fixture.
     * </p>
     */
    @Test
    void testUnpackRaw64ShortLengthPromotesByBitsNotBytes()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        // 0x40 0x59 0x00 promoted by 40 bits = 0x4059000000000000 = 100.0
        byte[] buf =
        {
                0x40, 0x59, 0x00
        };
        assertEquals(0x4059000000000000L, parser.unpackRaw64(buf, 0, 3));
        assertEquals(100.0, Double.longBitsToDouble(parser.unpackRaw64(buf, 0, 3)));
    }


    @Test
    void testUnpackRaw64SevenBytesPromotedByOneByte()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        // 7-byte prefix of IEEE 1.0 (0x3FF0000000000000) promoted by 8 bits
        byte[] buf =
        {
                0x3F, (byte) 0xF0, 0, 0, 0, 0, 0
        };
        assertEquals(0x3FF0000000000000L, parser.unpackRaw64(buf, 0, 7));
        assertEquals(1.0, Double.longBitsToDouble(parser.unpackRaw64(buf, 0, 7)));
    }


    @Test
    void testUnpackRaw64bAllZeros()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        byte[] buf = new byte[8];
        assertEquals(0L, parser.unpackRaw64(buf, 0, 8));
    }


    @Test
    void testUnpackRaw64bAllOnes()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        byte[] buf =
        {
                (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF,
                (byte) 0xFF, (byte) 0xFF
        };
        assertEquals(-1L, parser.unpackRaw64(buf, 0, 8));
    }


    @Test
    void testUnpackFloat64b()
    {
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.BIG_ENDIAN);
        // IEEE 754 2.0: 0x4000000000000000
        byte[] buf =
        {
                0x40, 0, 0, 0, 0, 0, 0, 0
        };
        assertEquals(2.0, parser.unpackFloat64(buf, 0, 8), 1e-10);
    }

    // --- getVar ---


    @Test
    void testGetVar()
    {
        VariableBdat vbdat = testVar(VariableType.NUMERIC, 8, 0L);
        BdatVarParser parser = new BdatVarParser(vbdat, StandardCharsets.UTF_8,
                ByteOrder.BIG_ENDIAN);
        assertEquals(vbdat, parser.getBdatVar());
    }

    // --- helpers ---


    private BdatVarParser createNumericParser(int offset, int length, ByteOrder bo)
    {
        VariableBdat vbdat = testVar(VariableType.NUMERIC, length, offset);
        return new BdatVarParser(vbdat, StandardCharsets.UTF_8, bo);
    }


    private BdatVarParser createStringParser(int offset, int length, ByteOrder bo)
    {
        VariableBdat vbdat = testVar(VariableType.CHARACTER, length, offset);
        return new BdatVarParser(vbdat, StandardCharsets.UTF_8, bo);
    }


    @Test
    void unpackRaw64RejectsARangeThatLeavesTheBuffer()
    {
        // offset + length, never offset - length: the check exists so a corrupt subheader gives a
        // named error instead of an ArrayIndexOutOfBoundsException from the accumulation loop.
        BdatVarParser parser = createNumericParser(0, 8, ByteOrder.LITTLE_ENDIAN);
        IndexOutOfBoundsException ex = assertThrows(IndexOutOfBoundsException.class,
                () -> parser.unpackRaw64(new byte[6], 5, 3));
        assertEquals("offset/length out of buffer bounds", ex.getMessage(),
                "the guard must be what fails, not the loop running off the end");
    }


    private static VariableBdat testVar(VariableType type, int length, long offset)
    {
        return new VariableBdat(null, null, null)
        {

            @Override
            public VariableType getType()
            {
                return type;
            }


            @Override
            public Integer getLength()
            {
                return length;
            }


            @Override
            public Long getOffset()
            {
                return offset;
            }


            @Override
            public String getName()
            {
                return "TEST";
            }


            @Override
            public String getLabel()
            {
                return "";
            }
        };
    }


    /**
     * A character value the parser's charset cannot decode fails, naming the bytes; the provider
     * adds the column and the row (XU-Q3, D6). It used to decode silently as U+FFFD.
     */
    @Test
    void anUndecodableCharacterValueFails()
    {
        BdatVarParser parser = new BdatVarParser(testVar(VariableType.CHARACTER, 4, 0L),
                StandardCharsets.UTF_8, ByteOrder.LITTLE_ENDIAN);
        net.cumba.datatable.provider.sas.SasTextDecoding.UndecodableTextException e = assertThrows(
                net.cumba.datatable.provider.sas.SasTextDecoding.UndecodableTextException.class,
                () -> parser.getValue(new byte[]
                {
                        'C', 'a', 'f', (byte) 0x92
                }));
        assertEquals("92", e.getHexBytes());
    }


    /**
     * An auto-detecting charset decides from the bytes, so an all-ASCII value can be ISO-2022-JP
     * text ({@code ESC $ B ... ESC ( B}): it must reach the charset, not the ASCII fast path, which
     * would hand back the escape sequence as text.
     */
    @Test
    void anAllAsciiValueReachesAnAutoDetectingCharset()
    {
        BdatVarParser parser = new BdatVarParser(testVar(VariableType.CHARACTER, 8, 0L),
                java.nio.charset.Charset.forName("x-JISAutoDetect"), ByteOrder.LITTLE_ENDIAN);
        assertEquals("\u4E9C", parser.parseString(new byte[]
        {
                0x1B, '$', 'B', '0', '!', 0x1B, '(', 'B'
        }));
    }
}
