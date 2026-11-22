package net.cumba.datatable.provider.csv;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
 * The NaN / infinity tokens of a numeric CSV column (owner rulings IF-D4 / IF-D6, 2026-11-15,
 * PLAN-feature-infinity-missing-values IF-C6): an <b>unquoted</b> {@code NaN}, {@code Inf},
 * {@code -Inf}, {@code Infinity} ... in any case &mdash; as R ({@code Inf}, {@code NaN}) and pandas
 * ({@code inf}, {@code nan}) write them &mdash; is {@link MissingValue#NAN},
 * {@link MissingValue#POS_INF} or {@link MissingValue#NEG_INF}, and in the type-guessing sample it
 * is evidence of a number (owner, 2026-11-22: <i>"yes agreed as recommended"</i>, IF-C6 amended),
 * so a column of nothing but tokens and blanks types DOUBLE. A <b>quoted</b> token is text (owner,
 * 2026-11-17: <i>"quoted means text"</i>): it types its column STRING inside the sample and is
 * {@code MIS_ERROR} past it. A literal that merely overflows ({@code 1e400}) stays
 * {@code MIS_ERROR} (owner ruling IF-Q3, 2026-11-16).
 *
 * <p>
 * Until this plan {@code Inf} / {@code inf} in the sample typed the whole column STRING (they are
 * no number to {@code Double.parseDouble}), so an exported numeric column holding one reopened as
 * text; past the sample {@code NaN} was {@code MIS}, every infinity spelling {@code MIS_ERROR}.
 * From 2026-11-19 to 2026-11-22 a token was no evidence either way, as {@code NA} is, so a column
 * of only tokens - what the CSV exporter writes for an all-NaN numeric column - reopened as text.
 * </p>
 */
class CsvNonFiniteTokenTest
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
        Path file = Files.createTempFile(tempDir, "nonfinite", ".csv");
        Files.writeString(file, aContent, StandardCharsets.UTF_8);
        return provider.provide(file.toUri(), CsvProviderSupplier.FI_CSV);
    }


    /** IF-R9: the tokens sit INSIDE the sample, beside numbers: the column types DOUBLE. */
    @Test
    void tokensInTheSampleReadAsTheirKinds() throws Exception
    {
        IDataTable table = load("S,N\n" //
                + "a,1.5\n" //
                + "b,NaN\n" //
                + "c,nan\n" //
                + "d,Inf\n" //
                + "e,-inf\n" //
                + "f,+Infinity\n" //
                + "g,-Infinity\n" //
                + "h,+Inf\n" //
                + "i,INFINITY\n" //
                + "j,2\n");

        assertSame(DataValueType.DOUBLE, table.getMetaData().getColumn(1).getType(),
                "a token is no evidence of text");
        assertAll(() -> assertEquals(1.5, (double) table.getValue(0, 1), 0.0),
                () -> assertSame(MissingValue.NAN, table.getValue(1, 1), "NaN"),
                () -> assertSame(MissingValue.NAN, table.getValue(2, 1), "nan"),
                () -> assertSame(MissingValue.POS_INF, table.getValue(3, 1), "Inf"),
                () -> assertSame(MissingValue.NEG_INF, table.getValue(4, 1), "-inf"),
                () -> assertSame(MissingValue.POS_INF, table.getValue(5, 1), "+Infinity"),
                () -> assertSame(MissingValue.NEG_INF, table.getValue(6, 1), "-Infinity"),
                () -> assertSame(MissingValue.POS_INF, table.getValue(7, 1), "+Inf"),
                () -> assertSame(MissingValue.POS_INF, table.getValue(8, 1), "INFINITY"),
                () -> assertEquals(2.0, (double) table.getValue(9, 1), 0.0));
    }


    /**
     * A token is numeric evidence (owner, 2026-11-22): a column of nothing but tokens, blanks and
     * the other missing values types DOUBLE, every token its kind. It was the STRING default, the
     * tokens present text.
     */
    @Test
    void aColumnOfOnlyTokensTypesDoubleWithTheKinds() throws Exception
    {
        IDataTable table = load("S,N,M\n" //
                + "a,Inf,NaN\n" //
                + "b,NaN,NA\n" //
                + "c,,.\n" //
                + "d,-infinity,nan\n" //
                + "e,+Inf,\n");

        assertSame(DataValueType.DOUBLE, table.getMetaData().getColumn(1).getType(),
                "tokens and a blank");
        assertSame(DataValueType.DOUBLE, table.getMetaData().getColumn(2).getType(),
                "tokens beside NA, a blank and a dot");
        assertAll(() -> assertSame(MissingValue.POS_INF, table.getValue(0, 1), "Inf"),
                () -> assertSame(MissingValue.NAN, table.getValue(1, 1), "NaN"),
                () -> assertSame(MissingValue.MIS, table.getValue(2, 1), "blank"),
                () -> assertSame(MissingValue.NEG_INF, table.getValue(3, 1), "-infinity"),
                () -> assertSame(MissingValue.POS_INF, table.getValue(4, 1), "+Inf"),
                () -> assertSame(MissingValue.NAN, table.getValue(0, 2), "NaN"),
                () -> assertSame(MissingValue.MIS, table.getValue(1, 2), "NA"),
                () -> assertSame(MissingValue.MIS, table.getValue(2, 2), "."),
                () -> assertSame(MissingValue.NAN, table.getValue(3, 2), "nan"));
    }


    /** <i>Pin</i>: a column of only NA, blanks and dots, no token, keeps the STRING default. */
    @Test
    void aColumnWithoutATokenOrNumberKeepsTheCharacterDefault() throws Exception
    {
        IDataTable table = load("S,N\na,NA\nb,\nc,.\n");

        assertSame(DataValueType.STRING, table.getMetaData().getColumn(1).getType());
    }


    /** K7c: a column of only QUOTED tokens is text - the quote, not the token, decides. */
    @Test
    void aColumnOfOnlyQuotedTokensIsText() throws Exception
    {
        IDataTable table = load("S,N\na,\"Inf\"\nb,\"NaN\"\n");

        assertSame(DataValueType.STRING, table.getMetaData().getColumn(1).getType());
        assertEquals("Inf", table.getValue(0, 1));
        assertEquals("NaN", table.getValue(1, 1));
    }


    /** <i>Pin</i>: in a character column the same texts are text. */
    @Test
    void aCharacterColumnKeepsATokenAsText() throws Exception
    {
        provider.setGuessingRowCount(2);
        IDataTable table = load("N,S\n1,a\n2,b\n3,Inf\n4,NaN\n5,-Infinity\n");

        assertSame(DataValueType.STRING, table.getMetaData().getColumn(1).getType());
        assertEquals("Inf", table.getValue(2, 1));
        assertEquals("NaN", table.getValue(3, 1));
        assertEquals("-Infinity", table.getValue(4, 1));
    }


    /** K7c: a quoted token in the sample is evidence of text, as any quoted value is. */
    @Test
    void aQuotedTokenInTheSampleTypesTheColumnCharacter() throws Exception
    {
        IDataTable table = load("S,N\na,1\nb,\"NaN\"\nc,2\n");

        assertSame(DataValueType.STRING, table.getMetaData().getColumn(1).getType());
        assertEquals("NaN", table.getValue(1, 1));
    }


    /**
     * Every shape of a token cell past the sample, in a column the sample typed DOUBLE.
     *
     * <p>
     * <i>Pin</i> (rows 19&ndash;21; coordinator decision O9, 2026-11-19, by precedent): the
     * accepted spellings are the ruled list &mdash; the seven tokens in any case, and the signed
     * NaN only as {@code Double.parseDouble} reads it ({@code +NaN}, {@code -NaN}). A signed NaN in
     * another case ({@code -nan}, which C's {@code printf} writes for a negative NaN) is text that
     * is no number, so {@code MIS_ERROR}; widening a ruled token set is no reading defect.
     * </p>
     */
    @Test
    void pastTheSampleAnUnquotedTokenIsItsKindAndAQuotedOneAnError() throws Exception
    {
        provider.setGuessingRowCount(2);
        IDataTable table = load("S,N\n" //
                + "a,1\n" //
                + "b,2\n" //
                + "c,NaN\n" // 2
                + "d,inf\n" // 3
                + "e,-Inf\n" // 4
                + "f,  Infinity  \n" // 5: unquoted white space is trimmed by the parser
                + "g,+NaN\n" // 6: a signed NaN is the number parse's, and the NaN kind
                + "h,-NaN\n" // 7
                + "i,1e400\n" // 8: an overflow is no source infinity (IF-Q3, pin)
                + "j,-1e400\n" // 9
                + "k,\"Inf\"\n" // 10: quoted means text (pin: was MIS_ERROR already)
                + "l,\"Infinity\"\n" // 11: (pin)
                + "m,\"NaN\"\n" // 12: NEW - was MIS (BNM E5 through the number parse)
                + "n,\" -Inf \"\n" // 13: the quote does not touch the token
                + "\"o, quoted\",NaN\n" // 14: quotes elsewhere in the record, the token unquoted
                + "\"p\",\"nan\"\n" // 15: both quoted
                + "q,Info\n" // 16: a near-token is text that does not parse
                + "r,\"7\"\n" // 17: a quoted number is parsed, as it always was
                + "s,4.5\n" // 18
                + "t,-nan\n" // 19: a signed NaN in another case is no accepted spelling (pin)
                + "u,+NAN\n" // 20: (pin)
                + "v,+nan\n"); // 21: (pin)

        assertSame(DataValueType.DOUBLE, table.getMetaData().getColumn(1).getType());
        assertAll(() -> assertSame(MissingValue.NAN, table.getValue(2, 1), "NaN"),
                () -> assertSame(MissingValue.POS_INF, table.getValue(3, 1), "inf"),
                () -> assertSame(MissingValue.NEG_INF, table.getValue(4, 1), "-Inf"),
                () -> assertSame(MissingValue.POS_INF, table.getValue(5, 1), "padded Infinity"),
                () -> assertSame(MissingValue.NAN, table.getValue(6, 1), "+NaN"),
                () -> assertSame(MissingValue.NAN, table.getValue(7, 1), "-NaN"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(8, 1), "1e400"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(9, 1), "-1e400"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(10, 1), "quoted Inf"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(11, 1), "quoted Infinity"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(12, 1), "quoted NaN"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(13, 1),
                        "quoted, padded -Inf"),
                () -> assertSame(MissingValue.NAN, table.getValue(14, 1),
                        "an unquoted token stays a kind beside a quoted cell"),
                () -> assertEquals("o, quoted", table.getValue(14, 0)),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(15, 1), "quoted nan"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(16, 1), "Info"),
                () -> assertEquals(7.0, (double) table.getValue(17, 1), 0.0),
                () -> assertEquals(4.5, (double) table.getValue(18, 1), 0.0),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(19, 1), "-nan"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(20, 1), "+NAN"),
                () -> assertSame(MissingValue.MIS_ERROR, table.getValue(21, 1), "+nan"));
    }


    /** The record-level rules the provider reads: {@link CsvRecord}'s token answers. */
    @Test
    void theRecordAnswersTheTokenOnlyWhenUnquoted()
    {
        String[] values =
        {
                "NaN", "NaN", "-inf", "Info", "1.5", ""
        };
        boolean[] quoted =
        {
                false, true, false, false, false, false
        };
        CsvRecord rec = new CsvRecord(values, quoted);

        assertSame(MissingValue.NAN, rec.getUnquotedNumberToken(0));
        assertNull(rec.getUnquotedNumberToken(1), "a quoted token is text");
        assertSame(MissingValue.NEG_INF, rec.getUnquotedNumberToken(2));
        assertNull(rec.getUnquotedNumberToken(3));
        assertNull(rec.getUnquotedNumberToken(4));
        assertNull(rec.getUnquotedNumberToken(5), "an empty value is no token");

        assertTrue(rec.isDoubleOrMissing(0), "an unquoted token fits a numeric column");
        assertFalse(rec.isDoubleOrMissing(1), "a quoted token is evidence of text");
        assertTrue(rec.isDoubleOrMissing(2), "-inf is no number to parseDouble, but a token");
        assertFalse(rec.isDoubleOrMissing(3));

        assertTrue(CsvRecord.isNumberToken("Infinity"));
        assertTrue(CsvRecord.isNumberToken(" nan "));
        assertFalse(CsvRecord.isNumberToken("+NaN"), "a signed NaN is no token");
        assertFalse(CsvRecord.isNumberToken("1e400"));
        assertFalse(CsvRecord.isNumberToken(""));
        assertFalse(CsvRecord.isNumberToken(null));
    }
}
