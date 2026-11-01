package net.cumba.datatable.impl;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import lombok.Getter;
import net.cumba.datatable.AbstractDataTableColumn;
import net.cumba.datatable.ColumnReaders;
import net.cumba.datatable.ExMsgs;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.IDataTableColumn;
import net.cumba.datatable.impl.databuffer.DataBufferDouble;
import net.cumba.datatable.impl.databuffer.DataBufferFactory;
import net.cumba.datatable.impl.databuffer.DataBufferInt;
import net.cumba.datatable.impl.databuffer.DataBufferLong;
import net.cumba.datatable.impl.databuffer.DataBufferObject;
import net.cumba.datatable.impl.databuffer.IDataBuffer;
import net.cumba.datatable.impl.databuffer.IDataBufferNumeric;
import net.cumba.datatable.values.DataValueMissing;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.GroupKeyPolicy;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * An {@link IDataTableColumn} implementation that stores its data in a local {@link IDataBuffer}.
 * Values are added during table construction; {@link #complete()} trims the buffer to size (this
 * twin never compresses it). This column owns its data and does not reference back to the table.
 */
public class CachedDataTableColumn extends AbstractDataTableColumn
{

    /**
     * The buffers whose typed read is this repository's {@code AbstractDataBuffer.createDataValue}
     * UNCHANGED — the class overrides neither {@code getDataValue} nor {@code createDataValue} — so
     * a cell's data value is decided by its raw {@code getValue(idx)}. Derived for
     * {@link #presentStringValue(long)} and {@link #presentNumericValue(long)}
     * (PLAN-identity-safe-join-caches D6).
     *
     * <p>
     * ⚠ Derived from THIS repository's value creation. Its LONG, STRING and OTHER arms decode a
     * boxed NaN with {@code MissingValue.forNaN} since PLAN-bare-nan-is-mis ported the internal
     * twin's NaN arms (a bare NaN is {@code MIS}, owner ruling E5); before that a boxed NaN in a
     * LONG column read back as a PRESENT {@code DataValueLong(0)} and in a STRING column as
     * {@code DataValueString("NaN")}. The fast reads below answer every NaN the slow way, which is
     * correct under either rule.
     * </p>
     *
     * <p>
     * Dispatch is on the EXACT class ({@code getClass()}), never {@code instanceof}: a subclass may
     * override the typed read, and a buffer class that was not analysed here must fall back to the
     * slow path. Package-private so the test can check that every concrete {@link IDataBuffer} is
     * either handled here or knowingly excluded.
     * </p>
     */
    static final Set<Class<? extends IDataBuffer>> FAST_OBJECT_BUFFERS = Set
            .of(DataBufferObject.class);

    /**
     * The buffers whose typed read is this repository's
     * {@code AbstractNumericDataBuffer.createDataValue} UNCHANGED: {@code isMissing} is tested
     * FIRST for every type (so a {@code DataBufferLong} / {@code DataBufferInt} sentinel is missing
     * even though its {@code getValueAsDouble} is an ordinary number), then DOUBLE is
     * {@code getValueAsDouble} and LONG is {@code getValueAsLong}. Only the numeric arms are fast
     * here: the raw value of these three buffers is never a {@code String}, so a STRING column
     * backed by one always takes the slow path. See {@link #FAST_OBJECT_BUFFERS} for why the
     * dispatch is on the exact class.
     */
    static final Set<Class<? extends IDataBuffer>> FAST_NUMERIC_BUFFERS = Set
            .of(DataBufferDouble.class, DataBufferLong.class, DataBufferInt.class);

    /**
     * The data buffer that is used to store the values.
     */
    @Getter
    protected IDataBuffer dataBuffer;

    /**
     * The number of values available in this column.
     */
    protected int valueCount;

    @Getter
    private final DataValueType type;

    /**
     * Maximum observed UTF-8 byte length across the values of this column. Populated by
     * {@link #complete()} for {@link DataValueType#STRING} columns; stays at {@code 0} for
     * non-string columns or when the column holds no data. Used by the parser layer to reconcile
     * the declared column length with the actual values so metadata never under-reports length.
     */
    @Getter
    private int maxValueLength;

