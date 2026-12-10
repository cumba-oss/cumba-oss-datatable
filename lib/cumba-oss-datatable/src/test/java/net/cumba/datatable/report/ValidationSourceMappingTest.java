package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * PLAN-cleanup-corej-source-key CJS-C1 / CJS-D2: a source is stored in its one spelling by the
 * builders of {@link ValidationFinding} and {@link ValidationRunInfo}, so a report saved or sent
 * under the legacy coreJ key reads as {@link FindingSources#COREJ} before anything else sees it -
 * built in code, decoded by Jackson (which goes through the same builders) or copied with
 * {@code toBuilder()}.
 * <p>
 * The legacy JSON is not hand-written: {@code legacy-corej-report.json} is a report as the pre-plan
 * remote wire serialised it (CJS-C11), recorded with the pre-plan code.
 * </p>
 */
class ValidationSourceMappingTest
{

    private static final String LEGACY_JSON = "legacy-corej-report.json";

    private static ObjectMapper mapper()
    {
        // the JSON-RPC mapper only disables FAIL_ON_UNKNOWN_PROPERTIES
        // (ValidationRunSummaryJsonTest)
        ObjectMapper m = new ObjectMapper();
        m.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return m;
    }


    private static ValidationFinding finding(@Nullable String aSource)
    {
        return ValidationFinding.builder().source(aSource).ruleId("R")
                .kind(FindingKind.RULE_VIOLATION).variableNames(List.of()).build();
    }


    private static ValidationRunInfo runInfo(@Nullable String aSource)
    {
        return ValidationRunInfo.builder().source(aSource).standard("SDTMIG").build();
    }


    private static String legacyJson() throws IOException
    {
        try (InputStream in = ValidationSourceMappingTest.class.getResourceAsStream(LEGACY_JSON))
        {
            assertNotNull(in, LEGACY_JSON);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }


    @Test
    void theBuildersStoreTheLegacyKeyAsCoreJ()
    {
        assertEquals(FindingSources.COREJ, finding("cumba.core").getSource());
        assertEquals(FindingSources.COREJ, finding(FindingSources.COREJ).getSource());
        assertEquals(FindingSources.COREJ, runInfo("cumba.core").getSource());
        assertEquals(FindingSources.COREJ, runInfo(FindingSources.COREJ).getSource());
        assertEquals(finding(FindingSources.COREJ), finding("cumba.core"),
                "one finding whichever spelling it was built with");
    }


    @Test
    void otherSourcesAreStoredAsGiven()
    {
        for (String s : Arrays.asList("cdisc.core", "pinnacle21", "cumba.define", "coreJ", null))
        {
            assertEquals(s, finding(s).getSource());
            assertEquals(s, runInfo(s).getSource());
        }
    }


    @Test
    void toBuilderKeepsTheCanonicalSource()
    {
        ValidationFinding f = finding("cumba.core").toBuilder().ruleId("R2").build();
        assertEquals(FindingSources.COREJ, f.getSource());
        ValidationRunInfo i = runInfo("cumba.core").toBuilder().version("3.4").build();
        assertEquals(FindingSources.COREJ, i.getSource());
        assertEquals("pinnacle21", finding("pinnacle21").toBuilder().build().getSource());
    }


    @Test
    void aRecordedLegacyReportReadsAsCoreJ() throws IOException
    {
        String json = legacyJson();
        assertTrue(json.contains("\"source\":\"cumba.core\""),
                "the recorded wire carries the legacy key: " + json);
        ValidationReport r = mapper().readValue(json, ValidationReport.class);
        ValidationFinding f = r.getMembers().get(0).getFindings().get(0);
        assertEquals(FindingSources.COREJ, f.getSource());
        assertEquals("CORE-000001", f.getRuleId());
        assertEquals("HEADACHE", f.getFirstRowValues().get("AETERM"));
        assertNotNull(r.getSummary());
        assertEquals(FindingSources.COREJ, r.getSummary().getRunInfo().getSource());
        assertEquals("SDTMIG", r.getSummary().getRunInfo().getStandard());
        // written again, the report carries the new key only
        String again = mapper().writeValueAsString(r);
        assertTrue(again.contains("\"source\":\"CoreJ\""), again);
        assertFalse(again.contains("cumba.core"), again);
    }


    @Test
    void aNullSourceStaysNull()
    {
        assertNull(runInfo(null).getSource());
        assertNull(FindingSources.canonical(null));
    }
}
