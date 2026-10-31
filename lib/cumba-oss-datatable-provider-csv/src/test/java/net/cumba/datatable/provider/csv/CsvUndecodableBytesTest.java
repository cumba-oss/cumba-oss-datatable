package net.cumba.datatable.provider.csv;

// OSS-IDENTITY provider-csv-decoding: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.univocity.parsers.csv.CsvParserSettings;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.io.Property;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A byte the configured charset cannot decode fails the load (owner ruling XU-Q1 ⓒ: <i>"The user
 * should define the correct charset up front."</i>), and the message names what a user needs to
 * find it: the file, the table row, the column, the physical line, the charset, the bytes and the
 * remedy (the "Charset" option). univocity reads ahead on its own thread, so the row and column are
 * taken from an in-stream marker ({@link CsvDecodingReader#UNDECODABLE}), never from the position
 * the parser happens to be at when the reading thread meets the byte.
 */
class CsvUndecodableBytesTest
{

    private static final byte BAD = (byte) 0x92;

    @TempDir
    Path tempDir;

    /** The provider with read-ahead forced on and an input buffer of 64 chars. */
    private static final class ReadAheadProvider extends CsvTableProvider
    {

        @Override
        protected CsvParserSettings buildParserSettings(BufferedInputStream aStream)
            throws IOException
        {
            CsvParserSettings ps = super.buildParserSettings(aStream);
            ps.setReadInputOnSeparateThread(true);
            ps.setInputBufferSize(64);
            return ps;
        }
    }


    /** Builds a file from text (UTF-8) and raw byte parts. */
    private static final class Bytes
    {

        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Bytes text(String aText)
        {
            out.writeBytes(aText.getBytes(StandardCharsets.UTF_8));
            return this;
        }


        Bytes raw(int... aBytes)
        {
            for (int b : aBytes)
            {
                out.write(b);
            }
            return this;
        }


        byte[] toBytes()
        {
            return out.toByteArray();
        }
    }

    private URI write(String aName, byte[] aContent) throws IOException
    {
        Path file = tempDir.resolve(aName);
        Files.write(file, aContent);
        return file.toUri();
    }


    private static Map<Property, String> charset(String aName)
    {
        Map<Property, String> props = new HashMap<>();
        props.put(CsvTableProvider.PROP_CHARSET, aName);
        return props;
    }


    private static void assertNames(String aMessage, String... aTokens)
    {
        for (String token : aTokens)
        {
            assertTrue(aMessage.contains(token), "'" + token + "' missing in: " + aMessage);
        }
    }


    private static String loadFailure(CsvTableProvider aProvider, URI aUri)
    {
        IOException e = assertThrows(IOException.class,
                () -> aProvider.provide(aUri, CsvProviderSupplier.FI_CSV));
        return String.valueOf(e.getMessage());
    }


    private static String metaFailure(CsvTableProvider aProvider, URI aUri)
    {
        IOException e = assertThrows(IOException.class,
                () -> aProvider.provideMetaData(aUri, CsvProviderSupplier.FI_CSV));
        return String.valueOf(e.getMessage());
    }


    /** A five-row file whose row 3 (line 4) holds a windows-1252 apostrophe. */
    private static byte[] alzheimer()
    {
        return new Bytes().text("ID,TSVAL\n1,one\n2,two\n3,Alzheimer").raw(BAD)
                .text("s\n4,four\n5,five\n").toBytes();
    }


    @Test
    void aByteUtf8CannotDecodeFailsTheLoadAndTheMetadataRead() throws Exception
    {
        URI uri = write("alz.csv", alzheimer());

        for (String message : new String[]
        {
                loadFailure(new CsvTableProvider(), uri), metaFailure(new CsvTableProvider(), uri)
        })
        {
            assertNames(message, "row 3", "TSVAL", "line 4", "UTF-8 (the default)", "Charset",
                    "bytes 92 at byte 33", "Reopen the file");
            assertTrue(message.startsWith("alz.csv: "), message);
            assertFalse(message.contains("truncated"), message);
        }
    }


    @Test
    void theRightCharsetLoadsTheFile() throws Exception
    {
        URI uri = write("alz.csv", alzheimer());

        IDataTable table = new CsvTableProvider().provide(uri, CsvProviderSupplier.FI_CSV,
                charset("windows-1252"));

        assertEquals(5, table.getRowCount());
        assertEquals("Alzheimer’s", table.getValue(2, 1));
        assertEquals("CONFIGURED", table.getMetaData().getMetaData("EncodingSource"));
    }


    @Test
    void aCleanFileLoadsAsBefore() throws Exception
    {
        URI uri = write("clean.csv", new Bytes().text("A,B\nx,Café\n\"q\",1\n").toBytes());

        IDataTable table = new CsvTableProvider().provide(uri, CsvProviderSupplier.FI_CSV);

        assertEquals(2, table.getRowCount());
        assertEquals("Café", table.getValue(0, 1));
        assertEquals("q", table.getValue(1, 0));
    }


    /**
     * The read-ahead thread decodes far beyond the record the parser is on; the row still comes out
     * exact, because the marker travels with the characters.
     */
    @Test
    void underReadAheadTheRowIsExact() throws Exception
    {
        Bytes b = new Bytes().text("ID,TXT\n");
        for (int i = 1; i < 20_000; i++)
        {
            b.text(i + ",v\n");
        }
        b.text("20000,x").raw(BAD).text("\n20001,w\n");
        URI uri = write("big.csv", b.toBytes());

        String message = loadFailure(new ReadAheadProvider(), uri);

        assertNames(message, "row 20000 ", "TXT", "line 20001");
    }


    /**
     * U+DFFF is also the low half of a valid surrogate pair: U+1F3FF decodes to {@code D83C DFFF}.
     * Such a value is data, never the marker (pre-go MED-1) -- here inside the read-ahead window of
     * a real undecodable byte, which still names its own row.
     */
    @Test
    void aValidPairEndingInDfffIsDataNotTheMarker() throws Exception
    {
        String skinTone = new String(Character.toChars(0x1F3FF));
        Bytes b = new Bytes().text("ID,TXT\n");
        for (int i = 1; i < 20_000; i++)
        {
            b.text(i + "," + (i == 19_997 ? skinTone : "v") + "\n");
        }
        b.text("20000,x").raw(BAD).text("\n");
        URI uri = write("pair.csv", b.toBytes());

        assertNames(loadFailure(new ReadAheadProvider(), uri), "row 20000 ", "TXT");

        URI clean = write("pairs.csv",
                new Bytes().text("A,B\n" + skinTone + ",x" + skinTone + "\n").toBytes());
        IDataTable table = new CsvTableProvider().provide(clean, CsvProviderSupplier.FI_CSV);
        assertEquals(skinTone, table.getValue(0, 0));
        assertEquals("x" + skinTone, table.getValue(0, 1));
    }


    @Test
    void aBadByteInTheHeaderNamesTheHeaderAndThePosition() throws Exception
    {
        URI uri = write("head.csv", new Bytes().text("A,B").raw(BAD).text(",C\n1,2,3\n").toBytes());

        for (String message : new String[]
        {
                loadFailure(new CsvTableProvider(), uri), metaFailure(new CsvTableProvider(), uri)
        })
        {
            assertNames(message, "header", "column 2", "line 1", "92");
        }
    }


    /** A cell beyond the header's columns has no name: the column is named by its position. */
    @Test
    void aCellBeyondTheHeaderIsNamedByPosition() throws Exception
    {
        URI uri = write("wide.csv",
                new Bytes().text("A,B\n1,2\n3,4,x").raw(BAD).text("\n").toBytes());

        assertNames(loadFailure(new CsvTableProvider(), uri), "row 2", "column 3", "line 3");
    }


    /** A quoted value spanning lines keeps the row exact; the line is the byte's own. */
    @Test
    void aMultiLineValueBeforeTheBadCellKeepsRowAndLineApart() throws Exception
    {
        URI uri = write("multi.csv",
                new Bytes().text("A,B\n1,\"two\nlines\"\n2,b").raw(BAD).text("\n").toBytes());

        assertNames(loadFailure(new CsvTableProvider(), uri), "row 2", "column B", "line 4");
    }


    /** Lines are counted across LF, CRLF and a lone CR. */
    @Test
    void crlfLinesAreCountedOnce() throws Exception
    {
        URI uri = write("crlf.csv",
                new Bytes().text("A,B\r\n1,x\r\n2,y").raw(BAD).text("\r\n").toBytes());

        assertNames(loadFailure(new CsvTableProvider(), uri), "row 2", "column B", "line 3");
    }


    /** Many bad cells: the first one is reported in full, whatever the run cap keeps. */
    @Test
    void theFirstOfManyBadCellsIsReportedInFull() throws Exception
    {
        Bytes b = new Bytes().text("A,B\n");
        for (int i = 1; i <= 17; i++)
        {
            b.text(i + ",x").raw(0xE9).text("\n");
        }
        URI uri = write("many.csv", b.toBytes());

        assertNames(loadFailure(new CsvTableProvider(), uri), "row 1 ", "column B", "line 2", "E9");
    }


    /**
     * Past the first {@link CsvDecodingReader#MAX_RUNS} runs a marker matches no recorded run: row
     * and column stay exact, the line and bytes are left out.
     */
    @Test
    void aMarkerPastTheRunCapStillNamesRowAndColumn() throws Exception
    {
        Bytes b = new Bytes().text("A,B\n");
        for (int i = 0; i < CsvDecodingReader.MAX_RUNS; i++)
        {
            b.text("# note ").raw(BAD).text("\n");
        }
        b.text("1,x").raw(0xE9).text("\n");
        URI uri = write("cap.csv", b.toBytes());

        String message = loadFailure(new CsvTableProvider(), uri);

        assertNames(message, "row 1 ", "column B", "UTF-8", "Charset");
        assertFalse(message.contains("E9"), message);
        assertFalse(message.contains("line "), message);
    }


    /** A bad byte in a skipped comment line still fails the load, at the end of the parse. */
    @Test
    void aBadByteInACommentLineFailsTheLoad() throws Exception
    {
        URI uri = write("comment.csv",
                new Bytes().text("A,B\n# note ").raw(BAD).text("\n1,2\n").toBytes());

        String message = loadFailure(new CsvTableProvider(), uri);
        assertNames(message, "comment.csv", "line 2", "bytes 92 at byte 12", "not read as data",
                "Charset");
        assertNames(metaFailure(new CsvTableProvider(), uri), "line 2", "not read as data");
    }


    /** A file with no record at all, only a comment holding a bad byte, fails on that byte. */
    @Test
    void aBadByteInTheOnlyLineFailsAsUnreadNotAsEmpty() throws Exception
    {
        URI uri = write("only.csv", new Bytes().text("# note ").raw(BAD).text("\n").toBytes());

        assertNames(loadFailure(new CsvTableProvider(), uri), "line 1", "not read as data");
        assertNames(metaFailure(new CsvTableProvider(), uri), "line 1", "not read as data");
    }


    /** A charset the user chose is named as the "Charset" option's. */
    @Test
    void aConfiguredCharsetIsNamedAsTheOptions() throws Exception
    {
        URI uri = write("ascii.csv", new Bytes().text("A,B\n1,caf").raw(0xE9).text("\n").toBytes());

        IOException e = assertThrows(IOException.class, () -> new CsvTableProvider().provide(uri,
                CsvProviderSupplier.FI_CSV, charset("US-ASCII")));

        assertNames(String.valueOf(e.getMessage()), "row 1 ", "column B",
                "US-ASCII (the \"Charset\" option)", "E9");
    }


    /**
     * A record after a comment line holding a bad byte is matched to its own run, never to the
     * comment's (pre-go MED-2).
     */
    @Test
    void theRecordAfterABadCommentNamesItsOwnRun() throws Exception
    {
        URI uri = write("between.csv", new Bytes().text("A,B\n# note ").raw(BAD).text("\nx,Caf")
                .raw(0xE9).text("\n").toBytes());

        String message = loadFailure(new CsvTableProvider(), uri);

        assertNames(message, "row 1 ", "column B", "line 3", "E9");
        assertFalse(message.contains("line 2"), message);
        assertFalse(message.contains("92"), message);
    }


    /**
     * The metadata read stops after the type-guessing sample; a bad byte beyond it is the load's
     * failure, never the metadata read's (whatever the read-ahead thread decoded).
     */
    @Test
    void aBadByteBeyondTheSampleFailsOnlyTheLoad() throws Exception
    {
        Bytes b = new Bytes().text("ID,TXT\n");
        for (int i = 1; i < 500; i++)
        {
            b.text(i + ",v\n");
        }
        b.text("500,x").raw(BAD).text("\n");
        URI uri = write("sample.csv", b.toBytes());
        Map<Property, String> props = new HashMap<>();
        props.put(CsvTableProvider.GUESS_ROW_COUNT, "2");

        DataTableMeta meta = new ReadAheadProvider().provideMetaData(uri,
                CsvProviderSupplier.FI_CSV, props);
        assertEquals(2, meta.getColumnCount());

        IOException e = assertThrows(IOException.class,
                () -> new ReadAheadProvider().provide(uri, CsvProviderSupplier.FI_CSV, props));
        assertNames(String.valueOf(e.getMessage()), "row 500", "TXT");
    }


    /**
     * A value cut inside a multi-byte sequence fails like any undecodable value, and the message
     * says it was probably truncated (owner ruling XU-Q8 ⓐ).
     */
    @Test
    void aValueCutInsideAMultiByteSequenceSaysProbablyTruncated() throws Exception
    {
        URI mid = write("cut.csv",
                new Bytes().text("A,B,C\n1,Caf").raw(0xE2, 0x80).text(",z\n").toBytes());
        assertNames(loadFailure(new CsvTableProvider(), mid), "row 1 ", "column B", "E2 80",
                "probably truncated");

        URI end = write("cutend.csv", new Bytes().text("A,B\n1,Caf").raw(0xE2, 0x80).toBytes());
        assertNames(loadFailure(new CsvTableProvider(), end), "row 1 ", "column B", "E2 80",
                "probably truncated");
    }


    /**
     * A value that ends with a lone lead byte gets the weaker hint: a cut after the first byte, or
     * text in another charset.
     */
    @Test
    void aLoneLeadByteAtTheEndMayBeACutOrTheWrongCharset() throws Exception
    {
        URI uri = write("lead.csv", new Bytes().text("A,B\n1,Caf").raw(0xC3).text("\n").toBytes());

        String message = loadFailure(new CsvTableProvider(), uri);

        assertNames(message, "row 1 ", "column B", "C3",
                "may have been truncated, or the charset is wrong");
        assertFalse(message.contains("probably truncated"), message);
    }


    /** A bad byte in the middle of a value is not a truncation. */
    @Test
    void anIncompleteSequenceInsideAValueIsNotCalledTruncated() throws Exception
    {
        URI uri = write("inner.csv",
                new Bytes().text("A,B\n1,Ca").raw(0xE2, 0x80).text("fe\n").toBytes());

        String message = loadFailure(new CsvTableProvider(), uri);

        assertNames(message, "row 1 ", "column B", "E2 80");
        assertFalse(message.contains("truncated"), message);
    }
}
