package net.cumba.datatable.provider.sas.sas7bdat;

// OSS-IDENTITY provider-sas: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.concurrent.atomic.LongAdder;
import lombok.Getter;
import net.cumba.datatable.provider.sas.SasTextDecoding;
import net.cumba.datatable.values.MissingValue;
import net.cumba.sasutils.VariableType;
import net.cumba.sasutils.bdat.VariableBdat;
import org.apache.commons.lang3.ArrayUtils;
import org.jspecify.annotations.Nullable;

/**
 * Parses individual variable values from a BDAT observation byte buffer. Numeric variables are
 * stored as IEEE 754 doubles (potentially in little-endian order). Character variables are decoded
 * using the configured charset.
 *
 * <p>
 * <b>Immutable, and required to stay that way.</b> {@code BdatParallelLoader} shares a single
 * instance of this class across every worker thread and calls {@link #getValue(byte[])}
 * concurrently, so any per-instance mutable state would be a data race producing silently wrong
 * cell values. Every field is {@code final} and each parse allocates its own scratch; the
 * {@code TODO} on {@link #parseDouble(byte[])} about avoiding the copy must therefore <em>not</em>
 * be resolved with a reusable instance buffer — the obvious optimisation is the one thing that
 * would break the parallel loader.
 * </p>
 */
public class BdatVarParser
{

    private static final Logger LOGGER = System.getLogger(BdatVarParser.class.getName());

    @Getter
    private final VariableBdat bdatVar;

    private final VariableType type;

    private final int length;

    private final int offset;

    private final Charset charset;

    /** {@link SasTextDecoding#isAsciiCompatible(Charset)} of {@link #charset}, computed once. */
    private final boolean asciiCompatible;

    private final ByteOrder byteOrder;

    /**
     * Whether a value SAS cut mid-character at the column's byte length loses the cut character
     * instead of failing ({@link SasTextDecoding#decodeSas7bdat}): only when {@link #charset} is
     * the file's declared charset.
     */
    private final boolean cutTolerant;

    /** The values whose cut character was dropped; the parallel loader's workers share it. */
    private final LongAdder cutTails = new LongAdder();

    /**
     * Create a new parser for the given BDAT variable; a character value decodes strictly.
     *
     * @param aVar
     *            the BDAT variable descriptor.
     * @param aCharset
     *            the charset for decoding character variables.
     * @param aByteOrder
     *            the byte order used in the BDAT file.
     */
    public BdatVarParser(VariableBdat aVar, Charset aCharset, ByteOrder aByteOrder)
    {
        this(aVar, aCharset, aByteOrder, false);
    }


    /**
     * Create a new parser for the given BDAT variable.
     *
     * @param aVar
     *            the BDAT variable descriptor.
     * @param aCharset
     *            the charset for decoding character variables.
     * @param aByteOrder
     *            the byte order used in the BDAT file.
     * @param aCutTolerant
     *            whether {@code aCharset} is the file's declared charset, so that a value SAS cut
     *            mid-character at the column's byte length is read without the cut character (RD-Q1
     *            (a)); {@code false} decodes strictly
     */
    public BdatVarParser(VariableBdat aVar, Charset aCharset, ByteOrder aByteOrder,
            boolean aCutTolerant)
    {
        cutTolerant = aCutTolerant;
        bdatVar = aVar;
        type = aVar.getType();
        length = aVar.getLength();
        offset = aVar.getOffset().intValue();
        charset = aCharset;
        asciiCompatible = SasTextDecoding.isAsciiCompatible(aCharset);
        byteOrder = aByteOrder;
    }


    /**
     * Parse the value of this variable from the given observation byte buffer.
     *
     * @param aBuffer
     *            the observation byte buffer.
     * @return the parsed value: a {@code Double} for numeric variables or a {@code String} for
     *         character variables.
     */
    public Object getValue(byte[] aBuffer)
    {

        return switch (type)
        {
        case NUMERIC -> parseDouble(aBuffer);
        case CHARACTER -> parseString(aBuffer);
        };
    }


