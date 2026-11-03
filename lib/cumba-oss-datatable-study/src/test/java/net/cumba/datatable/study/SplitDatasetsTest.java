package net.cumba.datatable.study;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Covers {@link SplitDatasets} — the shared helper for unsplit-name canonicalization (Fix #1 dedup,
 * Fix #12 letter-suffix recognition); a name is a split exactly when the result is shorter.
 */
class SplitDatasetsTest
{

    // ---- Digit-suffix splits ----

    @Test
    void digitSuffix_regular()
    {
        assertEquals("LB", SplitDatasets.unsplitName("LB1"));
        assertEquals("AE", SplitDatasets.unsplitName("AE2"));
        assertEquals("LB", SplitDatasets.unsplitName("LB10"));
    }


    @Test
    void digitSuffix_supp()
    {
        assertEquals("SUPPDM", SplitDatasets.unsplitName("SUPPDM1"));
    }


    @Test
    void digitSuffix_ap()
    {
        assertEquals("APMH", SplitDatasets.unsplitName("APMH1"));
    }

    // ---- Letter-suffix SUPP/AP splits (Fix #12) ----


    @Test
    void letterSuffix_supp()
    {
        assertEquals("SUPPLBH", SplitDatasets.unsplitName("SUPPLBHM"));
        assertEquals("SUPPFAC", SplitDatasets.unsplitName("SUPPFACM"));
        assertEquals("SUPPAE", SplitDatasets.unsplitName("SUPPAEX"));
    }


    @Test
    void letterSuffix_ap()
    {
        assertEquals("APFA", SplitDatasets.unsplitName("APFAC"));
        assertEquals("APFAC", SplitDatasets.unsplitName("APFACM"));
    }

    // ---- Non-splits ----


    @Test
    void nonSplits_plainDomains()
    {
        assertEquals("AE", SplitDatasets.unsplitName("AE"));
        assertEquals("SUPPLB", SplitDatasets.unsplitName("SUPPLB"));
        assertEquals("APFA", SplitDatasets.unsplitName("APFA"));
    }


    /**
     * {@code SUPPQUAL} is the generic supplemental-qualifier dataset (SDTMIG §8.4), not a split of
     * a {@code SUPPQUA} parent: it has the letter-split shape ({@code SUPP} + 3 letters + 1 letter)
     * and was cut to {@code SUPPQUA} (runbook table B, CL; coordinator D8 — a recorded correction).
     */
    @Test
    void nonSplits_suppqualIsNotALetterSplit()
    {
        assertEquals("SUPPQUAL", SplitDatasets.unsplitName("SUPPQUAL"));
        assertEquals("SUPPQUAL", SplitDatasets.unsplitName("SUPPQUAL1"),
                "a digit split of SUPPQUAL unsplits to SUPPQUAL");
        assertEquals("SUPPQUA", SplitDatasets.unsplitName("SUPPQUAX"),
                "the letter-split shape beside it stays a split");
    }


    @Test
    void nullAndEdgeCases()
    {
        // Names with leading digits or mixed case are not splits
        assertEquals(null, SplitDatasets.unsplitName(null));
        assertEquals("", SplitDatasets.unsplitName(""));
    }


    /**
     * CJ-2 W2 (SCAN) — the trailing-digit scan runs to the name's first character: a name that is
     * all digits has no letter base and is no split; a one-letter base or three digits are none
     * either.
     */
    @ParameterizedTest
    @CsvSource(
    {
            "7, 7", "12, 12", "123, 123", "L1, L1", "LB123, LB123", "LB, LB", "LB01, LB",
            "1LB2, 1LB2"
    })
    void aNameWithoutALetterBaseOfTwoIsNoDigitSplit(String name, String unsplit)
    {
        assertEquals(unsplit, SplitDatasets.unsplitName(name));
    }


    /**
     * CJ-2 W7 (BOUND): the letter-split shapes at their upper length bounds — an 11-character SUPP
     * name and a 7-character AP name are splits, one character more is none — and {@code Z} is an
     * uppercase letter of a split name.
     */
    @ParameterizedTest
    @CsvSource(
    {
            "SUPPABCDEFX, SUPPABCDEF", "SUPPABCDEFGX, SUPPABCDEFGX", "APFACMX, APFACM",
            "APFACMXY, APFACMXY", "SUPPAEZ, SUPPAE", "APZZ1, APZZ"
    })
    void theLetterSplitLengthBoundsAndTheLetterZ(String name, String unsplit)
    {
        assertEquals(unsplit, SplitDatasets.unsplitName(name));
    }
}
