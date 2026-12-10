package net.cumba.cdisc.metadata.store.seed;

import net.cumba.cdisc.metadata.store.StoreProvenance;
import net.cumba.cdisc.metadata.store.StoredCodetables;

/**
 * The {@value #SOURCE} provenance line, shared by the seed ({@link SeedRun}) and the
 * codetables-only update ({@link StoreCodetablesUpdate}), so the two paths write the same line for
 * the same part (PLAN-feature-settings-rework SRW-C10). Its fetched-at component is empty, as for
 * every line the store ships beside the products: the line describes the part, and the part carries
 * no time.
 */
final class CodetablesProvenance
{

    /** The provenance source of the codetables line. */
    static final String SOURCE = "store-codetables";

    private CodetablesProvenance()
    {
    }


    /**
     * The line for a codetables part.
     *
     * @param aCodetables
     *            the part the store holds
     * @return the {@value #SOURCE} line
     */
    static StoreProvenance line(StoredCodetables.Seeded aCodetables)
    {
        return new StoreProvenance(SOURCE, ref(aCodetables), "");
    }


    /**
     * {@code sha256:<part> editions:<id@date,…> reader:<n>}.
     *
     * @param aCodetables
     *            the part the store holds
     * @return the line's ref
     */
    static String ref(StoredCodetables.Seeded aCodetables)
    {
        return "sha256:" + aCodetables.partSha256() + " editions:"
                + String.join(",", aCodetables.editions().stream()
                        .map(e -> e.id() + "@" + e.edition()).toList())
                + " reader:" + aCodetables.readerRevision();
    }
}
