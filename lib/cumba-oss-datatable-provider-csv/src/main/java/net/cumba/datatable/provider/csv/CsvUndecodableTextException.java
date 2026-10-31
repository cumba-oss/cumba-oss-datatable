package net.cumba.datatable.provider.csv;

// OSS-IDENTITY provider-csv-decoding: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.io.IOException;
import java.net.URI;
import java.nio.charset.Charset;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * A parsed record holds a cell with an undecodable byte run (the marker of
 * {@link CsvDecodingReader}). Unchecked, because it leaves the record reader's {@code next()}; the
 * provider translates it into an {@code IOException} naming the file, row, column, line, charset
 * and bytes.
 */
final class CsvUndecodableTextException extends RuntimeException
{

    private static final long serialVersionUID = 1L;

    /** What the user can do about an undecodable byte (XU-P4). */
    static final String REMEDY = "Reopen the file and choose its charset in the \"Charset\" option.";

    /** The hint of a value that ends inside a multi-byte sequence (owner ruling XU-Q8 ⓐ). */
    static final String TRUNCATED = "The value ends inside a multi-byte character - it was"
            + " probably truncated by the program that wrote the file.";

    /**
     * The weaker hint of a value that ends with the first byte of a multi-byte character only: a
     * cut, or the wrong charset (the sas-utils StrictText wording, LEAD_BYTE).
     */
    static final String LEAD_BYTE = "The value ends with the first byte of a multi-byte character"
            + " - it may have been truncated, or the charset is wrong.";

    private final long recordOrdinal;

    private final int cellIndex;

    private final String cellText;

    private final transient CsvDecodingReader.@Nullable Run run;

    private final boolean truncated;

    /**
     * Creates the exception.
     *
     * @param aRecordOrdinal
     *            the record's ordinal in the file: {@code 0} for the header, else the 1-based table
     *            row the record would become
     * @param aCellIndex
     *            the 0-based index of the cell holding the marker
     * @param aCellText
     *            the cell's text, the marker included
     * @param aRun
     *            the run the marker stands for, or {@code null} when it is past the runs the reader
     *            keeps
     * @param aTruncated
     *            the marker ends the cell and the run is an incomplete multi-byte sequence -- the
     *            value was probably cut off by the program that wrote the file (owner ruling XU-Q8
     *            ⓐ)
     */
    CsvUndecodableTextException(long aRecordOrdinal, int aCellIndex, String aCellText,
            CsvDecodingReader.@Nullable Run aRun, boolean aTruncated)
    {
        super("record " + aRecordOrdinal + ", cell " + (aCellIndex + 1)
                + " holds bytes the charset cannot decode");
        recordOrdinal = aRecordOrdinal;
        cellIndex = aCellIndex;
        cellText = aCellText;
        run = aRun;
        truncated = aTruncated;
    }


    /**
     * Returns the record's ordinal: {@code 0} for the header, else the 1-based table row.
     *
     * @return the ordinal
     */
    long recordOrdinal()
    {
        return recordOrdinal;
    }


    /**
     * Returns the 0-based index of the cell holding the marker.
     *
     * @return the cell index
     */
    int cellIndex()
    {
        return cellIndex;
    }


    /**
     * Returns the cell's text, the marker included.
     *
     * @return the text
     */
    String cellText()
    {
        return cellText;
    }


    /**
     * Returns the run the marker stands for, or {@code null} past the runs the reader keeps.
     *
     * @return the run, or {@code null}
     */
    CsvDecodingReader.@Nullable Run run()
    {
        return run;
    }


    /**
     * Tells whether the value was probably truncated (XU-Q8 ⓐ).
     *
     * @return {@code true} if the marker ends the cell and its run is an incomplete sequence
     */
    boolean truncated()
    {
        return truncated;
    }


    /**
     * The {@code IOException} the provider throws for this record (the XU-P4 tokens): the file, the
     * row ({@code header} for the header record), the column (its header name, or its 1-based
     * position when the header has none for it or is itself the failing record), the physical line,
     * the charset and where it came from, the bytes, the truncation hint and the remedy.
     *
     * @param aSource
     *            the file
     * @param aHeader
     *            the header record, or {@code null} when it is the failing one
     * @param aCharset
     *            the charset the file was decoded with
     * @param aConfigured
     *            the charset came from the "Charset" option (else it is the default)
     * @return the exception, with this one as its cause
     */
    IOException toIOException(URI aSource, @Nullable CsvRecord aHeader, Charset aCharset,
            boolean aConfigured)
    {
        StringBuilder b = new StringBuilder(sourceName(aSource)).append(": ");
        if (recordOrdinal == 0)
        {
            b.append("the header name of column ").append(cellIndex + 1);
        }
        else
        {
            String column = String.valueOf(cellIndex + 1);
            if (aHeader != null && cellIndex < aHeader.getColumnCount()
                    && !aHeader.getValue(cellIndex).isBlank())
            {
                column = aHeader.getValue(cellIndex);
            }
            b.append("the value of column ").append(column).append(" in row ")
                    .append(recordOrdinal);
        }
        CsvDecodingReader.Run r = run;
        if (r != null)
        {
            b.append(" (line ").append(r.line()).append(')');
        }
        b.append(" cannot be decoded with charset ").append(aCharset.name())
                .append(origin(aConfigured));
        if (r != null)
        {
            b.append(": bytes ").append(r.hexBytes()).append(" at byte ")
                    .append(r.byteOffset() + 1);
        }
        b.append('.');
        if (truncated && r != null)
        {
            b.append(' ').append(r.singleByte() ? LEAD_BYTE : TRUNCATED);
        }
        b.append(' ').append(REMEDY);
        return new IOException(b.toString(), this);
    }


    /**
     * The {@code IOException} for a run no parsed record holds -- it sits in a line the parser
     * skips (a comment line): the file still cannot be read with this charset (owner ruling XU-Q1
     * ⓒ: no undecodable byte passes silently).
     *
     * @param aSource
     *            the file
     * @param aRun
     *            the run
     * @param aCharset
     *            the charset the file was decoded with
     * @param aConfigured
     *            the charset came from the "Charset" option (else it is the default)
     * @return the exception
     */
    static IOException unread(URI aSource, CsvDecodingReader.Run aRun, Charset aCharset,
            boolean aConfigured)
    {
        return new IOException(sourceName(aSource) + ": line " + aRun.line()
                + " cannot be decoded with charset " + aCharset.name() + origin(aConfigured)
                + ": bytes " + aRun.hexBytes() + " at byte " + (aRun.byteOffset() + 1)
                + ". The line was not read as data (a comment line), but its bytes are part of"
                + " the file. " + REMEDY);
    }


    private static String origin(boolean aConfigured)
    {
        return aConfigured ? " (the \"Charset\" option)" : " (the default)";
    }


    /** The last segment of the URI's path, or of the whole URI when it has no path. */
    static String sourceName(URI aSource)
    {
        String path = Objects.requireNonNullElse(aSource.getPath(), aSource.toString());
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
