package net.cumba.cdisc.metadata.store;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableFolderReader;

/**
 * The store's codetables (the optional {@code ct/codetables.json} part,
 * PLAN-corej-engine-sdtm-increment-gaps G-350): either {@link NotSeeded} — the store was seeded
 * without a codetables folder, or by a build that did not know the part — or {@link Seeded}, the
 * identifiers read from the user's CDISC codetable mapping files. Never {@code null}. A part a
 * NEWER build's reader wrote is not bound either: it reads as {@link NotSeeded} carrying that
 * reader's revision ({@link #newerReaderRevision()}, {@code PLAN-engine-corpus-unowned-gaps} UG-4,
 * UG-D2: a line, no new state), so each surface can say so instead of "not seeded".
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
     * The value of a store whose part a newer reader wrote, which this build does not bind (UG-4).
     *
     * @param aReaderRevision
     *            the part's reader revision, above {@link CodetableFolderReader#REVISION}
     * @return the not-seeded value carrying that revision
     * @throws IllegalArgumentException
     *             for a revision this build's reader knows
     */
    static StoredCodetables fromNewerReader(int aReaderRevision)
    {
        if (aReaderRevision == 0)
        {
            throw new IllegalArgumentException("not a newer reader revision: 0");
        }
        return new NotSeeded(aReaderRevision);
    }


    /**
     * The revision of the newer reader that wrote the part, when the part exists but this build
     * does not bind it (UG-4); empty without a part and for a bound part.
     *
     * @return the newer reader's revision, or empty
     */
    default OptionalInt newerReaderRevision()
    {
        return this instanceof NotSeeded n && n.partReaderRevision() != 0
                ? OptionalInt.of(n.partReaderRevision())
                : OptionalInt.empty();
    }


    /**
     * The part's state against this build's reader revision
     * ({@link CodetableFolderReader#REVISION}).
     *
     * @return {@link CodetableState#NOT_SEEDED} without the part, {@link CodetableState#OUTDATED}
     *         when an older reader revision wrote it, {@link CodetableState#SEEDED} otherwise
     */
    CodetableState state();

    /**
     * No codetables part this build binds: none in the store ({@code partReaderRevision} 0), or one
     * a newer build's reader wrote ({@code partReaderRevision} above
     * {@link CodetableFolderReader#REVISION}; UG-4) — verified, left alone, never bound. Either way
     * {@link CodetableState#NOT_SEEDED}, so no switch over the state changes meaning.
     *
     * @param partReaderRevision
     *            0 without a part, else the newer reader's revision that wrote it
     */
    record NotSeeded(int partReaderRevision) implements StoredCodetables
    {

        static final NotSeeded INSTANCE = new NotSeeded(0);

        /** Refuses a revision this build's reader knows (other than 0, no part). */
        public NotSeeded
        {
            if (partReaderRevision != 0 && partReaderRevision <= CodetableFolderReader.REVISION)
            {
                throw new IllegalArgumentException(
                        "not a newer reader revision: " + partReaderRevision);
            }
        }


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
