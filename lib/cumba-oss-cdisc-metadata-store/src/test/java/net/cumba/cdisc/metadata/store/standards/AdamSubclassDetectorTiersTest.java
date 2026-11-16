package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.logging.Level;
import net.cumba.cdisc.metadata.store.LoggerCapture;
import org.junit.jupiter.api.Test;

/**
 * {@link AdamSubclassDetector}'s tiers at their decisions: a declaration wins over the column
 * evidence only when the define comes first, the supertype expansion applies to the heuristic tier
 * too, a {@code --SEQ} without a two-letter domain prefix names no other domain, and the
 * once-per-dataset declaration warning is re-armed by a reset.
 */
class AdamSubclassDetectorTiersTest
{

    private static final List<String> BDS = List.of(AdamDataStructureDetector.BDS);

    private static final List<String> OCCDS = List.of(AdamDataStructureDetector.OCCDS);

    @Test
    void aDeclarationWinsOverTheColumnsOnlyWhenTheDefineComesFirst()
    {
        List<String> nca = List.of(AdamSubclassDetector.NON_COMPARTMENTAL_ANALYSIS);

        assertEquals(nca, AdamSubclassDetector.resolve(BDS, List.of("CNSR"), nca, true));
        assertEquals(List.of(AdamSubclassDetector.TIME_TO_EVENT),
                AdamSubclassDetector.resolve(BDS, List.of("CNSR"), nca, false));
    }


    @Test
    void aDetectedDeviceTimeToEventAlsoCarriesItsSupertype()
    {
        assertEquals(
                List.of(AdamSubclassDetector.MEDICAL_DEVICE_TIME_TO_EVENT,
                        AdamSubclassDetector.TIME_TO_EVENT),
                AdamSubclassDetector.resolve(BDS, List.of("CNSR", "SPDEVID"), null, false));
    }


    /** {@code _1SEQ} is no domain's sequence number, so it does not make an AE dataset stacked. */
    @Test
    void aSeqColumnWithoutADomainPrefixVetoesNothing()
    {
        assertEquals(AdamSubclassDetector.ADVERSE_EVENT,
                AdamSubclassDetector.detect(OCCDS, List.of("AETERM", "AEDECOD", "_1SEQ")));
    }


    @Test
    void theResetReArmsTheDeclarationWarning()
    {
        List<String> tte = List.of(AdamSubclassDetector.TIME_TO_EVENT);
        AdamSubclassDetector.resetDeclarationWarnings();
        try (LoggerCapture log = LoggerCapture.attach(AdamSubclassDetector.class.getName()))
        {
            AdamSubclassDetector.resolve("ADXTIERS", OCCDS, List.of(), tte, true);
            AdamSubclassDetector.resolve("ADXTIERS", OCCDS, List.of(), tte, true);
            assertEquals(1, warnings(log), "once per dataset and token");

            AdamSubclassDetector.resetDeclarationWarnings();
            AdamSubclassDetector.resolve("ADXTIERS", OCCDS, List.of(), tte, true);
            assertEquals(2, warnings(log), "the reset re-arms it");
        }
        finally
        {
            AdamSubclassDetector.resetDeclarationWarnings();
        }
    }


    private static long warnings(LoggerCapture aLog)
    {
        return aLog.records().stream().filter(r -> r.getLevel() == Level.WARNING)
                .filter(r -> String.valueOf(r.getMessage()).contains("declares subclass")).count();
    }
}
