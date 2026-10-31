package net.cumba.datatable.provider.csv;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.univocity.parsers.csv.CsvParserSettings;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import net.cumba.datatable.DataTableMeta;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A read that stops before the end of the input stops the parser, and with it univocity's input
 * reading thread. With {@code readInputOnSeparateThread} that thread reads ahead into a bounded set
 * of buffers; once they are full it waits for the parser to take one, and closing the underlying
 * stream does not wake it -- only {@code stopParsing()} does. A read that leaves the parser running
 * therefore leaks one parked thread per open. The metadata read stops early, after the
 * type-guessing sample, and so does a load that fails on an undecodable byte. (This provider has no
 * loading progress listener, so a load cannot be aborted mid-file the way the internal twin's test
 * does it.)
 * <p>
 * The input buffers are made tiny (a subclass of the provider adjusts its parser settings) so a
 * file of a few kilobytes fills them. Each assertion waits for the thread with a bounded
 * {@link Thread#join(long)}, never a sleep.
 */
class CsvParserStopTest
{

    /** univocity's name for the read-ahead thread of a {@code readInputOnSeparateThread} parse. */
    private static final String READER_THREAD = "unVocity-parsers input reading thread";

    /** How long a stopped reading thread may take to end. */
    private static final long JOIN_MILLIS = 2_000;

    @TempDir
    Path tempDir;

    /** The provider with read-ahead forced on and buffers small enough to fill. */
    private static final class TinyBufferProvider extends CsvTableProvider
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

    private URI bigCsv() throws IOException
    {
        Path file = Files.createTempFile(tempDir, "stop", ".csv");
        Files.writeString(file, "A,B\n" + bigCsvText(), StandardCharsets.UTF_8);
        return file.toUri();
    }


    private static String bigCsvText()
    {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 5_000; i++)
        {
            sb.append(i).append(",x\n");
        }
        return sb.toString();
    }


    private static Set<Thread> readerThreads()
    {
        Set<Thread> res = new HashSet<>();
        for (Thread t : Thread.getAllStackTraces().keySet())
        {
            if (READER_THREAD.equals(t.getName()) && t.isAlive())
            {
                res.add(t);
            }
        }
        return res;
    }


    /** Every reading thread started since {@code aBefore} has ended (bounded wait). */
    private static void assertNoReaderThreadOutlives(Set<Thread> aBefore)
        throws InterruptedException
    {
        for (Thread t : readerThreads())
        {
            if (!aBefore.contains(t))
            {
                t.join(JOIN_MILLIS);
                assertFalse(t.isAlive(),
                        "the parser was not stopped: its reading thread is " + t.getState());
            }
        }
    }


    @Test
    void metadataReadStopsTheParserAfterTheSample() throws Exception
    {
        TinyBufferProvider provider = new TinyBufferProvider();
        provider.setGuessingRowCount(2);
        URI uri = bigCsv();
        Set<Thread> before = readerThreads();

        DataTableMeta meta = provider.provideMetaData(uri, CsvProviderSupplier.FI_CSV);

        assertEquals(2, meta.getColumnCount());
        assertNoReaderThreadOutlives(before);
    }


    /**
     * A byte the charset cannot decode fails the load early, while most of the file is unread: the
     * parser is stopped all the same.
     */
    @Test
    void aDecodeFailureStopsTheParser() throws Exception
    {
        TinyBufferProvider provider = new TinyBufferProvider();
        provider.setGuessingRowCount(2);
        Path file = Files.createTempFile(tempDir, "bad", ".csv");
        byte[] head = "A,B\n1,x\n2,".getBytes(StandardCharsets.UTF_8);
        byte[] tail = bigCsvText().getBytes(StandardCharsets.UTF_8);
        byte[] content = new byte[head.length + 1 + tail.length];
        System.arraycopy(head, 0, content, 0, head.length);
        content[head.length] = (byte) 0x92;
        System.arraycopy(tail, 0, content, head.length + 1, tail.length);
        Files.write(file, content);
        Set<Thread> before = readerThreads();

        IOException e = assertThrows(IOException.class,
                () -> provider.provide(file.toUri(), CsvProviderSupplier.FI_CSV));

        assertTrue(String.valueOf(e.getMessage()).contains("row 2"), e.getMessage());
        assertNoReaderThreadOutlives(before);
    }


    /** The reader itself: stopping it closes the input it was given. */
    @Test
    void stopParsingClosesTheInput()
    {
        boolean[] closed = new boolean[1];
        CsvParserSettings ps = new CsvParserSettings();
        ps.setReadInputOnSeparateThread(false);
        // as the provider does; the default separator is the platform's (CRLF on Windows)
        ps.setLineSeparatorDetectionEnabled(true);
        CsvRecordReader r = new CsvRecordReader(ps);
        // try-with-resources only as the test's own safety net: closing twice is harmless.
        try (StringReader in = new StringReader("a,b\nc,d\ne,f\n")
        {

            @Override
            public void close()
            {
                closed[0] = true;
                super.close();
            }
        })
        {
            r.beginParsing(in);
            assertEquals("a", Objects.requireNonNull(r.next()).getValue(0));
            assertFalse(closed[0], "one record read, the rest still pending");

            r.stopParsing();

            assertTrue(closed[0]);
        }
    }
}
