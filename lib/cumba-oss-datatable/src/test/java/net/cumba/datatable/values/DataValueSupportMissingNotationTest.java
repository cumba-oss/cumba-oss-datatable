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
 * {@code ._}, {@code .A} &hellip; {@code .Z}, {@code NA}, {@code NaN}, {@code None},
 * {@code np.nan}, {@code pd.NA}, {@code pd.NaT}, {@code <UKN>}, {@code <ERR>} (owner ruling #11,
 * 2026-11-15; it reverses the coordinator's U18-R10, which read only the SAS forms and {@code NA}).
 * The parse used to read a missing value by its enum NAME only ({@code Enum.valueOf}), so
 * {@code "."} on a numeric column stayed the text {@code "."}, which equals no cell. The enum name
 * is still read, and on a text column a notation stays text.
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
        assertEquals(2 + 2 + 26 + 4 + 2, notations,
                "NA NaN, . ._, .A to .Z, None np.nan pd.NA pd.NaT, <UKN> <ERR>");
    }


    /**
     * Owner ruling #11, the notations no SAS form spells: {@code NaN} is R's NaN - on a DOUBLE
     * column too, where the number parse would read it as a bare NaN (which is {@code MIS}), and on
     * a BOOLEAN one, where it would read as {@code true}; the Python, pandas and general kinds are
     * theirs.
     */
    @Test
    void theNonSasNotationsAreTheirOwnKind()
    {
        assertSame(MissingValue.R_NAN,
                DataValueSupport.getAsDataValue("NaN", DataValueType.DOUBLE).getValue());
        assertSame(MissingValue.R_NAN,
                DataValueSupport.getAsDataValue("NaN", DataValueType.BOOLEAN).getValue());
        assertSame(MissingValue.R_NAN,
                DataValueSupport.getAsDataValue("NaN", DataValueType.LONG).getValue());
        assertSame(MissingValue.NP_NAN,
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
        for (String name : List.of("MIS", "MIS__", "MIS_A", "MIS_UNKNOWN", "MIS_ERROR", "R_NAN",
                "NP_NAN", "PD_NA", "None"))
        {
            for (DataValueType type : List.of(DataValueType.LONG, DataValueType.MISSING))
            {
                IDataValue v = DataValueSupport.getAsDataValue(name, type);
                assertInstanceOf(DataValueMissing.class, v, name + " as " + type);
                assertSame(MissingValue.valueOf(name), v.getValue(), name + " as " + type);
            }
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
        for (String text : List.of(" .", ". ", "..", "abc", "nan", "NAN", "na", " NA", "NA ",
                "none", "NONE", "np.NaN", "pd.na", "pd.nat", "<ukn>", "<err>", "<UKN> ", ".a",
                ".AA", "R_NaN"))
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
