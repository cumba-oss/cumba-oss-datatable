package net.cumba.datatable.provider.xlsx;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.util.function.Consumer;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The NaN / infinity tokens of a numeric XLSX column (owner rulings IF-D4 / IF-D6, 2026-11-15,
 * PLAN-feature-infinity-missing-values IF-C6). Excel has no infinity and no NaN, so a sheet holds
 * one only as a <b>text cell</b> &mdash; {@code pandas.DataFrame.to_excel} writes {@code inf}, an R
 * frame {@code Inf} / {@code NaN}. Such a cell is {@link MissingValue#NAN},
 * {@link MissingValue#POS_INF} or {@link MissingValue#NEG_INF} in a numeric column, and in the
 * type-guessing sample it is evidence of a number (owner, 2026-11-22: <i>"yes agreed as
 * recommended"</i>, IF-C6 amended; the CSV rule for an unquoted token, a sheet having no quoting),
 * so a column of nothing but text tokens and blanks types DOUBLE. It is the only text that counts:
 * a numeric-looking text such as {@code "0001"} still types its column STRING.
 *
 * <p>
 * Until this plan ANY text cell in the sample typed its column STRING, so a numeric column holding
 * one token reopened as text; past the sample text {@code NaN} was {@code MIS} (ruling BNM E5),
 * {@code Infinity} {@code MIS_ERROR} (RVS OQ2) and {@code Inf} {@code MIS_ERROR} as unparseable.
 * From 2026-11-19 to 2026-11-22 a token was no evidence either way, as the text {@code NA} is, so a
 * column of only tokens - what the XLSX exporter writes for an all-NaN numeric column - reopened as
 * text.
 * </p>
 */
class ExcelNonFiniteTokenTest
{

    @TempDir
    File tempDir;

    private ExcelTableProvider provider;

    @BeforeEach
    void setUp()
    {
        provider = new ExcelTableProvider();
    }


    private URI write(Consumer<Sheet> aSheet) throws IOException
    {
        File f = File.createTempFile("nonfinite", ".xlsx", tempDir);
        try (Workbook wb = new XSSFWorkbook())
        {
            Sheet s = wb.createSheet("DATA");
            s.createRow(0).createCell(0).setCellValue("VAL");
            aSheet.accept(s);
            try (FileOutputStream out = new FileOutputStream(f))
            {
                wb.write(out);
            }
        }
        return f.toURI();
    }


    private static void text(Sheet aSheet, int aRow, String aText)
    {
        aSheet.createRow(aRow).createCell(0).setCellValue(aText);
    }


    private static void number(Sheet aSheet, int aRow, double aValue)
    {
        aSheet.createRow(aRow).createCell(0).setCellValue(aValue);
    }


    /**
     * IF-R9, on a file an EXTERNAL tool wrote: {@code openpyxl/non-finite-tokens.xlsx}
     * ({@code generate-non-finite-fixture.py}, openpyxl &mdash; the library behind pandas' writer
     * &mdash; which asserted that the tokens are string cells and the numbers numeric ones). The
     * tokens sit inside the sample, between numbers: the column types DOUBLE.
     */
    @Test
    void anOpenpyxlFileWithTextTokensReadsANumericColumnOfKinds() throws Exception
    {
        URL url = ExcelNonFiniteTokenTest.class.getResource("/openpyxl/non-finite-tokens.xlsx");
        assertNotNull(url, "the committed openpyxl fixture must be on the test classpath");

        IDataTable table = provider.provide(url.toURI(), ExcelProviderSupplier.FI_XLSX);

        int x = table.getMetaData().getColumnIndex("X");
        assertEquals(8L, table.getRowCount());
        assertEquals(DataValueType.DOUBLE, table.getMetaData().getColumn(x).getType(),
                "a text token is no evidence of text");
        assertAll(() -> assertEquals(1.5, (double) table.getValue(0, x), 0.0),
                () -> assertSame(MissingValue.POS_INF, table.getValue(1, x), "inf"),
                () -> assertSame(MissingValue.NEG_INF, table.getValue(2, x), "-inf"),
                () -> assertSame(MissingValue.NAN, table.getValue(3, x), "NaN"),
                () -> assertSame(MissingValue.POS_INF, table.getValue(4, x), "Inf"),
                () -> assertSame(MissingValue.MIS, table.getValue(5, x), "no cell"),
                () -> assertSame(MissingValue.NEG_INF, table.getValue(6, x), "-Infinity"),
                () -> assertEquals(2.5, (double) table.getValue(7, x), 0.0));
    }


    /**
     * A text token is numeric evidence (owner, 2026-11-22): a column of nothing but text tokens,
     * blank cells and the text {@code NA} types DOUBLE, every token its kind. It was the STRING
     * default, the tokens present text.
     */
    @Test
    void aColumnOfOnlyTokensTypesDoubleWithTheKinds() throws Exception
    {
        URI uri = write(s ->
        {
            text(s, 1, "Inf");
            text(s, 2, "NaN");
            text(s, 3, "NA");
            s.createRow(4).createCell(0).setBlank();
            text(s, 5, " -infinity ");
            text(s, 6, "nan");
        });

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals(DataValueType.DOUBLE, table.getMetaData().getColumn(0).getType());
        assertAll(() -> assertSame(MissingValue.POS_INF, table.getValue(0, 0), "Inf"),
                () -> assertSame(MissingValue.NAN, table.getValue(1, 0), "NaN"),
                () -> assertSame(MissingValue.MIS, table.getValue(2, 0), "NA"),
                () -> assertSame(MissingValue.MIS, table.getValue(3, 0), "blank"),
                () -> assertSame(MissingValue.NEG_INF, table.getValue(4, 0), "padded -infinity"),
                () -> assertSame(MissingValue.NAN, table.getValue(5, 0), "nan"));
    }


    /** <i>Pin</i>: a token is the only text that counts - a numeric-looking text still vetoes. */
    @Test
    void aNumericLookingTextBesideATokenStaysText() throws Exception
    {
        URI uri = write(s ->
        {
            text(s, 1, "NaN");
            text(s, 2, "0001");
        });

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals(DataValueType.STRING, table.getMetaData().getColumn(0).getType());
        assertEquals("NaN", table.getValue(0, 0));
        assertEquals("0001", table.getValue(1, 0));
    }


    /** <i>Pin</i>: a column of only the text NA and blanks, no token, keeps the STRING default. */
    @Test
    void aColumnWithoutATokenOrNumberKeepsTheCharacterDefault() throws Exception
    {
        URI uri = write(s ->
        {
            text(s, 1, "NA");
            text(s, 2, "");
        });

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals(DataValueType.STRING, table.getMetaData().getColumn(0).getType());
    }


    /** <i>Pin</i>: other text in the sample still types the column STRING, tokens and all. */
    @Test
    void aTokenBesideOtherTextStaysText() throws Exception
    {
        URI uri = write(s ->
        {
            number(s, 1, 1.0);
            text(s, 2, "Inf");
            text(s, 3, "high");
        });

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals(DataValueType.STRING, table.getMetaData().getColumn(0).getType());
        assertEquals("Inf", table.getValue(1, 0));
    }


    /** Every shape of a text cell past the sample, in a column the sample typed DOUBLE. */
    @Test
    void pastTheSampleATextTokenIsItsKindAndAnOverflowAnError() throws Exception
    {
        provider.setGuessingRowCount(2);
        URI uri = write(s ->
        {
            number(s, 1, 1.0);
            number(s, 2, 2.0);
            text(s, 3, "NaN");
            text(s, 4, "nan");
            text(s, 5, "Inf");
            text(s, 6, "-Inf");
            text(s, 7, "+Infinity");
            text(s, 8, " -infinity ");
            text(s, 9, "+NaN");
            text(s, 10, "1e400");
            text(s, 11, "-1e400");
            text(s, 12, "Info");
            text(s, 13, "42");
            number(s, 14, 5.0);
        });

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals(DataValueType.DOUBLE, table.getMetaData().getColumn(0).getType());
        assertAll(() -> assertSame(MissingValue.NAN, table.getValue(2, 0), "NaN"),
                () -> assertSame(MissingValue.NAN, table.getValue(3, 0), "nan"),
                () -> assertSame(MissingValue.POS_INF, table.getValue(4, 0), "Inf"),
                () -> assertSame(MissingValue.NEG_INF, table.getValue(5, 0), "-Inf"),
                () -> assertSame(MissingValue.POS_INF, table.getValue(6, 0), "+Infinity"),
                () -> assertSame(MissingValue.NEG_INF, table.getValue(7, 0), "padded -infinity"),
                () -> assertSame(MissingValue.NAN, table.getValue(8, 0),
                        "+NaN: a signed NaN is the number parse's, and the NaN kind"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(9, 0),
                        "1e400: an overflow is no source infinity (IF-Q3)"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(10, 0), "-1e400"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(11, 0), "Info"),
                () -> assertEquals(42.0, (double) table.getValue(12, 0), 0.0),
                () -> assertEquals(5.0, (double) table.getValue(13, 0), 0.0));
    }
}
