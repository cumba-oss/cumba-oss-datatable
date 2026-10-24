package support;

import net.cumba.datatable.IDataTableRow;
import net.cumba.datatable.values.IDataValue;

/**
 * Short static helpers for tests: varargs arrays and {@link MockRow}s.
 */
public final class S
{

    private S()
    {
        // static helpers only
    }


    /**
     * Returns the varargs as an array.
     *
     * @param aValues
     *            the elements
     * @return the varargs array itself (not a copy)
     */
    @SuppressWarnings("unchecked")
    public static <T> T[] ar(T... aValues)
    {
        return aValues;
    }


    /**
     * Creates a one-column row at index {@code 0}.
     *
     * @param column
     *            the column name
     * @param value
     *            the column's value
     * @return the row
     */
    public static IDataTableRow createMockRow(String column, IDataValue value)
    {
        return new MockRow(0, ar(column), ar(value));
    }


    /**
     * Creates a row at index {@code 0} over the given columns and values (paired by position).
     *
     * @param columns
     *            the column names; held, not copied
     * @param values
     *            the values; held, not copied
     * @return the row
     */
    public static IDataTableRow createMockRow(String[] columns, IDataValue... values)
    {
        return new MockRow(0, columns, values);
    }

}
