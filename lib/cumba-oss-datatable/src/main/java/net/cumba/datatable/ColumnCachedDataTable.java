package net.cumba.datatable;

import java.util.List;
import lombok.CustomLog;
import net.cumba.datatable.values.IDataValue;
import org.jspecify.annotations.Nullable;

/**
 * A {@link IDataTable} that only consists of independent {@link IDataTableColumn}'s. This table
 * implementation finally retrieves the data from these columns, so the columns must NOT request the
 * data from this table.
 */
@CustomLog
public class ColumnCachedDataTable extends AbstractDataTable
{

    private final IDataTableColumn[] columns;

    /** The row count set explicitly, or {@code -1} for the first column's. */
    private long rowCount = -1;

    /**
     * Whether {@link #reader(int)} has handed out a held column's {@code DIRECT} reader: that
     * reader checks rows against its column, so the row bound may no longer change. A plain field,
     * like the row count: a table is set up (row count included) before it is shared between
     * threads, and the flag guards that order, not a concurrent writer.
     */
    private boolean directReaderHandedOut;

    /**
     * Creates a table over the given columns, held as given (not copied). Until a row count is set
     * explicitly, the table has the row count of its first column, or none when it has no column.
     *
     * @param aMeta
     *            the metadata the table exposes
     * @param aColumns
     *            the columns, in table order; they must not read their data from this table
     */
    @SuppressWarnings("this-escape")
    public ColumnCachedDataTable(DataTableMeta aMeta, IDataTableColumn... aColumns)
    {
        columns = aColumns;
        setMetaData(aMeta);
    }


    /**
     * Creates a table over the given columns, copied into an array (the column instances are
     * shared). Until a row count is set explicitly, the table has the row count of its first
     * column, or none when it has no column.
     *
     * @param aMeta
     *            the metadata the table exposes
     * @param aColumns
     *            the columns, in table order; they must not read their data from this table
     */
    @SuppressWarnings("this-escape")
    public ColumnCachedDataTable(DataTableMeta aMeta, List<? extends IDataTableColumn> aColumns)
    {
        columns = aColumns.toArray(IDataTableColumn[]::new);
        setMetaData(aMeta);
    }


    /**
     * Sets the table's row count explicitly, in place of the first column's. Public since the class
     * moved to the contract module ({@code PLAN-datatable-api-for-engine-mq13} P0 step 4; protected
     * before).
     *
     * @param aRowCount
     *            the row count, or a negative value for the first column's
     * @throws IllegalStateException
     *             once {@link #reader(int)} has handed out a held column's {@code DIRECT} reader:
     *             that reader checks rows against its column, so a row count set afterwards would
     *             let it answer rows the boxed read refuses (as a complete column refuses writes,
     *             {@code PLAN-feature-merged-table-performance} P1b)
     */
    public void setRowCount(long aRowCount)
    {
        if (directReaderHandedOut)
        {
            throw new IllegalStateException("the row count of " + getMetaData().getName()
                    + " cannot change: a DIRECT column reader bound to its column's rows"
                    + " was handed out");
        }
        rowCount = aRowCount;
    }


    @Override
    public IDataTableColumn getColumn(int aColumn) throws IndexOutOfBoundsException
    {
        if (aColumn < 0 || columns.length <= aColumn)
        {
            String msg = ExMsgs.indexOutOfBounds("column", aColumn, 0, columns.length);
            throw new IndexOutOfBoundsException(msg);
        }
        return columns[aColumn];
    }


    @Override
    public @Nullable Object getValue(long aRow, int aColumn) throws IndexOutOfBoundsException
    {
        long rc = getRowCount();
        if (aRow < 0 || rc <= aRow)
        {
            String msg = ExMsgs.indexOutOfBounds("row", aRow, 0, rc);
            throw new IndexOutOfBoundsException(msg);
        }
        return getColumn(aColumn).getValue(aRow);
    }


    @Override
    public boolean isMissingOrNull(long aRow, int aColumn) throws IndexOutOfBoundsException
    {
        long rc = getRowCount();
        if (aRow < 0 || rc <= aRow)
        {
            String msg = ExMsgs.indexOutOfBounds("row", aRow, 0, rc);
            throw new IndexOutOfBoundsException(msg);
        }
        return getColumn(aColumn).isMissingOrNull(aRow);
    }


