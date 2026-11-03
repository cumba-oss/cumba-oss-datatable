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
 *            SDTM / SEND: the CT packages, precedence order (the first is the configured one)
 * @param declaredProducts
 *            ADaM: the declared products, ordered, FIRST MATCH WINS
 * @param adamCtPackageIds
 *            ADaM: the ADaM CT packages
 * @param sdtmCtPackageIds
 *            ADaM: the SDTM CT fallback packages (a package the store lacks is dropped)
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
        ADAM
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


    /** An ADaM request: the declared products (first match wins) with the two CT lists. */
    public static StandardsRequest adam(String aStd, String aVer, List<String> aDeclaredProducts,
            List<String> aAdamCt, List<String> aSdtmCt)
    {
        return new StandardsRequest(Family.ADAM, aStd, aVer, List.of(), aDeclaredProducts, aAdamCt,
                aSdtmCt);
    }
}
