package net.cumba.cdisc.metadata.store;

import java.util.Locale;

/**
 * One controlled-terminology package a Define-XML 2.1 document declares conformance to — a
 * {@code <def:Standard Type="CT" PublishingSet="SDTM" Version="2023-12-15"/>} entry
 * (PLAN-define-driven-ct-selection.md §4.1).
 *
 * <p>
 * {@code packageId} is the derived cache/store id, {@code <publishingset-lowercase>ct-<version>}
 * (e.g. {@code sdtmct-2023-12-15}) — the same shape the Python reference engine derives and the
 * unified metadata store keys CT packages on. Use {@link #of(String, String)} to derive it
 * consistently.
 * </p>
 *
 * @param packageId
 *            the derived CT package id (e.g. {@code sdtmct-2023-12-15})
 */
public record CtStandardRef(String packageId)
{

    /**
     * Builds a reference from the two declared attributes that matter, deriving {@code packageId}
     * as {@code publishingSet.toLowerCase() + "ct-" + version}. (⚑ The record used to carry the
     * OID, publishing set and version verbatim as well; nothing read them —
     * PLAN-retire-dead-multi-match-lookup U12, C13.)
     *
     * @param aPublishingSet
     *            the {@code PublishingSet} attribute; must be non-blank
     * @param aVersion
     *            the {@code Version} attribute; must be non-blank
     * @return the reference with its derived package id
     */
    public static CtStandardRef of(String aPublishingSet, String aVersion)
    {
        return new CtStandardRef(aPublishingSet.toLowerCase(Locale.ROOT) + "ct-" + aVersion);
    }


    /**
     * Whether a Trial Summary {@code TSVCDREF} value names CDISC controlled terminology
     * ({@code "CDISC"} or {@code "CDISC CT"}, surrounding whitespace ignored) — the one test the
     * run's CT selection from the Trial Summary and {@code get_codelist_attributes}
     * ({@code CDISC-CG0288}) share, so the two can never disagree about the same row
     * (PLAN-ct-packages-default-and-ts-source CQ3 (a)).
     *
     * @param aTargetVal
     *            the {@code TSVCDREF} value
     * @return {@code true} for a CDISC CT reference
     */
    public static boolean isCdiscCt(String aTargetVal)
    {
        String targetText = aTargetVal.strip();
        return "CDISC".equals(targetText) || "CDISC CT".equals(targetText);
    }
}