    /**
     * The SAS missing a NaN carries in <b>ReadStat's</b> tag scheme, or {@code null} when its tag
     * byte is none of that scheme's.
     *
     * <p>
     * A SAS7BDAT missing is a NaN whose third-highest byte (bits 47..40) is a tag. SAS itself
     * writes the complement of {@code 0}, {@code 1}, {@code 2}..{@code 27} for {@code ._},
     * {@code .} and {@code .A}..{@code .Z} ({@code 0xFF}, {@code 0xFE}, {@code 0xFD}..), which
     * {@link #parseDouble} decodes first. ReadStat &mdash; the library behind R's {@code haven}
     * &mdash; writes the complement of the missing's <em>ASCII character</em> instead: {@code ~'.'}
     * = {@code 0xD1} for the system missing (the bits {@code 0x7FF8D10000000000}
     * {@code haven::write_sas} stores for every {@code NA}, {@code NaN} and infinity), {@code ~'_'}
     * = {@code 0xA0}, {@code ~'A'}..{@code ~'Z'} = {@code 0xBE}..{@code 0xA5}; its own reader
     * accepts both schemes. The two do not overlap, so a file written by either tool reads the same
     * missing. Until 2026-11-19 only SAS's scheme was decoded here and every missing cell of a
     * haven-written file read {@link MissingValue#MIS_UNKNOWN}.
     * </p>
     *
     * @param aBits
     *            the raw bits of a NaN that is not bare and carries no SAS-scheme tag.
     * @return the missing value, or {@code null}.
     */
    static @Nullable MissingValue readStatTag(long aBits)
    {
        int tag = (int) (~(aBits >> 40) & 0xFF);
        if (tag == '.')
        {
            return MissingValue.MIS;
        }
        if (tag == '_')
        {
            return MissingValue.MIS__;
        }
        if (tag >= 'A' && tag <= 'Z')
        {
            return MissingValue.forValue(MissingValue.MIS_A.getValue() + tag - 'A');
        }
        return null;
    }


    /**
     * Parse a numeric value from the observation buffer. Handles byte order reversal for
     * little-endian files and maps SAS NaN missing value bit patterns to {@link MissingValue}
     * encoded doubles.
     *
     * @param aBuffer
     *            the observation byte buffer.
     * @return the parsed IEEE 754 double value, or a NaN encoding a SAS missing value; an IEEE
     *         infinity is a NaN encoding {@link MissingValue#POS_INF} or
     *         {@link MissingValue#NEG_INF}.
     */
    public double parseDouble(byte[] aBuffer)
    {
        // TODO: unpack without copy — but NOT via a reusable instance field; see the class
        // javadoc. This method runs concurrently on one shared instance.

        byte[] full = new byte[8];
        if (byteOrder == ByteOrder.LITTLE_ENDIAN)
        {
            int subOffset = 8 - length;
            System.arraycopy(aBuffer, offset, full, subOffset, length);
            ArrayUtils.reverse(full);
        }
        else
        {
            System.arraycopy(aBuffer, offset, full, 0, length);
        }

        try
        {
            double res = unpackFloat64(full, 0, 8);
            if (Double.isNaN(res))
            {
                if (MissingValue.isBareNaN(res))
                {
                    // ⭐ Owner rulings E5 ("NaN should get mis") and N1 ("SAS: canonical only"): a
                    // NaN that carries no SAS code at all is MIS. Tested on the FULL bits, before
                    // the tag mask below, which folds 0x00 and 0x80 together; a bare NaN's tag is
                    // 0x00 and falls through every code, so it used to read MIS_UNKNOWN.
                    return MissingValue.MIS.asDouble();
                }
                long val = Double.doubleToRawLongBits(res);
                long val2 = 0xFF - ((val >> 40) & 0x7F) - 0x41;
                if (val2 == 0x40)
                {
                    return MissingValue.MIS.asDouble();
                }
                if (val2 == 0x3F)
                {
                    return MissingValue.MIS__.asDouble();
                }
                if (val2 >= 0x41 && val2 <= 0x5A)
                {
                    int offs = ((int) val2) - 0x41;
                    int mv = MissingValue.MIS_A.getValue() + offs;
                    return MissingValue.forValue(mv).asDouble();
                }
                MissingValue readStat = readStatTag(val);
                return (readStat != null ? readStat : MissingValue.MIS_UNKNOWN).asDouble();
            }
            if (Double.isInfinite(res))
            {
                // Owner rulings IF-D4 / IF-D6 (2026-11-15, "one rule everywhere"; they supersede
                // B2-Q1's MIS_ERROR): SAS has no infinity and no writer we know of stores one
                // (haven and ReadStat write a missing for it), but the IEEE bits 0x7FF0.. /
                // 0xFFF0.. can sit in a foreign or patched file, and they are then that infinity:
                // POS_INF / NEG_INF. Encoded here, at the one decode point, so the serial and the
                // parallel store sites (both route a NaN through MissingValue.forNaN, which
                // decodes this payload back) agree by construction.
                return (res > 0 ? MissingValue.POS_INF : MissingValue.NEG_INF).asDouble();
            }
            return res;
        }
        catch (Exception ex)
        {
            LOGGER.log(Level.ERROR, ex.getMessage(), ex);
            // A cell that could not be parsed is an ERROR, not a missing the file contained: it
            // was Double.NaN, which is a BARE NaN since PLAN-bare-nan-is-mis and would read as a
            // plain SAS '.' (MIS, owner ruling E5). MIS_ERROR, as for a Dataset-JSON cell whose
            // value cannot be represented (owner ruling 2026-09-25) and as MIS_ERROR's own
            // contract says ("to signal an error condition").
            return MissingValue.MIS_ERROR.asDouble();
        }

    }


