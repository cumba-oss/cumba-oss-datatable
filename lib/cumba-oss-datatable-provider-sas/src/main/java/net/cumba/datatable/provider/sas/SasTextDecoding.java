package net.cumba.datatable.provider.sas;

// OSS-IDENTITY provider-sas: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import net.cumba.sasutils.StrictText;
import net.cumba.sasutils.TextDecodingException;
import org.jspecify.annotations.Nullable;

/**
 * Decodes the character values of the SAS readers (XPT and SAS7BDAT) strictly: bytes the charset
 * cannot decode, malformed or unmappable, fail as an {@link UndecodableTextException} instead of
 * becoming U+FFFD (owner ruling XU-Q1, 2026-10-29: <em>"The user should define the correct charset
 * up front."</em>). A multi-byte character cut off at the end of a value fails like any other
 * malformed sequence, and the exception says so (XU-Q8 ⓐ).
 * <p>
 * The common all-ASCII value keeps the cost of a plain {@code new String}: for a charset that
 * decodes 0x00-0x7F as ASCII (checked once, {@link #isAsciiCompatible(Charset)}), a value whose
 * bytes are all below 0x80 is decoded on a fast path. Only a value with a byte of 0x80 or above
 * takes the strict path, which uses a fresh decoder per call (decoders are not thread-safe, and the
 * column tasks run in parallel).
 */
public final class SasTextDecoding
{

    private SasTextDecoding()
    {
    }


    /**
     * Tells whether {@code aCharset} decodes every byte 0x00-0x7F as the ASCII character of that
     * code, so an all-ASCII value may take the fast path. An auto-detecting charset never does.
     *
     * @param aCharset
     *            the charset
     * @return {@code true} if the charset is ASCII-compatible
     */
    public static boolean isAsciiCompatible(Charset aCharset)
    {
        if (aCharset.newDecoder().isAutoDetecting())
        {
            // An auto-detecting charset (x-JISAutoDetect) picks its real charset from the bytes:
            // ASCII escape sequences (ESC $ B) switch it to ISO-2022, so an all-ASCII value is
            // not necessarily ASCII text -- the fast path would return the raw escape text.
            return false;
        }
        byte[] ascii = new byte[0x80];
        for (int i = 0; i < ascii.length; i++)
        {
            ascii[i] = (byte) i;
        }
        try
        {
            String decoded = StrictText.decode(ascii, 0, ascii.length, aCharset);
            return decoded.equals(new String(ascii, StandardCharsets.US_ASCII));
        }
        catch (TextDecodingException e)
        {
            return false;
        }
    }


    /**
     * Decodes {@code aLength} bytes from {@code aOffset} with {@code aCharset}, strictly.
     *
     * @param aBytes
     *            the buffer
     * @param aOffset
     *            the first byte of the value
     * @param aLength
     *            the value's length in bytes
     * @param aCharset
     *            the charset
     * @param aAsciiCompatible
     *            {@link #isAsciiCompatible(Charset)} of {@code aCharset}, computed once by the
     *            caller
     * @return the text
     * @throws UndecodableTextException
     *             if the bytes do not decode
     */
    public static String decode(byte[] aBytes, int aOffset, int aLength, Charset aCharset,
            boolean aAsciiCompatible)
    {
        if (aAsciiCompatible && isAscii(aBytes, aOffset, aLength))
        {
            return new String(aBytes, aOffset, aLength, StandardCharsets.ISO_8859_1);
        }
        try
        {
            return StrictText.decode(aBytes, aOffset, aLength, aCharset);
        }
        catch (TextDecodingException e)
        {
            throw new UndecodableTextException(e);
        }
    }


    /**
     * The SAS7BDAT variant of {@link #decode}: a multi-byte character SAS cut at the end of the
     * stored field is dropped ({@link StrictText#decodeCutTolerant}), every other failure throws as
     * {@link #decode} does. SAS cuts a value longer than its column at the column's byte length,
     * mid-character and silently, and shows the text before the cut; the owner ruled the cut tail
     * dropped (PLAN-bugfix-sas7bdat-reader-p0-differences RD-Q1 (a); SD-D44 item 5). Only for a
     * whole field read with the file's declared charset - the caller decides. XPT keeps
     * {@link #decode} (XU-Q8 ⓐ: it records no encoding).
     *
     * @param aBytes
     *            the observation bytes
     * @param aOffset
     *            the value's first byte
     * @param aLength
     *            the value's length in bytes: the whole stored field
     * @param aCharset
     *            the file's declared charset
     * @param aAsciiCompatible
     *            {@link #isAsciiCompatible(Charset)} of {@code aCharset}
     * @param aOnCut
     *            run once when a cut character is dropped (the reader counts them)
     * @return the text
     * @throws UndecodableTextException
     *             if the bytes do not decode for any other reason
     */
    public static String decodeSas7bdat(byte[] aBytes, int aOffset, int aLength, Charset aCharset,
            boolean aAsciiCompatible, Runnable aOnCut)
    {
        if (aAsciiCompatible && isAscii(aBytes, aOffset, aLength))
        {
            return new String(aBytes, aOffset, aLength, StandardCharsets.ISO_8859_1);
        }
        try
        {
            return StrictText.decodeCutTolerant(aBytes, aOffset, aLength, aCharset, aOnCut);
        }
        catch (TextDecodingException e)
        {
            throw new UndecodableTextException(e);
        }
    }


