package net.cumba.datatable;

import java.util.List;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import net.cumba.datatable.help.GenericListView;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * Represents a column in an {@link IDataTable} for access to values in this column.
 *
 * @see IDataTableRow
 */
public interface IDataTableColumn
{

    /**
     * Returns the number of rows in this column.
     *
     * @return the number of rows in this column.
     */
    long getRowCount();


    /**
     * Retrieve a value from the column in its original data type. This is equivalent to a call to
     * {@link IDataTable#getValue(long, int)} with the index of this column as column.
     *
     * @param aRow
     *            the 0-based index of the row to retrieve the value from.<br/>
     *            Valid range is <code>0 &lt;= aRow &lt; rowCount</code>.
     * @return the data value in native type.
     * @throws IndexOutOfBoundsException
     *             if aRow is outside of the valid bounds.
     */
    @Nullable
    Object getValue(long aRow) throws IndexOutOfBoundsException;


    /**
     * Returns a read only List that is a view into this column.
     *
     * <p>
     * ⚠ The element type is {@code @Nullable Object} because that is what {@link #getValue(long)},
     * the provider this view is built on, may hand out — a gap slot in a {@code DataBufferString},
     * a stored {@code null} in a {@code DataBufferObject}, a {@code null} dictionary level in a
     * {@code DataBufferFactor} or a {@code null} constant in a {@code DataBuffer0Bit}; R's
     * {@code factor(exclude=NULL)} puts a real one in a shipped fixture. The declaration used to
     * read {@code List<Object>} — a NON-null element type over a nullable provider, which NullAway
     * cannot flag because it does not check a method reference's return against a generic type
     * argument. Nothing about the runtime answer changed; only the declaration stopped lying.
     * </p>
     *
     * <p>
     * ⛔ This is <b>not</b> a licence to fold the {@code null} to a value here. Which value it owes
     * is type-dependent (numeric owes {@code MissingValue.MIS}, character owes {@code ""}), and
     * this interface carries no declared type — so the only type-free answer would contradict one
     * of the two rows. The typed channel, {@link #getDataValue(long)}, is where the value-or-
     * missing contract lives and it is already null-free.
     * </p>
     *
     * @return a read only List that is a view into this column.
     */
    default List<@Nullable Object> getValueList()
    {
        long rcl = getRowCount();
        int rc = (int) Math.min(rcl, Integer.MAX_VALUE);
        return new GenericListView<>(this::getValue, rc);
    }


    /**
     * Returns a stream that contains all values of this column in the order the values are in this
     * column.
     *
     * <p>
     * ⚠ The element type is {@code @Nullable Object} for the same reason as {@link #getValueList()}
     * — see that method for the measurement and for why the {@code null} is not folded here.
     * </p>
     *
     * @return a stream that contains all values of this column in the order the values are in this
     *         column.
     */
    default Stream<@Nullable Object> getValues()
    {
        // a 0-row column has no row 0, which the ranged form (rightly) refuses as a start
        long rc = getRowCount();
        return rc == 0 ? Stream.empty() : getValues(0, rc);
    }


    /**
     * Retrieve a stream that contains a range of the values of this column.
     *
     * @param aStartRowIndex
     *            the row index of the first value to retrieve in the stream.
     * @param aEndRowIndex
     *            the row index of the first value to not retrieve in the stream anymore.
     * @return a stream that contains the values of the requested range of the column. ⚠ Its element
     *         type is {@code @Nullable Object}; see {@link #getValueList()}.
     */
    default Stream<@Nullable Object> getValues(long aStartRowIndex, long aEndRowIndex)
    {
        long rc = getRowCount();
        if (aStartRowIndex < 0 || aStartRowIndex >= rc)
        {
            throw new IndexOutOfBoundsException(
                    ExMsgs.indexOutOfBounds("startRowIndex", aStartRowIndex, 0, rc));
        }
        long end = aEndRowIndex;
        end = (end < 0) ? rc : Math.min(end, rc);
        if (end < aStartRowIndex)
        {
            throw new IllegalArgumentException(
                    "The end row (%d) must be >= start row (%d).".formatted(end, aStartRowIndex));
        }

        return LongStream.range(aStartRowIndex, end).<@Nullable Object> mapToObj(this::getValue);
    }


    /**
     * Retrieve a single value of the column as a IDataValue.
     *
     * @param aRow
     *            the 0-based index of the row to retrieve the value from.<br/>
     *            Valid range is <code>0 &lt;= aRow &lt; rowCount</code>.
     * @return the data value.
     * @throws IndexOutOfBoundsException
     *             if aRow is outside of the valid bounds.
     */
    IDataValue getDataValue(long aRow) throws IndexOutOfBoundsException;


    /**
     * Returns a stream of data values from this column.
     *
     * @return a stream of data values from this column.
     */
    default Stream<IDataValue> getDataValues()
    {
        // a 0-row column has no row 0, which the ranged form (rightly) refuses as a start
        long rc = getRowCount();
        return rc == 0 ? Stream.empty() : getDataValues(0, rc);
    }