    /**
     * The reader over the final buffer, built as the LAST action of {@link #complete()}
     * (PLAN-feature-merged-table-performance design 4.1.4). Once it is set, no value may be added,
     * replaced or truncated ({@link #requireLoading()}): every write method refuses, so the buffer
     * a reader captured is the column's for good.
     *
     * <p>
     * Why reading it without {@code volatile} is correct: the column is read the way
     * {@code IDataTable}'s concurrent-reads contract states — readers receive the table (and so its
     * columns) through a happens-before edge after loading completed (a thread start, an executor
     * hand-off, a concurrent collection), so they see this field, {@code valueCount} (which
     * {@code complete(long)} may still raise after the reader was built) and the buffer as loading
     * left them. The reader itself holds only {@code final} fields, so even a reference obtained
     * through a data race shows a fully built reader (final-field semantics); that covers the
     * reader, not the column's own non-final fields, which rest on the happens-before edge above.
     * </p>
     */
    private @Nullable IColumnReader completedReader;

    /**
     * Creates an empty column whose buffer is the active {@link DataBufferFactory}'s initial buffer
     * for {@code aType}.
     *
     * @param aIndex
     *            the zero-based position of the column in its table
     * @param aType
     *            the declared value type of the column
     */
    public CachedDataTableColumn(int aIndex, DataValueType aType)
    {
        super(aIndex);
        dataBuffer = DataBufferFactory.get().createColumnBuffer(aType);
        type = aType;
    }


    /**
     * Sizes the buffer for {@code aLength} values ahead of loading (see
     * {@link IDataBuffer#setExpectedSize(int)}: a buffer already larger is truncated). The row
     * count of the column is not changed.
     *
     * @param aLength
     *            the number of values the buffer should hold
     */
    public void setExpectedSize(int aLength)
    {
        if (aLength < dataBuffer.size())
        {
            requireLoading(); // a truncation of a frozen column
        }
        dataBuffer.setExpectedSize(aLength);
    }


    /**
     * Refuses a write once {@link #complete()} has frozen the column: the reader built there
     * captured the buffer, so a later write would make the reader and {@code getDataValue}
     * disagree.
     *
     * @throws IllegalStateException
     *             when the column is complete.
     */
    private void requireLoading()
    {
        if (completedReader != null)
        {
            throw new IllegalStateException("column " + getIndex()
                    + " is complete: no value may be added, replaced or truncated");
        }
    }


    @Override
    public long getRowCount()
    {
        return valueCount;
    }


    /**
     * Appends a value after the last row added so far and grows the row count by one.
     *
     * @param aElement
     *            the value to store; {@code null} and {@link MissingValue} are allowed where the
     *            buffer can store them
     * @throws IllegalArgumentException
     *             when the buffer cannot store the value
     */
    public void addElement(@Nullable Object aElement)
    {
        requireLoading();
        dataBuffer.setValue(valueCount, aElement);
        valueCount++;
    }


    /**
     * Appends a value after the last row added so far and grows the row count by one.
     *
     * @param aElement
     *            the value to store
     * @throws IllegalArgumentException
     *             when the buffer cannot store the value
     */
    public void addElement(double aElement)
    {
        requireLoading();
        dataBuffer.setValue(valueCount, aElement);
        valueCount++;
    }


    /**
     * Appends a value after the last row added so far and grows the row count by one.
     *
     * @param aElement
     *            the value to store
     * @throws IllegalArgumentException
     *             when the buffer cannot store the value
     */
    public void addElement(long aElement)
    {
        requireLoading();
        dataBuffer.setValue(valueCount, aElement);
        valueCount++;
    }


    /**
     * Stores a value at a row, replacing the value there; the row count grows to {@code aIndex + 1}
     * when the row lies beyond it and never shrinks.
     *
     * @param aIndex
     *            the zero-based row
     * @param aElement
     *            the value to store
     * @throws IllegalArgumentException
     *             when the buffer cannot store the value
     */
    public void setElement(int aIndex, @Nullable Object aElement)
    {
        requireLoading();
        dataBuffer.setValue(aIndex, aElement);
        valueCount = Math.max(valueCount, aIndex + 1);
    }


    /**
     * Stores a value at a row, replacing the value there; the row count grows to {@code aIndex + 1}
     * when the row lies beyond it and never shrinks.
     *
     * @param aIndex
     *            the zero-based row
     * @param aElement
     *            the value to store
     * @throws IllegalArgumentException
     *             when the buffer cannot store the value
     */
    public void setElement(int aIndex, double aElement)
    {
        requireLoading();
        dataBuffer.setValue(aIndex, aElement);
        valueCount = Math.max(valueCount, aIndex + 1);
    }


    /**
     * Stores a value at a row, replacing the value there; the row count grows to {@code aIndex + 1}
     * when the row lies beyond it and never shrinks.
     *
     * @param aIndex
     *            the zero-based row
     * @param aElement
     *            the value to store
     * @throws IllegalArgumentException
     *             when the buffer cannot store the value
     */
    public void setElement(int aIndex, long aElement)
    {
        requireLoading();
        dataBuffer.setValue(aIndex, aElement);
        valueCount = Math.max(valueCount, aIndex + 1);
    }


