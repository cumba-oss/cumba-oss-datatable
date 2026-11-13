package net.cumba.datatable.provider.xlsx;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueType;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A numeric cell whose style index the workbook does not define (an {@code s} past the last
 * {@code <xf>}) has no style, so its number format is General (F3). It never shares a vote with a
 * real style of number format id {@code 0}: a workbook may redefine that id, and a style carrying
 * it then names that format, not General.
 * <p>
 * Expected values (Python {@code datetime}): serial 45001 is 2023-03-16, SAS second 1 994 544 000;
 * serial 45002 one day later.
 */
class ExcelUnresolvedStyleFormatVoteTest
{

    private static final double SAS_SECOND_2023_03_16 = 1_994_544_000.0;

    @TempDir
    Path tempDir;

    /** Header DT, then A2 = 45001 and A3 = 45002, both in a style of number format id 0. */
    private static byte[] workbook() throws IOException
    {
        try (XSSFWorkbook wb = new XSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream())
        {
            Sheet s = wb.createSheet("DATA");
            CellStyle style = wb.createCellStyle();
            s.createRow(0).createCell(0).setCellValue("DT");
            for (int r = 1; r <= 2; r++)
            {
                Cell c = s.createRow(r).createCell(0);
                c.setCellValue(45_000.0 + r);
                c.setCellStyle(style);
            }
            wb.write(out);
            return out.toByteArray();
        }
    }


    /** Copies the package, rewriting the named text entries. */
    private static byte[] rewrite(byte[] aXlsx, Map<String, UnaryOperator<String>> aPatches)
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


    /**
     * Number format id 0 redefined as {@code yyyy-mm-dd}, so A2's style is a date; A3's style index
     * points past the workbook's styles, so A3 has none and is General. The two disagree: a date
     * column without a uniform format, the fallback {@code E8601DT.} with SAS seconds (XC3), not
     * {@code E8601DA10.} with days.
     */
    @Test
    void aCellWithoutAStyleDoesNotVoteForARedefinedFormatIdZero() throws Exception
    {
        byte[] xlsx = rewrite(workbook(),
                Map.of("xl/styles.xml", x -> x.replaceFirst("<numFmts count=\"0\"/>",
                        "<numFmts count=\"1\"><numFmt numFmtId=\"0\" formatCode=\"yyyy-mm-dd\"/>"
                                + "</numFmts>"),
                        "xl/worksheets/sheet1.xml",
                        x -> x.replaceFirst("(<c r=\"A3\"[^>]*) s=\"1\"", "$1 s=\"99\"")));
        Path file = Files.createTempFile(tempDir, "unresolved", ".xlsx");
        Files.write(file, xlsx);
        URI uri = file.toUri();
        ExcelTableProvider provider = new ExcelTableProvider();

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);
        DataTableMeta meta = provider.provideMetaData(uri, ExcelProviderSupplier.FI_XLSX);

        assertAll(
                () -> assertEquals(DataValueType.DOUBLE,
                        table.getMetaData().getColumn(0).getType()),
                () -> assertEquals("E8601DT.", table.getMetaData().getColumn(0).getDisplayFormat()),
                () -> assertEquals("E8601DT.", meta.getColumn(0).getDisplayFormat()),
                () -> assertEquals(SAS_SECOND_2023_03_16, (double) table.getValue(0, 0), 0.0),
                () -> assertEquals(SAS_SECOND_2023_03_16 + 86_400, (double) table.getValue(1, 0),
                        0.0));
    }
}
