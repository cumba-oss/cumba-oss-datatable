package net.cumba.cdisc.metadata.store.standards;

import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import net.cumba.cdisc.metadata.store.standards.Provenance.Source;
import net.cumba.cdisc.metadata.store.standards.Provenance.Tier;
import org.jspecify.annotations.Nullable;

/**
 * The {@code AP--} (Associated Persons) class inheritance (Python
 * {@code _get_associated_persons_inherit_class}): an Associated Persons dataset carries an
 * {@code APID} column, and its class is inherited from the parent domain named by its {@code AP}
 * suffix ({@code APLB} → {@code LB}).
 *
 * <p>
 * A higher-order value function over the caller's ladder and parent lookup, so the engine's scope
 * ladder (over its provider and its dataset resolver) and the define enrichment (over the
 * document's heads) share one body.
 * </p>
 *
 * <p>
 * ⚠ Applied only after the caller's ladder answered nothing, matching Python's order; single-level:
 * the parent is classified by the ladder alone, never by a second inheritance step. The
 * {@code DOMAIN} column must be present — Python derives the suffix from the {@code DOMAIN} value,
 * which is absent without the column — which also guarantees the head's CDISC domain is the
 * {@code DOMAIN} value, not a member-name fallback, so {@code substring(2)} is the true suffix.
 * </p>
 */
public final class AssociatedPersons
{

    private AssociatedPersons()
    {
    }


    /**
     * The {@code AP--} predicate: the head has an {@code APID} and a {@code DOMAIN} column (matched
     * as the head matches its names) and a CDISC domain of at least four characters starting
     * {@code AP}, ignoring case.
     */
    public static boolean isAssociatedPersons(HeadFacts aHead)
    {
        String domain = aHead.cdiscDomain();
        return aHead.hasColumn("APID") && aHead.hasColumn("DOMAIN") && domain != null
                && domain.length() >= 4 && domain.toUpperCase(Locale.ROOT).startsWith("AP");
    }


    /**
     * The parent domain an {@code AP--} head inherits its class from ({@code APLB} → {@code LB}),
     * or {@code null} when the head is no {@code AP--} dataset.
     */
    public static @Nullable String parentDomainOf(HeadFacts aHead)
    {
        String domain = aHead.cdiscDomain();
        return isAssociatedPersons(aHead) && domain != null ? domain.substring(2) : null;
    }


    /**
     * The class of {@code aHead}: the caller's ladder first; when it answers nothing and the head
     * is an {@code AP--} dataset, the ladder's class of the parent the caller looks up.
     *
     * @param aHead
     *            the dataset's head
     * @param aLadder
     *            the caller's class ladder over a head
     * @param aParent
     *            looks up the head the parent domain is classified by: the parent dataset's head,
     *            or one the caller makes when the study has no such dataset — the engine's
     *            {@code ScopeClassLadder} makes a head keyed by the parent's code over the
     *            {@code AP--} dataset's own columns (G-610), so its ladder's code-keyed tiers
     *            classify an absent parent; {@code null} leaves the class undetermined
     * @return the class — with no provenance when the caller's ladder answered (its tier is the
     *         caller's), {@link Tier#AP_PARENT} with {@link Source#HEAD} when inherited, from a
     *         parent dataset's head or a caller-made code head alike; {@link Answer#none()} when
     *         neither answered. ⚑ {@code HEAD} reads "inherited via the head" (the head's
     *         {@code AP} suffix named the parent): the parent's own tier and source are
     *         deliberately not carried, because the caller's ladder answers a plain class — the
     *         engine's goes through {@code MetadataProvider.getDatasetClass}, which returns no
     *         provenance — and nothing reads provenance yet; for the same reason a code head has no
     *         source of its own
     */
    public static Answer<Optional<String>> inheritClass(HeadFacts aHead,
            Function<HeadFacts, @Nullable String> aLadder,
            Function<String, @Nullable HeadFacts> aParent)
    {
        String own = aLadder.apply(aHead);
        if (own != null)
        {
            // the caller's ladder answered: its tier is the caller's to know, not this step's
            return new Answer<>(Optional.of(own), null);
        }
        String parentDomain = parentDomainOf(aHead);
        if (parentDomain != null)
        {
            HeadFacts parent = aParent.apply(parentDomain);
            if (parent != null)
            {
                String inherited = aLadder.apply(parent);
                if (inherited != null)
                {
                    return Answer.of(inherited, Provenance.of(Tier.AP_PARENT, Source.HEAD));
                }
            }
        }
        return Answer.none();
    }
}
