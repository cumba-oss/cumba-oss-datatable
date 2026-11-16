package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

/**
 * The SDTM naming helpers at their edges: {@link SdtmObservationClasses#normalise(String)} for its
 * two special-purpose spellings and {@code null}, and {@link SdtmDomainCanonicalisation#of(String)}
 * for the two-letter names that only look like a supplemental qualifier or an Associated Persons
 * prefix.
 */
class SdtmNamingTest
{

    @Test
    void classNamesNormaliseTheirSpecialPurposeSpellings()
    {
        assertNull(SdtmObservationClasses.normalise(null));
        assertEquals("SPECIAL PURPOSE", SdtmObservationClasses.normalise("Special-Purpose"));
        assertEquals("SPECIAL-PURPOSE",
                SdtmObservationClasses.normalise("Special-Purpose Datasets"));
        assertEquals("FINDINGS ABOUT", SdtmObservationClasses.normalise("Findings About"));
    }


    /**
     * {@code SQ} and {@code AP} alone are domains of their own: a supplemental qualifier needs a
     * parent after {@code SQ} / {@code SUPP}, an Associated Persons dataset a parent after
     * {@code AP}.
     */
    @Test
    void twoLetterNamesAreTheirOwnDomain()
    {
        assertEquals(new SdtmDomainCanonicalisation("SQ", "SQ", false),
                SdtmDomainCanonicalisation.of("SQ"));
        assertEquals(new SdtmDomainCanonicalisation("AP", "AP", false),
                SdtmDomainCanonicalisation.of("AP"));
        assertEquals(new SdtmDomainCanonicalisation("DM", "DM", true),
                SdtmDomainCanonicalisation.of("APDM"));
    }
}
