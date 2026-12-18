package net.cumba.datatable.provider.sas;

// OSS-IDENTITY provider-sas: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import net.cumba.datatable.provider.sas.SasTextDecoding.UndecodableTextException;
import org.junit.jupiter.api.Test;

/**
 * The SAS readers decode character values strictly (owner ruling XU-Q1): bytes the charset cannot
 * decode fail, naming where and which; a sequence cut off at the end of a value says so (XU-Q8 ⓐ).
 * The all-ASCII fast path answers exactly what the strict path answers.
 */
class SasTextDecodingTest
{

    private static final Charset WINDOWS_1252 = Charset.forName("windows-1252");

    private static String decode(byte[] aBytes, Charset aCharset)
    {
        return SasTextDecoding.decode(aBytes, 0, aBytes.length, aCharset,
                SasTextDecoding.isAsciiCompatible(aCharset));
    }


    private static byte[] cafe()
    {
        return new byte[]
        {
                'C', 'a', 'f', (byte) 0xE9
        };
    }


    @Test
    void aWindows1252ByteFailsUnderUtf8NamingIt()
    {
        UndecodableTextException e = assertThrows(UndecodableTextException.class,
                () -> decode(cafe(), StandardCharsets.UTF_8));
        assertEquals("E9", e.getHexBytes());
        assertEquals(3, e.getByteOffset());
        assertEquals("UTF-8", e.getCharsetName());
    }


    @Test
    void theSameBytesDecodeUnderWindows1252()
    {
        assertEquals("Café", decode(cafe(), WINDOWS_1252));
        byte[] alzheimer = "Alzheimer's".getBytes(StandardCharsets.US_ASCII);
        alzheimer[9] = (byte) 0x92;
        assertEquals("Alzheimer’s", decode(alzheimer, WINDOWS_1252));
        assertThrows(UndecodableTextException.class,
                () -> decode(alzheimer, StandardCharsets.UTF_8));
    }


    @Test
    void anUnmappableWindows1252ByteFails()
    {
        // 0x81 has no character in windows-1252: unmappable, not replaced
        UndecodableTextException e = assertThrows(UndecodableTextException.class,
                () -> decode(new byte[]
                {
                        'a', (byte) 0x81
                }, WINDOWS_1252));
        assertEquals("81", e.getHexBytes());
    }


    @Test
    void theAsciiFastPathAnswersWhatTheStrictPathAnswers()
    {
        byte[] all = new byte[128];
        for (int i = 0; i < all.length; i++)
        {
            all[i] = (byte) i;
        }
        for (Charset charset : new Charset[]
        {
                StandardCharsets.UTF_8, WINDOWS_1252, StandardCharsets.ISO_8859_1,
                StandardCharsets.US_ASCII
        })
        {
            assertTrue(SasTextDecoding.isAsciiCompatible(charset), charset.name());
            assertEquals(SasTextDecoding.decode(all, 0, all.length, charset, false),
                    SasTextDecoding.decode(all, 0, all.length, charset, true), charset.name());
        }
        assertEquals(new String(all, StandardCharsets.US_ASCII), decode(all, WINDOWS_1252));
        // an offset/length window of a larger buffer
        assertEquals("BC", SasTextDecoding.decode("ABCD".getBytes(StandardCharsets.US_ASCII), 1, 2,
                StandardCharsets.UTF_8, true));
    }


    @Test
    void anAsciiIncompatibleCharsetNeverTakesTheFastPath()
    {
        // UTF-16 decodes byte pairs: "AB" is one char, not two
        Charset utf16 = StandardCharsets.UTF_16BE;
        assertFalse(SasTextDecoding.isAsciiCompatible(utf16));
        assertEquals("䅂", decode(new byte[]
        {
                'A', 'B'
        }, utf16));
    }


    /**
     * x-JISAutoDetect decodes the 0x00-0x7F bytes one by one as ASCII, but an all-ASCII value can
     * be ISO-2022-JP text (ESC $ B ... ESC ( B): it must take the strict path, never the fast one.
     */
    @Test
    void anAutoDetectingCharsetNeverTakesTheFastPath()
    {
        Charset auto = Charset.forName("x-JISAutoDetect");
        byte[] iso2022 =
        {
                0x1B, '$', 'B', '0', '!', 0x1B, '(', 'B'
        };

        assertFalse(SasTextDecoding.isAsciiCompatible(auto));
        assertEquals("\u4E9C", decode(iso2022, auto));
    }


    @Test
    void aSequenceCutOffAtTheEndSaysSoAndOneInTheMiddleDoesNot()
    {
        UndecodableTextException atEnd = assertThrows(UndecodableTextException.class,
                () -> decode(new byte[]
                {
                        'a', 'b', (byte) 0xE2, (byte) 0x80
                }, StandardCharsets.UTF_8));
        assertTrue(atEnd.isAtEnd());
        assertEquals("E2 80", atEnd.getHexBytes());

        UndecodableTextException middle = assertThrows(UndecodableTextException.class,
                () -> decode(new byte[]
                {
                        'a', (byte) 0xE2, (byte) 0x80, ' '
                }, StandardCharsets.UTF_8));
        assertFalse(middle.isAtEnd());

        String message = SasTextDecoding.message("f.xpt", "TXT", null, 7, atEnd,
                "the \"Charset\" option", "Remedy.");
        for (String token : new String[]
        {
                "f.xpt", "TXT", "row 7", "UTF-8", "\"Charset\"", "E2 80", "probably truncated",
                "Remedy."
        })
        {
            assertTrue(message.contains(token), token + " in: " + message);
        }
        assertFalse(SasTextDecoding.message("f.xpt", "TXT", null, 7, middle, "o", "r")
                .contains("truncated"));
    }


