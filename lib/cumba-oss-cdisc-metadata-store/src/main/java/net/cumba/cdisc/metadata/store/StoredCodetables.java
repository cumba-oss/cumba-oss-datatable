package net.cumba.cdisc.metadata.store;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableFolderReader;

/**
 * The store's codetables (the optional {@code ct/codetables.json} part,
 * PLAN-corej-engine-sdtm-increment-gaps G-350): either {@link NotSeeded} — the store was seeded
 * without a codetables folder, or by a build that did not know the part — or {@link Seeded}, the
 * identifiers read from the user's CDISC codetable mapping files. Never {@code null}.
 *
 * <p>
 * ⚠ {@link CodetableState#NOT_SEEDED} is decided by the part's PRESENCE only, never by a provenance
 * line: an older build that re-seeds a shared store carries the baseline's provenance (the
 * {@code store-codetables} line included) while it drops the part.
 * </p>
 */
public sealed interface StoredCodetables permits StoredCodetables.NotSeeded, StoredCodetables.Seeded
{

    /**
     * The value of a store without the part.
     *
     * @return the not-seeded value
     */
    static StoredCodetables notSeeded()
    {
        return NotSeeded.INSTANCE;
    }


    /**
     * The part's state against this build's reader revision
     * ({@link CodetableFolderReader#REVISION}).
     *
     * @return {@link CodetableState#NOT_SEEDED} without the part, {@link CodetableState#OUTDATED}
     *         when an older reader revision wrote it, {@link CodetableState#SEEDED} otherwise
     */
    CodetableState state();

    /** No codetables part in the store. */
    record NotSeeded() implements StoredCodetables
    {

        static final NotSeeded INSTANCE = new NotSeeded();

        @Override
        public CodetableState state()
        {
            return CodetableState.NOT_SEEDED;
        }
    }


    /**
     * The codetables part.
     *
     * @param readerRevision
     *            the {@link CodetableFolderReader#REVISION} of the reader that projected the files
     * @param editions
     *            the editions, sorted by id then date; each (id, edition) at most once
     * @param sources
     *            the files read, sorted by file name
     */
    record Seeded(int readerRevision, List<CodetableEdition> editions,
            List<CodetableSource> sources) implements StoredCodetables
    {

        /** Validates the revision and the edition identity; sorts both lists. */
        public Seeded
        {
            if (readerRevision < 0)
            {
                throw new IllegalArgumentException("negative reader revision " + readerRevision);
            }
            editions = List.copyOf(Objects.requireNonNull(editions, "editions").stream()
                    .sorted(CodetableEdition.ORDER).toList());
            for (int i = 1; i < editions.size(); i++)
            {
                if (CodetableEdition.ORDER.compare(editions.get(i - 1), editions.get(i)) == 0)
                {
                    throw new IllegalArgumentException("duplicate codetable edition "
                            + editions.get(i).id() + "@" + editions.get(i).edition());
                }
            }
            sources = List.copyOf(Objects.requireNonNull(sources, "sources").stream()
                    .sorted(Comparator.comparing(CodetableSource::file)).toList());
        }


        @Override
        public CodetableState state()
        {
            return readerRevision < CodetableFolderReader.REVISION ? CodetableState.OUTDATED
                    : CodetableState.SEEDED;
        }


        /**
         * The editions of one codetable, oldest first.
         *
         * @param aId
         *            the codetable id, upper case
         * @return its editions; empty when the part holds none
         */
        public List<CodetableEdition> editionsOf(String aId)
        {
            return editions.stream().filter(e -> e.id().equals(aId)).toList();
        }


        /**
         * The lowercase sha256 hex of the part's bytes as the writer writes them — what the
         * {@code store-codetables} provenance line records.
         *
         * @return the part digest
         */
        public String partSha256()
        {
            return StoreFormat.sha256(CodetablesPart.encode(this));
        }
    }
}
