package net.cumba.datatable.provider.cdt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.math.BigDecimal;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.impl.ColumnCachedDataTable;
import net.cumba.datatable.values.DataValueMissing;
import net.cumba.datatable.values.DataValueString;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Pins {@link CdtWriter}'s value-side fallbacks — the arms it keeps for an {@link IDataTable} whose
 * cells are NOT what this stack's own column storage produces.
 *
 * <p>
 * Every writer test that came before this one builds its fixture out of
 * {@code CachedDataTableColumn}, whose buffers normalise every cell to a primitive {@code double},
 * a {@code String} or a {@code MissingValue} before the writer ever sees it. That made
 * {@code extractRaw}'s {@link IDataValue} arm and the {@code toString()} tails of
 * {@code renderDate} / {@code renderTime} / {@code renderDateTime} / {@code renderNumber}
 * structurally unreachable from those fixtures — eight mutants with NO coverage at all.
 * {@link IDataTable} is a public interface, though, and {@code writeRows} calls exactly two of its
 * methods ({@code getRowCount()} and {@code getValue(long,int)}), so a foreign implementation
 * reaches all of them without any new module dependency: what the writer does with a cell it did
 * not create is part of its contract, not an internal detail.
 * </p>
 */
class CdtWriterForeignValueTest
{

    /**
     * A one-row, one-column table whose single cell is whatever object the caller hands in — the
     * point being that it need not be a value this module's own storage could ever hold. A real
     * table underneath (no mock): the row index is bounds-checked as every table checks it, so a
     * writer that walked past the last row fails instead of reading the foreign cell forever.
     */
    private static IDataTable foreignTable(DataValueType aType, @Nullable String aFormat,
            Object aValue)
    {
        DataTableColumnMeta.DataTableColumnMetaBuilder cb = DataTableColumnMeta.builder().index(0)
                .name("V").type(aType);
        if (aFormat != null)
        {
            cb.displayFormat(aFormat);
        }
        DataTableMeta meta = DataTableMeta.builder().name("T").rowCount(1).totalRowCount(1)
                .setColumns(cb.build()).build();
        CachedDataTableColumn column = new CachedDataTableColumn(0, DataValueType.STRING);
        column.addElement("placeholder");
        column.complete();
        return new ColumnCachedDataTable(meta, column)
        {

            @Override
            public @Nullable Object getValue(long aRow, int aColumn)
            {
                super.getValue(aRow, aColumn);
                return aValue;
            }
        };
    }


    /**
     * A one-cell {@code TIME8.} table like {@link #foreignTable}, except that the cell is
     * {@code 0.0} on the first read and {@code 86400.0} on every later one; {@code aReads[0]}
     * counts the reads.
     */
    private static IDataTable midnightThenOneDayTable(int[] aReads)
    {
        IDataTable inner = foreignTable(DataValueType.DOUBLE, "TIME8.", "unused");
        return new ColumnCachedDataTable(inner.getMetaData(), placeholderColumn())
        {

            @Override
            public @Nullable Object getValue(long aRow, int aColumn)
            {
                inner.getValue(aRow, aColumn);
                return aReads[0]++ == 0 ? 0.0 : 86_400.0;
            }
        };
    }


    private static CachedDataTableColumn placeholderColumn()
    {
        CachedDataTableColumn column = new CachedDataTableColumn(0, DataValueType.STRING);
        column.addElement("placeholder");
        column.complete();
        return column;
    }


    private static String body(IDataTable aTable)
    {
        String text = CdtWriter.toString(aTable);
        // the data section is what follows the first fence line
        int fence = text.indexOf(CdtWriter.FENCE);
        return text.substring(fence + CdtWriter.FENCE.length());
    }

    // ---- extractRaw: an IDataValue cell is unwrapped, not stringified ---------------------------


    @Test
    void dataValueCellIsUnwrappedToItsRawValue()
    {
        IDataValue dv = new DataValueString("SCREENED");

        // exactly the wrapped text: DataValueString.toString() is "\"SCREENED\"", which contains
        // the word too, so only the whole field tells the two apart
        assertEquals("\nSCREENED\n" + CdtWriter.FENCE + "\n",
                body(foreignTable(DataValueType.STRING, null, dv)),
                "an IDataValue cell must be written as its wrapped value, not as its toString()");
    }


    @Test
    void missingDataValueCellIsWrittenAsMissing()
    {
        IDataValue dv = new DataValueMissing(MissingValue.MIS);

        // single-column all-missing row -> the "." sentinel, never the value's own text
        String body = body(foreignTable(DataValueType.STRING, null, dv));
        assertTrue(body.contains("."), "a missing IDataValue must render as an empty field");
        assertTrue(!body.contains("MIS"),
                "the MissingValue's display text must not leak into data");
    }

    // ---- the render* toString() tails ----------------------------------------------------------


