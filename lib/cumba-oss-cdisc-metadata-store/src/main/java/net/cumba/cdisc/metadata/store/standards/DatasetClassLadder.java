package net.cumba.cdisc.metadata.store.standards;

import java.util.Optional;
import java.util.Set;
import net.cumba.cdisc.metadata.store.standards.Provenance.Source;
import net.cumba.cdisc.metadata.store.standards.Provenance.Tier;
import org.jspecify.annotations.Nullable;

/**
 * The dataset class ladder (Fix #55 / #60 / #41, FU-4), the one composition body for the store and
 * the non-store paths. Numbered as the engine numbers it:
 *
 * <ol>
 * <li><b>tier 1</b> — the class the dataset's own metadata library declares (Define-XML
 * {@code def:Class}, or the IG view's class on the store path); computed by the caller, who holds
 * that library;</li>
 * <li><b>tier 2</b> — the product reverse walk ({@link StandardsView#productClass}), the only
 * store-bound tier; skipped when there is no bound view;</li>
 * <li><b>tier 2.5</b> — the curated {@link DomainClassMap} ({@link Source#BUILT_IN});</li>
 * <li><b>tier 3</b> — Fix #41's {@link CustomDomainClassDetector} over the head's columns, the
 * CDISC code as the topic-variable prefix ({@link Source#HEAD});</li>
 * <li><b>{@code ADAM OTHER}</b> — on an ADaM run, a dataset carrying none of the BDS / OCCDS
 * structural indicator columns ({@link AdamDataStructureDetector#hasNoStructureIndicators}).</li>
 * </ol>
 *
 * <p>
 * ⚠ The ladder runs with no store too (a Define-XML library, a test library, a degraded run): those
 * callers pass {@code aView = null}, and only tier 2 is skipped. One body serves both, so the class
 * a rule is scoped by does not depend on whether a store was bound.
 * </p>
 */
public final class DatasetClassLadder
{

    /**
     * FU-4: the synthetic class token for a genuinely structure-less ADaM dataset, so rules scoping
     * {@code Scope.Classes.Include:["ADAM OTHER"]} can still reach it.
     */
    public static final String CLASS_ADAM_OTHER = "ADAM OTHER";

    private DatasetClassLadder()
    {
    }


    /**
     * Classifies one dataset.
     *
     * @param aTier1Class
     *            the class the dataset's own metadata library declares, or {@code null}/empty when
     *            it declares none
     * @param aFamily
     *            the run's standard family ({@code sdtm} / {@code send} / {@code adam}), or
     *            {@code null} when unknown (the domain-class map then scans every family)
     * @param aCdiscDomain
     *            the dataset's CDISC domain code
     * @param aColumns
     *            the effective column names (the dataset's own when the caller has them, else its
     *            metadata library's)
     * @param aView
     *            the bound standards view, or {@code null} on a path with no store
     * @return the class with the tier that answered, or {@link Answer#none()} when no tier did
     */
    public static Answer<Optional<String>> classOf(@Nullable String aTier1Class,
            @Nullable String aFamily, String aCdiscDomain, Set<String> aColumns,
            @Nullable StandardsView aView)
    {
        if (aTier1Class != null && !aTier1Class.isEmpty())
        {
            return Answer.of(aTier1Class, Provenance.of(Tier.STUDY_LIBRARY, Source.DECLARED));
        }
        if (aView != null)
        {
            Answer<Optional<String>> product = aView.productClass(aCdiscDomain);
            if (product.value().isPresent())
            {
                return product;
            }
        }
        String mapped = DomainClassMap.getInstance().classFor(aFamily, aCdiscDomain);
        if (mapped != null)
        {
            return Answer.of(mapped, Provenance.of(Tier.BUILT_IN_MAP, Source.BUILT_IN));
        }
        String sniffed = CustomDomainClassDetector.detectClass(aColumns, aCdiscDomain);
        if (sniffed != null)
        {
            return Answer.of(sniffed, Provenance.of(Tier.SNIFFED, Source.HEAD));
        }
        if ("adam".equals(aFamily) && AdamDataStructureDetector.hasNoStructureIndicators(aColumns))
        {
            return Answer.of(CLASS_ADAM_OTHER, Provenance.of(Tier.ADAM_OTHER, Source.HEAD));
        }
        return Answer.none();
    }


    /**
     * The {@code DomainClassMap} standard family of a standard name: {@code send} / {@code sdtm} /
     * {@code adam} by prefix, ignoring case; {@code null} for an unknown or absent standard.
     */
    public static @Nullable String familyOf(@Nullable String aStandard)
    {
        if (aStandard == null)
        {
            return null;
        }
        String n = aStandard.toLowerCase(java.util.Locale.ROOT);
        if (n.startsWith("send"))
        {
            return "send";
        }
        if (n.startsWith("sdtm"))
        {
            return "sdtm";
        }
        if (n.startsWith("adam"))
        {
            return "adam";
        }
        return null;
    }
}
