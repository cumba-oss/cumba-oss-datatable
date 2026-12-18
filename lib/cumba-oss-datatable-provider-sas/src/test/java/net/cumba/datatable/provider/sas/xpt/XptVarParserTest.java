package net.cumba.datatable.provider.sas.xpt;

// OSS-IDENTITY provider-sas: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import net.cumba.datatable.provider.sas.SasTextDecoding;
import net.cumba.datatable.values.MissingValue;
import net.cumba.sasutils.xpt.VariableXpt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class XptVarParserTest
{

    // --- ibmToIeee ---

    @Test
    void testIbmToIeeeZero()
    {
        // IBM zero: all bytes 0x00
        byte[] buf = new byte[8];
        assertEquals(0.0, XptVarParser.ibmToIeee(buf, 0, 8));
    }


    @Test
    void testIbmToIeeeNegativeZero()
    {
        // IBM negative zero: first byte 0x80, rest 0x00
        byte[] buf =
        {
                (byte) 0x80, 0, 0, 0, 0, 0, 0, 0
        };
        assertEquals(-0.0, XptVarParser.ibmToIeee(buf, 0, 8));
    }


    @Test
    void testIbmToIeeeMissingDot()
    {
        // SAS missing '.' = 0x2E, mantissa zero
        byte[] buf =
        {
                '.', 0, 0, 0, 0, 0, 0, 0
        };
        double result = XptVarParser.ibmToIeee(buf, 0, 8);
        assertTrue(Double.isNaN(result));
        assertEquals(MissingValue.MIS, MissingValue.forValue(result, MissingValue.MIS_UNKNOWN));
    }


    @Test
    void testIbmToIeeeMissingUnderscore()
    {
        // SAS missing '_' = 0x5F, mantissa zero
        byte[] buf =
        {
                '_', 0, 0, 0, 0, 0, 0, 0
        };
        double result = XptVarParser.ibmToIeee(buf, 0, 8);
        assertTrue(Double.isNaN(result));
        assertEquals(MissingValue.MIS__, MissingValue.forValue(result, MissingValue.MIS_UNKNOWN));
    }


    @Test
    void testIbmToIeeeMissingA()
    {
        // SAS missing 'A' = 0x41, mantissa zero
        byte[] buf =
        {
                'A', 0, 0, 0, 0, 0, 0, 0
        };
        double result = XptVarParser.ibmToIeee(buf, 0, 8);
        assertTrue(Double.isNaN(result));
        assertEquals(MissingValue.MIS_A, MissingValue.forValue(result, MissingValue.MIS_UNKNOWN));
    }


    @Test
    void testIbmToIeeeMissingZ()
    {
        // SAS missing 'Z' = 0x5A, mantissa zero
        byte[] buf =
        {
                'Z', 0, 0, 0, 0, 0, 0, 0
        };
        double result = XptVarParser.ibmToIeee(buf, 0, 8);
        assertTrue(Double.isNaN(result));
        assertEquals(MissingValue.MIS_Z, MissingValue.forValue(result, MissingValue.MIS_UNKNOWN));
    }


    @Test
    void testIbmToIeeeMissingUnknown()
    {
        // Non-standard first byte with zero mantissa → MIS_UNKNOWN
        byte[] buf =
        {
                0x01, 0, 0, 0, 0, 0, 0, 0
        };
        double result = XptVarParser.ibmToIeee(buf, 0, 8);
        assertTrue(Double.isNaN(result));
        assertEquals(MissingValue.MIS_UNKNOWN,
                MissingValue.forValue(result, MissingValue.MIS_UNKNOWN));
    }


    @Test
    void testIbmToIeeeOne()
    {
        // IBM 1.0: sign=0, exponent=65 (0x41), mantissa = 0x10000000000000
        // Value: 0.0625 * 16^(65-64) = 0.0625 * 16 = 1.0
        byte[] buf =
        {
                0x41, 0x10, 0, 0, 0, 0, 0, 0
        };
        double result = XptVarParser.ibmToIeee(buf, 0, 8);
        assertEquals(1.0, result, 1e-10);
    }


    @Test
    void testIbmToIeeeNegativeOne()
    {
        // IBM -1.0: sign=1, exponent=65 (0xC1), mantissa = 0x10000000000000
        byte[] buf =
        {
                (byte) 0xC1, 0x10, 0, 0, 0, 0, 0, 0
        };
        double result = XptVarParser.ibmToIeee(buf, 0, 8);
        assertEquals(-1.0, result, 1e-10);
    }


    @Test
    void testIbmToIeeeWithOffset()
    {
        // Put the IBM 1.0 at offset 3
        byte[] buf =
        {
                0, 0, 0, 0x41, 0x10, 0, 0, 0, 0, 0, 0
        };
        double result = XptVarParser.ibmToIeee(buf, 3, 8);
        assertEquals(1.0, result, 1e-10);
    }


    @Test
    void testIbmToIeeeShortLength()
    {
        // IBM 1.0 with length=4 (mantissa in fewer bytes, should be left-shifted)
        byte[] buf =
        {
                0x41, 0x10, 0, 0
        };
        double result = XptVarParser.ibmToIeee(buf, 0, 4);
        assertEquals(1.0, result, 1e-10);
    }


    @Test
    void testIbmToIeee100()
    {
        // IBM 100.0: sign=0, exponent=66 (0x42), mantissa = 0x64000000000000
        // Value: (0x64 / 256.0) * 16^(66-64) = 0.390625 * 256 = 100.0
        byte[] buf =
        {
                0x42, 0x64, 0, 0, 0, 0, 0, 0
        };
        double result = XptVarParser.ibmToIeee(buf, 0, 8);
        assertEquals(100.0, result, 1e-10);
    }

    // --- getValue / parseString / parseDouble ---


    @Test
    void testParseStringValue()
    {
        VariableXpt vxpt = createVar("NAME", (short) 2, (short) 8);
        XptVarParser parser = new XptVarParser(vxpt, 0, StandardCharsets.UTF_8);

        byte[] buf = "TestName".getBytes(StandardCharsets.UTF_8);
        Object val = parser.getValue(buf);
        assertTrue(val instanceof String);
        assertEquals("TestName", val);
    }


    @Test
    void testParseNumericValue()
    {
        VariableXpt vxpt = createVar("AGE", (short) 1, (short) 8);
        XptVarParser parser = new XptVarParser(vxpt, 0, StandardCharsets.UTF_8);

        // IBM 1.0
        byte[] buf =
        {
                0x41, 0x10, 0, 0, 0, 0, 0, 0
        };
        Object val = parser.getValue(buf);
        assertTrue(val instanceof Double);
        assertEquals(1.0, (Double) val, 1e-10);
    }


    @Test
    void testParseStringWithOffset()
    {
        VariableXpt vxpt = createVar("NAME", (short) 2, (short) 4);
        XptVarParser parser = new XptVarParser(vxpt, 8, StandardCharsets.UTF_8);

        byte[] buf = new byte[12];
        System.arraycopy("Test".getBytes(StandardCharsets.UTF_8), 0, buf, 8, 4);
        String val = parser.parseString(buf);
        assertEquals("Test", val);
    }


    private VariableXpt createVar(String name, short typeId, short length)
    {
        VariableXpt vxpt = new VariableXpt();
        vxpt.name = name;
        vxpt.variableTypeId = typeId; // 1=Numeric, 2=Character
        vxpt.length = length;
        vxpt.label = name + " label";
        vxpt.formatTypeString = null;
        vxpt.formatLength = (short) 0;
        vxpt.formatDecimals = (short) 0;
        return vxpt;
    }


    /**
     * The 21 hand-made IBM values SAS 9.4 M7 read in P0 of the SAS direct file access plan (master
     * fixture {@code cumba-sas-utils} {@code xpt/sas-oracle-p0/m14_crafted_values.tsv}, SAS's
     * {@code put(x, hex16.)} in {@code m14_back.csv}), those with a non-zero mantissa: SAS
     * truncates the 56-bit mantissa to 53 bits. Rows 2, 3, 5, 6, 7 and 8 have more than 53
     * significant bits (a division in {@code double} rounds them, 1 ULP off); the others are exact
     * either way. Row 18 is our answer, not SAS's ({@code CC70000000000000}: a sign SAS invents on
     * bytes SAS never writes - a quirk we do not follow).
     */
    @ParameterizedTest(name = "row {0}: {1} -> {2}")
    @CsvSource(
    {
            "1, 4180000000000004, 4020000000000000", "2, 418000000000000C, 4020000000000001",
            "3, 4180000000000005, 4020000000000000", "4, 4180000000000003, 4020000000000000",
            "5, 4180000000000007, 4020000000000000", "6, C180000000000005, C020000000000000",
            "7, C18000000000000C, C020000000000001", "8, 41FFFFFFFFFFFFFF, 402FFFFFFFFFFFFF",
            "9, 4100000000000001, 3CB0000000000000", "10, 410FFFFFFFFFFFFF, 3FEFFFFFFFFFFFFE",
            "12, 2E00000000000001, 37F0000000000000", "14, 5F00000000000001, 4430000000000000",
            "15, 0010000000000000, 2FB0000000000000", "16, 8010000000000000, AFB0000000000000",
            "17, 7F10000000000000, 4F70000000000000", "18, 0000000000000001, 2C70000000000000",
            "20, 4110000000000001, 3FF0000000000001", "21, 4118000000000008, 3FF8000000000008"
    })
    void theCraftedValuesReadAsSasTruncatesThem(int aRow, String aIbm, String aSasBits)
    {
        assertEquals(aSasBits, bits(XptVarParser.ibmToIeee(HexFormat.of().parseHex(aIbm), 0, 8)));
    }


    /**
     * A short numeric (3 to 7 bytes) is promoted to 8 bytes with zero low bytes BEFORE the
     * conversion: the 3-byte {@code 41 0F FF} (an unnormalised mantissa) reads as the 8-byte
     * {@code 410FFF0000000000}, the 5-byte {@code C1 0F FF FF FF} as {@code C10FFFFFFF000000}.
     */
    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
    {
            "410FFF, 3FEFFE0000000000", "C10FFFFFFF, BFEFFFFFFE000000", "411000, 3FF0000000000000"
    })
    void aShortNumericIsPromotedBeforeTheConversion(String aIbm, String aBits)
    {
        byte[] buf = HexFormat.of().parseHex("FF" + aIbm + "FF");
        assertEquals(aBits, bits(XptVarParser.ibmToIeee(buf, 1, aIbm.length() / 2)));
    }


    /**
     * A zero mantissa stays the provider's own: a lead byte that is no missing tag ({@code a},
     * {@code $}: bytes SAS never writes) is {@link MissingValue#MIS_UNKNOWN}.
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource(
    {
            "6100000000000000", "2400000000000000"
    })
    void aZeroMantissaWithAnUnknownLeadByteIsAnUnknownMissing(String aIbm)
    {
        double value = XptVarParser.ibmToIeee(HexFormat.of().parseHex(aIbm), 0, 8);
        assertEquals(MissingValue.MIS_UNKNOWN,
                MissingValue.forValue(value, MissingValue.MIS_UNKNOWN));
        assertEquals(Double.doubleToRawLongBits(MissingValue.MIS_UNKNOWN.asDouble()),
                Double.doubleToRawLongBits(value));
    }


    private static String bits(double aValue)
    {
        long b = Double.doubleToRawLongBits(aValue);
        byte[] out = new byte[Long.BYTES];
        for (int i = 0; i < out.length; i++)
        {
            out[i] = (byte) (b >>> (Long.SIZE - Byte.SIZE * (i + 1)));
        }
        return HexFormat.of().withUpperCase().formatHex(out);
    }


    @Test
    void aSingleByteNumericIsALegalXportWidth()
    {
        // XPORT numerics are 1..8 bytes (the guard's own message says so). With only the exponent
        // byte present the mantissa is necessarily zero, so 0x00 is a true zero — rejecting length
        // 1 would fail a legal file rather than decode it.
        assertEquals(0.0d, XptVarParser.ibmToIeee(new byte[]
        {
                0x00
        }, 0, 1));
    }


    /**
     * A character value the parser's charset cannot decode fails, naming the bytes; the provider
     * adds the variable and the row (XU-Q1, D1). It used to decode silently as U+FFFD.
     */
    @Test
    void anUndecodableCharacterValueFails()
    {
        XptVarParser parser = new XptVarParser(createVar("TXT", (short) 2, (short) 4), 0,
                StandardCharsets.UTF_8);
        SasTextDecoding.UndecodableTextException e = assertThrows(
                SasTextDecoding.UndecodableTextException.class, () -> parser.getValue(new byte[]
                {
                        'C', 'a', 'f', (byte) 0xE9
                }));
        assertEquals("E9", e.getHexBytes());
        assertEquals("Café", new XptVarParser(createVar("TXT", (short) 2, (short) 4), 0,
                java.nio.charset.Charset.forName("windows-1252")).getValue(new byte[]
        {
                'C', 'a', 'f', (byte) 0xE9
        }));
    }


    /**
     * An auto-detecting charset decides from the bytes, so an all-ASCII value can be ISO-2022-JP
     * text ({@code ESC $ B ... ESC ( B}): it must reach the charset, not the ASCII fast path, which
     * would hand back the escape sequence as text.
     */
    @Test
    void anAllAsciiValueReachesAnAutoDetectingCharset()
    {
        XptVarParser parser = new XptVarParser(createVar("TXT", (short) 2, (short) 8), 0,
                java.nio.charset.Charset.forName("x-JISAutoDetect"));
        assertEquals("\u4E9C", parser.getValue(new byte[]
        {
                0x1B, '$', 'B', '0', '!', 0x1B, '(', 'B'
        }));
    }
}
