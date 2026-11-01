package net.cumba.datatable;

// OSS-IDENTITY datatable-column-reader: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;

/**
 * One column's cells, read through a capability <b>resolved once per column</b> — the primitive
 * read of {@code PLAN-feature-merged-table-performance} (MP-D2): a caller that walks many rows of
 * one column takes a reader once ({@link IDataTable#reader(int)},
 * {@link IDataTableColumn#reader()}) and reads each cell through it, so a column whose storage the
 * reader understands answers present values without allocating a data value per cell.
 *
 * <p>
 * ⭐ <b>The contract is the boxed value</b> (MP-T3): for every row, every answer equals what the
 * source's own boxed read yields — {@code getDataValue(row)} for a column,
 * {@code getDataValue(row, c)} for a table:
 * </p>
 * <ul>
 * <li>{@link #isMissing} is {@code value(row).isMissingOrInvalid()} — never true for
 * {@code ""};</li>
 * <li>{@link #missingValue} is the carried {@link MissingValue}, else {@link MissingValue#forNaN}
 * of a NaN double, else {@link MissingValue#MIS_UNKNOWN} — the marker a missing cell keys
 * under;</li>
 * <li>by {@link #type()}, {@link #doubleValue} (DOUBLE: the stored bits, {@code -0.0} kept),
 * {@link #longValue} (LONG: exact, no 2^53 limit) or {@link #stringValue} (STRING: the text,
 * {@code ""} present) is the present cell's value.</li>
 * </ul>
 * <p>
 * No read answers a sentinel: NaN is never a value (value-semantics: <i>"NaN is not a value — only
 * the physical carrier"</i>). A typed read of a missing cell, a typed read for another declared
 * type, and {@link #missingValue} of a present cell throw {@link IllegalStateException}; an invalid
 * row throws {@link IndexOutOfBoundsException} wherever the boxed read would — on every read, the
 * row being checked before the type and the cell. There is no cross-type numeric read: a caller
 * that wants a LONG as a double writes {@code (double) longValue(row)}, so a loss beyond 2^53 is
 * visible where it happens. BOOLEAN, OTHER and every further type have no typed read;
 * {@link #value(long)} is their read.
 * </p>
 *
 * <p>
 * ⚠ On a {@link Kind#SLOW} reader a boxed cell can contradict {@link #type()} (a table whose
 * metadata names one type and whose cells carry another): the typed read then throws, and the
 * caller reads {@link #value(long)}. A caller needing both {@link #isMissing} and a typed read on a
 * {@code SLOW} reader reads {@link #value(long)} once instead — each call there boxes.
 * </p>
 *
 * <p>
 * A reader holds no mutable state: it is as thread-safe as its source (see {@link IDataTable}'s
 * concurrent-reads contract). Key identities are the caller's projection of these answers
 * ({@link ColumnReaders#keyIdentity}, {@link ColumnReaders#textKeyIdentity}), never the reader's.
 * </p>
 */
public interface IColumnReader
{

    /** How a reader reaches the cells — the classification the engine's key path dispatches on. */
    enum Kind
    {
        /** Reads a column's own storage, resolved once: no data value per present cell. */
        DIRECT,

        /** Reads each row through the reader of the member table that holds it (a split domain). */
        UNION,

        /** One boxed data value per read: the source's own {@code getDataValue}. */
        SLOW
    }

    /**
     * The declared type, fixed per reader; it selects the typed read that applies.
     *
     * @return the column's declared type ({@link DataValueType#OTHER} where the source declares
     *         none).
     */
    DataValueType type();


    /**
     * Whether the cell is missing — exactly {@code value(aRow).isMissingOrInvalid()}; never true
     * for an empty string.
     *
     * @param aRow
     *            the row.
     * @return true for a missing cell.
     * @throws IndexOutOfBoundsException
     *             for an invalid row.
     */
    boolean isMissing(long aRow);


    /**
     * The missing value a missing cell carries: its {@link MissingValue}, else
     * {@link MissingValue#forNaN} of a NaN double, else {@link MissingValue#MIS_UNKNOWN}.
     *
     * @param aRow
     *            a row {@link #isMissing} calls missing.
     * @return the missing value.
     * @throws IllegalStateException
     *             if the cell is present.
     * @throws IndexOutOfBoundsException
     *             for an invalid row.
     */
    MissingValue missingValue(long aRow);


    /**
     * The stored {@code double} of a present cell of a DOUBLE reader — the boxed value's bits,
     * {@code -0.0} kept.
     *
     * @param aRow
     *            a row {@link #isMissing} calls present.
     * @return the stored double.
     * @throws IllegalStateException
     *             if the reader is not a DOUBLE reader, or the cell is missing.
     * @throws IndexOutOfBoundsException
     *             for an invalid row.
     */
    double doubleValue(long aRow);


    /**
     * The exact {@code long} of a present cell of a LONG reader, with no 2^53 limit.
     *
     * @param aRow
     *            a row {@link #isMissing} calls present.
     * @return the exact long.
     * @throws IllegalStateException
     *             if the reader is not a LONG reader, or the cell is missing.
     * @throws IndexOutOfBoundsException
     *             for an invalid row.
     */
    long longValue(long aRow);


    /**
     * The text of a present cell of a STRING reader; {@code ""} is present.
     *
     * @param aRow
     *            a row {@link #isMissing} calls present.
     * @return the text.
     * @throws IllegalStateException
     *             if the reader is not a STRING reader, or the cell is missing.
     * @throws IndexOutOfBoundsException
     *             for an invalid row.
     */
    String stringValue(long aRow);


    /**
     * Exactly the boxed value; allocates on every kind.
     *
     * @param aRow
     *            the row.
     * @return the cell's data value.
     * @throws IndexOutOfBoundsException
     *             for an invalid row.
     */
    IDataValue value(long aRow);


    /**
     * How this reader reaches the cells.
     *
     * @return the reader's kind, fixed per reader.
     */
    Kind kind();
}
