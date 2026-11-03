package net.cumba.cdisc.metadata.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** {@link CtStandardRef}: the derived package id and the CDISC-CT test of a {@code TSVCDREF}. */
class CtStandardRefTest
{

    @Test
    void ofDerivesTheLowerCasedPackageId()
    {
        assertEquals("sdtmct-2023-12-15", CtStandardRef.of("SDTM", "2023-12-15").packageId());
        assertEquals("define-xmlct-2024-03-29",
                CtStandardRef.of("DEFINE-XML", "2024-03-29").packageId());
    }


    @Test
    void isCdiscCtAcceptsExactlyTheTwoSpellingsStripped()
    {
        assertTrue(CtStandardRef.isCdiscCt("CDISC"));
        assertTrue(CtStandardRef.isCdiscCt("CDISC CT"));
        assertTrue(CtStandardRef.isCdiscCt("  CDISC CT \t"));
    }


    @Test
    void isCdiscCtRefusesEverythingElse()
    {
        assertFalse(CtStandardRef.isCdiscCt(""));
        assertFalse(CtStandardRef.isCdiscCt("cdisc"), "case-sensitive, as the engine's copy");
        assertFalse(CtStandardRef.isCdiscCt("CDISC  CT"));
        assertFalse(CtStandardRef.isCdiscCt("MedDRA"));
        assertFalse(CtStandardRef.isCdiscCt("CDISCCT"));
    }
}