    /**
     * Checks that {@code aRow} is a row of this column.
     *
     * @param aRow
     *            the zero-based row
     * @return {@code aRow} unchanged
     * @throws IndexOutOfBoundsException
     *             when {@code aRow} is negative or not below {@link #getRowCount()}
     */
    public long ensureValidRow(long aRow) throws IndexOutOfBoundsException
    {
        long rc = getRowCount();
        if (aRow < 0 || aRow >= rc)
        {
            throw new IndexOutOfBoundsException(ExMsgs.indexOutOfBounds("row", aRow, 0, rc));
        }
        return aRow;
    }


    /**
     * Completes the column as {@link #complete()} does, then raises the row count to
     * {@code aRowCount} (see {@link #setTableRowCount(long)}); rows past the stored values read as
     * {@link MissingValue#MIS_ERROR}.
     *
     * @param aRowCount
     *            the row count of the table the column belongs to
     */
    public void complete(long aRowCount)
    {
        complete();
        setTableRowCount(aRowCount);
    }


    /**
     * Ends loading: trims the buffer to its size (this twin keeps the buffer it loaded into and
     * never replaces it by a more compact representation), and for a {@link DataValueType#STRING}
     * column computes the maximum UTF-8 value length. Called once all values are added.
     */
    public void complete()
    {
        dataBuffer.trimToSize();

        if (type == DataValueType.STRING)
        {
            maxValueLength = computeMaxValueLength();
        }
        completedReader = CachedColumnReaders.of(this, dataBuffer);
    }


    /**
     * Scan the buffer for the largest UTF-8 byte length across its values. {@link MissingValue}
     * entries are rendered via {@link Object#toString()} (matches how they appear in reports /
     * exports). {@code null} contributes length 0.
     */
    private int computeMaxValueLength()
    {
        int max = 0;
        int n = dataBuffer.size();
        for (int i = 0; i < n; i++)
        {
            int len = byteLength(dataBuffer.getValue(i));
            if (len > max)
            {
                max = len;
            }
        }
        return max;
    }


    /**
     * UTF-8 byte length of the given value. {@code null} → 0; {@link MissingValue} and other
     * non-string values are rendered via {@link Object#toString()} first. Matches SAS / DSJ
     * semantics (byte count, not UTF-16 code-unit count).
     */
    private static int byteLength(@Nullable Object aValue)
    {
        if (aValue == null)
        {
            return 0;
        }
        String s;
        if (aValue instanceof String str)
        {
            s = str;
        }
        else
        {
            s = aValue.toString();
        }
        if (s.isEmpty())
        {
            return 0;
        }
        // Fast path: if all characters are ASCII, byte count == char count.
        int len = s.length();
        boolean ascii = true;
        for (int i = 0; i < len; i++)
        {
            if (s.charAt(i) > 0x7F)
            {
                ascii = false;
                break;
            }
        }
        if (ascii)
        {
            return len;
        }
        return s.getBytes(StandardCharsets.UTF_8).length;
    }


    /**
     * Raises the row count of the column to {@code aRowCount}; a smaller count leaves it unchanged,
     * and a count above {@link Integer#MAX_VALUE} is capped there. Rows past the stored values read
     * as {@link MissingValue#MIS_ERROR}.
     *
     * @param aRowCount
     *            the row count of the table the column belongs to
     */
    public void setTableRowCount(long aRowCount)
    {
        if (aRowCount > Integer.MAX_VALUE)
        {
            valueCount = Integer.MAX_VALUE;
        }
        else
        {
            valueCount = Math.max(valueCount, (int) aRowCount);
        }
    }


    @Override
    public @Nullable Object getValue(long aRow) throws IndexOutOfBoundsException
    {
        int idx = Math.toIntExact(ensureValidRow(aRow));

        // Buffer may have fewer rows than the column claims (short-buffer edge case).
        if (dataBuffer.size() <= idx)
        {
            return MissingValue.MIS_ERROR;
        }
        // The buffer's getValue already returns MissingValue instances directly for cells
        // flagged as missing — no need to double-check here.
        return dataBuffer.getValue(idx);
    }


    @Override
    public int hashCodeAt(long aRow) throws IndexOutOfBoundsException
    {
        int idx = Math.toIntExact(ensureValidRow(aRow));
        if (dataBuffer.size() <= idx)
        {
            return MissingValue.MIS_ERROR.hashCodeStable();
        }
        return dataBuffer.hashCodeAt(idx);
    }


