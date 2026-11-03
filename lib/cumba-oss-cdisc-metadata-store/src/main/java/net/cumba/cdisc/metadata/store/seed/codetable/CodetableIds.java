package net.cumba.cdisc.metadata.store.seed.codetable;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The codetable vocabulary this build reads (PLAN-corej-engine-sdtm-increment-gaps ENG-D14,
 * ENG-D19).
 *
 * <p>
 * {@link #KNOWN} is the set of codetable ids whose CDISC mapping files show the uniform shape "key
 * test code (optionally after a category) → codelist columns", measured over the CDISC files of
 * 2026-09-25 (P0 (b) census). A file of any other id is reported and not read — the DS and DV files
 * key by a category alone, the IS file maps deprecated LB / MB test names, the Race / Ethnicity
 * file maps collected values; none of them pairs a test code. ⚠ Adding an id here changes what the
 * reader projects: bump {@link CodetableFolderReader#REVISION} in the same change (stores seeded
 * before it then read OUTDATED), and expect the engine's rule-language surface golden to move.
 * </p>
 */
public final class CodetableIds
{

    /** The codetable ids this build reads, upper case, sorted. */
    public static final List<String> KNOWN = List.of("CV", "DD", "EG", "GF", "GI", "IG", "MK",
            "ONCOLOGY", "RE", "RP", "SC", "SR", "SS", "TS", "UR", "VS");

    /**
     * Sheet-name prefix → SDTM domain. A prefix is the sheet name's leading letters up to the first
     * {@code _} or space. {@code FACV} (cardiovascular findings about) is the {@code FA} domain;
     * {@code HE} (Holter ECG, inside the EG file) is the {@code EG} domain — its key header names
     * the Holter test-code codelist ({@code HETESTCD}), whose values {@code EGTESTCD} carries.
     */
    private static final Map<String, String> SHEET_PREFIX_DOMAIN = Map.ofEntries(
            Map.entry("CV", "CV"), Map.entry("DD", "DD"), Map.entry("EG", "EG"),
            Map.entry("FACV", "FA"), Map.entry("GF", "GF"), Map.entry("GI", "GI"),
            Map.entry("HE", "EG"), Map.entry("IG", "IG"), Map.entry("MK", "MK"),
            Map.entry("RE", "RE"), Map.entry("RP", "RP"), Map.entry("RS", "RS"),
            Map.entry("SC", "SC"), Map.entry("SR", "SR"), Map.entry("SS", "SS"),
            Map.entry("TR", "TR"), Map.entry("TS", "TS"), Map.entry("TU", "TU"),
            Map.entry("UR", "UR"), Map.entry("VS", "VS"));

    /** The domains whose test code is not {@code <domain>TESTCD}. */
    private static final Map<String, String> TEST_CODE_VARIABLE = Map.of("TS", "TSPARMCD");

    private CodetableIds()
    {
    }


    /**
     * The domain of a sheet-name prefix.
     *
     * @param aPrefix
     *            the prefix, upper case
     * @return the domain, or empty for a prefix this build does not know (a misfit sheet)
     */
    static Optional<String> domainOfSheetPrefix(String aPrefix)
    {
        return Optional.ofNullable(SHEET_PREFIX_DOMAIN.get(aPrefix));
    }


    /**
     * The test-code variable of a domain: {@code <domain>TESTCD}, except {@code TSPARMCD}.
     *
     * @param aDomain
     *            the domain
     * @return the variable name
     */
    static String testCodeVariable(String aDomain)
    {
        return TEST_CODE_VARIABLE.getOrDefault(aDomain, aDomain + "TESTCD");
    }


    /**
     * The category variable of a domain.
     *
     * @param aDomain
     *            the domain
     * @return {@code <domain>CAT}
     */
    static String categoryVariable(String aDomain)
    {
        return aDomain + "CAT";
    }
}
