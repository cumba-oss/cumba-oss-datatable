package net.cumba.datatable.testkit;

// OSS-IDENTITY datatable-column-reader: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.Objects;
import java.util.function.LongFunction;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.IDataTableColumn;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;

/**
 * {@link IColumnReader}'s contract, checked over every row of a source: each answer equals what the
 * source's own boxed read yields ({@code PLAN-feature-merged-table-performance} MP-T3). A final
 * class of static checks that throw {@link AssertionError} — the testkit has JUnit at test scope
 * only, so no abstract test base can live here (the shape of
 * {@link IDataTableReadConcurrencyContract}).
 *
 * <p>
 * Per row: {@code value(row)} equals the boxed value (type and raw value, a double bit for bit);
 * {@code isMissing} is the box's {@code isMissingOrInvalid()}; a missing cell's
 * {@code missingValue} is its marker (the carried {@link MissingValue}, else {@code forNaN} of a
 * NaN, else {@code MIS_UNKNOWN}) and every typed read throws {@link IllegalStateException}; a
 * present cell's {@code missingValue} throws, and the typed read of the reader's type answers the
 * box's raw value exactly ({@code -0.0} kept, a {@code long} beyond 2^53 exact, {@code ""} present)
 * — or throws where the box contradicts the declared type (a source whose metadata names one type
 * and whose cells carry another): a reader never answers a value the box does not hold; every typed
 * read of another type throws. Past the last row and before the first, every read — each typed
 * read, of the reader's type or another, included: the row is checked before the type — throws
 * {@link IndexOutOfBoundsException} wherever the boxed read does.
 * </p>
 */
public final class ColumnReaderContract
{

    private ColumnReaderContract()
    {
    }


    /**
     * Checks the column's {@link IDataTableColumn#reader()} against its
     * {@link IDataTableColumn#getDataValue(long)}.
     *
     * @param aColumn
     *            the column.
     * @throws AssertionError
     *             naming the first row and answer that breaks the contract.
     */
    public static void checkColumn(IDataTableColumn aColumn)
    {
        check(aColumn.reader(), aColumn::getDataValue, aColumn.getRowCount(), "column");
    }


    /**
     * Checks the table's {@link IDataTable#reader(int)} against its
     * {@link IDataTable#getDataValue(long, int)}.
     *
     * @param aTable
     *            the table.
     * @param aColumn
     *            the column.
     * @throws AssertionError
     *             naming the first row and answer that breaks the contract.
     */
    public static void checkTable(IDataTable aTable, int aColumn)
    {
        check(aTable.reader(aColumn), row -> aTable.getDataValue(row, aColumn),
                aTable.getRowCount(), "table column " + aColumn);
    }


    /**
     * Checks a reader against the boxed read it must equal, over rows {@code [0, aRows)} and the
     * two rows just outside them.
     *
     * @param aReader
     *            the reader.
     * @param aBoxed
     *            the source's boxed read.
     * @param aRows
     *            the source's row count.
     * @param aWhere
     *            names the source in a failure.
     * @throws AssertionError
     *             naming the first row and answer that breaks the contract.
     */
    public static void check(IColumnReader aReader, LongFunction<IDataValue> aBoxed, long aRows,
            String aWhere)
    {
        for (long row = 0; row < aRows; row++)
        {
            checkRow(aReader, aBoxed.apply(row), row, aWhere);
        }
        checkOutside(aReader, aBoxed, -1, aWhere);
        checkOutside(aReader, aBoxed, aRows, aWhere);
    }


    private static void checkRow(IColumnReader aReader, IDataValue aBox, long aRow, String aWhere)
    {
        String at = aWhere + ", row " + aRow + " (" + aBox.getType() + "=" + aBox.getValue() + ", "
                + aReader.kind() + " " + aReader.type() + " reader): ";
        IDataValue value = aReader.value(aRow);
        if (value.getType() != aBox.getType() || !Objects.equals(value.getValue(), aBox.getValue()))
        {
            throw new AssertionError(
                    at + "value(row) is " + value.getType() + "=" + value.getValue());
        }
        boolean missing = aBox.isMissingOrInvalid();
        if (aReader.isMissing(aRow) != missing)
        {
            throw new AssertionError(at + "isMissing is " + !missing);
        }
        if (missing)
        {
            MissingValue expected = markerOf(aBox);
            MissingValue actual = aReader.missingValue(aRow);
            if (actual != expected)
            {
                throw new AssertionError(at + "missingValue is " + actual + ", not " + expected);
            }
            refuses(at + "doubleValue of a missing cell", () -> aReader.doubleValue(aRow));
            refuses(at + "longValue of a missing cell", () -> aReader.longValue(aRow));
            refuses(at + "stringValue of a missing cell", () -> aReader.stringValue(aRow));
            return;
        }
        refuses(at + "missingValue of a present cell", () -> aReader.missingValue(aRow));
        Object raw = aBox.getValue();
        DataValueType type = aReader.type();
        checkTyped(at, DataValueType.DOUBLE, type, raw instanceof Double,
                () -> sameDouble(at, (Double) raw, aReader.doubleValue(aRow)),
                () -> aReader.doubleValue(aRow));
        checkTyped(at, DataValueType.LONG, type, raw instanceof Long,
                () -> sameValue(at, raw, aReader.longValue(aRow)), () -> aReader.longValue(aRow));
        checkTyped(at, DataValueType.STRING, type, raw instanceof String,
                () -> sameValue(at, raw, aReader.stringValue(aRow)),
                () -> aReader.stringValue(aRow));
    }


