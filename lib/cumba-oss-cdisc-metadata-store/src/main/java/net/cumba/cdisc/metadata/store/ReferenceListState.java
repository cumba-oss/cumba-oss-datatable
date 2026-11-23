package net.cumba.cdisc.metadata.store;

/**
 * The three states of a store's reference-lists part ({@value StoreFormat#ENTRY_REF_LISTS},
 * PLAN-feature-store-iso3166-countries ISO-D3); see {@link StoredReferenceLists#state()}.
 */
public enum ReferenceListState
{
    /** The part is present and of this build's revision (or an older one): its lists are bound. */
    SEEDED,

    /** The store holds no reference-lists part: it was seeded by a build that did not know it. */
    NOT_SEEDED,

    /**
     * The part was written by a NEWER build (a revision above {@link StoredReferenceLists#REVISION}
     * ): hash-verified, never bound, so no list is served — upgrade the tool.
     */
    FROM_NEWER_READER
}
