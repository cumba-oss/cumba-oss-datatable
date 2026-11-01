package net.cumba.datatable.testsupport;

import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * Small comma-separated tables for the CONTRACT module's tests, built from {@link StoredColumn}s
 * into a {@link ColumnCachedDataTable} named {@code "CSV"} — the shape the implementation's
 * {@code SimpleDatatableFactory.createFromString} gives, without its quoting: a column is
 * {@link DataValueType#DOUBLE} when every non-empty cell is a number or a missing-value sentinel
 * (blank and {@code "."} read {@link MissingValue#MIS}), else {@link DataValueType#STRING} (blank
 * reads {@code ""}); cells are right-trimmed.
 */
public final class CsvTables
{

    private CsvTables()
    {
    }


    /**
     * The table of a header line and data lines; blank lines are skipped.
     *
     * @param aCsv
     *            the text
     * @return the table
     */
    public static IDataTable fromString(String aCsv)
    {
        String[] lines = aCsv.split("\n", -1);
        String[] names = lines[0].split(",", -1);
        List<String[]> rows = new ArrayList<>();
        for (int i = 1; i < lines.length; i++)
        {
            if (!lines[i].isBlank())
            {
                rows.add(lines[i].split(",", -1));
            }
        }
        int n = names.length;
        DataTableColumnMeta[] metas = new DataTableColumnMeta[n];
        StoredColumn[] columns = new StoredColumn[n];
        for (int c = 0; c < n; c++)
        {
            DataValueType type = typeOf(rows, c);
            metas[c] = DataTableColumnMeta.builder().index(c).name(names[c].trim())
                    .label(names[c].trim()).type(type)
                    .length(type == DataValueType.DOUBLE ? 8 : 200).build();
            columns[c] = new StoredColumn(c, type);
            for (String[] row : rows)
            {
                columns[c].addElement(valueOf(c < row.length ? row[c].stripTrailing() : "", type));
            }
            columns[c].complete();
        }
        DataTableMeta meta = DataTableMeta.builder().name("CSV").label("CSV").rowCount(rows.size())
                .totalRowCount(rows.size()).setColumns(metas).build();
        return new ColumnCachedDataTable(meta, columns);
    }


    private static DataValueType typeOf(List<String[]> aRows, int aColumn)
    {
        for (String[] row : aRows)
        {
            String cell = aColumn < row.length ? row[aColumn].trim() : "";
            if (!cell.isEmpty() && parse(cell) == null && MissingValue.forValue(cell, null) == null)
            {
                return DataValueType.STRING;
            }
        }
        return DataValueType.DOUBLE;
    }


    private static Object valueOf(String aCell, DataValueType aType)
    {
        if (aType == DataValueType.STRING)
        {
            return aCell.isBlank() ? "" : aCell;
        }
        if (aCell.isBlank() || ".".equals(aCell))
        {
            return MissingValue.MIS;
        }
        Double d = parse(aCell);
        if (d != null)
        {
            return d;
        }
        MissingValue mv = MissingValue.forValue(aCell, null);
        return mv != null ? mv : MissingValue.MIS;
    }


    private static @Nullable Double parse(String aCell)
    {
        try
        {
            return Double.parseDouble(aCell);
        }
        catch (NumberFormatException e)
        {
            return null;
        }
    }
}
