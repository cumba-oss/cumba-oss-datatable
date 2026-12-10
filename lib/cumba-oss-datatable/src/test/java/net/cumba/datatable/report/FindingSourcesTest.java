package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * The coreJ source's one spelling (PLAN-cleanup-corej-source-key, CJS-D1): the legacy key is
 * recognised and read as {@code CoreJ}; every other source is left as it is.
 */
class FindingSourcesTest
{

    @Test
    void bothCoreJValuesAreCoreJAndReadAsCoreJ()
    {
        assertTrue(FindingSources.isCoreJ("cumba.core"));
        assertTrue(FindingSources.isCoreJ("CoreJ"));
        assertEquals("CoreJ", FindingSources.COREJ);
        assertEquals("cumba.core", FindingSources.LEGACY_COREJ);
        assertEquals("CoreJ", FindingSources.canonical("cumba.core"));
        assertEquals("CoreJ", FindingSources.canonical("CoreJ"));
    }


    @Test
    void otherSourcesAreNotCoreJAndReadUnchanged()
    {
        assertFalse(FindingSources.isCoreJ("cdisc.core"));
        assertFalse(FindingSources.isCoreJ("pinnacle21"));
        assertFalse(FindingSources.isCoreJ("corej"));
        assertFalse(FindingSources.isCoreJ("coreJ"));
        assertFalse(FindingSources.isCoreJ(null));
        assertEquals("pinnacle21", FindingSources.canonical("pinnacle21"));
        assertEquals("cdisc.core", FindingSources.canonical("cdisc.core"));
        assertEquals("coreJ", FindingSources.canonical("coreJ"));
        assertNull(FindingSources.canonical(null));
    }


    @Test
    void theDisplayNameIsTheCanonicalSpelling()
    {
        assertEquals("CoreJ", FindingSources.displayName("cumba.core"));
        assertEquals("pinnacle21", FindingSources.displayName("pinnacle21"));
        assertNull(FindingSources.displayName(null));
    }
}