    /**
     * {@inheritDoc}
     *
     * <p>
     * ⚠ {@link IDataBuffer#isMissing(int)} is <b>not</b> sufficient on its own: its contract — and
     * its default implementation — only recognise {@link MissingValue} instances, so a stored
     * {@code null} answers {@code false} there while this method's contract (and
     * {@link #isEmptyOrMissing(long)} right below) count it as missing. The general path below
     * therefore reads the value and applies the interface's own {@code null || MissingValue} test.
     * {@code DataBuffer0Bit} already pre-computes missingness that way, so this only repairs the
     * buffers that inherit the default.
     * </p>
     *
     * <p>
     * ⚠ The general path also counts <b>a boxed NaN the buffer decodes as missing</b> (a
     * {@code Double} or {@code Float} NaN): an object-holding buffer's {@code getValue} hands it
     * out undecoded, while {@code getDataValue} decodes it to a {@code DataValueMissing}
     * ({@code MissingValue.forNaN}), so without that test this method would call present a cell
     * whose own data value is missing (PLAN-other-column-nan-blankness, ruling D1).
     * </p>
     */
    @Override
    public boolean isMissingOrNull(long aRow) throws IndexOutOfBoundsException
    {
        int idx = Math.toIntExact(ensureValidRow(aRow));
        if (dataBuffer.size() <= idx)
        {
            return true;
        }
        IDataBuffer buffer = dataBuffer;
        if (type == DataValueType.DOUBLE && buffer instanceof IDataBufferNumeric)
        {
            // No null can live in a double buffer, and isMissing reads the primitive storage
            // without boxing the value the general path below would box (see isEmptyOrMissing).
            // An object buffer inherits IDataBuffer.isMissing's default, which calls a boxed NaN
            // present, so it takes the general path (DL2).
            return buffer.isMissing(idx);
        }
        Object v = buffer.getValue(idx);
        return v == null || v instanceof MissingValue
                || (v instanceof Number n && Double.isNaN(n.doubleValue()));
    }


    /**
     * A fast path to check whether the cell at the given row carries <b>no usable value</b> — it is
     * {@code null}, a {@link MissingValue}, a zero-length {@link String}, or a boxed NaN.
     *
     * <p>
     * This is the <em>blankness</em> notion: it is deliberately wider than
     * {@link #isMissingOrNull(long)}, because a source {@code null} in a character column (which
     * the Dataset-JSON and Parquet loaders represent as a {@link MissingValue}) and an empty string
     * the file genuinely contains are <b>both</b> blank.
     * </p>
     *
     * <p>
     * A MISSING-typed column is blank at every row: every cell's data value is a
     * {@code DataValueMissing}, whatever the buffer holds, so it is answered before any buffer is
     * read.
     * </p>
     *
     * <p>
     * ⚠ The general path also counts <b>a boxed NaN the buffer decodes as missing</b> (a
     * {@code Double} or {@code Float} NaN, in any column type whose answer comes from
     * {@code getValue}): {@code getDataValue} decodes it to a {@code DataValueMissing}
     * ({@code MissingValue.forNaN}), so without that test this method would call a cell present
     * whose own data value is blank (PLAN-other-column-nan-blankness, ruling D1).
     * </p>
     *
     * <p>
     * Type-dispatched so the hot path never allocates:
     * </p>
     * <ul>
     * <li><b>STRING and OTHER columns</b> — the raw stored object is tested directly (OTHER since
     * sweep D7). For STRING it is the interned {@code String} the loader put there, so no
     * {@code IDataValue} is built and {@code getValueAsString()} (which calls {@code toString()})
     * is never reached.</li>
     * <li><b>Every other type</b> (DOUBLE, LONG, BOOLEAN; MISSING is answered above) on a numeric
     * buffer — an empty string is impossible in a double / long / boolean buffer, so blankness
     * collapses to <em>missing</em> and the answer comes from
     * {@link net.cumba.datatable.impl.databuffer.IDataBuffer#isMissing(int)}, which the numeric
     * buffers implement against their primitive storage. {@code getValue} is never called, so the
     * {@code Double} / {@code Long} box is never created.</li>
     * </ul>
     *
     * <p>
     * ⚠ <b>The {@code isMissing} arm trusts the numeric buffers only.</b> It is sound for the
     * buffers {@code DefaultDataBufferFactory} creates for those types: {@code DataBufferLong}
     * (LONG) refuses a NaN at write ({@code canStore}), so no boxed NaN can reach it, and
     * {@code DataBufferDouble.isMissing} is {@code Double.isNaN}; a BOOLEAN column is backed by a
     * {@code DataBufferObject} and takes the general path. A {@code DataBufferObject} behind one of
     * these types (a custom factory) inherits {@code IDataBuffer.isMissing}'s default, which calls
     * a boxed NaN present while {@code getDataValue} decodes it to a missing value, so it takes the
     * general path (DL2, PACK J 2026-10-25; before, the arm asked every buffer). A new
     * {@code IDataBufferNumeric} must keep its {@code isMissing} blankness-correct.
     * </p>
     */
    @Override
    public boolean isEmptyOrMissing(long aRow) throws IndexOutOfBoundsException
    {
        int idx = Math.toIntExact(ensureValidRow(aRow));
        if (type == DataValueType.MISSING)
        {
            return true;
        }
        if (dataBuffer.size() <= idx)
        {
            return true;
        }
        IDataBuffer buffer = dataBuffer;
        if (type != DataValueType.STRING && type != DataValueType.OTHER
                && buffer instanceof IDataBufferNumeric)
        {
            // No string can live in these buffers ⇒ blank == missing, and isMissing reads the
            // primitive storage without boxing.
            return buffer.isMissing(idx);
        }
        Object v = buffer.getValue(idx);
        return v == null || v instanceof MissingValue || (v instanceof String s && s.isEmpty())
                || (v instanceof Number n && Double.isNaN(n.doubleValue()));
    }


