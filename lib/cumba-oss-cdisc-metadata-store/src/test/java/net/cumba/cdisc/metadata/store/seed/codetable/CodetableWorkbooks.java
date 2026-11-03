package net.cumba.cdisc.metadata.store.seed.codetable;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Synthetic codetable mapping workbooks, generated in-test with POI (never copied from a CDISC
 * file): each sheet is a list of rows, a cell a {@link String}, a {@link Number} (General format),
 * a {@link Fixed} number (a {@code 0.0…} format) or {@code null} (no cell). The shapes follow the
 * CDISC files' layout (header row, C-code + value column pairs); every value is invented.
 */
public final class CodetableWorkbooks
{

    /**
     * A number written with a fixed-decimals display format.
     *
     * @param value
     *            the stored value
     * @param format
     *            the format, e.g. {@code 0.0}
     */
    public record Fixed(double value, String format)
    {
    }

    private final Map<String, List<List<Object>>> sheets = new LinkedHashMap<>();

    /**
     * Adds one sheet.
     *
     * @param aName
     *            the sheet name
     * @param aRows
     *            the rows
     * @return this
     */
    public CodetableWorkbooks sheet(String aName, List<List<Object>> aRows)
    {
        sheets.put(aName, aRows);
        return this;
    }


    /**
     * Writes the workbook; {@code .xls} names write HSSF, anything else XSSF.
     *
     * @param aFile
     *            the file
     * @return the file
     * @throws IOException
     *             when writing fails
     */
    public Path write(Path aFile) throws IOException
    {
        try (Workbook workbook = aFile.toString().endsWith(".xls") ? new HSSFWorkbook()
                : new XSSFWorkbook(); OutputStream out = Files.newOutputStream(aFile))
        {
            for (Map.Entry<String, List<List<Object>>> entry : sheets.entrySet())
            {
                Sheet sheet = workbook.createSheet(entry.getKey());
                int r = 0;
                for (List<Object> values : entry.getValue())
                {
                    Row row = sheet.createRow(r++);
                    for (int c = 0; c < values.size(); c++)
                    {
                        Object value = values.get(c);
                        if (value == null)
                        {
                            continue;
                        }
                        Cell cell = row.createCell(c);
                        if (value instanceof Fixed fixed)
                        {
                            CellStyle style = workbook.createCellStyle();
                            style.setDataFormat(
                                    workbook.createDataFormat().getFormat(fixed.format()));
                            cell.setCellStyle(style);
                            cell.setCellValue(fixed.value());
                        }
                        else if (value instanceof Number number)
                        {
                            cell.setCellValue(number.doubleValue());
                        }
                        else
                        {
                            cell.setCellValue(value.toString());
                        }
                    }
                }
            }
            workbook.write(out);
        }
        return aFile;
    }

    /** The C-code column header the CDISC files use. */
    public static final String C_CODE = "C-code\n(Concept Code)";

    /**
     * A codelist column header: {@code <label>\n(<SV>)\n(codelist code = <C>)}.
     *
     * @param aLabel
     *            the label
     * @param aSubmissionValue
     *            the codelist submission value
     * @param aConceptId
     *            the codelist C-code
     * @return the header text
     */
    public static String header(String aLabel, String aSubmissionValue, String aConceptId)
    {
        return aLabel + " \n(" + aSubmissionValue + ")\n(codelist code = " + aConceptId + ")";
    }


    /**
     * A DD-shaped edition: the key {@code DTHDXCD} (code + name), {@code NY} and {@code AGEU}
     * pairings and an "Additional Response Codelists" column. {@code XXTEST1} is paired with units
     * only, {@code XXTEST3} with a whole codelist, {@code XXTEST2} with NY terms.
     *
     * @return the workbook
     */
    public static CodetableWorkbooks ddShaped()
    {
        String nyHeader = header("No Yes Response", "NY", "C66742");
        String ageuHeader = header("Age Unit", "AGEU", "C66781");
        return new CodetableWorkbooks().sheet("DD_Codetable_Mapping_2023-06-30", List.of(
                List.of(C_CODE, header("Death Details Test Code", "DTHDXCD", "C116108"),
                        header("Death Details Test Name", "DTHDX", "C116107"), C_CODE, nyHeader,
                        C_CODE, ageuHeader, "Additional Response Codelists\n(Concept Code)"),
                row("C1001", "XXTEST1", "Synthetic Test 1", "", "", "C25301", "DAYS", ""),
                row("C1001", "XXTEST1", "Synthetic Test 1", "", "", "C29848", "YEARS", ""),
                row("C1002", "XXTEST2", "Synthetic Test 2", "C49487", "N", "", "", ""),
                row("C1002", "XXTEST2", "Synthetic Test 2", "C49488", "Y ", "", "", ""),
                row("C1003", "XXTEST3", "Synthetic Test 3", "", "", "", "", "SETTING (C127262)")));
    }


    /**
     * One row; empty strings become absent cells.
     *
     * @param aCells
     *            the cell values
     * @return the row
     */
    public static List<Object> row(Object... aCells)
    {
        List<Object> out = new java.util.ArrayList<>();
        for (Object cell : aCells)
        {
            out.add("".equals(cell) ? null : cell);
        }
        return out;
    }
}
