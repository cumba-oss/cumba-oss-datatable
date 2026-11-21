package net.cumba.datatable.values;

// OSS-IDENTITY datatable-missing-value: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.cumba.datatable.ShallowStackExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * {@link MissingValue#forName(String, MissingValue)} answers as
 * {@link MissingValue#valueOf(String)} with its exception read as the default
 * (PLAN-engine-exceptions-as-control-flow EX-A4): every constant name, every display string and
 * alias, case and white-space variants, the retired names, and every string of length &le; 3 over
 * the names' alphabet. The oracle is {@code valueOf} itself; it throws on most of the population,
 * hence the shallow stack.
 */
@ExtendWith(ShallowStackExtension.class)
class MissingValueForNameTest
{

    private static final String ALPHABET = "MIS_ABZNEROKUWPF.n 0";

    @Test
    void forName_answersAsValueOf_onNamesNotationsAndVariants()
    {
        List<String> texts = new ArrayList<>(List.of("", " ", "R_NAN", "NP_NAN", "np.nan",
                "Infinity", "-Infinity", "+Inf", "MIS_", "MIS_AA", "NA ", " NA", "nan", "\u0000"));
        for (MissingValue mv : MissingValue.values())
        {
            texts.add(mv.name());
            texts.add(mv.getDisplayString());
            texts.add(mv.name().toLowerCase(Locale.ROOT));
            texts.add(" " + mv.name());
            texts.add(mv.name() + "\t");
        }
        texts.forEach(MissingValueForNameTest::assertAsValueOf);
        assertEquals(14 + 5 * MissingValue.values().length, texts.size(), "the population");
    }


    @Test
    void forName_answersAsValueOf_onEveryShortString()
    {
        char[] buffer = new char[3];
        assertAsValueOf("");
        for (int length = 1; length <= 3; length++)
        {
            fill(buffer, 0, length);
        }
    }


    @Test
    void forName_answersTheDefaultForANonName()
    {
        assertSame(MissingValue.MIS_ERROR, MissingValue.forName("nope", MissingValue.MIS_ERROR));
        assertNull(MissingValue.forName("nope", null));
        assertSame(MissingValue.MIS_A, MissingValue.forName("MIS_A", MissingValue.MIS_ERROR));
    }


    private static void fill(char[] aBuffer, int aAt, int aLength)
    {
        if (aAt == aLength)
        {
            assertAsValueOf(new String(aBuffer, 0, aLength));
            return;
        }
        for (int i = 0; i < ALPHABET.length(); i++)
        {
            aBuffer[aAt] = ALPHABET.charAt(i);
            fill(aBuffer, aAt + 1, aLength);
        }
    }


    private static void assertAsValueOf(String aText)
    {
        MissingValue expected;
        try
        {
            expected = MissingValue.valueOf(aText);
        }
        catch (IllegalArgumentException e)
        {
            expected = null;
        }
        assertSame(expected, MissingValue.forName(aText, null), aText);
    }
}
