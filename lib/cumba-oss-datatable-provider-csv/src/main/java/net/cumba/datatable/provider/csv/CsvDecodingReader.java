package net.cumba.datatable.provider.csv;

// OSS-IDENTITY provider-csv-decoding: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jspecify.annotations.Nullable;

/**
 * Decodes a CSV byte stream strictly and marks every byte run the charset cannot decode in the
 * character stream itself (owner ruling XU-Q1 ⓒ: an undecodable byte fails the load; nothing is
 * replaced silently).
 * <p>
 * <b>Why a marker and not an exception.</b> univocity reads its input ahead on a thread of its own
 * ({@code readInputOnSeparateThread}), several buffers beyond the record the parser is on. An
 * exception thrown by this reader would surface at whatever record the parser happens to be on, not
 * at the record holding the byte. So the reader never throws for a bad byte: it emits one
 * {@link #UNDECODABLE} character in its place, records the run ({@link Run}: physical line, byte
 * offset, char offset, the bytes) and carries on. The marker travels with the characters into the
 * parsed cell, and {@link CsvRecordReader} fails the record that holds it -- the row and column are
 * exact whatever the read-ahead does.
 * <p>
 * <b>Why only an unpaired U+DFFF is the marker.</b> U+DFFF is also real data as the low half of a
 * valid surrogate pair (U+1F3FF decodes to {@code D83C DFFF}). The marker is therefore an
 * <i>unpaired</i> U+DFFF: one whose preceding character in the same cell is not a high surrogate. A
 * strict decoder never emits a lone surrogate, this reader emits its marker only after a complete
 * decoded character, and the parser never splits a pair across cells, so the rule is unambiguous. A
 * charset whose decoder can itself emit lone surrogates (CESU-8 / modified UTF-8 style input
 * decoded leniently) is not supported as a source charset; such a file fails the load anyway.
 * <p>
 * <b>Threads.</b> {@link #read(char[], int, int)} runs on univocity's reading thread, the run list
 * is read on the parser thread. The runs live in a {@link CopyOnWriteArrayList} that keeps the
 * <b>first</b> {@link #MAX_RUNS} runs (later ones are counted out, not rotated in), and
 * {@link #hasRuns()} is a {@code volatile} flag written after the append. A run is published before
 * the {@code read} call that returns its marker returns, so a consumer that sees the marker also
 * sees its run (the hand-off of univocity's buffers is a happens-before edge too).
 * <p>
 * Lines are counted on the decoded characters: {@code \n}, {@code \r\n} (once) and a lone
 * {@code \r} each end one.
 */
final class CsvDecodingReader extends Reader
{

    /** The character standing in for one undecodable byte run (unpaired, see the class doc). */
    static final char UNDECODABLE = '\uDFFF';

    /** How many runs are kept: the first ones, so the first failure is always reported in full. */
    static final int MAX_RUNS = 16;

    /** How many bytes of a run are kept (and shown as hex). */
    private static final int MAX_RUN_BYTES = 8;

    private static final int BUFFER_SIZE = 8_192;

    private static final HexFormat HEX = HexFormat.ofDelimiter(" ").withUpperCase();

    /**
     * One run of bytes the charset cannot decode.
     *
     * @param line
     *            the 1-based physical line of the file the run sits on
     * @param byteOffset
     *            the 0-based offset of the run's first byte in the file
     * @param charOffset
     *            the number of characters this reader emitted before the run's marker -- the
     *            marker's own position in the character stream
     * @param hexBytes
     *            the run's bytes as upper-case hex, space separated (at most
     *            {@link #MAX_RUN_BYTES})
     * @param atEndOfInput
     *            the run is the last bytes of the file (an incomplete trailing sequence)
     * @param incomplete
     *            the run's bytes are the start of a longer sequence that was cut off -- at the end
     *            of the input, or followed by a byte that cannot continue it
     */
    record Run(long line, long byteOffset, long charOffset, String hexBytes, boolean atEndOfInput,
            boolean incomplete)
    {

        /**
         * Tells whether the run is a single byte: a lead byte with nothing of its character after
         * it, which is a cut or text in another charset (windows-1252 {@code Café} read as UTF-8
         * ends with {@code E9}), unlike a lead byte with continuation bytes, which is a cut.
         *
         * @return {@code true} for a one-byte run
         */
        boolean singleByte()
        {
            return hexBytes.length() == 2;
        }
    }