    @Test
    void dateColumnHoldingANonNumericCellIsWrittenVerbatim()
    {
        assertTrue(
                body(foreignTable(DataValueType.DOUBLE, "DATE9.", "2024-06-01"))
                        .contains("2024-06-01"),
                "a DATE column whose cell is not a Number must fall back to its own text");
    }


    @Test
    void timeColumnHoldingANonNumericCellIsWrittenVerbatim()
    {
        assertTrue(
                body(foreignTable(DataValueType.DOUBLE, "TIME8.", "12:30:00")).contains("12:30:00"),
                "a TIME column whose cell is not a Number must fall back to its own text");
    }


    @Test
    void dateTimeColumnHoldingANonNumericCellIsWrittenVerbatim()
    {
        assertTrue(
                body(foreignTable(DataValueType.DOUBLE, "DATETIME20.", "2024-06-01 12:30:00"))
                        .contains("2024-06-01 12:30:00"),
                "a DATETIME column whose cell is not a Number must fall back to its own text");
    }


    @Test
    void numericColumnHoldingANonDoubleNumberUsesThatNumbersOwnText()
    {
        // BigDecimal is a Number but not a Double: the Double shortcut must not claim it, and its
        // own toString() must survive - 0.10 is exactly the value a BigDecimal preserves and a
        // double would not.
        assertTrue(body(foreignTable(DataValueType.DOUBLE, null, new BigDecimal("0.10"))).contains(
                "0.10"), "a non-Double Number must be written through its own toString()");
        assertTrue(body(foreignTable(DataValueType.DOUBLE, null, 42)).contains("42"),
                "an Integer cell must be written as 42");
    }


    @Test
    void numericColumnHoldingANonNumericCellIsWrittenVerbatim()
    {
        assertTrue(body(foreignTable(DataValueType.DOUBLE, null, "n/a")).contains("n/a"),
                "a NUM column whose cell is not a Number at all must fall back to its own text");
    }

    // ---- the column kind: only a temporal column is checked for a value it cannot write -------


    @Test
    void aCharColumnHoldingAFractionalNumberStaysChar()
    {
        // the SC11 pre-scan turns a date / time / datetime column with an unwritable value into
        // Num; a Char column is not a temporal kind and keeps its declared type whatever it holds
        String text = CdtWriter.toString(foreignTable(DataValueType.STRING, null, 1.5));
        assertEquals("col V type=Char", text.lines().toList().get(1), text);
        assertTrue(body(foreignTable(DataValueType.STRING, null, 1.5)).contains("1.5"));
        String date = CdtWriter.toString(foreignTable(DataValueType.DOUBLE, "DATE9.", 1.5));
        assertEquals("col V type=Num format=DATE9.", date.lines().toList().get(1),
                "the sensitivity arm: a date column holding a fraction is written Num");
    }


    @Test
    void aTemporalColumnHoldingAMissingOrATextCellKeepsItsKind()
    {
        // a non-number is not the date renderer's concern (a missing is its sentinel, a text is
        // written as itself), so it does not demote the column to Num
        String missing = CdtWriter
                .toString(foreignTable(DataValueType.DOUBLE, "DATE9.", MissingValue.MIS));
        assertEquals("col V type=Date format=DATE9.", missing.lines().toList().get(1), missing);
        String text = CdtWriter.toString(foreignTable(DataValueType.DOUBLE, "TIME8.", "12:30:00"));
        assertEquals("col V type=Time format=TIME8.", text.lines().toList().get(1), text);
        String midnight = CdtWriter.toString(foreignTable(DataValueType.DOUBLE, "TIME8.", 0.0));
        assertEquals("col V type=Time format=TIME8.", midnight.lines().toList().get(1), midnight);
        assertTrue(body(foreignTable(DataValueType.DOUBLE, "TIME8.", 0.0)).contains("00:00:00"),
                "midnight is the first representable time");
    }


    @Test
    void aTimeThatLeavesTheRangeAfterTheKindScanIsStillRefused()
    {
        // The kind scan reads every cell first and demotes a TIME column holding a value outside
        // [0, 86400) to Num, so a table that keeps its values never reaches renderTime's own range
        // check. A foreign table need not keep them: this one answers 0 (midnight) to the scan and
        // exactly one day afterwards. The writer must still refuse the value, not write it as the
        // impossible time 24:00:00.
        int[] reads = new int[1];
        IDataTable table = midnightThenOneDayTable(reads);
        IOException ex = assertThrows(IOException.class,
                () -> CdtWriter.writeDataset(table, null, null, null, new StringBuilder()));
        assertTrue(ex.getMessage().contains("TIME value 86400.0"), ex.getMessage());
        assertEquals(2, reads[0], "one read by the kind scan, one by the row writer");
    }


    @Test
    void theFakeTableRefusesARowPastItsEnd()
    {
        // the fixture's own contract, which keeps a runaway row loop in the writer from hanging
        IDataTable table = foreignTable(DataValueType.STRING, null, "x");
        assertEquals("x", table.getValue(0L, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> table.getValue(1L, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> table.getValue(-1L, 0));
    }
}
