package net.cumba.datatable.provider.parquet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.testkit.NonFiniteReadContract;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.hadoop.ParquetReader;
import org.apache.parquet.hadoop.api.ReadSupport;
import org.apache.parquet.hadoop.example.GroupReadSupport;
import org.apache.parquet.io.LocalInputFile;
import org.junit.jupiter.api.Test;

/**
 * ⭐ Owner rulings IF-D4 / IF-D6, 2026-11-15 (PLAN-feature-infinity-missing-values): <i>"If we find
 * them in a supporting format data set they get handled like normal and mapped accordingly"</i>
 * &mdash; a Parquet {@code DOUBLE} / {@code FLOAT} NaN reads {@link MissingValue#NAN} and its
 * infinities read {@link MissingValue#POS_INF} / {@link MissingValue#NEG_INF}. They read
 * {@code MIS} (ruling E5) and {@code MIS_ERROR} (ruling B2-Q1) until then.
 *
 * <p>
 * The fixture, {@code src/test/resources/pyfixtures/non_finite.parquet}, was written <b>once</b> by
 * pyarrow 24.0.0 and is committed with its generator, {@code generate-fixtures.py}, and with
 * {@code non_finite.oracle.tsv}: what <b>pyarrow</b> reads back from the file, cell by cell
 * ({@code is_nan}, {@code is_inf}, {@code is_valid}). The table is compared with that oracle
 * through the testkit's {@link NonFiniteReadContract}; no test runs Python.
 * </p>
 *
 * <p>
 * ⚠ <b>Why an oracle, and the sensitivity.</b> A reader that forgets the mapping stores a bare NaN,
 * which the double buffer turns into {@code MIS}, and an infinity, which stays a number: the loaded
 * table shows no trace, so only the positions an external tool reports can catch it. Reverting the
 * provider's arm to {@code addElement(dbl)} reds rows 1, 2 and 3 of both columns (measured:
 * {@code MIS} for the NaN, a {@code Double} for each infinity).
 * </p>
 */
class ParquetPyarrowNonFiniteTest
{

    private static URL resource(String aName)
    {
        URL url = ParquetPyarrowNonFiniteTest.class.getResource("/pyfixtures/" + aName);
        assertNotNull(url, "the committed pyarrow fixture " + aName + " must be on the classpath");
        return url;
    }


    private static Path fixture() throws URISyntaxException
    {
        return Path.of(resource("non_finite.parquet").toURI());
    }


    /**
     * Non-vacuity: the file really holds the IEEE bits, read with parquet-java's example reader
     * rather than through the provider under test.
     */
    @Test
    void theFixtureHoldsANaNAndBothInfinitiesInEachColumn() throws IOException, URISyntaxException
    {
        List<Group> rows = new ArrayList<>();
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
                rows.add(g);
            }
        }
        assertEquals(5, rows.size(), "five rows");
        assertEquals(1.5, rows.get(0).getDouble("DBL", 0));
        assertEquals(1.5f, rows.get(0).getFloat("FLT", 0));
        assertEquals(0x7FF8_0000_0000_0000L,
                Double.doubleToRawLongBits(rows.get(1).getDouble("DBL", 0)), "DBL row 1: NaN");
        assertEquals(0x7FF0_0000_0000_0000L,
                Double.doubleToRawLongBits(rows.get(2).getDouble("DBL", 0)), "DBL row 2: +Inf");
        assertEquals(0xFFF0_0000_0000_0000L,
                Double.doubleToRawLongBits(rows.get(3).getDouble("DBL", 0)), "DBL row 3: -Inf");
        assertEquals(0x7FC0_0000, Float.floatToRawIntBits(rows.get(1).getFloat("FLT", 0)),
                "FLT row 1: NaN");
        assertEquals(0x7F80_0000, Float.floatToRawIntBits(rows.get(2).getFloat("FLT", 0)),
                "FLT row 2: +Inf");
        assertEquals(0xFF80_0000, Float.floatToRawIntBits(rows.get(3).getFloat("FLT", 0)),
                "FLT row 3: -Inf");
        assertEquals(0, rows.get(4).getFieldRepetitionCount("DBL"), "DBL row 4 is a null");
        assertEquals(0, rows.get(4).getFieldRepetitionCount("FLT"), "FLT row 4 is a null");
    }


    @Test
    void everyCellReadsAsPyarrowSaysTheFileHolds() throws IOException, URISyntaxException
    {
        IDataTable table = new ParquetTableProvider().provide(fixture().toUri(),
                ParquetProviderSupplier.FI_PARQUET);
        assertEquals(5L, table.getRowCount());
        for (String name : List.of("DBL", "FLT"))
        {
            int col = table.getMetaData().getColumnIndex(name);
            assertTrue(col >= 0, name + " must exist");
            assertEquals(DataValueType.DOUBLE, table.getMetaData().getColumn(col).getType(),
                    name + ": FLOAT and DOUBLE both map to DOUBLE");
        }
        List<NonFiniteReadContract.Cell> oracle;
        try (InputStream in = resource("non_finite.oracle.tsv").openStream())
        {
            oracle = NonFiniteReadContract.load(in);
        }
        assertEquals(10, oracle.size(), "the oracle names every cell of both columns");
        // A Parquet null is MIS by its own, older ruling (the format has one kind of null).
        assertEquals(List.of(), NonFiniteReadContract.compare(table, oracle, MissingValue.MIS));
    }
}
