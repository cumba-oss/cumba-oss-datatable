package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import org.jspecify.annotations.Nullable;

/**
 * The well-known values of a finding's {@code ValidationFinding.getSource()}, and the one spelling
 * of a source.
 * <p>
 * The coreJ engine writes its findings as {@value #COREJ}. Reports saved or sent before carry the
 * legacy key {@value #LEGACY_COREJ}, and they must keep working: the builders of
 * {@code ValidationFinding} and {@code ValidationRunInfo} store every source through
 * {@link #canonical(String)}, so such a report reads as {@value #COREJ} when it is opened
 * (PLAN-cleanup-corej-source-key, CJS-D1, CJS-D2). A surface that reads a source another way (a
 * cell of a report table a server built) decides whether it is coreJ's with
 * {@link #isCoreJ(String)}, which accepts both values, never by comparing against one literal.
 * </p>
 */
public final class FindingSources
{

    /** The coreJ engine's source: the stored key and the name shown. */
    public static final String COREJ = "CoreJ";

    /**
     * The legacy key older reports carry; read as {@value #COREJ}. Nothing writes it as a finding's
     * source any more.
     */
    public static final String LEGACY_COREJ = "cumba.core";

    private FindingSources()
    {
    }


    /**
     * Whether a source is the coreJ engine's.
     *
     * @param aSource
     *            the source, may be {@code null}.
     * @return {@code true} for {@value #COREJ} and for {@value #LEGACY_COREJ}.
     */
    public static boolean isCoreJ(@Nullable String aSource)
    {
        return COREJ.equals(aSource) || LEGACY_COREJ.equals(aSource);
    }


    /**
     * The one spelling of a source: a report saved or sent under {@value #LEGACY_COREJ} reads as
     * {@value #COREJ}.
     *
     * @param aSource
     *            the source, may be {@code null}.
     * @return {@value #COREJ} for either coreJ value, otherwise {@code aSource} unchanged.
     */
    public static @Nullable String canonical(@Nullable String aSource)
    {
        return isCoreJ(aSource) ? COREJ : aSource;
    }


    /**
     * The name a source is shown under; the same as {@link #canonical(String)}. No caller is left
     * in the data browser (it reads {@code getSource()}); kept for the pack's other open lanes and
     * removed in both twins by PACK W's closing cleanup (PLAN-cleanup-corej-source-key, RV-W14 M1).
     *
     * @param aSource
     *            the source, may be {@code null}.
     * @return {@value #COREJ} for either coreJ value, otherwise {@code aSource} unchanged.
     */
    public static @Nullable String displayName(@Nullable String aSource)
    {
        return canonical(aSource);
    }
}