    // OSS-IDENTITY-REGION datatable-column-reader-cached-column BEGIN: the cached column's read
    // capability (PLAN-feature-merged-table-performance P1b), byte-identical between the twins;
    // each twin's CachedColumnReaders reads its OWN buffers.
    /**
     * {@inheritDoc}
     *
     * <p>
     * This column answers a reader over its own buffer, {@link IColumnReader.Kind#DIRECT}: once
     * {@link #complete()} has run, the one reader it built there — the arm of the value creation
     * its declared type and buffer class take, over the captured buffer (no data value per present
     * cell); before that, a reader that re-reads the buffer per call. ⚠ Only the EXACT class: a
     * subclass may override the reads, so it answers the boxing
     * {@link ColumnReaders#column(IDataTableColumn, DataValueType)} ({@code SLOW}).
     * </p>
     */
    @Override
    public IColumnReader reader()
    {
        if (getClass() != CachedDataTableColumn.class)
        {
            return ColumnReaders.column(this, getType());
        }
        IColumnReader done = completedReader;
        return done != null ? done : CachedColumnReaders.perCall(this);
    }
    // OSS-IDENTITY-REGION datatable-column-reader-cached-column END


    @Override
    public IDataValue getDataValue(long aRow) throws IndexOutOfBoundsException
    {
        int idx = Math.toIntExact(ensureValidRow(aRow));

        // Buffer may have fewer rows than the column claims (short-buffer edge case).
        if (dataBuffer.size() <= idx)
        {
            return new DataValueMissing(MissingValue.MIS_ERROR);
        }
        return dataBuffer.getDataValue(idx, type);
    }


    /**
     * The cell as a PRESENT, non-empty character value, read without building a data value — or
     * {@code null} when this method cannot say so cheaply, in which case the caller must read
     * {@link #getDataValue(long)}.
     *
     * <p>
     * Contract: for every row where the result is non-null, {@code getDataValue(aRow)} is a
     * {@code DataValueString} whose value equals the result and is non-empty. Only for a
     * {@link DataValueType#STRING} column; always {@code null} otherwise. Throws exactly as
     * {@code getDataValue} does for an invalid row (it calls {@link #ensureValidRow(long)} first).
     * </p>
     *
     * @param aRow
     *            the row index.
     * @return the present, non-empty string, or {@code null} for "read {@code getDataValue}".
     * @throws IndexOutOfBoundsException
     *             if the row is not a valid row of this column.
     */
    public @Nullable String presentStringValue(long aRow) throws IndexOutOfBoundsException
    {
        int idx = Math.toIntExact(ensureValidRow(aRow));
        if (type != DataValueType.STRING)
        {
            return null;
        }
        // Read the field once per call and never cache it: a column may reassign it.
        IDataBuffer buffer = dataBuffer;
        if (idx >= buffer.size() || !FAST_OBJECT_BUFFERS.contains(buffer.getClass()))
        {
            // A short buffer answers MIS_ERROR; any other buffer class takes the slow path.
            return null;
        }
        // AbstractDataBuffer.createDataValue's STRING arm: a String is DataValueString(s) -- a
        // MissingValue or null never is -- and "" is present but EMPTY, so it goes the slow way.
        return buffer.getValue(idx) instanceof String s && !s.isEmpty() ? s : null;
    }