    /**
     * Returns a stream of the given range of data values from this column.
     *
     * @param aStartRowIndex
     *            the index of the first row in this range.
     * @param aEndRowIndex
     *            the index of the first row not anymore in this range. This can be -1 to include
     *            all rows from aStartRowIndex (to end of table).
     * @return a stream of the given range of data values from this column.
     */
    default Stream<IDataValue> getDataValues(long aStartRowIndex, long aEndRowIndex)
    {
        long rc = getRowCount();
        if (aStartRowIndex < 0 || aStartRowIndex >= rc)
        {
            throw new IndexOutOfBoundsException(
                    ExMsgs.indexOutOfBounds("startRowIndex", aStartRowIndex, 0, rc));
        }
        long end = aEndRowIndex;
        end = (end < 0) ? rc : Math.min(end, rc);
        if (end < aStartRowIndex)
        {
            throw new IllegalArgumentException(
                    "The end row (%d) must be >= start row (%d).".formatted(end, aStartRowIndex));
        }

        return LongStream.range(aStartRowIndex, end).mapToObj(this::getDataValue);
    }


    /**
     * Returns a read only list for data values of this column.
     *
     * @return a read only list for data values of this column.
     */
    default List<IDataValue> getDataValueList()
    {
        long rcl = getRowCount();
        int rc = (int) Math.min(rcl, Integer.MAX_VALUE);
        return new GenericListView<>(this::getDataValue, rc);
    }


    /**
     * Compute a non-boxing hash for the value at the given row. The default implementation falls
     * back to {@link #getValue(long)} and hashes the boxed result; buffer-backed columns override
     * this to route directly into the underlying data buffer's typed hash path.
     * <p>
     * Contract: for any column, {@code hashCodeAt(row)} must equal {@code getValue(row).hashCode()}
     * when {@code getValue(row)} returns a non-{@link MissingValue} object, or
     * {@link MissingValue#hashCodeStable()} when it returns a missing value. Bounds semantics match
     * {@link #getValue(long)} — invalid row indices throw {@link IndexOutOfBoundsException}.
     *
     * @param aRow
     *            the 0-based row index to hash.
     * @return the stable hash of the cell.
     * @throws IndexOutOfBoundsException
     *             if {@code aRow} is outside of {@code [0, getRowCount())}.
     */
    default int hashCodeAt(long aRow) throws IndexOutOfBoundsException
    {
        Object v = getValue(aRow);
        if (v instanceof MissingValue mv)
        {
            return mv.hashCodeStable();
        }
        return v != null ? v.hashCode() : 0;
    }


    /**
     * A fast path to check if a value at the given row is missing or null. Basically it should
     * never be null (always missing) but just in case.
     *
     * @param aRow
     *            the 0-based index of the row to check for missing.<br/>
     *            Valid range is <code>0 &lt;= aRow &lt; rowCount</code>.
     * @return true if the value at the given row is missing or null.
     * @throws IndexOutOfBoundsException
     *             if either aRow or aColumn is outside of the valid bounds.
     */
    default boolean isMissingOrNull(long aRow) throws IndexOutOfBoundsException
    {
        Object v = getValue(aRow);
        return v == null || v instanceof MissingValue;
    }


    /**
     * A fast path to check whether the cell at the given row carries <b>no usable value</b> — it is
     * {@code null}, a {@link MissingValue}, or a zero-length {@link String}.
     * <p>
     * This is the <em>blankness</em> notion rule evaluation needs, and it is deliberately wider
     * than {@link #isMissingOrNull(long)}: a source {@code null} in a character column (which the
     * Dataset-JSON and Parquet loaders represent as a {@link MissingValue}) and an empty string the
     * file genuinely contains are <b>both</b> blank, so a rule cannot tell the two apart. Only the
     * grouping-key encoding keeps them as distinct keys.
     * </p>
     * <p>
     * ⚠ Prefer this column-level call over {@code getDataValue(aRow).isEmptyOrMissing()}: it
     * answers from the raw stored value, so no {@code IDataValue} is allocated and no string is
     * materialised. Buffer-backed columns override it to skip boxing for double buffers as well.
     * </p>
     *
     * @param aRow
     *            the 0-based index of the row to check.<br/>
     *            Valid range is <code>0 &lt;= aRow &lt; rowCount</code>.
     * @return true if the value at the given row is missing, null or an empty string.
     * @throws IndexOutOfBoundsException
     *             if aRow is outside of the valid bounds.
     */
    default boolean isEmptyOrMissing(long aRow) throws IndexOutOfBoundsException
    {
        Object v = getValue(aRow);
        return v == null || v instanceof MissingValue || (v instanceof String s && s.isEmpty());
    }


    // OSS-IDENTITY-REGION datatable-column-reader-column-default BEGIN: the column's read
    // capability (PLAN-feature-merged-table-performance P1b), byte-identical between the twins.
    /**
     * This column's {@linkplain IColumnReader reader}, resolved once: a caller walking many rows of
     * the column takes it once and reads each cell through it.
     *
     * <p>
     * This default boxes — {@link ColumnReaders#column(IDataTableColumn)}, one
     * {@link #getDataValue(long)} per read, {@link IColumnReader.Kind#SLOW}, and
     * {@link net.cumba.datatable.values.DataValueType#OTHER} as its type, because a column declares
     * none. A column backed by its own storage answers a reader over that storage; a column backed
     * by its table answers the table's.
     * </p>
     *
     * @return the reader; its answers equal {@link #getDataValue(long)}'s for every row.
     */
    default IColumnReader reader()
    {
        return ColumnReaders.column(this);
    }
    // OSS-IDENTITY-REGION datatable-column-reader-column-default END
}
