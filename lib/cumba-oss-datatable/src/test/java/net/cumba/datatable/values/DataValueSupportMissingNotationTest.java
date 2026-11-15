package net.cumba.datatable.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * PLAN-databrowser-ui-test-campaign wave C (the upstream note of U18-CWcore2): text that should
 * become a number, a boolean or a missing value is read as a missing value by its NOTATION - the
 * display string a person types and a cell shows ({@code .}, {@code ._}, {@code .A} &hellip;
 * {@code .Z} and {@code NA}; the other display strings are not, ruling U18-R10). The parse used to
 * read a missing value by its enum NAME only ({@code Enum.valueOf}), so {@code "."} on a numeric
 * column stayed the text {@code "."}, which equals no cell. The enum name is still read (Filter
 * Value's numeric input passes it), and on a text column a notation stays text.
 */
class DataValueSupportMissingNotationTest
{

    /** The types whose parse can fail over to the missing-value rescue. */
    private static final List<DataValueType> NON_TEXT_TYPES = List.of(DataValueType.LONG,
            DataValueType.DOUBLE, DataValueType.BOOLEAN, DataValueType.MISSING);

    /**
     * The notations typed text is read by (coordinator ruling U18-R10 on U18-R3 LOW-2): the SAS
     * forms and R's {@code NA}.
     */
    private static boolean isTypedNotation(MissingValue aMissing)
    {
        return aMissing == MissingValue.NA || aMissing == MissingValue.MIS
                || aMissing == MissingValue.MIS__
                || aMissing.getDisplayString().matches("\\.[A-Z]");
    }


    @Test
    void everyTypedNotationParsesAsItsMissingValueOnEveryNonTextType()
    {
        int notations = 0;
        for (MissingValue mv : MissingValue.values())
        {
            if (!isTypedNotation(mv))
            {
                continue;
            }
            notations++;
            for (DataValueType type : NON_TEXT_TYPES)
            {
                String where = '"' + mv.getDisplayString() + "\" as " + type;
                IDataValue v = DataValueSupport.getAsDataValue(mv.getDisplayString(), type);
                assertInstanceOf(DataValueMissing.class, v, where);
                assertSame(mv, v.getValue(), where);
            }
        }
        assertEquals(1 + 2 + 26, notations, "NA, . and ._, .A to .Z");
    }


    /**
     * U18-R3 LOW-2 (ruling U18-R10): the display strings of the kinds the live R / pandas channel
     * and the readers mint are not read by their notation - typed text that spells one stays text
     * until the owner rules ({@code "NaN"} on a DOUBLE column is still the number parse's NaN, as
     * it always was). {@code "None"} is also its constant's NAME, which the name read keeps
     * reading, as it did before the notation lookup existed.
     */
    @Test
    void theNonSasDisplayStringsAreNotReadByTheirNotation()
    {
        for (String text : List.of("NaN", "np.nan", "pd.NA", "pd.NaT", "<UKN>", "<ERR>"))
        {
            for (DataValueType type : List.of(DataValueType.LONG, DataValueType.MISSING))
            {
                IDataValue v = DataValueSupport.getAsDataValue(text, type);
                assertInstanceOf(DataValueString.class, v, '"' + text + "\" as " + type);
                assertEquals(text, v.getValueAsString());
            }
            assertNull(DataValueSupport.getAsDataValueMissing(text), text);
        }
        for (String text : List.of("np.nan", "pd.NA", "pd.NaT", "<UKN>", "<ERR>"))
        {
            for (DataValueType type : List.of(DataValueType.DOUBLE, DataValueType.BOOLEAN))
            {
                IDataValue v = DataValueSupport.getAsDataValue(text, type);
                assertInstanceOf(DataValueString.class, v, '"' + text + "\" as " + type);
            }
        }
        assertInstanceOf(DataValueDouble.class,
                DataValueSupport.getAsDataValue("NaN", DataValueType.DOUBLE));
        assertSame(MissingValue.None,
                DataValueSupport.getAsDataValue("None", DataValueType.LONG).getValue(),
                "the constant's name");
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


    /** Kept on purpose: callers pass the constant's name (Filter Value's numeric input). */
    @Test
    void anEnumNameStillParsesAsItsMissingValue()
    {
        for (String name : List.of("MIS", "MIS__", "MIS_A", "MIS_UNKNOWN", "MIS_ERROR", "R_NAN"))
        {
            for (DataValueType type : List.of(DataValueType.LONG, DataValueType.MISSING))
            {
                IDataValue v = DataValueSupport.getAsDataValue(name, type);
                assertInstanceOf(DataValueMissing.class, v, name + " as " + type);
                assertSame(MissingValue.valueOf(name), v.getValue(), name + " as " + type);
            }
        }
    }


    @Test
    void aNotationOnATextColumnStaysText()
    {
        for (String text : List.of(".", ".A", "._", "NA"))
        {
            IDataValue v = DataValueSupport.getAsDataValue(text, DataValueType.STRING);
            assertInstanceOf(DataValueString.class, v, text);
            assertEquals(text, v.getValueAsString());
        }
    }


    /** The notation is matched as it is: a caller that takes typed text trims it first. */
    @Test
    void aTextThatIsNoNotationStaysText()
    {
        for (String text : List.of(" .", ". ", "..", "abc"))
        {
            IDataValue v = DataValueSupport.getAsDataValue(text, DataValueType.LONG);
            assertInstanceOf(DataValueString.class, v, '"' + text + '"');
            assertEquals(text, v.getValueAsString());
        }
    }
}
