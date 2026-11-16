package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * {@link WildcardPattern}: the capture of an index template's markers and the reconstruction of a
 * concrete name from captured values (CJ-2 W6).
 */
class WildcardPatternTest
{

    /**
     * A marker that appears twice in one name must capture the same digits both times, else the
     * column does not match the template at all.
     */
    @Test
    void aRepeatedMarkerCapturesOnlyAgreeingDigits()
    {
        WildcardPattern twice = WildcardPattern.indexTemplate("PxxSxxDT");
        assertNotNull(twice);
        assertEquals(Map.of("xx", "01"), twice.capture("P01S01DT"));
        assertNull(twice.capture("P01S02DT"), "the second xx disagrees with the first");
        assertNull(twice.capture("P01S01XX"), "no match at all");
        WildcardPattern two = WildcardPattern.indexTemplate("PxxSw");
        assertNotNull(two);
        assertEquals(Map.of("xx", "02", "w", "1"), two.capture("p02s1"),
                "every marker captured, case-insensitively");
    }


    /**
     * Each of the four index markers takes its captured value back; any other lowercase run is a
     * literal that stays as written and consumes no value.
     */
    @Test
    void aConcreteNameTakesEachMarkersValueAndKeepsALiteralRun()
    {
        assertEquals("P01S1", WildcardPattern.parse("PxxSw").buildConcreteName("01\0" + "1"));
        assertEquals("AVALCAT12", WildcardPattern.parse("AVALCATy").buildConcreteName("12"));
        assertEquals("TR03AG04",
                WildcardPattern.parse("TRxxAGzz").buildConcreteName("03\0" + "04"));
        assertEquals("AVAL7CATab", WildcardPattern.parse("AVALyCATab").buildConcreteName("7"));
        assertNull(WildcardPattern.parse("PxxSw").buildConcreteName("01"),
                "a tuple that does not bind every group");
        assertEquals("AEDT01", WildcardPattern.parse("*DTxx").buildConcreteName("AE\0" + "01"),
                "a leading * takes the first value, the markers after it the next ones");
    }
}