    private final InputStream in;

    private final Charset charset;

    private final CharsetDecoder decoder;

    /** The undecoded bytes, kept in read mode between calls. */
    private final ByteBuffer bytes = ByteBuffer.allocate(BUFFER_SIZE);

    /** The file offset of {@code bytes}' index 0. */
    private long bufferStart;

    private boolean endOfInput;

    private boolean flushed;

    /**
     * Decoded characters not yet handed out: a character that needs two chars (a surrogate pair)
     * when the caller's buffer had room for one only. Kept in read mode.
     */
    private final CharBuffer spill = CharBuffer.allocate(4);

    /** A run was recorded whose marker could not be emitted yet (the caller's buffer was full). */
    private boolean markerPending;

    private long charsEmitted;

    private long line = 1;

    private boolean lastWasCr;

    /** The only state the parser thread reads; everything else stays on the reading thread. */
    private final RunLog runs = new RunLog();

    /**
     * Creates the reader.
     *
     * @param aIn
     *            the bytes; closed by {@link #close()}
     * @param aCharset
     *            the charset to decode with, strictly
     */
    CsvDecodingReader(InputStream aIn, Charset aCharset)
    {
        in = aIn;
        charset = aCharset;
        decoder = aCharset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        bytes.flip();
        spill.flip();
    }


    /**
     * Returns the charset this reader decodes with.
     *
     * @return the charset
     */
    Charset charset()
    {
        return charset;
    }


    /**
     * Tells whether any undecodable run was met so far. Cheap (one {@code volatile} read): the
     * record reader asks it once per record.
     *
     * @return {@code true} once a run was recorded
     */
    boolean hasRuns()
    {
        return runs.any;
    }


    /**
     * Returns the first recorded run, if any.
     *
     * @return the first run, or {@code null}
     */
    @Nullable
    Run firstRun()
    {
        return runs.any ? runs.list.get(0) : null;
    }


    /**
     * Returns the first recorded run whose marker lies in {@code [aFrom, aTo)} of the character
     * stream, or {@code null} -- none there, or it was past the first {@link #MAX_RUNS} runs.
     *
     * @param aFrom
     *            the first character offset of the range
     * @param aTo
     *            the offset just past the range
     * @return the run, or {@code null}
     */
    @Nullable
    Run firstRunIn(long aFrom, long aTo)
    {
        if (!runs.any)
        {
            return null;
        }
        for (Run r : runs.list)
        {
            if (r.charOffset() >= aFrom && r.charOffset() < aTo)
            {
                return r;
            }
        }
        return null;
    }


    @Override
    public int read(char[] aBuffer, int aOffset, int aLength) throws IOException
    {
        if (aLength == 0)
        {
            return 0;
        }
        CharBuffer out = CharBuffer.wrap(aBuffer, aOffset, aLength);
        while (out.hasRemaining())
        {
            if (spill.hasRemaining())
            {
                out.put(spill.get());
                continue;
            }
            if (markerPending)
            {
                emitMarker(out);
                continue;
            }
            if (flushed)
            {
                break;
            }
            int before = out.position();
            CoderResult cr = decoder.decode(bytes, out, endOfInput);
            if (cr.isUnderflow() && endOfInput)
            {
                // A flush that runs out of room stays pending: the next call decodes nothing more
                // (the decoder allows a repeated end-of-input decode) and flushes again.
                flushed = decoder.flush(out).isUnderflow();
            }
            countLines(aBuffer, before, out.position());
            if (cr.isError())
            {
                recordRun(cr.length());
            }
            else if (cr.isOverflow())
            {
                if (out.hasRemaining())
                {
                    // the next character needs more room than is left: decode it aside
                    decodeIntoSpill();
                }
            }
            else if (!endOfInput)
            {
                fill();
            }
        }
        int n = out.position() - aOffset;
        return n == 0 ? -1 : n;
    }


