package net.cumba.datatable.provider.xlsx;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.github.pjfanning.xlsx.StreamingReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.metadata.IColumnMetadata;
import net.cumba.datatable.metadata.IDataTableMetadata;
import net.cumba.datatable.metadata.IMetadataLibrary;
import net.cumba.datatable.testkit.TestMetadataFixtures;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/**
 * The xlsx provider reads a column's Excel number format into a SAS display format and converts the
 * values to the ones that format expects (PLAN-xlsx-format-catalog XF-1, XF-1b, XF-3): F3 (a format
 * only when every sampled data cell carries the same one), XC1 (the sample decides), XC3 (a date
 * column whose cells disagree falls back to {@code E8601DT.} with SAS seconds), XC5
 * (locale-rendered codes to the ISO family), XC6 (the file's own format beats the define fill) and
 * CL M1 (a define-filled date format never converts a General column).
 * <p>
 * The OSS twin of the internal {@code ExcelNumberFormatLoadTest}, on format name and stored value
 * only (XC11): this module has no SAS format renderer and no define-difference annotations.
 * <p>
 * Expected values (Python {@code datetime}): serial 45000 is 2023-03-15, SAS day 23084, SAS second
 * 1 994 457 600; 0.75 of a day is 64 800 s.
 */
class ExcelNumberFormatValueTest
{

    private static final double SAS_DAY_2023_03_15 = 23_084.0;

    private static final double SAS_SECOND_2023_03_15 = 1_994_457_600.0;

    private static final String SHEET = "DATA";

    @TempDir
    Path dir;

    /** H1, red-first: a dd.mm.yyyy date loads as SAS days under DDMMYYP10., not as seconds. */
    @Test
    void aGermanDateLoadsAsSasDaysAndShowsTheSameDate() throws Exception
    {
        URI uri = workbook(wb -> column(wb, "DT", "dd.mm.yyyy", 45000.0, 45000.75));
        IDataTable table = new ExcelTableProvider().provide(uri, ExcelProviderSupplier.FI_XLSX);

        DataTableColumnMeta col = table.getMetaData().getColumn(0);
        assertEquals(DataValueType.DOUBLE, col.getType());
        assertEquals("DDMMYYP10.", col.getDisplayFormat());
        assertEquals(SAS_DAY_2023_03_15, (double) table.getValue(0, 0), 0.0);
        // the time of day is kept as the fraction (XF-1b), and the date format floors it
        assertEquals(SAS_DAY_2023_03_15 + 0.75, (double) table.getValue(1, 0), 1e-9);
    }


    /**
     * CL M1, red-first: a define (or attached metadata) whose format fills {@code E8601DT.} or
     * {@code E8601DA.} on a General numeric column fills the NAME only; the value is the number in
     * the cell. The value kind is the provider's decision, taken before the fill.
     */
    @Test
    void aDefineFilledDateFormatNeverConvertsAGeneralColumn() throws Exception
    {
        URI uri = workbook(wb ->
        {
            Sheet s = wb.createSheet(SHEET);
            Row h = s.createRow(0);
            h.createCell(0).setCellValue("ADTM");
            h.createCell(1).setCellValue("ADT");
            for (int r = 1; r <= 2; r++)
            {
                Row row = s.createRow(r);
                row.createCell(0).setCellValue(SAS_SECOND_2023_03_15);
                row.createCell(1).setCellValue(SAS_DAY_2023_03_15);
            }
        });
        IMetadataLibrary define = define(new Col("ADTM", "E8601DT.", Map.of()),
                new Col("ADT", "E8601DA.", Map.of()));

        IDataTable table = provider(define).provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals("E8601DT.", table.getMetaData().getColumn(0).getDisplayFormat());
        assertEquals("E8601DA.", table.getMetaData().getColumn(1).getDisplayFormat());
        for (int r = 0; r < 2; r++)
        {
            assertEquals(SAS_SECOND_2023_03_15, (double) table.getValue(r, 0), 0.0);
            assertEquals(SAS_DAY_2023_03_15, (double) table.getValue(r, 1), 0.0);
        }
    }


