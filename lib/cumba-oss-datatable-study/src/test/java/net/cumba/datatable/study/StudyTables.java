package net.cumba.datatable.study;

import java.util.List;
import net.cumba.datatable.AbstractDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueType;
import org.jspecify.annotations.Nullable;

/**
 * Mockito-free table fixtures of the study readers' tests: a real character-only {@link IDataTable}
 * over fixed rows (the engine's {@code TsTestSupport.table}, which the Trial Summary tests moved
 * here with {@link TrialSummaryCt} came from).
 */
final class StudyTables
{

    private StudyTables()
    {
    }


    /**
     * A character table; a {@code null} cell is a missing value.
     *
     * @param aName
     *            the table (member) name, or {@code null} for a nameless table
     * @param aCaseSensitive
     *            the meta's {@code columnNameCaseSensitive} — {@code true} proves a reader walks
     *            the names itself instead of trusting {@code getColumnIndex}
     * @param aColumns
     *            the column names
     * @param aRows
     *            the rows, one value per column
     * @return the table
     */
    static IDataTable table(@Nullable String aName, boolean aCaseSensitive, List<String> aColumns,
            List<List<@Nullable String>> aRows)
    {
        DataTableColumnMeta[] cols = new DataTableColumnMeta[aColumns.size()];
        for (int c = 0; c < cols.length; c++)
        {
            cols[c] = DataTableColumnMeta.builder().index(c).name(aColumns.get(c))
                    .label(aColumns.get(c)).length(200).nativeType("Char")
                    .type(DataValueType.STRING)._build();
        }
        DataTableMeta meta = DataTableMeta.builder().name(aName).label(aName).rowCount(aRows.size())
                .totalRowCount(aRows.size()).columns(cols).columnNameCaseSensitive(aCaseSensitive)
                .build();
        return new AbstractDataTable()
        {

            @Override
            public long getRowCount()
            {
                return aRows.size();
            }


            @Override
            public @Nullable Object getValue(long aRow, int aColumn)
            {
                return aRows.get((int) aRow).get(aColumn);
            }


            @Override
            public DataTableMeta getMetaData()
            {
                return meta;
            }
        };
    }


    /** A Trial Summary with the SDTM TS CT columns, upper-case names. */
    static IDataTable sdtmTs(List<List<@Nullable String>> aRows)
    {
        return table("TS", true, List.of("STUDYID", "TSPARMCD", "TSVAL", "TSVCDREF", "TSVCDVER"),
                aRows);
    }


    /** A Trial Summary with the SEND TS columns (no TSVCDREF / TSVCDVER). */
    static IDataTable sendTs(List<List<@Nullable String>> aRows)
    {
        return table("TS", true, List.of("STUDYID", "TSPARMCD", "TSVAL"), aRows);
    }


    static List<@Nullable String> row(@Nullable String... aValues)
    {
        // Arrays.asList, not List.of: a null entry is a missing cell (List.of rejects nulls).
        return java.util.Arrays.asList(aValues);
    }
}
