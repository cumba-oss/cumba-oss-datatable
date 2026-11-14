package net.cumba.datatable.provider.xlsx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.testkit.LoggerCapture;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * UT-C8-3 (PLAN-databrowser-ui-test-campaign, ruling R3 ⓐ): the header range ends at the first
 * blank header cell (the "used range" rule, kept), so data right of it is not read. A validation
 * report workbook opened as a data set (a title cell over a blank {@code B1}) loaded one column and
 * said nothing; now one WARNING per sheet names the drop. Red before the fix: no WARNING at all.
 */
class ExcelBeyondHeaderWarningTest
{

    @TempDir
    Path dir;

    private URI write(String aSheetName, String[][] aRows) throws IOException
    {
        Path file = dir.resolve(aSheetName.replace(' ', '_') + ".xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream os = Files.newOutputStream(file))
        {
            Sheet sheet = wb.createSheet(aSheetName);
            for (int r = 0; r < aRows.length; r++)
            {
                Row row = sheet.createRow(r);
                for (int c = 0; c < aRows[r].length; c++)
                {
                    if (aRows[r][c] != null)
                    {
                        row.createCell(c).setCellValue(aRows[r][c]);
                    }
                }
            }
            wb.write(os);
        }
        return file.toUri();
    }


    /** The records at INFO and above (a DEBUG line of the reader is no concern here). */
    private static List<LogRecord> shown(LoggerCapture aLog)
    {
        return aLog.records().stream().filter(r -> r.getLevel().intValue() >= Level.INFO.intValue())
                .toList();
    }


    private static List<Level> levels(LoggerCapture aLog)
    {
        return shown(aLog).stream().map(LogRecord::getLevel).toList();
    }


    private static String firstMessage(LoggerCapture aLog)
    {
        return shown(aLog).get(0).getMessage();
    }


    @Test
    void aBlankHeaderOverData_warnsOncePerSheet_andTheUsedRangeRuleStays() throws IOException
    {
        // a report's summary sheet: a title cell over a blank one
        URI uri = write("Conformance Details", new String[][]
        {
                {
                        "Conformance Details", null
                },
                {
                        "Standard", "SDTMIG"
                },
                {
                        "Version", "3.4"
                },
                {
                        "CT Version", null
                }
        });
        try (LoggerCapture log = LoggerCapture.attach(ExcelTableProvider.class.getName()))
        {
            IDataTable table = new ExcelTableProvider().provide(uri, ExcelProviderSupplier.FI_XLSX);
            assertEquals(1, table.getColumnCount(), "the used-range rule is kept (R3 ⓐ)");
            assertEquals(3, table.getRowCount());
            assertEquals(List.of(Level.WARNING), levels(log), "one WARNING for the sheet");
            String msg = firstMessage(log);
            assertTrue(msg.contains("'Conformance Details'") && msg.contains("2 data row(s)")
                    && msg.contains("first at B2") && msg.contains("column B"), msg);
        }
    }


    @Test
    void dataPastAGapInTheHeader_warns() throws IOException
    {
        URI uri = write("GAP", new String[][]
        {
                {
                        "A", "B", null, "D"
                },
                {
                        "1", "2", null, "4"
                },
                {
                        "5", "6", null, null
                }
        });
        try (LoggerCapture log = LoggerCapture.attach(ExcelTableProvider.class.getName()))
        {
            IDataTable table = new ExcelTableProvider().provide(uri, ExcelProviderSupplier.FI_XLSX);
            assertEquals(2, table.getColumnCount());
            assertEquals(List.of(Level.WARNING), levels(log));
            String msg = firstMessage(log);
            assertTrue(msg.contains("1 data row(s)") && msg.contains("first at D2")
                    && msg.contains("column C"), msg);
        }
    }


    /** The control: blank text right of the header range is no value, and nothing is logged. */
    @Test
    void blankCellsRightOfTheHeader_doNotWarn() throws IOException
    {
        URI uri = write("CLEAN", new String[][]
        {
                {
                        "A", "B"
                },
                {
                        "1", "2", " "
                },
                {
                        "3", "4", ""
                }
        });
        try (LoggerCapture log = LoggerCapture.attach(ExcelTableProvider.class.getName()))
        {
            IDataTable table = new ExcelTableProvider().provide(uri, ExcelProviderSupplier.FI_XLSX);
            assertEquals(2, table.getColumnCount());
            assertEquals(2, table.getRowCount());
            assertEquals(List.of(), levels(log), "no WARNING");
        }
    }
}
