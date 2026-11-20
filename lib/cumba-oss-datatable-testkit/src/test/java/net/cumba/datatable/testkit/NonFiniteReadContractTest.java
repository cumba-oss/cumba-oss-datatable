package net.cumba.datatable.testkit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.testkit.NonFiniteReadContract.Cell;
import net.cumba.datatable.testkit.NonFiniteReadContract.Kind;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * {@link NonFiniteReadContract} must say no: each test hands it a table as a reader with one
 * specific mistake would have loaded it and asserts the difference it reports. The mistakes are the
 * real ones &mdash; a double column stores a bare NaN as {@code MIS} and keeps a real infinity as a
 * number, which is what a reader that forgot its mapping leaves behind ({@link MockTable}
 * normalises a double exactly as a production buffer does).
 */
class NonFiniteReadContractTest
{

    private static final String ORACLE = """
            # what the writing tool reads back
            column\trow\tkind\tvalue
            X\t0\tnumber\t1.5
            X\t1\tnan\t-
            X\t2\tinf\t-
            X\t3\t-inf\t-
            X\t4\tmissing\t-
            """;

    private static List<Cell> oracle(String aText) throws IOException
    {
        return NonFiniteReadContract
                .load(new ByteArrayInputStream(aText.getBytes(StandardCharsets.UTF_8)));
    }


    private static IDataTable table(Double... aCells)
    {
        return MockTable.of().colDouble("X", aCells).build();
    }


    private static List<String> compare(Double... aCells) throws IOException
    {
        return NonFiniteReadContract.compare(table(aCells), oracle(ORACLE), MissingValue.MIS);
    }


    @Test
    void loadReadsEveryCellAndSkipsCommentsAndBlankLines() throws IOException
    {
        assertEquals(List.of(new Cell("X", 0, Kind.NUMBER, 1.5), new Cell("X", 1, Kind.NAN, 0),
                new Cell("X", 2, Kind.POS_INF, 0), new Cell("X", 3, Kind.NEG_INF, 0),
                new Cell("X", 4, Kind.MISSING, 0)), oracle("\n" + ORACLE));
    }


    @Test
    void loadRefusesAMalformedOracle()
    {
        assertEquals("the oracle holds no header line 'column\trow\tkind\tvalue'",
                assertThrows(IOException.class, () -> oracle("# nothing\n")).getMessage());
        assertEquals(
                "line 1: expected the header 'column\trow\tkind\tvalue' but found 'X\t0\tnan\t-'",
                assertThrows(IOException.class, () -> oracle("X\t0\tnan\t-\n")).getMessage());
        String header = NonFiniteReadContract.HEADER + "\n";
        assertEquals("line 2: expected 4 fields: 'X\t0\tnan'",
                assertThrows(IOException.class, () -> oracle(header + "X\t0\tnan\n")).getMessage());
        assertEquals("line 2: unknown oracle kind 'NaN'",
                assertThrows(IOException.class, () -> oracle(header + "X\t0\tNaN\t-\n"))
                        .getMessage());
        assertEquals("line 2: a number cell must be finite: 'X\t0\tnumber\tInfinity'",
                assertThrows(IOException.class, () -> oracle(header + "X\t0\tnumber\tInfinity\n"))
                        .getMessage());
        assertTrue(
                assertThrows(IOException.class, () -> oracle(header + "X\tzero\tnan\t-\n"))
                        .getMessage().startsWith("line 2: "),
                "a row that is no number names its line");
    }


    @Test
    void aTableThatHoldsEveryKindWhereTheOracleSaysMatches() throws IOException
    {
        assertEquals(List.of(), compare(1.5, MissingValue.NAN.asDouble(),
                MissingValue.POS_INF.asDouble(), MissingValue.NEG_INF.asDouble(), null));
    }


    @Test
    void theFormatsOwnMissingIsTheKindTheCallerNames() throws IOException
    {
        IDataTable table = table(1.5, MissingValue.NAN.asDouble(), MissingValue.POS_INF.asDouble(),
                MissingValue.NEG_INF.asDouble(), MissingValue.NA.asDouble());
        assertEquals(List.of(),
                NonFiniteReadContract.compare(table, oracle(ORACLE), MissingValue.NA));
        assertEquals(List.of(
                "X row 4: the source holds 'missing', expected MIS but read the missing NA",
                "X row 4: the source holds 'missing', expected MIS but the data value is NA"),
                NonFiniteReadContract.compare(table, oracle(ORACLE), MissingValue.MIS));
    }