    protected long unpackRaw64(byte[] aBuffer, int aOffset, int aLength)
    {
        if (aLength < 3 || aLength > 8)
        {
            throw new IllegalArgumentException("length must be between 3 and 8 bytes");
        }
        if (aOffset < 0 || aOffset + aLength > aBuffer.length)
        {
            throw new IndexOutOfBoundsException("offset/length out of buffer bounds");
        }

        long res = 0;
        int end = aOffset + aLength;
        for (int i = aOffset; i < end; i++)
        {
            res = (res << 8) | (aBuffer[i] & 0xFF);
        }

        // F-prov-06: promote the accumulated aLength-byte value to the high end of the 64-bit
        // word. The value was accumulated one BYTE at a time, so the promotion is
        // (8 - aLength) * 8 BITS - the same arithmetic as the sibling decoder
        // XptVarParser.ibmToIeee - not 8 - aLength. For aLength == 8 the shift is 0.
        res = res << ((8 - aLength) * 8);

        return res;
    }


    /**
     * Unpack 8 big-endian bytes as an IEEE 754 double.
     *
     * @param val
     *            the byte buffer.
     * @param aOffset
     *            ignored — see {@link #unpackRaw64}.
     * @param aLength
     *            ignored — see {@link #unpackRaw64}.
     * @return the double value.
     */
    protected double unpackFloat64(byte[] val, int aOffset, int aLength)
    {

        long x = unpackRaw64(val, aOffset, aLength);
        return Double.longBitsToDouble(x);
    }


    /**
     * Parse a character value from the observation buffer, decoding it strictly with the parser's
     * charset ({@link SasTextDecoding}) - except that, under the file's declared charset, a value
     * SAS cut mid-character at the column's byte length loses the cut character
     * ({@link SasTextDecoding#decodeSas7bdat}; the whole field is decoded, so the cut runs to its
     * end), counted by {@link #getCutTails()}.
     *
     * @param aBuffer
     *            the observation byte buffer.
     * @return the decoded string value.
     * @throws SasTextDecoding.UndecodableTextException
     *             if the charset cannot decode the value's bytes; the provider adds the column and
     *             the row
     */
    public String parseString(byte[] aBuffer)
    {
        return cutTolerant
                ? SasTextDecoding.decodeSas7bdat(aBuffer, offset, length, charset, asciiCompatible,
                        cutTails::increment)
                : SasTextDecoding.decode(aBuffer, offset, length, charset, asciiCompatible);
    }


    /**
     * The values of this variable whose cut character was dropped so far.
     *
     * @return the count
     */
    public long getCutTails()
    {
        return cutTails.sum();
    }

}
