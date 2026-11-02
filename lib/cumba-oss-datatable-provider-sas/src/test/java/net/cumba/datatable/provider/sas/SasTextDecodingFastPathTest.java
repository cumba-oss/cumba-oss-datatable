package net.cumba.datatable.provider.sas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import net.cumba.datatable.provider.sas.SasTextDecoding.UndecodableTextException;
import org.junit.jupiter.api.Test;

/**
 * Which values take the all-ASCII fast path of {@link SasTextDecoding#decode}, and which charsets
 * count as ASCII-compatible. The fast path decodes without consulting the charset at all, so a
 * charset that is not ASCII-compatible must be recognised as such, and a value with any byte of
 * 0x80 or above must take the strict path even when the flag says the charset is compatible.
 */
class SasTextDecodingFastPathTest
{

    /** EBCDIC: 0x41 is a no-break space, 0xC1 is {@code A}; the zero byte is still U+0000. */
    private static final Charset EBCDIC = Charset.forName("IBM037");

    @Test
    void anEbcdicCharsetIsNotAsciiCompatibleThoughItDecodesTheZeroByteAsNul()
    {
        // every byte 0x00-0x7F must be compared, not only the first: IBM037 decodes 0x00 as
        // U+0000 like ASCII does, and differs from 0x01 on
        assertFalse(SasTextDecoding.isAsciiCompatible(EBCDIC));
        assertEquals(" ", SasTextDecoding.decode(new byte[]
        {
                0x41
        }, 0, 1, EBCDIC, SasTextDecoding.isAsciiCompatible(EBCDIC)));
    }


    @Test
    void aCharsetThatCannotDecodeTheAsciiBytesIsNotAsciiCompatible()
    {
        // UTF-32 reads 0x04050607 as one code point beyond U+10FFFF: malformed, so not compatible
        assertFalse(SasTextDecoding.isAsciiCompatible(StandardCharsets.UTF_32));
    }


    @Test
    void aValueOfOnlyHighBytesTakesTheStrictPath()
    {
        // "é" in UTF-8: both bytes are 0x80 or above, so the flag must not route it to the
        // ISO-8859-1 fast path ("Ã©")
        byte[] eAcute =
        {
                (byte) 0xC3, (byte) 0xA9
        };
        assertEquals("é", SasTextDecoding.decode(eAcute, 0, 2, StandardCharsets.UTF_8, true));

        // and a lone high byte still fails, rather than becoming a Latin-1 character
        assertThrows(UndecodableTextException.class, () -> SasTextDecoding.decode(new byte[]
        {
                (byte) 0xE9
        }, 0, 1, StandardCharsets.UTF_8, true));
    }


    /**
     * The flag alone decides the fast path, which maps each byte below 0x80 to the character of
     * that code without the charset; a value holding the zero byte is all-ASCII too. (A caller
     * passes {@link SasTextDecoding#isAsciiCompatible} as the flag; EBCDIC makes the two paths
     * visible.)
     */
    @Test
    void anAllAsciiValueIncludingTheZeroByteTakesTheFastPath()
    {
        byte[] value =
        {
                'A', 0x00
        };
        assertEquals("A\u0000", SasTextDecoding.decode(value, 0, 2, EBCDIC, true));
        assertEquals(" \u0000", SasTextDecoding.decode(value, 0, 2, EBCDIC, false));
    }


    @Test
    void theMessageNamesTheUndecodableByteOneBased()
    {
        UndecodableTextException e = assertThrows(UndecodableTextException.class,
                () -> SasTextDecoding.decode(new byte[]
                {
                        'a', 'b', (byte) 0xE9, 'c'
                }, 0, 4, StandardCharsets.UTF_8, true));
        assertEquals(2, e.getByteOffset());

        String message = SasTextDecoding.message("f.xpt", "TXT", null, 1, e, "o", "r");
        assertTrue(message.contains("bytes E9 at byte 3."), message);
    }
}