    /** Every value kind, unmapped and mixed formats, through the three entry points (M2). */
    @Test
    void everyKindLoadsAlikeThroughProvideMetaDataAndTheLibraryTree() throws Exception
    {
        URI uri = workbook(wb ->
        {
            Sheet s = wb.createSheet(SHEET);
            String[] names =
            {
                    "NUM", "INT", "DATE", "TOD", "DUR", "DTM", "COMMA", "ZEROHIDE", "GEN", "MIXNUM",
                    "MIXDATE", "STRAG", "TEXT"
            };
            Row h = s.createRow(0);
            for (int i = 0; i < names.length; i++)
            {
                h.createCell(i).setCellValue(names[i]);
            }
            CellStyle num = style(wb, "0.00");
            CellStyle num1 = style(wb, "0.0");
            CellStyle date = style(wb, "yyyy-mm-dd");
            CellStyle german = style(wb, "dd.mm.yyyy");
            for (int r = 1; r <= 2; r++)
            {
                Row row = s.createRow(r);
                cell(row, 0, num, 1.5);
                cell(row, 1, style(wb, "0"), 3);
                cell(row, 2, date, 45000.75);
                cell(row, 3, style(wb, "hh:mm:ss"), 1.75);
                cell(row, 4, style(wb, "[h]:mm:ss"), 1.5);
                cell(row, 5, style(wb, "yyyy-mm-dd\\Thh:mm:ss"), 45000.75);
                cell(row, 6, style(wb, "#,##0.00"), 1234.5);
                cell(row, 7, style(wb, "0;-0;\"\""), 7);
                row.createCell(8).setCellValue(2.5);
                cell(row, 9, r == 1 ? num : num1, 4.25);
                cell(row, 10, r == 1 ? date : german, 45000);
                if (r == 1)
                {
                    cell(row, 11, date, 45000);
                    row.createCell(12).setCellValue("text");
                }
                else
                {
                    // a straggler General cell in a date column: converted like its column (H3)
                    row.createCell(11).setCellValue(45000);
                    cell(row, 12, date, 45000);
                }
            }
        });
        String[] formats =
        {
                "32.2", "32.", "E8601DA10.", "TOD8.", "TIME20.", "E8601DT19.", "COMMA32.2", null,
                null, null, "E8601DT.", "E8601DT.", null
        };
        ExcelTableProvider provider = new ExcelTableProvider();
        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);
        DataTableMeta meta = provider.provideMetaData(uri, ExcelProviderSupplier.FI_XLSX);
        DataTableColumnMeta[] tree = inferColumns(uri);

        List<Executable> claims = new ArrayList<>();
        for (int c = 0; c < formats.length; c++)
        {
            String expected = formats[c];
            for (DataTableColumnMeta col : List.of(table.getMetaData().getColumn(c),
                    meta.getColumn(c), tree[c]))
            {
                claims.add(() -> assertEquals(expected, col.getDisplayFormat(), col.getName()));
            }
        }
        claims.add(() -> assertEquals(DataValueType.STRING,
                table.getMetaData().getColumn(12).getType()));
        assertAll(claims);

