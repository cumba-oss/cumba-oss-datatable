package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * PLAN-bugfix-corej-rule-per-domain-copies B2: the report carrier of the ids merged into a rule
 * ({@link ValidationRuleEntry#getFormerRuleIds()}) travels with the summary's JSON, reads as empty
 * from a peer that does not send it (RO-D8), and adds nothing to the JSON of a rule nothing was
 * merged into.
 */
class FormerRuleIdTest
{

    private static ObjectMapper mapper()
    {
        ObjectMapper m = new ObjectMapper();
        m.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return m;
    }


    @Test
    void theFormerIdsRoundTripWithTheirDatasetsAndClass() throws Exception
    {
        ValidationRuleEntry rule = ValidationRuleEntry.builder().ruleId("COREJ-SEND-0908")
                .formerRuleIds(List.of(new FormerRuleId("COREJ-SEND-0938", List.of("CL"), "UNION"),
                        new FormerRuleId("COREJ-SEND-7042", List.of("BW", "CL"), "GENERALISED")))
                .build();
        String json = mapper().writeValueAsString(rule);
        assertTrue(json.contains(
                "\"formerRuleIds\":[{\"id\":\"COREJ-SEND-0938\",\"datasets\":[\"CL\"],\"class\":\"UNION\"}"),
                json);

        ValidationRuleEntry back = mapper().readValue(json, ValidationRuleEntry.class);
        assertEquals(rule.getFormerRuleIds(), back.getFormerRuleIds());
        assertEquals(rule, back);
    }


    @Test
    void aRuleNothingWasMergedIntoWritesNoKeyAndAnOlderPeerReadsEmpty() throws Exception
    {
        ValidationRuleEntry plain = ValidationRuleEntry.builder().ruleId("R1").build();
        String json = mapper().writeValueAsString(plain);
        assertFalse(json.contains("formerRuleIds"), json);
        assertEquals(List.of(), mapper().readValue("{\"ruleId\":\"R1\"}", ValidationRuleEntry.class)
                .getFormerRuleIds());
        assertEquals(List.of(), ValidationRuleEntry.builder().ruleId("R1").formerRuleIds(List.of())
                .build().getFormerRuleIds());
    }


    @Test
    void coversIgnoresLetterCaseAndAnAbsentDatasetListReadsEmpty() throws Exception
    {
        FormerRuleId f = new FormerRuleId("O", List.of("cl", "BW"), "ALIGN");
        assertTrue(f.covers("CL"));
        assertTrue(f.covers("bw"));
        assertFalse(f.covers("DM"));
        assertFalse(f.covers(null));
        assertFalse(f.isUnion());
        assertTrue(new FormerRuleId("O", List.of(), FormerRuleId.UNION).isUnion());
        assertFalse(new FormerRuleId("O", List.of(), null).isUnion(), "an unstated class changed");

        FormerRuleId absent = mapper().readValue("{\"id\":\"O\",\"class\":\"UNION\"}",
                FormerRuleId.class);
        assertEquals(List.of(), absent.datasets());
        assertFalse(absent.covers("CL"));
    }
}
