package net.cumba.datatable;

import static net.cumba.datatable.testsupport.RejectPathCost.assertProbeRefusesWithoutThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.cumba.datatable.merge.NumericKeyText;
import org.junit.jupiter.api.Test;

/**
 * The reject-path pins of this module's tier-B sites (PLAN-engine-exceptions-as-control-flow
 * section 2.3, table 2 "one pin per site that the reject path is taken"): each site answers a text
 * the {@code NumberText} probe refuses without reaching its kept JDK parse; a text only the JDK
 * refuses (a long overflow) still reaches that parse and its catch. Behind the exact double probe
 * no such text exists, so a double pin's control is a text that leaves on the same route without a
 * throw plus one direct throw ({@link #jdkRefusesDouble}). The answer is the same on both paths
 * (asserted here once per site); {@link net.cumba.datatable.testsupport.RejectPathCost} tells the
 * paths apart by what they allocate.
 */
class NumberProbeRejectPathTest
{

    private static final int CALLS = 500;

    /** {@code ValueLevelMatch.parseDouble}, reached by an ordering comparator. */
    @Test
    void valueLevelOrderingComparesARefusedTextWithoutAThrow()
    {
        List<String> bound = List.of("5");
        // "Y123" > "5" and "0x10" < "5" as texts: neither side parses, so the texts are compared
        assertTrue(ValueLevelMatch.compare("GT", "Y123", bound));
        assertFalse(ValueLevelMatch.compare("GT", "0x10", bound));
        assertTrue(ValueLevelMatch.compare("GT", "1234", bound));
        boolean[] sink = new boolean[1];
        assertProbeRefusesWithoutThrow("ValueLevelMatch.parseDouble", CALLS,
                () -> callsOf(() -> sink[0] ^= ValueLevelMatch.compare("GT", "Y123", bound)),
                () -> callsOf(() ->
                {
                    sink[0] ^= ValueLevelMatch.compare("GT", "1234", bound);
                    sink[0] ^= jdkRefusesDouble("0x10");
                }));
    }


    /**
     * {@code NumericKeyText.canonicalOrNull}: an id spelt of decimal characters ({@code 1-2}) used
     * to throw once per row (its own comment accepted the cost).
     */
    @Test
    void numericKeyTextRefusesADecimalSpeltIdWithoutAThrow()
    {
        assertNull(NumericKeyText.canonicalOrNull("1-2222222222"));
        assertNull(NumericKeyText.canonicalOrNull("1e9999999999"), "an exponent beyond int");
        Object[] sink = new Object[1];
        assertProbeRefusesWithoutThrow("NumericKeyText.canonicalOrNull", CALLS,
                () -> callsOf(() -> sink[0] = NumericKeyText.canonicalOrNull("1-2222222222")),
                () -> callsOf(() -> sink[0] = NumericKeyText.canonicalOrNull("1e9999999999")));
    }


    private static void callsOf(Runnable aCall)
    {
        for (int i = 0; i < CALLS; i++)
        {
            aCall.run();
        }
    }


    /**
     * One JDK refusal of the kind the site's kept catch meets, for the controls of the double pins.
     * {@code NumberText.cannotBeJavaDouble} is exact, so no text reaches a double parse only to be
     * refused: each double pin's control is a text that leaves the site on the same route without a
     * throw (one the JDK reads, or one answered just before the probe), plus one such direct throw
     * per text. The refused text must cost a throw less; without the probe both arms throw once per
     * text and the gap is about zero, so the pin is red-first.
     */
    private static boolean jdkRefusesDouble(String aText)
    {
        try
        {
            Double.parseDouble(aText);
            return false;
        }
        catch (NumberFormatException e)
        {
            return true;
        }
    }
}