    /** The defect the contract exists for: the NaN arm is missing, the buffer made it MIS. */
    @Test
    void aBareNaNStoredUnMappedIsADifference() throws IOException
    {
        assertEquals(
                List.of("X row 1: the source holds 'nan', expected NAN but read the missing MIS",
                        "X row 1: the source holds 'nan', expected NAN but the data value is MIS"),
                compare(1.5, Double.NaN, MissingValue.POS_INF.asDouble(),
                        MissingValue.NEG_INF.asDouble(), null));
    }


    /** The infinity arm is missing: the infinity stayed a number. */
    @Test
    void aRealInfinityStoredUnMappedIsADifference() throws IOException
    {
        assertEquals(List.of(
                "X row 2: the source holds 'inf', expected POS_INF but read Double Infinity",
                "X row 2: the source holds 'inf', expected POS_INF but the data value is"
                        + " no missing value",
                "X row 3: the source holds '-inf', expected NEG_INF but read Double -Infinity",
                "X row 3: the source holds '-inf', expected NEG_INF but the data value is"
                        + " no missing value"),
                compare(1.5, MissingValue.NAN.asDouble(), Double.POSITIVE_INFINITY,
                        Double.NEGATIVE_INFINITY, null));
    }


    @Test
    void aSwappedSignAndTheOldErrorAreDifferences() throws IOException
    {
        assertEquals(List.of(
                "X row 2: the source holds 'inf', expected POS_INF but read the missing NEG_INF",
                "X row 2: the source holds 'inf', expected POS_INF but the data value is NEG_INF",
                "X row 3: the source holds '-inf', expected NEG_INF but read the missing"
                        + " MIS_ERROR",
                "X row 3: the source holds '-inf', expected NEG_INF but the data value is"
                        + " MIS_ERROR"),
                compare(1.5, MissingValue.NAN.asDouble(), MissingValue.NEG_INF.asDouble(),
                        MissingValue.MIS_ERROR.asDouble(), null));
    }


    @Test
    void aWrongNumberAndAMissingWhereANumberBelongsAreDifferences() throws IOException
    {
        assertEquals(List.of("X row 0: expected the number 1.5 but read Double 2.5"),
                compare(2.5, MissingValue.NAN.asDouble(), MissingValue.POS_INF.asDouble(),
                        MissingValue.NEG_INF.asDouble(), null));
        assertEquals(
                List.of("X row 0: expected the number 1.5 but read the missing NAN",
                        "X row 0: expected a number but the data value is the missing NAN"),
                compare(MissingValue.NAN.asDouble(), MissingValue.NAN.asDouble(),
                        MissingValue.POS_INF.asDouble(), MissingValue.NEG_INF.asDouble(), null));
    }


    /** An oracle that names no NaN or no infinity would let any reader pass. */
    @Test
    void anOracleWithoutEveryNonFiniteKindIsRefusedAsVacuous() throws IOException
    {
        String header = NonFiniteReadContract.HEADER + "\n";
        assertEquals(
                List.of("the oracle names no 'nan' cell: the comparison would be vacuous",
                        "the oracle names no 'inf' cell: the comparison would be vacuous",
                        "the oracle names no '-inf' cell: the comparison would be vacuous"),
                NonFiniteReadContract.compare(table(1.5), oracle(header + "X\t0\tnumber\t1.5\n"),
                        MissingValue.MIS));
    }


    @Test
    void aRowTheOracleDoesNotNameOrNamesTwiceIsADifference() throws IOException
    {
        // six rows in the table, five in the oracle
        assertEquals(List.of("X row 5: not named by the oracle"),
                compare(1.5, MissingValue.NAN.asDouble(), MissingValue.POS_INF.asDouble(),
                        MissingValue.NEG_INF.asDouble(), null, 7.0));
        assertEquals(List.of("X row 4: named twice by the oracle"),
                NonFiniteReadContract.compare(
                        table(1.5, MissingValue.NAN.asDouble(), MissingValue.POS_INF.asDouble(),
                                MissingValue.NEG_INF.asDouble(), null),
                        oracle(ORACLE + "X\t4\tmissing\t-\n"), MissingValue.MIS));
    }


    @Test
    void anUnknownColumnAndARowBeyondTheTableAreDifferences() throws IOException
    {
        assertEquals(
                List.of("Y row 0: the table has no such column", "X row 9: the table has 5 rows"),
                NonFiniteReadContract.compare(
                        table(1.5, MissingValue.NAN.asDouble(), MissingValue.POS_INF.asDouble(),
                                MissingValue.NEG_INF.asDouble(), null),
                        oracle(ORACLE + "Y\t0\tnan\t-\nX\t9\tnan\t-\n"), MissingValue.MIS));
    }
}