    /**
     * The cell as a PRESENT number, read without building a data value — or {@code NaN} when this
     * method cannot say so cheaply, in which case the caller must read {@link #getDataValue(long)}.
     *
     * <p>
     * Contract: for every row where the result is not NaN, {@code getDataValue(aRow)} is a
     * non-missing {@code DataValueLong} ({@link DataValueType#LONG} column) or
     * {@code DataValueDouble} ({@link DataValueType#DOUBLE} column) whose
     * {@code getValue().doubleValue()} is exactly (bit for bit, {@code -0.0} included) the result.
     * Only for a LONG or DOUBLE column; always NaN otherwise. Throws exactly as
     * {@code getDataValue} does for an invalid row (it calls {@link #ensureValidRow(long)} first).
     * </p>
     *
     * <p>
     * ⚠ A NaN result means "slow path", so a present value that genuinely is NaN can never be
     * answered here.
     * </p>
     *
     * @param aRow
     *            the row index.
     * @return the present number, or NaN for "read {@code getDataValue}".
     * @throws IndexOutOfBoundsException
     *             if the row is not a valid row of this column.
     */
    public double presentNumericValue(long aRow) throws IndexOutOfBoundsException
    {
        int idx = Math.toIntExact(ensureValidRow(aRow));
        boolean isLong = type == DataValueType.LONG;
        if (!isLong && type != DataValueType.DOUBLE)
        {
            return Double.NaN;
        }
        // Read the field once per call and never cache it: a column may reassign it.
        IDataBuffer buffer = dataBuffer;
        if (idx >= buffer.size())
        {
            // getDataValue answers MIS_ERROR for a short buffer.
            return Double.NaN;
        }
        Class<?> bufferClass = buffer.getClass();
        if (FAST_OBJECT_BUFFERS.contains(bufferClass))
        {
            // AbstractDataBuffer.createDataValue: a Number is DataValueDouble(n.doubleValue()) or,
            // unless it is a NaN (MissingValue.forNaN there -- MIS for a bare one),
            // DataValueLong(n.longValue()). A MissingValue is not a Number. A NaN goes the slow
            // way on both arms.
            if (buffer.getValue(idx) instanceof Number n)
            {
                double d = n.doubleValue();
                if (!Double.isNaN(d))
                {
                    if (isLong)
                    {
                        return n.longValue();
                    }
                    return d;
                }
            }
            return Double.NaN;
        }
        if (FAST_NUMERIC_BUFFERS.contains(bufferClass))
        {
            // AbstractNumericDataBuffer.createDataValue tests isMissing BEFORE the type switch, so
            // the missing sentinel of a long/int buffer (an ordinary number through
            // getValueAsDouble) must be caught here for the DOUBLE arm too.
            IDataBufferNumeric numeric = (IDataBufferNumeric) buffer;
            if (numeric.isMissing(idx))
            {
                return Double.NaN;
            }
            if (isLong)
            {
                return numeric.getValueAsLong(idx);
            }
            return numeric.getValueAsDouble(idx);
        }
        return Double.NaN;
    }


