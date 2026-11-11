package net.cumba.datatable.provider.xlsx;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.function.Consumer;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A missing value in a numeric or date XLSX column is the normal missing {@link MissingValue#MIS},
 * never {@link MissingValue#MIS_ERROR}, and never evidence of text (owner ruling CX-D48,
 * 2026-11-10, extended the same day to every format):
 * <ul>
 * <li>the error cell {@code #N/A} ("not available") is {@code MIS} - a literal one and a formula
 * whose cached result is {@code #N/A} ({@code =NA()}) alike; every other error code stays
 * {@code MIS_ERROR}. In the type-guessing sample an error cell of any code is no evidence either
 * way, where it used to veto the column to character;</li>
 * <li>the text {@code NA}, exactly, is {@code MIS} and no evidence (O4); {@code na}, {@code N/A}
 * and {@code NULL} are not the token;</li>
 * <li>blank text - {@code ""}, spaces only, a formula whose cached result is {@code ""} - is no
 * evidence in the sample (it used to type the column character); past it, it was and stays
 * {@code MIS}.</li>
 * </ul>
 * Unchanged, and pinned here: the text {@code "."} is evidence of text; a character column keeps an
 * error cell's code and the text {@code NA}. Fixtures are built with POI.
 */
class ExcelNumericMissingTest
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
        File f = File.createTempFile("cxd48", ".xlsx", tempDir);
        try (Workbook wb = new XSSFWorkbook())
        {
            Sheet s = wb.createSheet("DATA");
            aSheet.accept(s);
            wb.getCreationHelper().createFormulaEvaluator().evaluateAll();
            try (FileOutputStream out = new FileOutputStream(f))
            {
                wb.write(out);
            }
        }
        return f.toURI();
    }


    private static void header(Sheet aSheet, String aName)
    {
        aSheet.createRow(0).createCell(0).setCellValue(aName);
    }


    /** Inside the sample, none of the missing shapes vetoes a numeric column. */
    @Test
    void missingShapesInTheSampleKeepTheColumnNumeric() throws Exception
    {
        URI uri = write(s ->
        {
            header(s, "VAL");
            s.createRow(1).createCell(0).setCellValue(1.0);
            s.createRow(2).createCell(0).setCellErrorValue(FormulaError.NA.getCode());
            s.createRow(3).createCell(0).setCellFormula("NA()");
            s.createRow(4).createCell(0).setCellValue("NA");
            s.createRow(5).createCell(0).setCellValue("");
            s.createRow(6).createCell(0).setCellValue("   ");
            s.createRow(7).createCell(0).setCellFormula("\"\"");
            s.createRow(8).createCell(0).setCellErrorValue(FormulaError.DIV0.getCode());
            s.createRow(9).createCell(0).setCellValue(2.5);
        });

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals(DataValueType.DOUBLE, table.getMetaData().getColumn(0).getType());
        assertAll(() -> assertEquals(1.0, (double) table.getValue(0, 0), 0.0),
                () -> assertSame(MissingValue.MIS, table.getValue(1, 0), "#N/A"),
                () -> assertSame(MissingValue.MIS, table.getValue(2, 0), "=NA()"),
                () -> assertSame(MissingValue.MIS, table.getValue(3, 0), "text NA"),
                () -> assertSame(MissingValue.MIS, table.getValue(4, 0), "empty text"),
                () -> assertSame(MissingValue.MIS, table.getValue(5, 0), "spaces"),
                () -> assertSame(MissingValue.MIS, table.getValue(6, 0), "formula \"\""),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(7, 0), "#DIV/0!"),
                () -> assertEquals(2.5, (double) table.getValue(8, 0), 0.0));
    }


    /** Past the sample, in a column the sample typed numeric. */
    @Test
    void pastTheSampleNaIsMissingAndOtherErrorsAndTokensAreErrors() throws Exception
    {
        provider.setGuessingRowCount(2);
        URI uri = write(s ->
        {
            header(s, "VAL");
            s.createRow(1).createCell(0).setCellValue(1.0);
            s.createRow(2).createCell(0).setCellValue(2.0);
            s.createRow(3).createCell(0).setCellErrorValue(FormulaError.NA.getCode());
            s.createRow(4).createCell(0).setCellFormula("NA()");
            s.createRow(5).createCell(0).setCellValue("NA");
            s.createRow(6).createCell(0).setCellValue("na");
            s.createRow(7).createCell(0).setCellValue("N/A");
            s.createRow(8).createCell(0).setCellValue("NULL");
            s.createRow(9).createCell(0).setCellErrorValue(FormulaError.REF.getCode());
            s.createRow(10).createCell(0).setCellFormula("1/0");
        });

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals(DataValueType.DOUBLE, table.getMetaData().getColumn(0).getType());
        assertAll(() -> assertSame(MissingValue.MIS, table.getValue(2, 0), "#N/A"),
                () -> assertSame(MissingValue.MIS, table.getValue(3, 0), "=NA()"),
                () -> assertSame(MissingValue.MIS, table.getValue(4, 0), "text NA"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(5, 0), "na"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(6, 0), "N/A"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(7, 0), "NULL"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(8, 0), "#REF!"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(9, 0), "=1/0"));
    }


    /** The same split in a date column. */
    @Test
    void aDateColumnReadsNaAsMissingAndOtherErrorsAsErrors() throws Exception
    {
        URI uri = write(s ->
        {
            header(s, "DT");
            CellStyle date = s.getWorkbook().createCellStyle();
            date.setDataFormat(s.getWorkbook().createDataFormat().getFormat("yyyy-mm-dd"));
            org.apache.poi.ss.usermodel.Cell c = s.createRow(1).createCell(0);
            c.setCellValue(45000.0);
            c.setCellStyle(date);
            s.createRow(2).createCell(0).setCellErrorValue(FormulaError.NA.getCode());
            s.createRow(3).createCell(0).setCellValue("NA");
            s.createRow(4).createCell(0).setCellErrorValue(FormulaError.REF.getCode());
        });

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals(DataValueType.DOUBLE, table.getMetaData().getColumn(0).getType());
        // a yyyy-mm-dd column is an E8601DA10. date column (PLAN-xlsx-format-catalog X2)
        assertEquals("E8601DA10.", table.getMetaData().getColumn(0).getDisplayFormat());
        assertAll(() -> assertSame(MissingValue.MIS, table.getValue(1, 0), "#N/A"),
                () -> assertSame(MissingValue.MIS, table.getValue(2, 0), "text NA"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(3, 0), "#REF!"));
    }


    /** A character column keeps an error cell's code and the text NA; "." is evidence of text. */
    @Test
    void aCharacterColumnKeepsTheTextAndDotIsEvidenceOfText() throws Exception
    {
        URI uri = write(sh ->
        {
            org.apache.poi.ss.usermodel.Row h = sh.createRow(0);
            h.createCell(0).setCellValue("TXT");
            h.createCell(1).setCellValue("DOT");
            org.apache.poi.ss.usermodel.Row r1 = sh.createRow(1);
            r1.createCell(0).setCellValue("abc");
            r1.createCell(1).setCellValue(1.0);
            org.apache.poi.ss.usermodel.Row r2 = sh.createRow(2);
            r2.createCell(0).setCellErrorValue(FormulaError.NA.getCode());
            r2.createCell(1).setCellValue(".");
            sh.createRow(3).createCell(0).setCellValue("NA");
        });

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals(DataValueType.STRING, table.getMetaData().getColumn(0).getType());
        assertEquals("#N/A", table.getValue(1, 0));
        assertEquals("NA", table.getValue(2, 0));
        assertEquals(DataValueType.STRING, table.getMetaData().getColumn(1).getType(),
                "\".\" is evidence of text");
        assertEquals(".", table.getValue(1, 1));
    }


    /** A column of only error cells has no evidence: the STRING default, showing the codes. */
    @Test
    void aColumnOfOnlyErrorCellsIsTheCharacterDefault() throws Exception
    {
        URI uri = write(s ->
        {
            header(s, "ERR");
            s.createRow(1).createCell(0).setCellErrorValue(FormulaError.NA.getCode());
            s.createRow(2).createCell(0).setCellErrorValue(FormulaError.DIV0.getCode());
        });

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals(DataValueType.STRING, table.getMetaData().getColumn(0).getType());
        assertEquals("#N/A", table.getValue(0, 0));
        assertEquals("#DIV/0!", table.getValue(1, 0));
    }
}
