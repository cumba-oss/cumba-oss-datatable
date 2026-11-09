package net.cumba.datatable.provider.parquet;

// OSS-IDENTITY datatable-parquet-uint64: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.apache.hadoop.conf.Configuration;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.example.data.simple.SimpleGroupFactory;
import org.apache.parquet.hadoop.ParquetFileReader;
import org.apache.parquet.hadoop.ParquetReader;
import org.apache.parquet.hadoop.ParquetWriter;
import org.apache.parquet.hadoop.api.ReadSupport;
import org.apache.parquet.hadoop.example.ExampleParquetWriter;
import org.apache.parquet.hadoop.example.GroupReadSupport;
import org.apache.parquet.io.LocalInputFile;
import org.apache.parquet.io.LocalOutputFile;
import org.apache.parquet.schema.LogicalTypeAnnotation;
import org.apache.parquet.schema.MessageType;
import org.apache.parquet.schema.PrimitiveType;
import org.apache.parquet.schema.PrimitiveType.PrimitiveTypeName;
import org.apache.parquet.schema.Types;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ⭐ Owner ruling CX-D44, 2026-11-09 (PLAN-bugfix-uint64-as-long, option 1: <i>"Agree to option
 * 1"</i>): a pandas {@code uint64} column and a Parquet {@code UINT_64} column are LONG. A value up
 * to {@code 2^63-1} stays exact; a value above it is {@code MIS_ERROR}, counted per column
 * ({@code mis_error_count}) with exactly one warning ({@code load_warnings}). The column was DOUBLE
 * until then, which rounded every value above {@code 2^53} without a word.
 *
 * <p>
 * The fixture, {@code src/test/resources/pyfixtures/uint64.parquet}, was written <b>once</b> by
 * pyarrow 24.0.0 through pandas' own path ({@code pa.Table.from_pandas}) and is committed with its
 * generator, {@code generate-fixtures.py}; no test runs Python. It is an external writer on
 * purpose: the module's other {@code UINT_64} test writes its file with parquet-java, the same
 * library family the reader uses. Rows: {@code 2^53+1}, {@code 2^63-1}, {@code 2^63},
 * {@code 2^64-1}.
 * </p>
 *
 * <p>
 * The metadata keys and the warning text are written out here as literals: they are the contract a
 * consumer reads, and this class is shared byte for byte with the twin.
 * </p>
 */
class ParquetPyarrowUint64Test
{

    private static final long TWO_POW_53_PLUS_1 = 9_007_199_254_740_993L;

    private static final String WARNING = " values are not representable (MIS_ERROR): "
            + "an unsigned integer above 2^63-1";

    @TempDir
    Path tempDir;

    private static Path fixture() throws URISyntaxException
    {
        return fixture("uint64.parquet");
    }


    private static Path fixture(String aName) throws URISyntaxException
    {
        URL url = ParquetPyarrowUint64Test.class.getResource("/pyfixtures/" + aName);
        assertNotNull(url, "the committed pyarrow fixture must be on the test classpath: " + aName);
        return Path.of(url.toURI());
    }


    /**
     * Non-vacuity: the file really is an unsigned 64-bit column holding the raw bits of the four
     * values, read with parquet-java's own reader rather than through the provider under test. A
     * regenerated fixture written as a signed INT64 or a DOUBLE would otherwise test nothing.
     */
    @Test
    void theFixtureIsAnUnsigned64BitColumnWithTheRawBits() throws IOException, URISyntaxException
    {
        try (ParquetFileReader reader = ParquetFileReader.open(new LocalInputFile(fixture())))
        {
            PrimitiveType u = reader.getFooter().getFileMetaData().getSchema().getType("u")
                    .asPrimitiveType();
            assertEquals(PrimitiveType.PrimitiveTypeName.INT64, u.getPrimitiveTypeName());
            assertEquals(LogicalTypeAnnotation.intType(64, false), u.getLogicalTypeAnnotation(),
                    "the column is UINT_64");
        }
        List<Long> bits = new ArrayList<>();
        try (ParquetReader<Group> reader = new ParquetReader.Builder<Group>(
                new LocalInputFile(fixture()))
        {

            @Override
            protected ReadSupport<Group> getReadSupport()
            {
                return new GroupReadSupport();
            }
        }.build())
        {
            for (Group g = reader.read(); g != null; g = reader.read())
            {
                bits.add(g.getLong("u", 0));
            }
        }
        assertEquals(List.of(TWO_POW_53_PLUS_1, Long.MAX_VALUE, Long.MIN_VALUE, -1L), bits,
                "2^53+1, 2^63-1 and the raw bits of 2^63 and 2^64-1");
    }


    @Test
    void aPyarrowUint64IsLongAndAboveLongMaxIsMisError() throws IOException, URISyntaxException
    {
        URI uri = fixture().toUri();
        IDataTable table = new ParquetTableProvider().provide(uri,
                ParquetProviderSupplier.FI_PARQUET);
        assertEquals(4L, table.getRowCount());
        int col = table.getMetaData().getColumnIndex("u");
        DataTableColumnMeta column = table.getMetaData().getColumn(col);

        assertEquals(DataValueType.LONG, column.getType(), "UINT_64 is LONG (CX-D44)");
        assertEquals(TWO_POW_53_PLUS_1, table.getValue(0, col), "2^53+1 stays exact");
        assertEquals(Long.MAX_VALUE, table.getValue(1, col), "2^63-1 stays exact");
        assertSame(MissingValue.MIS_ERROR, table.getValue(2, col), "2^63 is MIS_ERROR");
        assertSame(MissingValue.MIS_ERROR, table.getValue(3, col), "2^64-1 is MIS_ERROR");

        assertEquals(2L, column.getMetaData("mis_error_count"), "both values above 2^63-1");
        assertEquals(
                List.of("2 values are not representable (MIS_ERROR): "
                        + "an unsigned integer above 2^63-1"),
                column.getMetaData("load_warnings"), "exactly one warning for the column");
    }


    /**
     * The footer-only read declares LONG as well and counts nothing: it reads no cell.
     */
    @Test
    void theFooterReadDeclaresLongAndCountsNothing() throws IOException, URISyntaxException
    {
        DataTableMeta meta = new ParquetTableProvider().provideMetaData(fixture().toUri(),
                ParquetProviderSupplier.FI_PARQUET);
        DataTableColumnMeta column = meta.getColumn(meta.getColumnIndex("u"));
        assertEquals(DataValueType.LONG, column.getType(), "UINT_64 is LONG (CX-D44)");
        assertNull(column.getMetaData("mis_error_count"), "no cell read, nothing counted");
        assertNull(column.getMetaData("load_warnings"), "no cell read, no warning");
    }


    /**
     * T2 review H1 (PLAN-bugfix-uint64-as-long): the narrower unsigned integers are LONG and read
     * as their unsigned value. pyarrow writes a numpy {@code uint8} / {@code uint16} /
     * {@code uint32} as a physical INT32 with an unsigned 8 / 16 / 32-bit logical type, and the
     * reader hands such a value back as a signed {@code Byte} / {@code Short} / {@code Integer}
     * holding the raw bits: 200 read -56 and 40000 read -25536, silently, until 8 and 16 bits were
     * un-sign-extended as 32 bits were. Every value fits a long, so nothing is counted.
     */
    @Test
    void pyarrowUint8Uint16AndUint32AreLongAndTheirUnsignedValue()
        throws IOException, URISyntaxException
    {
        Path file = fixture("uint_narrow.parquet");
        List<String> names = List.of("u8", "u16", "u32");
        try (ParquetFileReader reader = ParquetFileReader.open(new LocalInputFile(file)))
        {
            int[] bits =
            {
                    8, 16, 32
            };
            for (int i = 0; i < names.size(); i++)
            {
                PrimitiveType t = reader.getFooter().getFileMetaData().getSchema()
                        .getType(names.get(i)).asPrimitiveType();
                assertEquals(PrimitiveTypeName.INT32, t.getPrimitiveTypeName(), names.get(i));
                assertEquals(LogicalTypeAnnotation.intType(bits[i], false),
                        t.getLogicalTypeAnnotation(), "non-vacuity: " + names.get(i));
            }
        }
        IDataTable table = new ParquetTableProvider().provide(file.toUri(),
                ParquetProviderSupplier.FI_PARQUET);
        assertEquals(4L, table.getRowCount());
        List<List<Long>> expected = List.of(List.of(200L, 255L, 128L, 0L),
                List.of(40_000L, 65_535L, 32_768L, 1L),
                List.of(4_000_000_000L, 4_294_967_295L, 2_147_483_648L, 127L));
        for (int i = 0; i < names.size(); i++)
        {
            int col = table.getMetaData().getColumnIndex(names.get(i));
            DataTableColumnMeta column = table.getMetaData().getColumn(col);
            assertEquals(DataValueType.LONG, column.getType(), names.get(i));
            List<Object> got = new ArrayList<>();
            for (int r = 0; r < 4; r++)
            {
                got.add(table.getValue(r, col));
            }
            assertEquals(expected.get(i), got, names.get(i) + " reads its unsigned value");
            assertNull(column.getMetaData("mis_error_count"), names.get(i) + ": nothing counted");
            assertNull(column.getMetaData("load_warnings"), names.get(i) + ": no warning");
        }
    }


    /**
     * T2 review L1: more rows than one row slice (10 000), so each column's count is summed over
     * three slices, two {@code UINT_64} columns are counted apart, and the override keeps
     * {@code super}'s STRING length reconciliation beside the counts (the longest text sits in the
     * last slice).
     */
    @Test
    void theCountSpansRowSlicesPerColumnAndTheStringLengthIsKept() throws IOException
    {
        MessageType schema = Types.buildMessage().optional(PrimitiveTypeName.INT64)
                .as(LogicalTypeAnnotation.intType(64, false)).named("A")
                .optional(PrimitiveTypeName.INT64).as(LogicalTypeAnnotation.intType(64, false))
                .named("B").optional(PrimitiveTypeName.BINARY)
                .as(LogicalTypeAnnotation.stringType()).named("S").named("table");
        int rows = 25_001;
        long overA = 0;
        long overB = 0;
        Path file = tempDir.resolve("slices.parquet");
        try (ParquetWriter<Group> writer = ExampleParquetWriter.builder(new LocalOutputFile(file))
                .withType(schema).withConf(new Configuration()).build())
        {
            SimpleGroupFactory f = new SimpleGroupFactory(schema);
            for (int i = 0; i < rows; i++)
            {
                // A: every 7th row the raw bits of 2^63 + i; B: every 1000th row 2^64-1
                boolean a = i % 7 == 0;
                boolean b = i % 1000 == 999;
                overA += a ? 1 : 0;
                overB += b ? 1 : 0;
                writer.write(f.newGroup().append("A", a ? Long.MIN_VALUE + i : i)
                        .append("B", b ? -1L : Long.MAX_VALUE - i)
                        .append("S", i == 24_999 ? "x".repeat(49) : "s" + i % 10));
            }
        }

        IDataTable table = new ParquetTableProvider().provide(file.toUri(),
                ParquetProviderSupplier.FI_PARQUET);
        DataTableMeta meta = table.getMetaData();
        assertEquals(rows, table.getRowCount());
        assertEquals(DataValueType.LONG, meta.getColumn(0).getType());
        assertEquals(DataValueType.LONG, meta.getColumn(1).getType());
        assertSame(MissingValue.MIS_ERROR, table.getValue(0, 0));
        assertEquals(1L, table.getValue(1, 0));
        assertSame(MissingValue.MIS_ERROR, table.getValue(24_997, 0), "third slice");
        assertEquals(24_998L, table.getValue(24_998, 0), "third slice");
        assertSame(MissingValue.MIS_ERROR, table.getValue(999, 1));
        assertSame(MissingValue.MIS_ERROR, table.getValue(20_999, 1), "third slice");
        assertEquals(Long.MAX_VALUE - 20_000L, table.getValue(20_000, 1), "third slice");

        assertEquals(overA, meta.getColumn(0).getMetaData("mis_error_count"), "A over 3 slices");
        assertEquals(List.of(overA + WARNING), meta.getColumn(0).getMetaData("load_warnings"));
        assertEquals(overB, meta.getColumn(1).getMetaData("mis_error_count"), "B, counted apart");
        assertEquals(List.of(overB + WARNING), meta.getColumn(1).getMetaData("load_warnings"));
        assertNull(meta.getColumn(2).getMetaData("mis_error_count"));
        assertEquals(49, meta.getColumn(2).getLength(), "super's STRING length is kept");
        assertEquals("x".repeat(49), table.getValue(24_999, 2));
    }
}
