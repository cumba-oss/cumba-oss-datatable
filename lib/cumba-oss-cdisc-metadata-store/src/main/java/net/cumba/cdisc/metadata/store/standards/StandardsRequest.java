package net.cumba.cdisc.metadata.store.standards;

import java.util.List;
import java.util.Objects;

/**
 * What a run binds the metadata store to: one standard and version, and the run's declared inputs
 * of the store path — the CT package ids and, for ADaM, the declared products in first-match-wins
 * order — and nothing else (PLAN-metadata-store-split P0, MS-Q9 (3): declared classes are not an
 * input on either path).
 *
 * @param family
 *            which product family the request binds
 * @param standard
 *            the standard ({@code sdtmig}, {@code sendig}, {@code adamig}, …)
 * @param version
 *            the standard version ({@code 3-4}, {@code 1-3}, …)
 * @param ctPackageIds
 *            SDTM / SEND: the CT packages, precedence order (the first is the configured one);
 *            CDASH: the {@code cdashct} packages, precedence order
 * @param declaredProducts
 *            ADaM: the declared products, ordered, FIRST MATCH WINS
 * @param adamCtPackageIds
 *            ADaM: the ADaM CT packages
 * @param sdtmCtPackageIds
 *            ADaM / CDASH: the SDTM CT packages, precedence order (a package the store lacks is
 *            dropped); on CDASH their head picks the codetable edition
 *            ({@code PLAN-corej-engine-cdash-metadata} CE-D5)
 */
public record StandardsRequest(Family family, String standard, String version,
        List<String> ctPackageIds, List<String> declaredProducts, List<String> adamCtPackageIds,
        List<String> sdtmCtPackageIds)
{

    /** The product family a request binds. */
    public enum Family
    {
        /** An SDTM or SEND IG with its model. */
        SDTM,
        /** The declared ADaM products. */
        ADAM,
        /**
         * A CDASH IG ({@code cdashig}), read in the CDASH mode of {@link StoreStandardsView} —
         * never as an SDTM IG ({@code PLAN-corej-engine-cdash-metadata} CE-D3).
         */
        CDASH
    }

    public StandardsRequest
    {
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(standard, "standard");
        Objects.requireNonNull(version, "version");
        ctPackageIds = List.copyOf(ctPackageIds);
        declaredProducts = List.copyOf(declaredProducts);
        adamCtPackageIds = List.copyOf(adamCtPackageIds);
        sdtmCtPackageIds = List.copyOf(sdtmCtPackageIds);
    }


    /** An SDTM / SEND request: the IG of {@code aStd} / {@code aVer} with the CT packages. */
    public static StandardsRequest sdtm(String aStd, String aVer, List<String> aCtIds)
    {
        return new StandardsRequest(Family.SDTM, aStd, aVer, aCtIds, List.of(), List.of(),
                List.of());
    }


    /**
     * A CDASH request ({@code PLAN-corej-engine-cdash-metadata} CE-D5): the CDASH IG of
     * {@code aStd} / {@code aVer} with its two CT lists kept apart, as {@link #adam} keeps them —
     * the {@code cdashct} packages precede the {@code sdtmct} packages in the codelist merge, and
     * the {@code sdtmct} head alone picks the codetable edition (one merged list would let a
     * {@code cdashct} package's date pick it).
     *
     * @param aStd
     *            the standard ({@code cdashig})
     * @param aVer
     *            its version ({@code 2-3})
     * @param aCdashCt
     *            the {@code cdashct} package ids, precedence order
     * @param aSdtmCt
     *            the {@code sdtmct} package ids, precedence order
     * @return the request
     */
    public static StandardsRequest cdash(String aStd, String aVer, List<String> aCdashCt,
            List<String> aSdtmCt)
    {
        return new StandardsRequest(Family.CDASH, aStd, aVer, aCdashCt, List.of(), List.of(),
                aSdtmCt);
    }


    /** An ADaM request: the declared products (first match wins) with the two CT lists. */
    public static StandardsRequest adam(String aStd, String aVer, List<String> aDeclaredProducts,
            List<String> aAdamCt, List<String> aSdtmCt)
    {
        return new StandardsRequest(Family.ADAM, aStd, aVer, List.of(), aDeclaredProducts, aAdamCt,
                aSdtmCt);
    }
}