    private static boolean isAscii(byte[] aBytes, int aOffset, int aLength)
    {
        int end = aOffset + aLength;
        for (int i = aOffset; i < end; i++)
        {
            if (aBytes[i] < 0)
            {
                return false;
            }
        }
        return true;
    }


    /**
     * The message tokens every reader appends to an undecodable value (XU-P4): the variable, the
     * row, the charset and where it came from, the bytes, the truncation hint and the remedy.
     *
     * @param aSource
     *            the file name, or {@code file#MEMBER}
     * @param aVariable
     *            the variable (column) name, or {@code null} for a field of the dataset itself
     * @param aField
     *            {@code null} for a value; else the metadata field ({@code "label"}, ...)
     * @param aRow
     *            the 1-based table row, or {@code 0} for a metadata field
     * @param aCause
     *            the decode failure
     * @param aCharsetOrigin
     *            where the charset came from, e.g. {@code the "Charset" option}
     * @param aRemedy
     *            what the user can do
     * @return the message
     */
    public static String message(String aSource, @Nullable String aVariable,
            @Nullable String aField, long aRow, UndecodableTextException aCause,
            String aCharsetOrigin, String aRemedy)
    {
        StringBuilder b = new StringBuilder();
        b.append(aSource).append(": ");
        if (aField == null)
        {
            b.append("the value of variable ").append(aVariable).append(" in row ").append(aRow);
        }
        else if (aVariable == null)
        {
            b.append("the ").append(aField);
        }
        else
        {
            b.append("the ").append(aField).append(" of variable ").append(aVariable);
        }
        b.append(" cannot be decoded with charset ").append(aCause.getCharsetName()).append(" (")
                .append(aCharsetOrigin).append("): bytes ").append(aCause.getHexBytes())
                .append(" at byte ").append(aCause.getByteOffset() + 1).append('.')
                .append(aCause.getTruncationHint()).append(' ').append(aRemedy);
        return b.toString();
    }

    /**
     * A value the charset cannot decode. Unchecked, because it is raised inside the per-column
     * decode loops; the readers translate it into an {@code IOException} naming the variable and
     * row ({@link #message}).
     */
    public static final class UndecodableTextException extends RuntimeException
    {

        private static final long serialVersionUID = 1L;

        private final int byteOffset;

        private final String hexBytes;

        private final boolean atEnd;

        private final String truncationHint;

        private final String charsetName;

        /**
         * Wraps a strict decode failure of {@link StrictText}.
         *
         * @param aCause
         *            the failure
         */
        public UndecodableTextException(TextDecodingException aCause)
        {
            super(aCause.getMessage(), aCause);
            this.byteOffset = aCause.getByteOffset();
            this.hexBytes = aCause.getHexBytes();
            this.atEnd = aCause.isAtEnd();
            this.truncationHint = StrictText.truncationHint(aCause);
            this.charsetName = aCause.getCharsetName();
        }


        /**
         * Returns the 0-based offset of the first undecodable byte within the value.
         *
         * @return the offset
         */
        public int getByteOffset()
        {
            return byteOffset;
        }


        /**
         * Returns the undecodable bytes as hex pairs (at most 8).
         *
         * @return the hex text
         */
        public String getHexBytes()
        {
            return hexBytes;
        }


        /**
         * Tells whether the undecodable bytes run to the end of the value.
         *
         * @return {@code true} if they reach the end
         */
        public boolean isAtEnd()
        {
            return atEnd;
        }


        /**
         * Returns the sentence a message adds when the value ends inside, or with the first byte
         * of, a multi-byte character ({@link StrictText#truncationHint}), with a leading space; the
         * empty string otherwise.
         *
         * @return the hint
         */
        public String getTruncationHint()
        {
            return truncationHint;
        }


        /**
         * Returns the name of the charset that cannot decode them.
         *
         * @return the charset name
         */
        public String getCharsetName()
        {
            return charsetName;
        }

    }
}
