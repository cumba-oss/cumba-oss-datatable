package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;
import net.cumba.datatable.ValueLevelOwners.Group;
import org.junit.jupiter.api.Test;

/**
 * PLAN-bugfix-vlm-matcher-missing-ne row 1b: own vs foreign check variables of a value-level where
 * clause (section 4.2, BF-C13; owner ruling BF-Q1 (ii)).
 */
class ValueLevelOwnersTest
{

    /** item OID -&gt; value list OID of the value-listed ItemDefs. */
    private static final Map<String, String> LISTS = Map.of("IT.QS.QSORRES", "VL.QSORRES",
            "IT.LB.LBORRES", "VL.ORRES", "IT.VS.VSORRES", "VL.ORRES");

    private static final List<Group> GROUPS = List.of(
            new Group("DM", "DM", List.of("IT.STUDYID", "IT.USUBJID", "IT.DM.ARMCD")),
            // a split domain: two groups of domain QS share VL.QSORRES; only QSSL carries QSCAT
            new Group("QSPH", "QS", List.of("IT.USUBJID", "IT.QS.QSTESTCD", "IT.QS.QSORRES")),
            new Group("QSSL", "QS", List.of("IT.USUBJID", "IT.QS.QSCAT", "IT.QS.QSORRES")),
            new Group("SUPPDM", "DM", List.of("IT.DM.ARMCD")),
            // a list spanning two domains: VL.ORRES is named by LB and by VS
            new Group("LB", "LB", List.of("IT.USUBJID", "IT.LB.LBTESTCD", "IT.LB.LBORRES")),
            new Group("VS", "VS", List.of("IT.USUBJID", "IT.VS.VSTESTCD", "IT.VS.VSORRES")));

    private static final ValueLevelOwners OWNERS = ValueLevelOwners.of(GROUPS, LISTS::get);

    @Test
    void aSplitDomainSharingAListOwnsTheVariablesOfEveryGroup()
    {
        // QSCAT is carried by QSSL only, yet a QSPH row's list is the QS list: own, unqualified
        assertEquals("QSCAT", OWNERS.variable("VL.QSORRES", "QS", "IT.QS.QSCAT", "QSCAT"));
        assertEquals("QSTESTCD", OWNERS.variable("VL.QSORRES", "QS", "IT.QS.QSTESTCD", "QSTESTCD"));
    }


    @Test
    void aForeignVariableIsQualifiedWithTheFirstGroupReferencingIt()
    {
        // ARMCD is referenced by DM and by SUPPDM: DM comes first in define order
        assertEquals("DM.ARMCD", OWNERS.variable("VL.QSORRES", "QS", "IT.DM.ARMCD", "ARMCD"));
        // USUBJID is in the QS groups themselves: own
        assertEquals("USUBJID", OWNERS.variable("VL.QSORRES", "QS", "IT.USUBJID", "USUBJID"));
    }


    @Test
    void anItemNoGroupReferencesIsOwnAndAnUnresolvedNameStaysUnresolved()
    {
        assertEquals("XX", OWNERS.variable("VL.QSORRES", "QS", "IT.NOWHERE", "XX"));
        assertNull(OWNERS.variable("VL.QSORRES", "QS", "IT.QS.QSCAT", null));
        // a list or domain the index does not know: every referenced item is foreign
        assertEquals("QSSL.QSCAT", OWNERS.variable("VL.UNKNOWN", "QS", "IT.QS.QSCAT", "QSCAT"));
    }


    @Test
    void aListSpanningTwoDomainsHasOneOwnerSetPerDomain()
    {
        assertEquals("LBTESTCD", OWNERS.variable("VL.ORRES", "LB", "IT.LB.LBTESTCD", "LBTESTCD"));
        assertEquals("LB.LBTESTCD",
                OWNERS.variable("VL.ORRES", "VS", "IT.LB.LBTESTCD", "LBTESTCD"));
        assertEquals("VSTESTCD", OWNERS.variable("VL.ORRES", "VS", "IT.VS.VSTESTCD", "VSTESTCD"));
        assertEquals("VS.VSTESTCD",
                OWNERS.variable("VL.ORRES", "LB", "IT.VS.VSTESTCD", "VSTESTCD"));
    }


    @Test
    void theDomainKeyIsTheDomainElseTheName()
    {
        assertEquals("QS", ValueLevelOwners.domainKey(GROUPS.get(1)));
        assertEquals("SUPPQS", ValueLevelOwners.domainKey(new Group("SUPPQS", null, List.of())));
        assertEquals("", ValueLevelOwners.domainKey(new Group(null, null, List.of())));
    }
}
