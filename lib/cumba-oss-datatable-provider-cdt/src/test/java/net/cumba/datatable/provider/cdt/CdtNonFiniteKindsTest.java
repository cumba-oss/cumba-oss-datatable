package net.cumba.datatable.provider.cdt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.testkit.LoggerCapture;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The three kinds {@link MissingValue#NAN}, {@link MissingValue#NEG_INF} and
 * {@link MissingValue#POS_INF} in {@code .cdt} (owner rulings IF-D4 / IF-D6, 2026-11-15;
 * PLAN-feature-infinity-missing-values IF-C6 / IF-C7): a <b>Num</b> column reads the tokens and
 * writes them back unquoted, so the kind survives a round trip; a <b>Char</b> column keeps a token
 * as text and writes the kind as {@code .}; a <b>Date / Time / DateTime</b> column, whose reader
 * takes no token, writes the kind as {@code .} with one warning per column.
 */
class CdtNonFiniteKindsTest
{

    private static IDataTable table(DataTableColumnMeta[] aColumns, Object[]... aColumnValues)
    {
        int rows = aColumnValues[0].length;
        DataTableMeta md = DataTableMeta.builder().name("T").rowCount(rows).totalRowCount(rows)
                .setColumns(aColumns).build();
        CachedDataTableColumn[] cols = new CachedDataTableColumn[aColumns.length];
        for (int c = 0; c < cols.length; c++)
        {
            cols[c] = new CachedDataTableColumn(c, aColumns[c].getType());
            for (Object v : aColumnValues[c])
            {
                cols[c].addElement(v);
            }
            cols[c].complete();
        }
        return new ColumnCachedDataTable(md, cols);
    }


    private static DataTableColumnMeta column(int aIndex, String aName, DataValueType aType,
            @Nullable String aFormat)
    {
        var b = DataTableColumnMeta.builder().index(aIndex).name(aName).type(aType);
        return (aFormat == null ? b : b.displayFormat(aFormat)).build();
    }


    /** The data lines of a one-dataset {@code .cdt} text: everything after the column lines. */
    private static List<String> dataLines(String aCdtText, int aColumnCount)
    {
        List<String> lines = aCdtText.lines().toList();
        // fence, dataset line, one line per column, data..., fence
        return lines.subList(2 + aColumnCount, lines.size() - 1);
    }


    private static List<String> texts(Object[] aParameters)
    {
        return Arrays.stream(aParameters).map(String::valueOf).toList();
    }


    private static IDataTable reRead(String aCdtText)
    {
        return CdtTableBuilder.build(CdtParser.parseFirst(aCdtText, "t"), URI.create("test:t"));
    }


    /** IF-R9: every spelling R, pandas and older files use, in any case and with white space. */
    @Test
    void aNumCellReadsEveryTokenSpellingAsItsKind()
    {
        for (String nan : List.of("NaN", "nan", "NAN", " NaN "))
        {
            assertSame(MissingValue.NAN, CdtValues.parseValue(nan, CdtType.NUM), nan);
        }
        for (String inf : List.of("Inf", "inf", "+Inf", "Infinity", "+Infinity", "INFINITY",
                " Infinity"))
        {
            assertSame(MissingValue.POS_INF, CdtValues.parseValue(inf, CdtType.NUM), inf);
        }
        for (String inf : List.of("-Inf", "-inf", "-Infinity", "-INFINITY", "-Inf "))
        {
            assertSame(MissingValue.NEG_INF, CdtValues.parseValue(inf, CdtType.NUM), inf);
        }
    }


    /** A signed NaN is no token; the number parse reads it, and it carries no other meaning. */
    @Test
    void aSignedNaNIsTheNanKind()
    {
        assertSame(MissingValue.NAN, CdtValues.parseValue("+NaN", CdtType.NUM));
        assertSame(MissingValue.NAN, CdtValues.parseValue("-NaN", CdtType.NUM));
    }


    /**
     * <i>Pin</i> (owner ruling IF-Q3, 2026-11-16: <i>"yes stay an error."</i>): a literal that
     * overflows a double is no source infinity. This is the reason the token is asked before the
     * parse &mdash; after it, {@code 1e400} and {@code Infinity} are the same double.
     */
    @Test
    void anOverflowingLiteralStaysAnError()
    {
        assertSame(MissingValue.MIS_ERROR, CdtValues.parseValue("1e400", CdtType.NUM));
        assertSame(MissingValue.MIS_ERROR, CdtValues.parseValue("-1e400", CdtType.NUM));
    }


    /** <i>Pin</i>: in a Char column the same texts are text. */
    @Test
    void aCharCellKeepsATokenAsText()
    {
        for (String text : List.of("NaN", "Inf", "-Inf", "Infinity"))
        {
            assertEquals(text, CdtValues.parseValue(text, CdtType.CHAR));
        }
    }


    /** <i>Pin</i>: near-tokens are no number and still fail the load, as every unreadable Num. */
    @Test
    void aNearTokenIsStillNoNumber()
    {
        for (String text : List.of("Info", "Infinit", "NaNs", "--Inf", "In"))
        {
            CdtParseException ex = assertThrows(CdtParseException.class,
                    () -> CdtValues.parseValue(text, CdtType.NUM), text);
            assertTrue(ex.getMessage().startsWith("invalid NUM value '" + text + "'"),
                    ex.getMessage());
        }
    }


    /** IF-R14: the writer spells the kinds as unquoted tokens in a Num column, and they return. */
    @Test
    void aNumColumnWritesTheTokensAndTheyReadBackAsTheKinds()
    {
        DataTableColumnMeta[] meta =
        {
                column(0, "X", DataValueType.DOUBLE, null), column(1, "N", DataValueType.LONG, null)
        };
        Object[] x =
        {
                1.5, MissingValue.NAN, MissingValue.NEG_INF, MissingValue.POS_INF, MissingValue.MIS,
                MissingValue.MIS_A, MissingValue.NA
        };
        Object[] n =
        {
                7L, MissingValue.NAN, MissingValue.NEG_INF, MissingValue.POS_INF, MissingValue.MIS,
                MissingValue.MIS_A, MissingValue.NA
        };
        String text = CdtWriter.toString(table(meta, x, n));
        assertEquals(List.of("1.5 | 7", "NaN | NaN", "-Inf | -Inf", "Inf | Inf", ". | .", ".A | .A",
                ". | ."), dataLines(text, 2));

        IDataTable back = reRead(text);
        for (int c = 0; c < 2; c++)
        {
            assertSame(MissingValue.NAN, back.getValue(1, c), "column " + c);
            assertSame(MissingValue.NEG_INF, back.getValue(2, c), "column " + c);
            assertSame(MissingValue.POS_INF, back.getValue(3, c), "column " + c);
            assertSame(MissingValue.MIS, back.getValue(4, c), "column " + c);
            assertSame(MissingValue.MIS_A, back.getValue(5, c), "column " + c);
            // NA has no .cdt spelling: the flavour is lost, the missingness is not.
            assertSame(MissingValue.MIS, back.getValue(6, c), "column " + c);
        }
        assertEquals(1.5, (Double) back.getValue(0, 0));
    }


    /** In a Char column a token would read back as text, so the kind degrades to the dot. */
    @Test
    void aCharColumnWritesTheKindsAsTheDot()
    {
        DataTableColumnMeta[] meta =
        {
                column(0, "C", DataValueType.STRING, null)
        };
        Object[] c =
        {
                "Inf", MissingValue.NAN, MissingValue.NEG_INF, MissingValue.POS_INF
        };
        try (LoggerCapture log = LoggerCapture.attach(CdtWriter.class.getName()))
        {
            String text = CdtWriter.toString(table(meta, c));
            assertEquals(List.of("Inf", ".", ".", "."), dataLines(text, 1));
            assertEquals(List.of(), log.messages(), "a Char column is no reason to warn");

            IDataTable back = reRead(text);
            assertEquals("Inf", back.getValue(0, 0), "the text Inf stays text");
            for (int r = 1; r <= 3; r++)
            {
                assertSame(MissingValue.MIS, back.getValue(r, 0), "row " + r);
            }
        }
    }


    /**
     * The temporal arms of the reader take no token &mdash; one there fails the whole file on load
     * &mdash; so a kind in a date, time or date-time column is written as the dot, and the writer
     * says so <b>once per column</b>, however many cells it holds.
     */
    @Test
    void aTemporalColumnWritesTheKindsAsTheDotWithOneWarningPerColumn()
    {
        DataTableColumnMeta[] meta =
        {
                column(0, "D", DataValueType.DOUBLE, "DATE9."),
                column(1, "T", DataValueType.DOUBLE, "TIME8."),
                column(2, "DT", DataValueType.DOUBLE, "DATETIME20."),
                column(3, "X", DataValueType.DOUBLE, null)
        };
        Object[] d =
        {
                0.0, MissingValue.POS_INF, MissingValue.NAN, MissingValue.NEG_INF
        };
        Object[] t =
        {
                3600.0, MissingValue.MIS, MissingValue.NEG_INF, MissingValue.NEG_INF
        };
        Object[] dt =
        {
                86400.0, MissingValue.MIS, MissingValue.MIS_A, MissingValue.NA
        };
        Object[] x =
        {
                1.0, MissingValue.POS_INF, MissingValue.NAN, MissingValue.NEG_INF
        };
        try (LoggerCapture log = LoggerCapture.attach(CdtWriter.class.getName()))
        {
            String text = CdtWriter.toString(table(meta, d, t, dt, x));
            assertEquals(List.of("1960-01-01 | 01:00:00 | 1960-01-02T00:00:00 | 1",
                    ". | . | . | Inf", ". | . | .A | NaN", ". | . | . | -Inf"), dataLines(text, 4));

            List<LogRecord> warnings = log.records();
            assertEquals(2, warnings.size(),
                    "one per column that holds a kind: D and T, not DT, not X: " + log.messages());
            for (LogRecord r : warnings)
            {
                assertEquals(Level.WARNING, r.getLevel());
            }
            assertEquals(List.of("D", "DATE", "1"), texts(warnings.get(0).getParameters()),
                    "D: its first such cell is row 1");
            assertEquals(List.of("T", "TIME", "2"), texts(warnings.get(1).getParameters()),
                    "T: its first such cell is row 2");
            assertTrue(
                    warnings.get(0).getMessage()
                            .startsWith("CDT export: column {0} holds NaN "
                                    + "or infinity values, which a {1} column cannot hold"),
                    warnings.get(0).getMessage());

            // The file loads: no token sits in a temporal column.
            IDataTable back = reRead(text);
            for (int r = 1; r <= 3; r++)
            {
                assertSame(MissingValue.MIS, back.getValue(r, 0), "D row " + r);
                assertSame(MissingValue.MIS, back.getValue(r, 1), "T row " + r);
            }
            assertSame(MissingValue.POS_INF, back.getValue(1, 3));
        }
    }
}