    /**
     * {@inheritDoc}
     *
     * <p>
     * Delegates to the column's own fast path
     * ({@code CachedDataTableColumn.isEmptyOrMissing(long)}) rather than boxing the cell.
     * </p>
     */
    @Override
    public boolean isEmptyOrMissing(long aRow, int aColumn) throws IndexOutOfBoundsException
    {
        long rc = getRowCount();
        if (aRow < 0 || rc <= aRow)
        {
            String msg = ExMsgs.indexOutOfBounds("row", aRow, 0, rc);
            throw new IndexOutOfBoundsException(msg);
        }
        return getColumn(aColumn).isEmptyOrMissing(aRow);
    }


    @Override
    public int hashCodeAt(long aRow, int aColumn) throws IndexOutOfBoundsException
    {
        long rc = getRowCount();
        if (aRow < 0 || rc <= aRow)
        {
            String msg = ExMsgs.indexOutOfBounds("row", aRow, 0, rc);
            throw new IndexOutOfBoundsException(msg);
        }
        return getColumn(aColumn).hashCodeAt(aRow);
    }


    // OSS-IDENTITY-REGION datatable-column-reader-cached-table BEGIN: the column-backed table's
    // read capability (PLAN-feature-merged-table-performance P1b), byte-identical between the
    // twins.
    /**
     * {@inheritDoc}
     *
     * <p>
     * The held column's own reader when it reads its storage directly ({@code kind() == DIRECT}),
     * for the EXACT table class only — what {@code KeyCellReader.of} classifies as its direct arm —
     * and only while the table's row bound is that column's (no row count set on the table, and the
     * column as long as the table): the column's reader checks rows against the column, while
     * {@code getDataValue(row, c)} checks them against the table. A subclass (it may override the
     * reads), a column index the metadata names but the held columns lack, a column of another
     * length than the table, and a column that does not read directly answer the boxing
     * {@link ColumnReaders#table(IDataTable, int)}. The class of the column is never named: the
     * held reader's kind decides. Once a {@code DIRECT} reader is handed out, the row count is
     * fixed: a column-backed table's {@code setRowCount} refuses.
     * </p>
     */
    @Override
    public IColumnReader reader(int aColumn)
    {
        if (getClass() == ColumnCachedDataTable.class && aColumn >= 0 && aColumn < columns.length
                && rowCount < 0 && columns[aColumn].getRowCount() == getRowCount())
        {
            IColumnReader held = columns[aColumn].reader();
            if (held.kind() == IColumnReader.Kind.DIRECT)
            {
                directReaderHandedOut = true;
                return held;
            }
        }
        return ColumnReaders.table(this, aColumn);
    }
    // OSS-IDENTITY-REGION datatable-column-reader-cached-table END


    @Override
    public IDataValue getDataValue(long aRow, int aColumn)
    {
        long rc = getRowCount();
        if (aRow < 0 || aRow >= rc)
        {
            String msg = ExMsgs.indexOutOfBounds("row", aRow, 0, rc);
            throw new IndexOutOfBoundsException(msg);
        }
        return getColumn(aColumn).getDataValue(aRow);
    }


    @Override
    public long getRowCount()
    {
        if (rowCount >= 0)
        {
            return rowCount;
        }
        return columns.length > 0 ? columns[0].getRowCount() : 0;
    }


    /**
     * Build a new {@link ColumnCachedDataTable} that shares the same column instances but exposes
     * the given {@link DataTableMeta}. The underlying columns are not copied — they are held by
     * reference, so any per-column state (data buffer) remains consistent between the two wrappers.
     *
     * @param aMeta
     *            the new metadata to expose on the returned table.
     * @return a new instance carrying the new metadata.
     */
    public ColumnCachedDataTable withMetadata(DataTableMeta aMeta)
    {
        ColumnCachedDataTable copy = new ColumnCachedDataTable(aMeta, columns);
        if (rowCount >= 0)
        {
            copy.setRowCount(rowCount);
        }
        return copy;
    }
}
