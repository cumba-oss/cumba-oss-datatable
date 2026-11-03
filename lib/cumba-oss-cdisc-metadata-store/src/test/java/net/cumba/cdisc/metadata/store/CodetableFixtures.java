package net.cumba.cdisc.metadata.store;

import java.util.List;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableFolderReader;

/**
 * A small, invented codetables value (shapes of the CDISC files, key values made up
 * ({@code XXTEST…}), codelists and terms public CT submission values, every pairing invented) for
 * the store's own tests and for consumers that take the test-jar: a DD-shaped edition (a unit-only
 * test, an NY test, a whole-codelist test) and a two-key RS sheet.
 */
public final class CodetableFixtures
{

    private CodetableFixtures()
    {
    }


    /**
     * The fixture codetables at this build's reader revision.
     *
     * @return the value
     */
    public static StoredCodetables.Seeded seeded()
    {
        return seeded(CodetableFolderReader.REVISION);
    }


    /**
     * The fixture codetables at the given reader revision ({@code 0} models an outdated part).
     *
     * @param aReaderRevision
     *            the reader revision to record
     * @return the value
     */
    public static StoredCodetables.Seeded seeded(int aReaderRevision)
    {
        CodetableSheet dd = new CodetableSheet("DD_Codetable_Mapping_2023-06-30", "DD",
                List.of("DDTESTCD"), "2023-06-30",
                List.of(new CodetablePairing(List.of("XXTEST1"), "C66781", "AGEU", "C29848",
                        "YEARS", CodetableRole.UNIT),
                        new CodetablePairing(List.of("XXTEST2"), "C66742", "NY", "C49487", "N",
                                CodetableRole.RESULT),
                        new CodetablePairing(List.of("XXTEST2"), "C66742", "NY", "C49488", "Y",
                                CodetableRole.RESULT),
                        new CodetablePairing(List.of("XXTEST3"), "C127262", "SETTING", null, null,
                                CodetableRole.RESULT)));
        CodetableSheet rs = new CodetableSheet("RS_CRIT Mapping 2026-03-27", "RS",
                List.of("RSCAT", "RSTESTCD"), "2026-03-27",
                List.of(new CodetablePairing(List.of("CRIT 1.0", "XXTEST4"), "C96785", "ONCRSR",
                        "C4870", "CR", CodetableRole.RESULT)));
        return new StoredCodetables.Seeded(aReaderRevision,
                List.of(new CodetableEdition("ONCOLOGY", "2026-09-25", List.of(rs)),
                        new CodetableEdition("DD", "2023-06-30", List.of(dd))),
                List.of(new CodetableSource("Oncology_Codetable_Mapping_2026-09-25.xlsx",
                        "b".repeat(64)),
                        new CodetableSource("DD_Codetable_Mapping_2023-06-30.xlsx",
                                "a".repeat(64))));
    }
}
