package net.cumba.datatable.impl;

import java.util.List;
import lombok.AccessLevel;
import lombok.CustomLog;
import lombok.Setter;
import net.cumba.datatable.ColumnReaders;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.ExMsgs;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.IDataTableColumn;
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

    @Setter(AccessLevel.PROTECTED)
    private long rowCount = -1;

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
     * ({@link CachedDataTableColumn#isEmptyOrMissing(long)}) rather than boxing the cell.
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
     * held reader's kind decides.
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
}