        assertAll(() -> assertEquals(1.5, (double) table.getValue(0, 0), 0.0),
                () -> assertEquals(3.0, (double) table.getValue(0, 1), 0.0),
                () -> assertEquals(SAS_DAY_2023_03_15 + 0.75, (double) table.getValue(0, 2), 1e-9),
                // a time without [h] wraps (TOD8.); the value keeps the whole duration
                () -> assertEquals(151_200.0, (double) table.getValue(0, 3), 0.0),
                () -> assertEquals(129_600.0, (double) table.getValue(0, 4), 0.0),
                () -> assertEquals(SAS_SECOND_2023_03_15 + 64_800, (double) table.getValue(0, 5),
                        1e-3),
                () -> assertEquals(1234.5, (double) table.getValue(0, 6), 0.0),
                // zero-hiding is unmapped: the value is the number, no format (stated)
                () -> assertEquals(7.0, (double) table.getValue(0, 7), 0.0),
                () -> assertEquals(4.25, (double) table.getValue(1, 9), 0.0),
                // XC3: mixed date codes and a straggler fall back to SAS seconds
                () -> assertEquals(SAS_SECOND_2023_03_15, (double) table.getValue(1, 10), 1e-3),
                () -> assertEquals(SAS_SECOND_2023_03_15, (double) table.getValue(0, 11), 1e-3),
                () -> assertEquals(SAS_SECOND_2023_03_15, (double) table.getValue(1, 11), 1e-3),
                // a text column keeps its cells' text and gets no format, date cells or not
                () -> assertEquals("text", table.getValue(0, 12)));
    }


    /**
     * R-N10 M1: a percent column loads under {@code PERCENTN32.2} with the value Excel stores (X1's
     * value obligation, identity): 25% is 0.25, the value {@code PERCENTN} expects.
     */
    @Test
    void aPercentColumnKeepsTheExcelValue() throws Exception
    {
        URI uri = workbook(wb -> column(wb, "PCT", "0.00%", 0.25, -0.123456));
        IDataTable table = new ExcelTableProvider().provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals("PERCENTN32.2", table.getMetaData().getColumn(0).getDisplayFormat());
        assertAll(() -> assertEquals(0.25, (double) table.getValue(0, 0), 0.0),
                () -> assertEquals(-0.123456, (double) table.getValue(1, 0), 0.0));
    }


    /** XC1: the sample decides; a different format after it does not revoke the column's. */
    @Test
    void aDifferentFormatAfterTheSampleDoesNotRevokeTheFormat() throws Exception
    {
        URI uri = workbook(wb ->
        {
            Sheet s = wb.createSheet(SHEET);
            s.createRow(0).createCell(0).setCellValue("DT");
            CellStyle date = style(wb, "yyyy-mm-dd");
            CellStyle other = style(wb, "dd/mm/yyyy");
            for (int r = 1; r <= 4; r++)
            {
                cell(s.createRow(r), 0, r <= 2 ? date : other, 45000 + r);
            }
        });
        ExcelTableProvider provider = new ExcelTableProvider();
        provider.setGuessingRowCount(2);

        IDataTable table = provider.provide(uri, ExcelProviderSupplier.FI_XLSX);
        DataTableMeta meta = provider.provideMetaData(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals("E8601DA10.", table.getMetaData().getColumn(0).getDisplayFormat());
        assertEquals("E8601DA10.", meta.getColumn(0).getDisplayFormat());
        // the rows past the sample are converted like the column: days
        assertEquals(SAS_DAY_2023_03_15 + 4, (double) table.getValue(3, 0), 0.0);
    }


    /** XC5: Excel's locale-rendered dates and times map to the ISO family, never a US pattern. */
    @Test
    void aGermanLocaleWorkbookLoadsInTheIsoFamily() throws Exception
    {
        URI uri = workbook(wb ->
        {
            Sheet s = wb.createSheet(SHEET);
            Row h = s.createRow(0);
            String[] names =
            {
                    "SHORTDATE", "SHORTDTM", "LONGDATE", "SYSTIME"
            };
            for (int i = 0; i < names.length; i++)
            {
                h.createCell(i).setCellValue(names[i]);
            }
            CellStyle d14 = wb.createCellStyle();
            d14.setDataFormat((short) 14);
            CellStyle d22 = wb.createCellStyle();
            d22.setDataFormat((short) 22);
            Row row = s.createRow(1);
            cell(row, 0, d14, 45000.75);
            cell(row, 1, d22, 45000.75);
            cell(row, 2, style(wb, "[$-F800]dddd\\,\\ mmmm\\ dd\\,\\ yyyy"), 45000);
            cell(row, 3, style(wb, "[$-F400]h:mm:ss\\ AM/PM"), 1.75);
        });
        IDataTable table = new ExcelTableProvider().provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertAll(
                () -> assertEquals("E8601DA10.",
                        table.getMetaData().getColumn(0).getDisplayFormat()),
                () -> assertEquals(SAS_DAY_2023_03_15 + 0.75, (double) table.getValue(0, 0), 1e-9),
                () -> assertEquals("E8601DT.", table.getMetaData().getColumn(1).getDisplayFormat()),
                () -> assertEquals(SAS_SECOND_2023_03_15 + 64_800, (double) table.getValue(0, 1),
                        1e-3),
                () -> assertEquals("E8601DA10.",
                        table.getMetaData().getColumn(2).getDisplayFormat()),
                () -> assertEquals(SAS_DAY_2023_03_15, (double) table.getValue(0, 2), 0.0),
                () -> assertEquals("TOD8.", table.getMetaData().getColumn(3).getDisplayFormat()),
                () -> assertEquals(151_200.0, (double) table.getValue(0, 3), 0.0));
    }


    /** XC6: the file's own format is kept over the define's ({@code 32.2}, not {@code 8.2}). */
    @Test
    void theFilesOwnFormatBeatsTheDefine() throws Exception
    {
        URI uri = workbook(wb -> column(wb, "AVAL", "0.00", 1.5, 2.25));
        IMetadataLibrary define = define(new Col("AVAL", "8.2", Map.of()));

        IDataTable table = provider(define).provide(uri, ExcelProviderSupplier.FI_XLSX);

        DataTableColumnMeta col = table.getMetaData().getColumn(0);
        assertEquals("32.2", col.getDisplayFormat());
        assertEquals(2.25, (double) table.getValue(1, 0), 0.0);
    }


    /**
     * A TIME column's edges (XF-1b): serial {@code 0} is midnight, {@code 0} seconds; the first
     * serial past Excel's last date and a negative serial are no time ({@code MIS_ERROR}); a blank
     * cell, the text {@code NA} and {@code #N/A} are {@code MIS}, any other error cell
     * {@code MIS_ERROR} (CX-D48), as in a date column.
     */
    @Test
    void aTimeColumnReadsItsRangeEdgesAndMissingCellsLikeADateColumn() throws Exception
    {
        URI uri = workbook(wb ->
        {
            Sheet s = wb.createSheet(SHEET);
            s.createRow(0).createCell(0).setCellValue("TM");
            CellStyle time = style(wb, "hh:mm:ss");
            cell(s.createRow(1), 0, time, 0.75);
            cell(s.createRow(2), 0, time, 0.0);
            cell(s.createRow(3), 0, time, 2_958_466.0);
            cell(s.createRow(4), 0, time, 2_958_465.5);
            cell(s.createRow(5), 0, time, -0.25);
            s.createRow(6);
            s.createRow(7).createCell(0).setCellValue("NA");
            s.createRow(8).createCell(0).setCellErrorValue(FormulaError.NA.getCode());
            s.createRow(9).createCell(0).setCellErrorValue(FormulaError.DIV0.getCode());
        });
        IDataTable table = new ExcelTableProvider().provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals("TOD8.", table.getMetaData().getColumn(0).getDisplayFormat());
        assertAll(() -> assertEquals(64_800.0, table.getValue(0, 0)),
                () -> assertEquals(0.0, table.getValue(1, 0), "midnight is a time"),
                () -> assertEquals(MissingValue.MIS_ERROR, table.getValue(2, 0),
                        "the first serial past 9999-12-31"),
                () -> assertEquals(2_958_465.5 * 86_400, table.getValue(3, 0),
                        "the last half day Excel holds"),
                () -> assertEquals(MissingValue.MIS_ERROR, table.getValue(4, 0), "negative"),
                () -> assertEquals(MissingValue.MIS, table.getValue(5, 0), "blank"),
                () -> assertEquals(MissingValue.MIS, table.getValue(6, 0), "NA"),
                () -> assertEquals(MissingValue.MIS, table.getValue(7, 0), "#N/A"),
                () -> assertEquals(MissingValue.MIS_ERROR, table.getValue(8, 0), "#DIV/0!"));
    }


    /**
     * A date-time keeps its milliseconds: 12:00:00.250 on 2023-03-15 is SAS second 1 994 500
     * 800.25, not .75 before it and not 250 seconds after it.
     */
    @Test
    void aDateTimeKeepsItsMilliseconds() throws Exception
    {
        double serial = 45_000.5 + 0.25 / 86_400;
        URI uri = workbook(wb -> column(wb, "DTM", "yyyy-mm-dd\\Thh:mm:ss", serial));
        IDataTable table = new ExcelTableProvider().provide(uri, ExcelProviderSupplier.FI_XLSX);

        assertEquals("E8601DT19.", table.getMetaData().getColumn(0).getDisplayFormat());
        assertEquals(SAS_SECOND_2023_03_15 + 43_200.25, (double) table.getValue(0, 0), 1e-6);
    }


    /** A column without any format keeps loading as before: no format, the raw number. */
    @Test
    void aGeneralColumnHasNoFormat() throws Exception
    {
        URI uri = workbook(wb -> column(wb, "X", null, 45000.0));
        IDataTable table = new ExcelTableProvider().provide(uri, ExcelProviderSupplier.FI_XLSX);
        assertNull(table.getMetaData().getColumn(0).getDisplayFormat());
        assertEquals(45000.0, (double) table.getValue(0, 0), 0.0);
    }

    // ---------------------------------------------------------------- helpers


    private URI workbook(Consumer<Workbook> aBuilder) throws IOException
    {
        Path file = Files.createTempFile(dir, "formats", ".xlsx");
        try (Workbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(file))
        {
            aBuilder.accept(wb);
            wb.write(out);
        }
        return file.toUri();
    }


    /** One sheet, one column {@code aName} of {@code aValues} under {@code aFormat}. */
    private static void column(Workbook aWb, String aName, @Nullable String aFormat,
            double... aValues)
    {
        Sheet s = aWb.createSheet(SHEET);
        s.createRow(0).createCell(0).setCellValue(aName);
        CellStyle st = aFormat == null ? null : style(aWb, aFormat);
        for (int r = 0; r < aValues.length; r++)
        {
            Row row = s.createRow(r + 1);
            if (st == null)
            {
                row.createCell(0).setCellValue(aValues[r]);
            }
            else
            {
                cell(row, 0, st, aValues[r]);
            }
        }
    }


    private static CellStyle style(Workbook aWb, String aFormat)
    {
        CellStyle st = aWb.createCellStyle();
        st.setDataFormat(aWb.createDataFormat().getFormat(aFormat));
        return st;
    }


    private static void cell(Row aRow, int aCol, CellStyle aStyle, double aValue)
    {
        org.apache.poi.ss.usermodel.Cell c = aRow.createCell(aCol);
        c.setCellValue(aValue);
        c.setCellStyle(aStyle);
    }


    private static DataTableColumnMeta[] inferColumns(URI aUri) throws IOException
    {
        try (InputStream in = Files.newInputStream(Path.of(aUri));
                Workbook wb = StreamingReader.builder().rowCacheSize(100).bufferSize(4096).open(in))
        {
            return ExcelTableProvider.inferColumns(wb.getSheetAt(0), aUri, 50);
        }
    }


    private static ExcelTableProvider provider(IMetadataLibrary aLibrary)
    {
        ExcelTableProvider p = new ExcelTableProvider();
        p.setMetadata(aLibrary);
        return p;
    }


    private static IMetadataLibrary define(Col... aCols)
    {
        return TestMetadataFixtures.lib("define").table(new Tab(List.of(aCols))).build();
    }

    /** A define column with a display format and extra keys. */
    private record Col(String name, String format,
            Map<String, Object> meta) implements IColumnMetadata
    {

        @Override
        public String getName()
        {
            return name;
        }


        @Override
        public @Nullable String getLabel()
        {
            return null;
        }


        @Override
        public String getDisplayFormat()
        {
            return format;
        }


        @Override
        public int getIndex()
        {
            return 0;
        }


        @Override
        public DataValueType getType()
        {
            return DataValueType.DOUBLE;
        }


        @Override
        public int getLength()
        {
            return 8;
        }


        @Override
        public @Nullable String getNativeType()
        {
            return null;
        }


        @Override
        public int getKeySequence()
        {
            return 0;
        }


        @Override
        public boolean isByGroup()
        {
            return false;
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return meta.keySet();
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return Optional.ofNullable(meta.get(aKey));
        }
    }


    /** The define's {@value #SHEET} data set. */
    private record Tab(List<Col> cols) implements IDataTableMetadata
    {

        @Override
        public String getName()
        {
            return SHEET;
        }


        @Override
        public @Nullable String getLabel()
        {
            return null;
        }


        @Override
        public @Nullable URI getTableURI()
        {
            return null;
        }


        @Override
        public List<IColumnMetadata> getColumns()
        {
            return List.copyOf(cols);
        }


        @Override
        public Optional<IColumnMetadata> getColumn(String aColumnName)
        {
            return cols.stream().filter(c -> c.name().equalsIgnoreCase(aColumnName))
                    .<IColumnMetadata> map(c -> c).findFirst();
        }


        @Override
        public Set<String> getMetaKeys()
        {
            return Set.of();
        }


        @Override
        public Optional<Object> getMetaValue(String aKey)
        {
            return Optional.empty();
        }
    }
}
