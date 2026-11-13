package net.cumba.cdisc.metadata.store.standards;

import java.util.Locale;
import java.util.function.Predicate;

/**
 * F-corej-L2-06 — the ONE copy of the SDTM domain-canonicalisation ladder, step 1 of both model
 * walks (algorithm A and B) and of every read that asks about the canonical name behind a derived
 * dataset name.
 *
 * @param effectiveDomain
 *            {@code SUPP--} / {@code SQ--} → {@code SUPPQUAL}, {@code AP--} → the stripped parent
 *            domain, else unchanged
 * @param wildcardDomain
 *            the {@code --}-substitution prefix: stripped for {@code AP--}, else the original name
 * @param addAP
 *            whether the {@code AP--} variable additions apply
 */
public record SdtmDomainCanonicalisation(String effectiveDomain, String wildcardDomain,
        boolean addAP)
{

    private static final String DOMAIN_SUPPQUAL = "SUPPQUAL";

    /**
     * Canonicalises a dataset's own (possibly derived) name.
     *
     * @param aOriginalDomain
     *            the dataset's own (possibly derived) name
     * @return its three step-1 facts
     */
    public static SdtmDomainCanonicalisation of(String aOriginalDomain)
    {
        String upper = aOriginalDomain.toUpperCase(Locale.ROOT);
        boolean addAP = false;
        String effectiveDomain = aOriginalDomain;
        String wildcardDomain = aOriginalDomain;
        if (upper.length() > 2 && (upper.startsWith("SUPP") || upper.startsWith("SQ")))
        {
            if (upper.startsWith("SQ"))
            {
                String parent = effectiveDomain.substring(2);
                if (parent.toUpperCase(Locale.ROOT).startsWith("AP"))
                {
                    addAP = true;
                }
            }
            effectiveDomain = DOMAIN_SUPPQUAL;
        }
        else if (upper.startsWith("AP") && upper.length() > 2)
        {
            effectiveDomain = aOriginalDomain.substring(2);
            wildcardDomain = effectiveDomain;
            addAP = true;
        }
        return new SdtmDomainCanonicalisation(effectiveDomain, wildcardDomain, addAP);
    }


    /**
     * Canonicalises a dataset's own name against the bound IG: as {@link #of(String)}, except that
     * an {@code AP--} name the IG defines under that name is its own domain — not stripped to its
     * parent, no {@code AP--} additions. That is SDTMIG-AP 1.0's {@code APDM} and {@code APRELSUB}
     * once an SDTMIG run reads them ({@code BaseIgView}'s Associated Persons composition): the
     * guide specifies both datasets in full, so neither is judged against the {@code DM} /
     * {@code RELSUB} walk with the Associated Persons variables placed on it.
     *
     * @param aOriginalDomain
     *            the dataset's own (possibly derived) name
     * @param aIgDefines
     *            whether the bound IG defines a dataset of that name
     * @return its three step-1 facts
     */
    public static SdtmDomainCanonicalisation of(String aOriginalDomain,
            Predicate<String> aIgDefines)
    {
        SdtmDomainCanonicalisation canon = of(aOriginalDomain);
        if (canon.addAP() && !DOMAIN_SUPPQUAL.equals(canon.effectiveDomain())
                && aIgDefines.test(aOriginalDomain))
        {
            return new SdtmDomainCanonicalisation(aOriginalDomain, aOriginalDomain, false);
        }
        return canon;
    }
}
