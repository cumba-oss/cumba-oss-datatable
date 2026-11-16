package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Coverage for Fix #41's {@link CustomDomainClassDetector}.
 *
 * <p>
 * Each topic-variable pattern from Python's {@code _handle_custom_domains}
 * ({@code cdisc-rules-engine/cdisc_rules_engine/services/data_services/base_data_service.py:239-254})
 * has a positive case (pattern present → expected class returned) and a negative case (pattern
 * absent → null). The DOMAIN-vs-RDOMAIN switch is exercised explicitly so the SUPP/SQAP family path
 * stays correct (literal {@code QNAM} not {@code SUPPDMQNAM}).
 * </p>
 */
class CustomDomainClassDetectorTest
{

    // ----- Set<String> column-name overload (Part B: sniff the actual dataset) -----

    @Test
    void detectClass_setOverload_supRelationshipViaLiteralQnam()
    {
        // SUPPAE-shaped columns: RDOMAIN present (no DOMAIN) ⇒ literal QNAM ⇒ RELATIONSHIP.
        Set<String> cols = Set.of("STUDYID", "RDOMAIN", "USUBJID", "IDVAR", "IDVARVAL", "QNAM",
                "QLABEL", "QVAL");
        assertEquals("RELATIONSHIP", CustomDomainClassDetector.detectClass(cols, "SUPPAE"));
    }


    @Test
    void detectClass_setOverload_caseInsensitiveColumnNames()
    {
        Set<String> cols = Set.of("rdomain", "qnam", "qval");
        assertEquals("RELATIONSHIP", CustomDomainClassDetector.detectClass(cols, "suppae"));
    }


    @Test
    void detectClass_setOverload_findingsViaDomainPrefixedTestcd()
    {
        Set<String> cols = Set.of("STUDYID", "DOMAIN", "USUBJID", "MYLBTESTCD");
        assertEquals("FINDINGS", CustomDomainClassDetector.detectClass(cols, "MYLB"));
    }


    @Test
    void detectClass_setOverload_interventionsViaDomainPrefixedTrt()
    {
        Set<String> cols = Set.of("STUDYID", "DOMAIN", "USUBJID", "MYCMTRT", "MYCMDOSE");
        assertEquals("INTERVENTIONS", CustomDomainClassDetector.detectClass(cols, "MYCM"));
    }


    @Test
    void detectClass_setOverload_aDomainWithoutAnyTopicVariable_returnsNull()
    {
        Set<String> cols = Set.of("STUDYID", "DOMAIN", "USUBJID", "MYXXSEQ", "MYXXORRES");
        assertNull(CustomDomainClassDetector.detectClass(cols, "MYXX"));
    }


    @Test
    void detectClass_setOverload_findingsAboutWhenObjPresent()
    {
        Set<String> cols = Set.of("DOMAIN", "MYFATESTCD", "MYFAOBJ");
        assertEquals("FINDINGS ABOUT", CustomDomainClassDetector.detectClass(cols, "MYFA"));
    }


    @Test
    void detectClass_setOverload_nullEmptyOrNoDomainColumn_returnsNull()
    {
        assertNull(CustomDomainClassDetector.detectClass((Set<String>) null, "XX"));
        assertNull(CustomDomainClassDetector.detectClass(Set.of(), "XX"));
        // Neither DOMAIN nor RDOMAIN present ⇒ not classifiable.
        assertNull(CustomDomainClassDetector.detectClass(Set.of("STUDYID", "USUBJID"), "XX"));
        assertNull(CustomDomainClassDetector.detectClass(Set.of("DOMAIN", "XXTERM"), ""));
    }

}
