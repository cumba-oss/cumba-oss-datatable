package net.cumba.datatable.library;

// OSS-IDENTITY datatable-library-groups: byte-identical in cumba-datatable and
// cumba-oss-datatable. Edit in cumba-datatable, then copy; check_oss_identity.py fails on any
// divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** {@link MemberNames}: the one spelling of a path of names (PLAN-library-member-groups LG-D12). */
class MemberNamesTest
{

    @Test
    void plainIdentifiersAreJoinedByDots()
    {
        assertEquals("LIB.SDTM.AE", MemberNames.format(List.of("LIB", "SDTM", "AE")));
        assertEquals("_a1", MemberNames.format(List.of("_a1")));
        assertEquals("", MemberNames.format(List.of()));
    }


    @Test
    void aSegmentThatIsNoIdentifierIsQuotedWithItsQuotesDoubled()
    {
        assertEquals("LIB.\"data.v2\".AE", MemberNames.format(List.of("LIB", "data.v2", "AE")));
        assertEquals("\"my frame\"", MemberNames.format(List.of("my frame")));
        assertEquals("\"1A\"", MemberNames.format(List.of("1A")));
        assertEquals("\"say \"\"hi\"\"\"", MemberNames.format(List.of("say \"hi\"")));
        assertEquals("\"Ärzte\"", MemberNames.format(List.of("Ärzte")), "ASCII identifiers only");
        assertTrue(MemberNames.isPlain("A_1"));
        assertFalse(MemberNames.isPlain("A-1"));
        assertFalse(MemberNames.isPlain(""));
        assertEquals("\"\"", MemberNames.quote(""));
    }


    @Test
    void aRootMemberKeepsItsBareNameWhateverItHolds()
    {
        // LG-D8, LG-C4: no quoting where no group is
        assertEquals("ADAM.ADSL", MemberNames.of(List.of(), "ADAM.ADSL"));
        assertEquals("my frame", MemberNames.of(List.of(), "my frame"));
        assertEquals("SDTM.AE", MemberNames.of(List.of("SDTM"), "AE"));
        assertEquals("SDTM.\"my frame\"", MemberNames.of(List.of("SDTM"), "my frame"));
        assertEquals("\"data.v2\".SUB.AE", MemberNames.of(List.of("data.v2", "SUB"), "AE"));
    }


    @Test
    void parseIsTheInverseOfFormat()
    {
        for (List<String> names : List.of(List.of("LIB", "SDTM", "AE"),
                List.of("LIB", "data.v2", "AE"), List.of("say \"hi\"", "x"), List.of("a b"),
                List.of("\"", "\"\"", "."), List.<String> of()))
        {
            assertEquals(names, MemberNames.parse(MemberNames.format(names)), names.toString());
        }
    }


    @Test
    void parseReadsAnUnquotedSegmentAsWritten()
    {
        assertEquals(List.of("1A", "b-c"), MemberNames.parse("1A.b-c"));
        assertEquals(List.of("A", ".", "B"), MemberNames.parse("A.\".\".B"));
    }


    @Test
    void parseRefusesMalformedText()
    {
        for (String bad : List.of("A.", ".A", "A..B", "\"A", "\"A\"B", "A\"B", "\"\"", "A.\"\""))
        {
            assertThrows(IllegalArgumentException.class, () -> MemberNames.parse(bad), bad);
        }
    }
}
