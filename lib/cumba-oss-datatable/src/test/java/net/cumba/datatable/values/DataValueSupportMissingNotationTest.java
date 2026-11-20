package net.cumba.datatable.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * PLAN-databrowser-ui-test-campaign wave C (the upstream note of U18-CWcore2): text that should
 * become a number, a boolean or a missing value is read as a missing value by its NOTATION - the
 * display string a person types and a cell shows - and that for EVERY missing value: {@code .},
 * {@code ._}, {@code .A} &hellip; {@code .Z}, {@code NA}, {@code NaN}, {@code -Inf}, {@code Inf},
 * {@code None}, {@code pd.NA}, {@code pd.NaT}, {@code <UKN>}, {@code <ERR>} (owner ruling #11,
 * 2026-11-15; it reverses the coordinator's U18-R10, which read only the SAS forms and {@code NA}),
 * and for the aliases {@code np.nan}, {@code Infinity}, {@code +Infinity}, {@code +Inf} and
 * {@code -Infinity} (PLAN-feature-infinity-missing-values, IF-D2 / IF-C2). The parse used to read a
 * missing value by its enum NAME only ({@code Enum.valueOf}), so {@code "."} on a numeric column
 * stayed the text {@code "."}, which equals no cell. The enum name is still read, a retired name as
 * the constant it was merged into, and on a text column a notation stays text.
 */
class DataValueSupportMissingNotationTest
{

    /** The types whose parse can fail over to the missing-value rescue. */
    private static final List<DataValueType> NON_TEXT_TYPES = List.of(DataValueType.LONG,
            DataValueType.DOUBLE, DataValueType.BOOLEAN, DataValueType.MISSING);

    /**
     * Owner ruling #11: every missing value's display string is read as that missing value, on
     * every non-text type and by the MISSING arm itself - the count pins that no constant is left
     * out.
     */
    @Test
    void everyNotationParsesAsItsMissingValueOnEveryNonTextType()
    {
        int notations = 0;
        for (MissingValue mv : MissingValue.values())
        {
            notations++;
            for (DataValueType type : NON_TEXT_TYPES)
            {
                String where = '"' + mv.getDisplayString() + "\" as " + type;
                IDataValue v = DataValueSupport.getAsDataValue(mv.getDisplayString(), type);
                assertInstanceOf(DataValueMissing.class, v, where);
                assertSame(mv, v.getValue(), where);
            }
            DataValueMissing direct = DataValueSupport.getAsDataValueMissing(mv.getDisplayString());
            assertNotNull(direct, mv.getDisplayString());
            assertSame(mv, direct.getValue(), mv.getDisplayString());
        }
        assertEquals(4 + 2 + 26 + 3 + 2, notations,
                "NA NaN -Inf Inf, . ._, .A to .Z, None pd.NA pd.NaT, <UKN> <ERR>");
    }


    /**
     * Owner ruling #11, the notations no SAS form spells: {@code NaN} is the NaN kind - on a DOUBLE
     * column too, where the number parse would read it as a bare NaN (which is {@code MIS}), and on
     * a BOOLEAN one, where it would read as {@code true}; numpy's {@code np.nan} is the same kind
     * (IF-D3); the Python, pandas and general kinds are theirs.
     */
    @Test
    void theNonSasNotationsAreTheirOwnKind()
    {
        assertSame(MissingValue.NAN,
                DataValueSupport.getAsDataValue("NaN", DataValueType.DOUBLE).getValue());
        assertSame(MissingValue.NAN,
                DataValueSupport.getAsDataValue("NaN", DataValueType.BOOLEAN).getValue());
        assertSame(MissingValue.NAN,
                DataValueSupport.getAsDataValue("NaN", DataValueType.LONG).getValue());
        assertSame(MissingValue.NAN,
                DataValueSupport.getAsDataValue("np.nan", DataValueType.DOUBLE).getValue());
        assertSame(MissingValue.PD_NA,
                DataValueSupport.getAsDataValue("pd.NA", DataValueType.LONG).getValue());
        assertSame(MissingValue.PD_NAT,
                DataValueSupport.getAsDataValue("pd.NaT", DataValueType.DOUBLE).getValue());
        assertSame(MissingValue.None,
                DataValueSupport.getAsDataValue("None", DataValueType.DOUBLE).getValue());
        assertSame(MissingValue.MIS_UNKNOWN,
                DataValueSupport.getAsDataValue("<UKN>", DataValueType.LONG).getValue());
        assertSame(MissingValue.MIS_ERROR,
                DataValueSupport.getAsDataValue("<ERR>", DataValueType.BOOLEAN).getValue());
    }


    /**
     * IF-D1 / IF-D5 with the notations of IF-C2: {@code Inf} and {@code -Inf}, and the aliases
     * {@code Infinity}, {@code +Infinity}, {@code +Inf}, {@code -Infinity} and {@code np.nan}, are
     * the missing kind on every non-text type and by the MISSING arm &mdash; on a DOUBLE column
     * too, where the number parse would read {@code Infinity} as an infinite number, and on a
     * BOOLEAN one, where it would read as {@code true}. The count pins that every row ran on every
     * type.
     */
    @Test
    void theInfinityNotationsAndTheAliasesAreTheirKindOnEveryNonTextType()
    {
        record Row(String text, MissingValue kind)
        {
        }
        List<Row> rows = List.of(new Row("Inf", MissingValue.POS_INF),
                new Row("+Inf", MissingValue.POS_INF), new Row("Infinity", MissingValue.POS_INF),
                new Row("+Infinity", MissingValue.POS_INF), new Row("-Inf", MissingValue.NEG_INF),
                new Row("-Infinity", MissingValue.NEG_INF), new Row("np.nan", MissingValue.NAN));
        int checked = 0;
        for (Row row : rows)
        {
            for (DataValueType type : NON_TEXT_TYPES)
            {
                String where = '"' + row.text() + "\" as " + type;
                IDataValue v = DataValueSupport.getAsDataValue(row.text(), type);
                assertInstanceOf(DataValueMissing.class, v, where);
                assertSame(row.kind(), v.getValue(), where);
                checked++;
            }
            DataValueMissing direct = DataValueSupport.getAsDataValueMissing(row.text());
            assertNotNull(direct, row.text());
            assertSame(row.kind(), direct.getValue(), row.text());
        }
        assertEquals(7 * 4, checked);
    }


    /**
     * The infinity kinds' other spellings are no notation at all &mdash; the notation is exact, as
     * every other one is; the case-insensitive reading belongs to a file
     * ({@code MissingValue.forNumberToken}).
     */
    @Test
    void anInexactSpellingIsNoInfinityNotation()
    {
        for (String text : List.of("inf", "INF", "-inf", "infinity", "-INFINITY", " Inf", "Inf "))
        {
            for (DataValueType type : List.of(DataValueType.LONG, DataValueType.DOUBLE,
                    DataValueType.MISSING))
            {
                IDataValue v = DataValueSupport.getAsDataValue(text, type);
                assertInstanceOf(DataValueString.class, v, '"' + text + "\" as " + type);
                assertEquals(text, v.getValueAsString());
            }
        }
    }


    @Test
    void theSasNotationsAPersonTypesAreMissingOnANumericColumn()
    {
        assertSame(MissingValue.MIS,
                DataValueSupport.getAsDataValue(".", DataValueType.LONG).getValue());
        assertSame(MissingValue.MIS__,
                DataValueSupport.getAsDataValue("._", DataValueType.DOUBLE).getValue());
        assertSame(MissingValue.MIS_A,
                DataValueSupport.getAsDataValue(".A", DataValueType.DOUBLE).getValue());
        assertSame(MissingValue.MIS_Z,
                DataValueSupport.getAsDataValue(".Z", DataValueType.LONG).getValue());
    }


    @Test
    void theMissingArmReadsANotationToo()
    {
        DataValueMissing dot = DataValueSupport.getAsDataValueMissing(".");
        assertNotNull(dot);
        assertSame(MissingValue.MIS, dot.getValue());
        DataValueMissing name = DataValueSupport.getAsDataValueMissing("MIS_B");
        assertNotNull(name);
        assertSame(MissingValue.MIS_B, name.getValue());
    }


    /** Kept on purpose: a caller may pass the constant's name. */
    @Test
    void anEnumNameStillParsesAsItsMissingValue()
    {
        for (String name : List.of("MIS", "MIS__", "MIS_A", "MIS_UNKNOWN", "MIS_ERROR", "NAN",
                "NEG_INF", "POS_INF", "PD_NA", "None"))
        {
            for (DataValueType type : List.of(DataValueType.LONG, DataValueType.DOUBLE,
                    DataValueType.MISSING))
            {
                IDataValue v = DataValueSupport.getAsDataValue(name, type);
                assertInstanceOf(DataValueMissing.class, v, name + " as " + type);
                assertSame(MissingValue.valueOf(name), v.getValue(), name + " as " + type);
            }
        }
    }


    /**
     * IF-D3: the names of the two NaN kinds that were merged into {@code NAN} are still read, as
     * {@code NAN} &mdash; text written before the merge names them, and
     * {@code MissingValue.valueOf} no longer knows them.
     */
    @Test
    void aRetiredEnumNameParsesAsTheConstantItWasMergedInto()
    {
        for (String name : List.of("R_NAN", "NP_NAN"))
        {
            for (DataValueType type : List.of(DataValueType.LONG, DataValueType.DOUBLE,
                    DataValueType.BOOLEAN, DataValueType.MISSING))
            {
                IDataValue v = DataValueSupport.getAsDataValue(name, type);
                assertInstanceOf(DataValueMissing.class, v, name + " as " + type);
                assertSame(MissingValue.NAN, v.getValue(), name + " as " + type);
            }
            DataValueMissing direct = DataValueSupport.getAsDataValueMissing(name);
            assertNotNull(direct, name);
            assertSame(MissingValue.NAN, direct.getValue(), name);
            // on a text column it is the text it is
            assertInstanceOf(DataValueString.class,
                    DataValueSupport.getAsDataValue(name, DataValueType.STRING), name);
        }
    }


    /** On a text column (and as OTHER) every notation stays the text it is. */
    @Test
    void aNotationOnATextColumnStaysText()
    {
        for (MissingValue mv : MissingValue.values())
        {
            String text = mv.getDisplayString();
            IDataValue v = DataValueSupport.getAsDataValue(text, DataValueType.STRING);
            assertInstanceOf(DataValueString.class, v, text);
            assertEquals(text, v.getValueAsString());
            assertInstanceOf(DataValueOther.class,
                    DataValueSupport.getAsDataValue(text, DataValueType.OTHER), text);
        }
    }


    /**
     * The notation is matched as it is - case and white space included: a caller that takes typed
     * text trims it first. A text that is no missing value's display string is not read as one.
     */
    @Test
    void aTextThatIsNoNotationStaysText()
    {
        for (String text : List.of(" .", ". ", "..", "abc", "nan", "Nan", "na", " NA", "NA ",
                "none", "NONE", "np.NaN", "pd.na", "pd.nat", "<ukn>", "<err>", "<UKN> ", ".a",
                ".AA", "R_NaN", "r_nan", "inf", "INF", "-inf", "Neg_Inf", "pos_inf"))
        {
            for (DataValueType type : List.of(DataValueType.LONG, DataValueType.MISSING))
            {
                IDataValue v = DataValueSupport.getAsDataValue(text, type);
                assertInstanceOf(DataValueString.class, v, '"' + text + "\" as " + type);
                assertEquals(text, v.getValueAsString());
            }
        }
    }


    /**
     * Only the exact notation {@code NaN} is R's NaN: a signed or padded NaN is no notation, so on
     * a DOUBLE column it stays the number parse's NaN as it always was (a bare NaN, read as
     * {@code MIS}).
     */
    @Test
    void aSignedOrPaddedNaNStaysTheNumberParsesNaN()
    {
        for (String text : List.of("+NaN", "-NaN", " NaN", "NaN "))
        {
            IDataValue v = DataValueSupport.getAsDataValue(text, DataValueType.DOUBLE);
            assertInstanceOf(DataValueDouble.class, v, '"' + text + '"');
            assertSame(MissingValue.MIS, MissingValue.forNaN(v.getValueAsDouble()),
                    '"' + text + '"');
        }
    }
}
