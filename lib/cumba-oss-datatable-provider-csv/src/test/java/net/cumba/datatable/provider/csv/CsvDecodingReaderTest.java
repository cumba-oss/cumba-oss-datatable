package net.cumba.datatable.provider.csv;

// OSS-IDENTITY provider-csv-decoding: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/**
 * {@link CsvDecodingReader} on its own: strict decoding, one marker per undecodable run, the run's
 * position, and the read contract a parser relies on.
 */
// Every reader here decodes an in-memory byte array: there is no resource to close (closing is
// tested on its own, closeClosesTheStream).
@SuppressWarnings("PMD.CloseResource")
class CsvDecodingReaderTest
{

    private static final Charset UTF8 = StandardCharsets.UTF_8;

    private static final Charset CP1252 = Charset.forName("windows-1252");

    private static byte[] bytes(int... aBytes)
    {
        byte[] res = new byte[aBytes.length];
        for (int i = 0; i < aBytes.length; i++)
        {
            res[i] = (byte) aBytes[i];
        }
        return res;
    }


    private static byte[] concat(byte[]... aParts)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : aParts)
        {
            out.writeBytes(p);
        }
        return out.toByteArray();
    }


    private static byte[] ascii(String aText)
    {
        return aText.getBytes(StandardCharsets.US_ASCII);
    }


    private static CsvDecodingReader reader(byte[] aBytes, Charset aCharset)
    {
        return new CsvDecodingReader(new ByteArrayInputStream(aBytes), aCharset);
    }


    /** Reads everything with a buffer of {@code aChunk} chars. */
    private static String readAll(CsvDecodingReader aReader, int aChunk) throws IOException
    {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[aChunk];
        int n;
        while ((n = aReader.read(buf, 0, buf.length)) != -1)
        {
            assertTrue(n > 0, "read returned 0 for a non-empty buffer");
            sb.append(buf, 0, n);
        }
        return sb.toString();
    }


    @Test
    void aByteUtf8CannotDecodeBecomesOneMarkerAndARun() throws IOException
    {
        CsvDecodingReader r = reader(concat(ascii("Caf"), bytes(0xE9), ascii("\n")), UTF8);

        assertEquals("Caf\uDFFF\n", readAll(r, 8_192));

        CsvDecodingReader.Run run = r.firstRun();
        assertNotNull(run);
        assertEquals(1, run.line());
        assertEquals(3, run.byteOffset());
        assertEquals(3, run.charOffset());
        assertEquals("E9", run.hexBytes());
        assertFalse(run.atEndOfInput());
        assertSame(UTF8, r.charset());
    }


    @Test
    void theRightCharsetDecodesWithoutARun() throws IOException
    {
        CsvDecodingReader r = reader(concat(ascii("Caf"), bytes(0xE9)), CP1252);

        assertEquals("Café", readAll(r, 8_192));
        assertFalse(r.hasRuns());
        assertNull(r.firstRun());
        assertNull(r.firstRunIn(0, Long.MAX_VALUE));
    }


    @Test
    void anUnmappableByteIsARun() throws IOException
    {
        CsvDecodingReader r = reader(concat(ascii("a"), bytes(0x81), ascii("b")), CP1252);

        assertEquals("a\uDFFFb", readAll(r, 8_192));
        assertEquals("81", r.firstRun().hexBytes());
    }


    @Test
    void anEncodedReplacementCharacterIsDataNotARun() throws IOException
    {
        CsvDecodingReader r = reader(bytes(0xEF, 0xBF, 0xBD), UTF8);

        assertEquals("�", readAll(r, 8_192));
        assertFalse(r.hasRuns());
    }


    /** U+1F3FF decodes to D83C DFFF: a valid pair, never a run (pre-go MED-1). */
    @Test
    void aValidPairEndingInDfffIsNotARun() throws IOException
    {
        CsvDecodingReader r = reader(bytes(0xF0, 0x9F, 0x8F, 0xBF), UTF8);

        assertEquals("🏿", readAll(r, 8_192));
        assertFalse(r.hasRuns());
    }


    @Test
    void anIncompleteSequenceAtTheEndIsOneRunAtTheEnd() throws IOException
    {
        CsvDecodingReader r = reader(concat(ascii("ab"), bytes(0xE2, 0x80)), UTF8);

        assertEquals("ab\uDFFF", readAll(r, 8_192));
        CsvDecodingReader.Run run = r.firstRun();
        assertEquals("E2 80", run.hexBytes());
        assertTrue(run.atEndOfInput());
        assertTrue(run.incomplete());
    }


    @Test
    void anIncompleteSequenceBeforeAnotherByteIsIncompleteButNotAtTheEnd() throws IOException
    {
        CsvDecodingReader r = reader(concat(bytes(0xE2, 0x80), ascii(",x")), UTF8);

        assertEquals("\uDFFF,x", readAll(r, 8_192));
        CsvDecodingReader.Run run = r.firstRun();
        assertEquals("E2 80", run.hexBytes());
        assertFalse(run.atEndOfInput());
        assertTrue(run.incomplete());
    }


    @Test
    void aByteThatCannotStartASequenceIsNotIncomplete() throws IOException
    {
        CsvDecodingReader r = reader(concat(bytes(0x92), ascii("s")), UTF8);

        readAll(r, 8_192);
        assertFalse(r.firstRun().incomplete());
    }


    @Test
    void linesAreCountedAcrossLfCrlfAndALoneCr() throws IOException
    {
        CsvDecodingReader r = reader(concat(ascii("a\nb\r\nc\rd"), bytes(0x92)), UTF8);

        assertEquals("a\nb\r\nc\rd\uDFFF", readAll(r, 8_192));
        assertEquals(4, r.firstRun().line());
        assertEquals(8, r.firstRun().charOffset());
    }


    /** A CRLF split between two reads is still one line end. */
    @Test
    void aCrlfSplitBetweenReadsCountsOnce() throws IOException
    {
        CsvDecodingReader r = reader(concat(ascii("a\r\nb"), bytes(0x92)), UTF8);

        assertEquals("a\r\nb\uDFFF", readAll(r, 1));
        assertEquals(2, r.firstRun().line());
    }


    /** A marker directly after a CR does not swallow the LF that follows as a second line. */
    @Test
    void aMarkerBetweenCrAndLfEndsTheCrLine() throws IOException
    {
        CsvDecodingReader r = reader(concat(ascii("a\r"), bytes(0x92), ascii("\nb"), bytes(0x92)),
                UTF8);

        assertEquals("a\r\uDFFF\nb\uDFFF", readAll(r, 8_192));
        assertEquals(2, r.firstRunIn(2, 3).line());
        assertEquals(3, r.firstRunIn(3, 10).line());
    }


    @Test
    void aRunAcrossTheBufferBoundaryIsOneRunAtTheRightOffset() throws IOException
    {
        byte[] lead = new byte[8_191];
        Arrays.fill(lead, (byte) 'x');
        CsvDecodingReader r = reader(concat(lead, bytes(0xE2, 0x80), ascii("y")), UTF8);

        String text = readAll(r, 8_192);

        assertEquals(8_193, text.length());
        assertEquals('\uDFFF', text.charAt(8_191));
        CsvDecodingReader.Run run = r.firstRun();
        assertEquals(8_191, run.byteOffset());
        assertEquals(8_191, run.charOffset());
        assertEquals("E2 80", run.hexBytes());
    }


    @Test
    void aValidSequenceAcrossTheBufferBoundaryDecodes() throws IOException
    {
        byte[] lead = new byte[8_191];
        Arrays.fill(lead, (byte) 'x');
        CsvDecodingReader r = reader(concat(lead, bytes(0xC3, 0xA9)), UTF8);

        assertTrue(readAll(r, 100).endsWith("xé"));
        assertFalse(r.hasRuns());
    }


    /** A run as the very first bytes, read one char at a time: the marker, never 0 (LOW-2). */
    @Test
    void aLeadingRunReadOneCharAtATimeReturnsTheMarker() throws IOException
    {
        CsvDecodingReader r = reader(concat(bytes(0x92), ascii("a")), UTF8);
        char[] one = new char[1];

        assertEquals(1, r.read(one, 0, 1));
        assertEquals('\uDFFF', one[0]);
        // the invariant: the run is published before the read returning its marker returns
        assertTrue(r.hasRuns());
        assertEquals(1, r.read(one, 0, 1));
        assertEquals('a', one[0]);
        assertEquals(-1, r.read(one, 0, 1));
    }


    @Test
    void aOneCharBufferReadsWhatALargeOneReads() throws IOException
    {
        byte[] input = concat(ascii("A,B\r\nx,"), bytes(0x92), ascii("y\n"), bytes(0xC3, 0xA9),
                bytes(0xE2, 0x80), ascii("\rz"), bytes(0xF0, 0x9F, 0x8F, 0xBF), bytes(0xC3));
        CsvDecodingReader small = reader(input, UTF8);
        CsvDecodingReader large = reader(input, UTF8);

        assertEquals(readAll(large, 8_192), readAll(small, 1));
        assertEquals(large.firstRunIn(0, Long.MAX_VALUE), small.firstRunIn(0, Long.MAX_VALUE));
        assertEquals(large.firstRunIn(10, Long.MAX_VALUE), small.firstRunIn(10, Long.MAX_VALUE));
        assertEquals(large.firstRunIn(14, Long.MAX_VALUE), small.firstRunIn(14, Long.MAX_VALUE));
    }


    /**
     * A surrogate pair read one char at a time comes out in two reads; a bad byte right after it is
     * still one marker at the right offset.
     */
    @Test
    void aPairReadOneCharAtATimeAndABadByteAfterIt() throws IOException
    {
        CsvDecodingReader r = reader(
                concat(bytes(0xF0, 0x9F, 0x8F, 0xBF), bytes(0x92), ascii("\n")), UTF8);

        assertEquals("\uD83C\uDFFF\uDFFF\n", readAll(r, 1));
        assertEquals(2, r.firstRun().charOffset());
        assertEquals(4, r.firstRun().byteOffset());
    }


    /**
     * A read into the middle of the caller's buffer fills it from the offset and counts from it.
     */
    @Test
    void aReadAtAnOffsetFillsFromTheOffset() throws IOException
    {
        CsvDecodingReader r = reader(ascii("abc"), UTF8);
        char[] buf = new char[10];

        assertEquals(3, r.read(buf, 4, 5));
        assertEquals("abc", new String(buf, 4, 3));
        assertEquals(-1, r.read(buf, 4, 5));
    }


    @Test
    void everyAsciiByteRoundTrips() throws IOException
    {
        byte[] input = new byte[128];
        for (int i = 0; i < input.length; i++)
        {
            input[i] = (byte) i;
        }

        String text = readAll(reader(input, UTF8), 8_192);

        assertEquals(new String(input, StandardCharsets.US_ASCII), text);
    }


    /** The first {@link CsvDecodingReader#MAX_RUNS} runs are kept, later ones only counted. */
    @Test
    void theFirstRunsAreKeptNotTheLatest() throws IOException
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < CsvDecodingReader.MAX_RUNS + 4; i++)
        {
            out.write('a');
            out.write(0x92);
        }
        CsvDecodingReader r = reader(out.toByteArray(), UTF8);

        readAll(r, 8_192);

        assertEquals(1, r.firstRun().charOffset());
        long last = 2L * CsvDecodingReader.MAX_RUNS - 1;
        assertEquals(last, r.firstRunIn(last, last + 1).charOffset());
        assertNull(r.firstRunIn(last + 1, Long.MAX_VALUE));
    }


    @Test
    void firstRunInSelectsByCharOffset() throws IOException
    {
        CsvDecodingReader r = reader(concat(bytes(0x92), ascii("ab"), bytes(0x93)), UTF8);

        readAll(r, 8_192);

        assertEquals("92", r.firstRunIn(0, 1).hexBytes());
        assertNull(r.firstRunIn(1, 3));
        assertEquals("93", r.firstRunIn(1, 4).hexBytes());
        assertNull(r.firstRunIn(4, 9));
    }


    @Test
    void emptyInputEndsAtOnceAndAZeroLengthReadReadsNothing() throws IOException
    {
        CsvDecodingReader r = reader(new byte[0], UTF8);

        assertEquals(0, r.read(new char[4], 0, 0));
        assertEquals(-1, r.read(new char[4], 0, 4));
        assertEquals(-1, r.read(new char[4], 0, 4));
    }


    @Test
    void closeClosesTheStream() throws IOException
    {
        boolean[] closed = new boolean[1];
        ByteArrayInputStream in = new ByteArrayInputStream(ascii("a"))
        {

            @Override
            public void close() throws IOException
            {
                closed[0] = true;
                super.close();
            }
        };
        try (CsvDecodingReader r = new CsvDecodingReader(in, UTF8))
        {
            assertEquals('a', r.read());
        }
        assertTrue(closed[0]);
    }
}