    /**
     * The {@link MissingValue} the cell's <b>key identity</b> is, read without building a data
     * value — or {@code null} when the cell is not missing (a present value, or an empty string:
     * {@code ""} is present-shaped, its identity is {@code ""}). The primitive key read of
     * {@code KeyCellReader} (PLAN-corej-memory-footprint MO6 (b)).
     *
     * <p>
     * Contract: for every row, the result is
     * {@code KEEP_MISSING_KEYS.keyIdentity(getDataValue(aRow))} when that identity is a
     * {@link MissingValue}, else {@code null}. A NaN decodes through
     * {@link MissingValue#forNaN(double)} — a bare NaN is {@code MIS}, an unrecognised payload
     * {@code MIS_UNKNOWN} (ruling BNM N1) — and a short buffer is {@code MIS_ERROR}, as
     * {@code getDataValue} answers them. ⚠ Derived from THIS repository's value creation, not the
     * internal twin's: {@code AbstractNumericDataBuffer.createDataValue} tests {@code isMissing}
     * BEFORE its type switch here, and decodes a missing cell's raw value itself ({@code null} is
     * {@code MIS_UNKNOWN}, anything undecodable {@code MIS}). Answered from the buffer for the LONG
     * and DOUBLE columns of the {@link #FAST_OBJECT_BUFFERS} / {@link #FAST_NUMERIC_BUFFERS}
     * classes and the STRING columns of {@link #FAST_OBJECT_BUFFERS}; any other buffer class or
     * declared type reads {@code getDataValue} (correct, allocating). Throws exactly as
     * {@code getDataValue} does for an invalid row.
     * </p>
     *
     * @param aRow
     *            the row index.
     * @return the missing value the cell keys as, or {@code null} for a non-missing cell.
     * @throws IndexOutOfBoundsException
     *             if the row is not a valid row of this column.
     */
    public @Nullable MissingValue keyMissingValue(long aRow) throws IndexOutOfBoundsException
    {
        int idx = Math.toIntExact(ensureValidRow(aRow));
        // Read the field once per call and never cache it: a column may reassign it.
        IDataBuffer buffer = dataBuffer;
        if (idx >= buffer.size())
        {
            // getDataValue answers MIS_ERROR for a short buffer.
            return MissingValue.MIS_ERROR;
        }
        Class<?> bufferClass = buffer.getClass();
        switch (type)
        {
        case LONG, DOUBLE ->
        {
            if (FAST_NUMERIC_BUFFERS.contains(bufferClass))
            {
                // AbstractNumericDataBuffer.createDataValue: present unless isMissing; a missing
                // cell is its MissingValue, a NaN forNaN, a null MIS_UNKNOWN, anything else MIS
                if (!buffer.isMissing(idx))
                {
                    return null;
                }
                Object raw = buffer.getValue(idx);
                if (raw instanceof MissingValue mv)
                {
                    return mv;
                }
                if (raw instanceof Number n && Double.isNaN(n.doubleValue()))
                {
                    return MissingValue.forNaN(n.doubleValue());
                }
                return raw == null ? MissingValue.MIS_UNKNOWN : MissingValue.MIS;
            }
            if (FAST_OBJECT_BUFFERS.contains(bufferClass))
            {
                // AbstractDataBuffer.createDataValue's DOUBLE and LONG cases: a MissingValue is
                // itself, a Number present unless NaN (forNaN), anything else MIS_ERROR
                Object raw = buffer.getValue(idx);
                if (raw instanceof MissingValue mv)
                {
                    return mv;
                }
                if (raw instanceof Number n)
                {
                    double d = n.doubleValue();
                    return Double.isNaN(d) ? MissingValue.forNaN(d) : null;
                }
                return MissingValue.MIS_ERROR;
            }
        }
        case STRING ->
        {
            if (FAST_OBJECT_BUFFERS.contains(bufferClass))
            {
                // AbstractDataBuffer.createDataValue's STRING case: a MissingValue is itself, a
                // null MIS (owner ruling 2026-09-18), a boxed NaN forNaN, anything else present
                // ("" included)
                Object raw = buffer.getValue(idx);
                if (raw instanceof MissingValue mv)
                {
                    return mv;
                }
                if (raw == null)
                {
                    return MissingValue.MIS;
                }
                if (raw instanceof Number n && Double.isNaN(n.doubleValue()))
                {
                    return MissingValue.forNaN(n.doubleValue());
                }
                return null;
            }
        }
        default ->
        {
            // no fast read for any other declared type
        }
        }
        return GroupKeyPolicy.KEEP_MISSING_KEYS
                .keyIdentity(getDataValue(aRow)) instanceof MissingValue mv ? mv : null;
    }


    /**
     * The stored {@code double} of a non-missing cell of a {@link DataValueType#DOUBLE} column,
     * read without boxing (a numeric buffer's {@code getValueAsDouble}, an object buffer's stored
     * {@code Number}) — the primitive key read of {@code KeyCellReader} (MO6 (b)).
     *
     * <p>
     * Contract: where {@link #keyMissingValue(long)} is {@code null},
     * {@code GroupKeyPolicy.numberKeyIdentity(keyDoubleValue(aRow))} equals
     * {@code KEEP_MISSING_KEYS.keyIdentity(getDataValue(aRow))}. ⚠ Only for a non-missing cell: for
     * a missing one the result is unspecified (the fast arm answers the stored bits, the fall-back
     * throws). A buffer class outside the fast sets reads {@code getDataValue}.
     * </p>
     *
     * @param aRow
     *            the row index.
     * @return the stored double.
     * @throws IndexOutOfBoundsException
     *             if the row is not a valid row of this column.
     * @throws IllegalStateException
     *             if the column is not a DOUBLE column, or the fall-back finds no number.
     */
    public double keyDoubleValue(long aRow) throws IndexOutOfBoundsException
    {
        int idx = Math.toIntExact(ensureValidRow(aRow));
        requireType(DataValueType.DOUBLE);
        IDataBuffer buffer = dataBuffer;
        if (idx < buffer.size())
        {
            Class<?> bufferClass = buffer.getClass();
            if (FAST_NUMERIC_BUFFERS.contains(bufferClass))
            {
                return ((IDataBufferNumeric) buffer).getValueAsDouble(idx);
            }
            if (FAST_OBJECT_BUFFERS.contains(bufferClass)
                    && buffer.getValue(idx) instanceof Number n)
            {
                return n.doubleValue();
            }
        }
        return presentNumberOf(aRow).doubleValue();
    }