    /**
     * A value that ends with a lone lead byte (a two-byte character cut after its first byte, or
     * windows-1252 text read as UTF-8) gets the weaker hint: it may have been truncated, or the
     * charset is wrong.
     */
    @Test
    void aLoneLeadByteAtTheEndMayBeACutOrTheWrongCharset()
    {
        UndecodableTextException lead = assertThrows(UndecodableTextException.class,
                () -> decode(new byte[]
                {
                        'C', 'a', 'f', (byte) 0xC3
                }, StandardCharsets.UTF_8));

        String message = SasTextDecoding.message("f.xpt", "TXT", null, 1, lead,
                "the \"Charset\" option", "Remedy.");

        assertTrue(message.contains("C3"), message);
        assertTrue(message.contains("may have been truncated, or the charset is wrong"), message);
        assertFalse(message.contains("probably truncated"), message);
    }


    @Test
    void aMetadataFieldIsNamedInsteadOfARow()
    {
        UndecodableTextException e = assertThrows(UndecodableTextException.class,
                () -> decode(cafe(), StandardCharsets.UTF_8));
        String label = SasTextDecoding.message("f.sas7bdat", "TXT", "label", 0, e, "o", "r");
        assertTrue(label.contains("the label of variable TXT") && !label.contains("row"), label);
        String dataset = SasTextDecoding.message("f.sas7bdat", null, "dataset label", 0, e, "o",
                "r");
        assertTrue(dataset.contains("the dataset label cannot"), dataset);
    }

    // ---------- the SAS7BDAT variant (RD-T7; RD-Q1 (a): the cut tail dropped) ----------


    private static String sas7bdat(byte[] aBytes, Charset aCharset, int[] aCuts)
    {
        return SasTextDecoding.decodeSas7bdat(aBytes, 0, aBytes.length, aCharset,
                SasTextDecoding.isAsciiCompatible(aCharset), () -> aCuts[0]++);
    }


    /** A multi-byte character cut at the end of the field, two bytes or one: the text before it. */
    @Test
    void theSas7bdatVariantDropsACutCharacterAtTheEnd()
    {
        int[] cuts = new int[1];
        assertEquals("\u00C4", sas7bdat(new byte[]
        {
                (byte) 0xC3, (byte) 0x84, (byte) 0xE2, (byte) 0x82
        }, StandardCharsets.UTF_8, cuts));
        assertEquals("\u65E5", sas7bdat(new byte[]
        {
                (byte) 0xE6, (byte) 0x97, (byte) 0xA5, (byte) 0xE6
        }, StandardCharsets.UTF_8, cuts));
        assertEquals(2, cuts[0], "each dropped tail is reported");
    }


    /**
     * The fast path is untouched: an all-ASCII value is the same string as {@link #decode}, and no
     * cut is reported; text that decodes on the slow path is unchanged too.
     */
    @Test
    void theSas7bdatVariantAnswersWhatDecodeAnswersForTextThatDecodes()
    {
        int[] cuts = new int[1];
        byte[] ascii = "plain value     ".getBytes(StandardCharsets.US_ASCII);
        byte[] utf8 = "caf\u00E9 \u20AC   ".getBytes(StandardCharsets.UTF_8);

        assertEquals(decode(ascii, StandardCharsets.UTF_8),
                sas7bdat(ascii, StandardCharsets.UTF_8, cuts));
        assertEquals(decode(utf8, StandardCharsets.UTF_8),
                sas7bdat(utf8, StandardCharsets.UTF_8, cuts));
        assertEquals(0, cuts[0]);
    }


    /**
     * Every other failure fails as {@link #decode} does: a byte that cannot start a character, and
     * an unfinished character followed by blanks.
     */
    @Test
    void theSas7bdatVariantStaysStrictWhereTheBytesAreNoCut()
    {
        int[] cuts = new int[1];
        // 0x92 cannot start a UTF-8 character (a windows-1252 quote read as UTF-8)
        assertThrows(UndecodableTextException.class, () -> sas7bdat(new byte[]
        {
                'C', 'a', (byte) 0x92, 'e'
        }, StandardCharsets.UTF_8, cuts));
        UndecodableTextException blanks = assertThrows(UndecodableTextException.class,
                () -> sas7bdat(new byte[]
                {
                        (byte) 0xC3, (byte) 0x84, (byte) 0xE2, (byte) 0x82, 0x20, 0x20
                }, StandardCharsets.UTF_8, cuts));
        assertFalse(blanks.getMessage().contains("truncated"), blanks.getMessage());
        assertEquals(0, cuts[0]);
    }
}
