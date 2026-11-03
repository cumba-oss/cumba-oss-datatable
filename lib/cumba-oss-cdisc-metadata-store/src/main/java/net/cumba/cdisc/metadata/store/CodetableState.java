package net.cumba.cdisc.metadata.store;

/** The three states of a store's codetables part; see {@link StoredCodetables#state()}. */
public enum CodetableState
{
    /** The part is present and was read by this build's reader revision (or a newer one). */
    SEEDED,

    /** The store holds no codetables part: it was seeded without a codetables folder. */
    NOT_SEEDED,

    /** The part was written by an older reader revision: re-seed with the codetables folder. */
    OUTDATED
}
