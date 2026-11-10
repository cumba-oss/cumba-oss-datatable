package net.cumba.datatable.provider.csv;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A missing value in a numeric CSV column is the normal missing {@link MissingValue#MIS}, never
 * {@link MissingValue#MIS_ERROR} (owner ruling CX-D48, 2026-11-10: <i>"a data value error gets an
 * error marker, a missing value … is not an error"</i>, extended the same day to every format). An
 * UNQUOTED {@code NA} exactly -- what R and pandas write for a missing number -- is {@code MIS} in
 * a numeric column, and in the type-guessing sample it is no evidence either way, where it used to
 * veto the column to character (O4).
 * <p>
 * Unchanged, and pinned here: a quoted {@code "NA"} is text (K7c, O4) -- it types a sampled column
 * character, and past the sample in a numeric column it is {@code MIS_ERROR}; {@code na},
 * {@code N/A} and {@code NULL} are not the token (O4); a quoted {@code "."} past the sample is
 * {@code MIS_ERROR} (K7c). A quoted blank stays as it was (O1): in the sample it is text evidence
 * (K7c), and past the sample in a column typed numeric it is a data defect, {@code MIS_ERROR}. A
 * character column keeps {@code NA} as its text.
 */
class CsvNumericMissingTest
{

    @TempDir
    Path tempDir;

    private CsvTableProvider provider;

    @BeforeEach
    void setUp()
    {
        provider = new CsvTableProvider();
    }


    private IDataTable load(String aContent) throws IOException
    {
        Path file = Files.createTempFile(tempDir, "cxd48", ".csv");
        Files.writeString(file, aContent, StandardCharsets.UTF_8);
        return provider.provide(file.toUri(), CsvProviderSupplier.FI_CSV);
    }


    /** An unquoted NA inside the sample is no evidence: the column stays numeric. */
    @Test
    void anUnquotedNaInTheSampleKeepsTheColumnNumeric() throws Exception
    {
        IDataTable table = load("S,N\na,1\nb,NA\nc,2.5\n");

        assertSame(DataValueType.DOUBLE, table.getMetaData().getColumn(1).getType());
        assertAll(() -> assertEquals(1.0, (double) table.getValue(0, 1), 0.0),
                () -> assertSame(MissingValue.MIS, table.getValue(1, 1), "NA"),
                () -> assertEquals(2.5, (double) table.getValue(2, 1), 0.0));
    }


    /** A column of nothing but NA and blanks has no evidence: the STRING default keeps its text. */
    @Test
    void aColumnOfOnlyNaIsTheCharacterDefault() throws Exception
    {
        IDataTable table = load("S,N\na,NA\nb,\nc,NA\n");

        assertSame(DataValueType.STRING, table.getMetaData().getColumn(1).getType());
        assertEquals("NA", table.getValue(0, 1));
    }


    /** Past the sample, in a column the sample typed numeric. */
    @Test
    void anUnquotedNaPastTheSampleIsMissingAndTheRestUnchanged() throws Exception
    {
        provider.setGuessingRowCount(2);
        IDataTable table = load("S,N\n" //
                + "a,1\n" //
                + "b,2\n" //
                + "c,NA\n" // 2: unquoted NA
                + "d,\"\"\n" // 3: quoted empty: a data defect (O1)
                + "e,\"  \"\n" // 4: quoted spaces: a data defect (O1)
                + "f,\"NA\"\n" // 5: quoted NA is text
                + "g,na\n" // 6: not the token
                + "h,N/A\n" // 7: not the token
                + "k,NULL\n" // 8: not the token
                + "i,\".\"\n" // 9: quoted sentinel is text (K7c)
                + "j,3\n"); // 10

        assertSame(DataValueType.DOUBLE, table.getMetaData().getColumn(1).getType());
        assertAll(() -> assertSame(MissingValue.MIS, table.getValue(2, 1), "unquoted NA"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(3, 1), "quoted \"\""),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(4, 1), "quoted spaces"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(5, 1), "quoted NA"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(6, 1), "na"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(7, 1), "N/A"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(8, 1), "NULL"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(9, 1), "quoted '.'"),
                () -> assertEquals(3.0, (double) table.getValue(10, 1), 0.0));
    }


    /** A quoted NA in the sample is text evidence (K7c): the column is character. */
    @Test
    void aQuotedNaInTheSampleTypesTheColumnCharacter() throws Exception
    {
        IDataTable table = load("S,N\na,1\nb,\"NA\"\n");

        assertSame(DataValueType.STRING, table.getMetaData().getColumn(1).getType());
        assertEquals("NA", table.getValue(1, 1));
        assertEquals("1", table.getValue(0, 1));
    }


    /** In a character column NA is just its text, quoted or not. */
    @Test
    void aCharacterColumnKeepsNaAsText() throws Exception
    {
        IDataTable table = load("S\nabc\nNA\n\"NA\"\n");

        assertSame(DataValueType.STRING, table.getMetaData().getColumn(0).getType());
        assertEquals("NA", table.getValue(1, 0));
        assertEquals("NA", table.getValue(2, 0));
    }


    /** O1: a quoted blank inside the sample is text evidence (K7c), so the column is character. */
    @Test
    void aQuotedBlankInTheSampleStillTypesTheColumnCharacter() throws Exception
    {
        IDataTable table = load("S,N\na,1\nb,\"\"\n");

        assertSame(DataValueType.STRING, table.getMetaData().getColumn(1).getType());
    }
}
