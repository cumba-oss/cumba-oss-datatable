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
import org.apache.parquet.example.data.Group;
import org.apache.parquet.hadoop.ParquetFileReader;
import org.apache.parquet.hadoop.ParquetReader;
import org.apache.parquet.hadoop.api.ReadSupport;
import org.apache.parquet.hadoop.example.GroupReadSupport;
import org.apache.parquet.io.LocalInputFile;
import org.apache.parquet.schema.LogicalTypeAnnotation;
import org.apache.parquet.schema.PrimitiveType;
import org.junit.jupiter.api.Test;

/**
 * ⭐ Owner ruling CX-D44, 2026-11-09 (PLAN-bugfix-uint64-as-long, option 1: <i>"Agree to option
 * 1"</i>): a pandas {@code uint64} column and a Parquet {@code UINT_64} column are LONG. A value up
 * to {@code 2^63-1} stays exact; a value above it is {@code MIS_ERROR}, counted once per column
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

    private static Path fixture() throws URISyntaxException
    {
        URL url = ParquetPyarrowUint64Test.class.getResource("/pyfixtures/uint64.parquet");
        assertNotNull(url, "the committed pyarrow fixture must be on the test classpath");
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
}
