package net.cumba.datatable.provider.xlsx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A numeric data cell whose stored value is blank (its {@code <v>} is empty) is missing unless its
 * number format renders {@code 0} as empty text (owner rulings R1 / R8). The format comes from the
 * cell's style; this class covers the two shapes in which there is no format to ask: a workbook
 * with no styles part at all (the cell has no style), and a style whose number format id the
 * workbook never defines and that is no built-in format. With nothing to say that the empty text is
 * a formatted {@code 0}, the empty text is the stored text, so the cell is
 * {@link MissingValue#MIS}.
 */
class ExcelBlankNumericStyleProbeTest
{

    @TempDir
    Path tempDir;

    /** Header V, then a blank stored value (A2) and a real 7 (A3), all styled {@code aStyle}. */
    private static byte[] workbook(boolean aCustomFormat) throws IOException
    {
        try (XSSFWorkbook wb = new XSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream())
        {
            Sheet s = wb.createSheet("DATA");
            CellStyle style = null;
            if (aCustomFormat)
            {
                style = wb.createCellStyle();
                style.setDataFormat(wb.createDataFormat().getFormat("0.000"));
            }
            s.createRow(0).createCell(0).setCellValue("V");
            for (int r = 1; r <= 2; r++)
            {
                Row row = s.createRow(r);
                row.createCell(0).setCellValue(r == 1 ? 5 : 7);
                if (style != null)
                {
                    row.getCell(0).setCellStyle(style);
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }


    /** Copies the package, rewriting the named text entries and leaving out {@code aDrop}. */
    private static byte[] rewrite(byte[] aXlsx, Map<String, UnaryOperator<String>> aPatches,
            Set<String> aDrop)
        throws IOException
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(aXlsx));
                ZipOutputStream zout = new ZipOutputStream(out))
        {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null)
            {
                byte[] data = zin.readAllBytes();
                if (aDrop.contains(entry.getName()))
                {
                    continue;
                }
                UnaryOperator<String> patch = aPatches.get(entry.getName());
                if (patch != null)
                {
                    String before = new String(data, StandardCharsets.UTF_8);
                    String after = patch.apply(before);
                    assertNotEquals(before, after, "fixture setup: " + entry.getName());
                    data = after.getBytes(StandardCharsets.UTF_8);
                }
                zout.putNextEntry(new ZipEntry(entry.getName()));
                zout.write(data);
                zout.closeEntry();
            }
        }
        return out.toByteArray();
    }


    /** A2's stored value blanked, its other attributes (the style) kept. */
    private static String blankA2(String aSheetXml)
    {
        return aSheetXml.replaceFirst("<c r=\"A2\"([^>]*?)( t=\"n\")?>.*?</c>",
                "<c r=\"A2\"$1><v></v></c>");
    }


    private IDataTable load(byte[] aXlsx) throws IOException
    {
        Path file = Files.createTempFile(tempDir, "probe", ".xlsx");
        Files.write(file, aXlsx);
        URI uri = file.toUri();
        return new ExcelTableProvider().provide(uri, ExcelProviderSupplier.FI_XLSX);
    }


    private static void assertBlankIsMissing(IDataTable aTable)
    {
        assertEquals(DataValueType.DOUBLE, aTable.getMetaData().getColumn(0).getType());
        assertSame(MissingValue.MIS, aTable.getValue(0, 0), "a blank stored value, not 0");
        assertEquals(7.0, (double) aTable.getValue(1, 0), 0.0);
    }


    @Test
    void aWorkbookWithoutStylesReadsABlankStoredValueAsMissing() throws Exception
    {
        byte[] xlsx = rewrite(workbook(false),
                Map.of("xl/worksheets/sheet1.xml", ExcelBlankNumericStyleProbeTest::blankA2,
                        "xl/_rels/workbook.xml.rels",
                        x -> x.replaceFirst("<Relationship [^>]*styles\\.xml\"[^>]*/>", ""),
                        "[Content_Types].xml",
                        x -> x.replaceFirst("<Override [^>]*styles\\.xml\"[^>]*/>", "")),
                Set.of("xl/styles.xml"));

        assertBlankIsMissing(load(xlsx));
    }


    @Test
    void aStyleWithAnUndefinedNumberFormatReadsABlankStoredValueAsMissing() throws Exception
    {
        byte[] xlsx = rewrite(workbook(true), Map.of("xl/worksheets/sheet1.xml",
                ExcelBlankNumericStyleProbeTest::blankA2, "xl/styles.xml", x ->
                {
                    assertTrue(x.contains("formatCode=\"0.000\""), x);
                    // the custom format's definition is dropped; the style keeps its id
                    return x.replaceFirst("<numFmt [^>]*formatCode=\"0\\.000\"[^>]*/>", "");
                }), Set.of());

        assertBlankIsMissing(load(xlsx));
    }
}