    /**
     * Decodes the next character(s) into {@link #spill}, for a caller's buffer too small for a
     * surrogate pair; counted (lines, chars) as they are decoded, like every other character. A
     * coder error here is left alone: the bytes stay unread, so the next direct decode meets and
     * records it, after the spilled characters.
     */
    private void decodeIntoSpill()
    {
        spill.clear();
        decoder.decode(bytes, spill, endOfInput);
        countLines(spill.array(), 0, spill.position());
        spill.flip();
    }


    /** Refills the byte buffer, keeping the undecoded rest; sets end of input at EOF. */
    private void fill() throws IOException
    {
        bufferStart += bytes.position();
        bytes.compact();
        try
        {
            int r = in.read(bytes.array(), bytes.position(), bytes.remaining());
            if (r == -1)
            {
                endOfInput = true;
            }
            else
            {
                bytes.position(bytes.position() + r);
            }
        }
        finally
        {
            bytes.flip();
        }
    }


    /**
     * Records the run the decoder just reported at the current byte position, skips its bytes and
     * leaves its marker pending.
     *
     * @param aLength
     *            the run's length in bytes
     */
    private void recordRun(int aLength)
    {
        int start = bytes.position();
        byte[] run = new byte[Math.min(aLength, MAX_RUN_BYTES)];
        bytes.get(start, run);
        bytes.position(start + aLength);
        boolean atEnd = endOfInput && !bytes.hasRemaining();
        if (runs.list.size() < MAX_RUNS)
        {
            runs.list.add(new Run(line, bufferStart + start, charsEmitted, HEX.formatHex(run),
                    atEnd, atEnd || isIncompleteSequence(run)));
        }
        runs.any = true;
        markerPending = true;
    }


    /**
     * Tells whether {@code aRun} is the start of a longer sequence: a fresh decoder, told more
     * input may follow, asks for more instead of reporting an error.
     */
    private boolean isIncompleteSequence(byte[] aRun)
    {
        CharsetDecoder probe = charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        ByteBuffer src = ByteBuffer.wrap(aRun);
        CoderResult cr = probe.decode(src, CharBuffer.allocate(MAX_RUN_BYTES * 2), false);
        return cr.isUnderflow() && src.hasRemaining();
    }


    private void emitMarker(CharBuffer aOut)
    {
        aOut.put(UNDECODABLE);
        markerPending = false;
        charsEmitted++;
        lastWasCr = false;
    }


    /** Counts the line ends among the characters just decoded into {@code [aFrom, aTo)}. */
    private void countLines(char[] aBuffer, int aFrom, int aTo)
    {
        for (int i = aFrom; i < aTo; i++)
        {
            char c = aBuffer[i];
            if (c == '\n')
            {
                if (!lastWasCr)
                {
                    line++;
                }
                lastWasCr = false;
            }
            else if (c == '\r')
            {
                line++;
                lastWasCr = true;
            }
            else
            {
                lastWasCr = false;
            }
        }
        charsEmitted += aTo - aFrom;
    }

    /**
     * The runs, shared with the parser thread: a copy-on-write list (at most {@link #MAX_RUNS}
     * appends, every read a safe-published snapshot) and a {@code volatile} flag written after the
     * append. Nothing else of the reader is read off the reading thread.
     */
    private static final class RunLog
    {

        final List<Run> list = new CopyOnWriteArrayList<>();

        volatile boolean any;
    }

    @Override
    public void close() throws IOException
    {
        in.close();
    }
}
