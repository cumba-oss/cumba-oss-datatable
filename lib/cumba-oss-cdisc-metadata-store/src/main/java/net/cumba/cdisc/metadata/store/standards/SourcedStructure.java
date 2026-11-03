package net.cumba.cdisc.metadata.store.standards;

import net.cumba.cdisc.metadata.store.StoredDataStructure;

/**
 * One published ADaM data structure together with the declared product that supplied it.
 *
 * <p>
 * ⚠⚠ <b>Provenance is per structure, not per answer</b>. Candidate structures for a token are
 * pooled across <em>all</em> declared products, so a single resolved list can draw its governing
 * tier from one product and the base behind it from another; the cache key on each structure keeps
 * every contributing structure traceable to the product that published it — in the logs, and in the
 * override lookups of {@link AdamStructures}, which are keyed by product precisely so they cannot
 * leak onto a like-named structure elsewhere.
 * </p>
 *
 * @param cacheKey
 *            the declaring product's {@code standards/...} cache key
 * @param structure
 *            the published structure
 */
public record SourcedStructure(String cacheKey, StoredDataStructure structure)
{

    /** {@code NAME@standards/...} — the provenance token used in log lines. */
    public String describe()
    {
        return (structure.name() == null ? "?" : structure.name()) + "@" + cacheKey;
    }
}