    /**
     * One typed read: for the reader's own type and a box of that type it must answer the value;
     * for its own type and a contradicting box, and for another type, it must refuse.
     */
    private static void checkTyped(String aAt, DataValueType aRead, DataValueType aDeclared,
            boolean aBoxMatches, Runnable aCompare, Runnable aCall)
    {
        if (aRead != aDeclared)
        {
            refuses(aAt + aRead + " read on a " + aDeclared + " reader", aCall);
        }
        else if (aBoxMatches)
        {
            aCompare.run();
        }
        else
        {
            refuses(aAt + aRead + " read of a box of another type", aCall);
        }
    }


    private static void sameDouble(String aAt, Double aExpected, double aActual)
    {
        if (Double.doubleToRawLongBits(aExpected) != Double.doubleToRawLongBits(aActual))
        {
            throw new AssertionError(aAt + "doubleValue is " + aActual + " (bits "
                    + Long.toHexString(Double.doubleToRawLongBits(aActual)) + "), not "
                    + aExpected);
        }
    }


    private static void sameValue(String aAt, Object aExpected, Object aActual)
    {
        if (!aExpected.equals(aActual))
        {
            throw new AssertionError(aAt + "typed read is " + aActual + ", not " + aExpected);
        }
    }


    /** The marker a missing box carries, as {@link IColumnReader#missingValue} defines it. */
    private static MissingValue markerOf(IDataValue aBox)
    {
        if (aBox.getValue() instanceof MissingValue mv)
        {
            return mv;
        }
        double d = aBox.getValueAsDouble();
        return Double.isNaN(d) ? MissingValue.forNaN(d) : MissingValue.MIS_UNKNOWN;
    }


    private static void refuses(String aWhat, Runnable aCall)
    {
        try
        {
            aCall.run();
        }
        catch (IllegalStateException expected)
        {
            return;
        }
        throw new AssertionError(aWhat + " answered instead of throwing IllegalStateException");
    }


    /**
     * A row outside the source: the reader throws {@code IndexOutOfBoundsException} iff the box
     * does.
     */
    private static void checkOutside(IColumnReader aReader, LongFunction<IDataValue> aBoxed,
            long aRow, String aWhere)
    {
        if (!boxRefuses(aBoxed, aRow))
        {
            return; // the source answers this row: nothing to compare outside it
        }
        String at = aWhere + ", row " + aRow + " outside the source: ";
        outOfBounds(at + "isMissing", () -> aReader.isMissing(aRow));
        outOfBounds(at + "value", () -> aReader.value(aRow));
        outOfBounds(at + "missingValue", () -> aReader.missingValue(aRow));
        // every typed read, its own type or another: the row is checked before the type
        outOfBounds(at + "doubleValue", () -> aReader.doubleValue(aRow));
        outOfBounds(at + "longValue", () -> aReader.longValue(aRow));
        outOfBounds(at + "stringValue", () -> aReader.stringValue(aRow));
    }


    /** Whether the boxed read refuses the row with {@code IndexOutOfBoundsException}. */
    private static boolean boxRefuses(LongFunction<IDataValue> aBoxed, long aRow)
    {
        try
        {
            return aBoxed.apply(aRow) == null; // a box is never null: the source answers the row
        }
        catch (IndexOutOfBoundsException ex)
        {
            return true;
        }
    }


    private static void outOfBounds(String aWhat, Runnable aCall)
    {
        try
        {
            aCall.run();
        }
        catch (IndexOutOfBoundsException expected)
        {
            return;
        }
        throw new AssertionError(aWhat + " did not throw IndexOutOfBoundsException");
    }
}
