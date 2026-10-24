package support;

import net.cumba.datatable.IDataTableRow;
import net.cumba.datatable.values.IDataValue;

/**
 * Short static helpers for tests: varargs-to-array and {@link MockRow} construction.
 */
public final class S
{

    private S()
    {
        // static helpers only
    }


    /**
     * Return the varargs as an array, to write array literals inline.
     *
     * @param <T>
     *            the element type.
     * @param aValues
     *            the elements.
     * @return the varargs array itself (not a copy).
     */
    @SuppressWarnings("unchecked")
    public static <T> T[] ar(T... aValues)
    {
        return aValues;
    }


    /**
     * Create a row with index 0 holding a single column.
     *
     * @param column
     *            the column name.
     * @param value
     *            the column's value.
     * @return the row.
     */
    public static IDataTableRow createMockRow(String column, IDataValue value)
    {
        return new MockRow(0, ar(column), ar(value));
    }


    /**
     * Create a row with index 0 from parallel arrays of column names and values; the shorter array
     * decides the column count.
     *
     * @param columns
     *            the column names.
     * @param values
     *            the values, in the order of the names.
     * @return the row.
     */
    public static IDataTableRow createMockRow(String[] columns, IDataValue... values)
    {
        return new MockRow(0, columns, values);
    }

}