    /**
     * The exact {@code long} of a non-missing cell of a {@link DataValueType#LONG} column, read
     * without boxing where the buffer allows — the primitive key read of {@code KeyCellReader} (MO6
     * (b)); no 2^53 limit.
     *
     * <p>
     * Contract: where {@link #keyMissingValue(long)} is {@code null}, the result is the value of
     * {@code getDataValue(aRow)} (a {@code DataValueLong}). ⚠ Only for a non-missing cell: for a
     * missing one the result is unspecified. A buffer class outside the fast sets reads
     * {@code getDataValue}.
     * </p>
     *
     * @param aRow
     *            the row index.
     * @return the exact long.
     * @throws IndexOutOfBoundsException
     *             if the row is not a valid row of this column.
     * @throws IllegalStateException
     *             if the column is not a LONG column, or the fall-back finds no number.
     */
    public long keyLongValue(long aRow) throws IndexOutOfBoundsException
    {
        int idx = Math.toIntExact(ensureValidRow(aRow));
        requireType(DataValueType.LONG);
        IDataBuffer buffer = dataBuffer;
        if (idx < buffer.size())
        {
            Class<?> bufferClass = buffer.getClass();
            if (FAST_NUMERIC_BUFFERS.contains(bufferClass))
            {
                return ((IDataBufferNumeric) buffer).getValueAsLong(idx);
            }
            if (FAST_OBJECT_BUFFERS.contains(bufferClass)
                    && buffer.getValue(idx) instanceof Number n)
            {
                return n.longValue();
            }
        }
        return presentNumberOf(aRow).longValue();
    }


    /**
     * The text of a non-missing cell of a {@link DataValueType#STRING} column — the buffer's own
     * {@code String} instance, {@code ""} when empty — the primitive key read of
     * {@code KeyCellReader} (MO6 (b)).
     *
     * <p>
     * Contract: where {@link #keyMissingValue(long)} is {@code null}, the result equals
     * {@code KEEP_MISSING_KEYS.keyIdentity(getDataValue(aRow))}. A raw value that is not a
     * {@code String} and a buffer class outside {@link #FAST_OBJECT_BUFFERS} read
     * {@code getDataValue} (allocating).
     * </p>
     *
     * @param aRow
     *            the row index.
     * @return the cell's text.
     * @throws IndexOutOfBoundsException
     *             if the row is not a valid row of this column.
     * @throws IllegalStateException
     *             if the column is not a STRING column, or the cell's identity is not text (a
     *             missing cell).
     */
    public String keyStringValue(long aRow) throws IndexOutOfBoundsException
    {
        int idx = Math.toIntExact(ensureValidRow(aRow));
        requireType(DataValueType.STRING);
        IDataBuffer buffer = dataBuffer;
        if (idx < buffer.size() && FAST_OBJECT_BUFFERS.contains(buffer.getClass())
                && buffer.getValue(idx) instanceof String s)
        {
            return s;
        }
        Object identity = GroupKeyPolicy.KEEP_MISSING_KEYS.keyIdentity(getDataValue(aRow));
        if (identity instanceof String s)
        {
            return s;
        }
        throw new IllegalStateException("row " + aRow + " of a STRING column keys as " + identity
                + ", not as text: read keyMissingValue first");
    }


    /** The present number {@code getDataValue} answers, for the typed reads' fall-back. */
    private Number presentNumberOf(long aRow)
    {
        IDataValue dv = getDataValue(aRow);
        if (!dv.isMissingOrInvalid() && dv.getValue() instanceof Number n)
        {
            return n;
        }
        throw new IllegalStateException("row " + aRow + " of a " + type
                + " column holds no present number (" + dv + "): read keyMissingValue first");
    }


    private void requireType(DataValueType aType)
    {
        if (type != aType)
        {
            throw new IllegalStateException(
                    "a " + aType + " read on a " + type + " column (index " + getIndex() + ")");
        }
    }

}
