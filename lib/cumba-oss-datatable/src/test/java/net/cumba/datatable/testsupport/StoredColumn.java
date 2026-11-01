package net.cumba.datatable.testsupport;

import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.AbstractDataTableColumn;
import net.cumba.datatable.ColumnReaders;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.values.DataValueSupport;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * A storage-backed column for the CONTRACT module's tests, which cannot reach the implementation's
 * cached column ({@code PLAN-datatable-api-for-engine-mq13}: the engine-facing classes moved here,
 * and their kill-oriented tests with them). It keeps the loading API those tests use — construct
 * with an index and a type, {@code addElement}, {@code complete()} — and, once complete, answers a
 * {@link IColumnReader.Kind#DIRECT} reader over its own values, as the implementation's column
 * does; before that, and for a subclass, the boxing {@code SLOW} reader.
 *
 * <p>
 * A cell is {@link DataValueSupport#getAsDataValue(Object, DataValueType)} of the stored object:
 * {@code null} is {@link MissingValue#MIS}, a stored {@link MissingValue} stays that missing value.
 * A row past the stored values reads {@link MissingValue#MIS_ERROR}, the implementation's
 * short-buffer answer.
 * </p>
 */
public class StoredColumn extends AbstractDataTableColumn
{

    private final DataValueType type;

    private final List<@Nullable Object> values = new ArrayList<>();

    private long rowCount = -1;

    private boolean complete;

    /**
     * An empty column.
     *
     * @param aIndex
     *            the column's position in its table
     * @param aType
     *            the declared value type
     */
    public StoredColumn(int aIndex, DataValueType aType)
    {
        super(aIndex);
        type = aType;
    }


    /**
     * A complete column holding the given values.
     *
     * @param aIndex
     *            the column's position in its table
     * @param aType
     *            the declared value type
     * @param aValues
     *            the values, in row order
     * @return the column, complete
     */
    public static StoredColumn of(int aIndex, DataValueType aType, @Nullable Object... aValues)
    {
        StoredColumn c = new StoredColumn(aIndex, aType);
        for (Object v : aValues)
        {
            c.addElement(v);
        }
        c.complete();
        return c;
    }


    /**
     * The declared value type.
     *
     * @return the type
     */
    public DataValueType getType()
    {
        return type;
    }


    /**
     * Appends a value.
     *
     * @param aElement
     *            the value; {@code null} and {@link MissingValue} allowed
     */
    public void addElement(@Nullable Object aElement)
    {
        requireLoading();
        values.add(aElement);
    }


    /**
     * Appends a number.
     *
     * @param aElement
     *            the value
     */
    public void addElement(double aElement)
    {
        addElement((Object) aElement);
    }


    /**
     * Appends a number.
     *
     * @param aElement
     *            the value
     */
    public void addElement(long aElement)
    {
        addElement((Object) aElement);
    }


    /** Ends loading: no value may be added afterwards, and the reader becomes {@code DIRECT}. */
    public void complete()
    {
        complete = true;
    }


    /**
     * Ends loading with a row count of the table the column belongs to.
     *
     * @param aRowCount
     *            the row count
     */
    public void complete(long aRowCount)
    {
        complete();
        rowCount = aRowCount;
    }


    private void requireLoading()
    {
        if (complete)
        {
            throw new IllegalStateException("the column is complete");
        }
    }


    @Override
    public long getRowCount()
    {
        return rowCount >= 0 ? rowCount : values.size();
    }


    private int checkedRow(long aRow)
    {
        if (aRow < 0 || aRow >= getRowCount())
        {
            throw new IndexOutOfBoundsException("row " + aRow + " of " + getRowCount());
        }
        return (int) aRow;
    }


    @Override
    public @Nullable Object getValue(long aRow)
    {
        int row = checkedRow(aRow);
        return row < values.size() ? values.get(row) : MissingValue.MIS_ERROR;
    }


    @Override
    public IDataValue getDataValue(long aRow)
    {
        return DataValueSupport.getAsDataValue(getValue(aRow), type);
    }


    @Override
    public IColumnReader reader()
    {
        IColumnReader boxed = ColumnReaders.column(this, type);
        if (!complete || getClass() != StoredColumn.class)
        {
            return boxed;
        }
        return new DirectReader(boxed);
    }

    /** The boxing reader's answers under the {@code DIRECT} kind. */
    private static final class DirectReader implements IColumnReader
    {

        private final IColumnReader delegate;

        DirectReader(IColumnReader aDelegate)
        {
            delegate = aDelegate;
        }


        @Override
        public DataValueType type()
        {
            return delegate.type();
        }


        @Override
        public boolean isMissing(long aRow)
        {
            return delegate.isMissing(aRow);
        }


        @Override
        public MissingValue missingValue(long aRow)
        {
            return delegate.missingValue(aRow);
        }


        @Override
        public double doubleValue(long aRow)
        {
            return delegate.doubleValue(aRow);
        }


        @Override
        public long longValue(long aRow)
        {
            return delegate.longValue(aRow);
        }


        @Override
        public String stringValue(long aRow)
        {
            return delegate.stringValue(aRow);
        }


        @Override
        public IDataValue value(long aRow)
        {
            return delegate.value(aRow);
        }


        @Override
        public Kind kind()
        {
            return Kind.DIRECT;
        }
    }
}
