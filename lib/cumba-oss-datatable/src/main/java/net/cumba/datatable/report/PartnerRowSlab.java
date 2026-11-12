package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * The partner record of each merged part, per row occurrence of a finding
 * ({@code PLAN-feature-finding-merge-view} FMV-R4): one {@code int} per part per occurrence, the
 * partner's <b>real</b> row (its record in the member, {@code IDataTable.getRealRowIndex}), or
 * {@link #NONE} where the part supplied no record on that occurrence <b>or</b> the part's partner
 * is not recorded (a SUPP part, a split-domain union part —
 * {@code FindingMergePart.partnerRecorded} tells the two apart).
 *
 * <h2>Layout</h2>
 *
 * <pre>
 *   rows = [ p(0,0), p(0,1), …, p(0,P-1),
 *            p(1,0), …,
 *            p(N-1,0), …, p(N-1,P-1) ]      (row-major, partCount P per occurrence)
 * </pre>
 *
 * <p>
 * Aligned 1:1 with the finding's {@link RowFindingSlab} — occurrence {@code i} here is occurrence
 * {@code i} there — and its parts with {@link FindingMerge#getParts()}. {@link Builder} sorts by
 * the occurrence's row index exactly as {@link RowFindingSlab.Builder} does (stable), so the two
 * built from the same occurrences in the same order stay aligned. 4 bytes per part per occurrence;
 * no object per occurrence. Immutable; {@link #equals(Object)} compares content.
 * </p>
 */
public final class PartnerRowSlab
{

    /** The marker of an occurrence without a recorded partner record for a part. */
    public static final int NONE = -1;

    private final int partCount;

    private final int[] rows;

    /**
     * Create a slab from its raw storage; this is also the JSON creator. The array is kept as
     * given, not copied.
     *
     * @param aPartCount
     *            the number of parts per occurrence, at least 1.
     * @param aRows
     *            the partner rows, row-major, {@code aPartCount} per occurrence; {@code null} for
     *            none.
     * @throws IllegalArgumentException
     *             for a part count below 1, an array whose length is not a multiple of it, or a row
     *             below {@link #NONE}.
     */
    @JsonCreator
    public PartnerRowSlab(@JsonProperty("partCount") int aPartCount,
            @JsonProperty("rows") int @Nullable [] aRows)
    {
        if (aPartCount < 1)
        {
            throw new IllegalArgumentException("partCount must be >= 1, is " + aPartCount);
        }
        int[] r = aRows != null ? aRows : new int[0];
        if (r.length % aPartCount != 0)
        {
            throw new IllegalArgumentException("rows length %d is not a multiple of partCount %d"
                    .formatted(r.length, aPartCount));
        }
        for (int i = 0; i < r.length; i++)
        {
            if (r[i] < NONE)
            {
                throw new IllegalArgumentException(
                        "rows[%d] is %d; a partner row is >= 0 or %d".formatted(i, r[i], NONE));
            }
        }
        partCount = aPartCount;
        rows = r;
    }


    /**
     * The number of parts per occurrence.
     *
     * @return the part count.
     */
    @JsonProperty("partCount")
    public int partCount()
    {
        return partCount;
    }


    /**
     * The number of occurrences.
     *
     * @return the occurrence count.
     */
    public int occurrenceCount()
    {
        return rows.length / partCount;
    }


    /**
     * The partner row of a part on an occurrence.
     *
     * @param aPos
     *            the occurrence's position (as in the finding's {@link RowFindingSlab}).
     * @param aPart
     *            the part's index in {@link FindingMerge#getParts()}.
     * @return the partner's real row, or {@link #NONE}.
     * @throws IndexOutOfBoundsException
     *             for an invalid position or part.
     */
    public int rowAt(int aPos, int aPart)
    {
        if (aPart < 0 || aPart >= partCount || aPos < 0 || aPos >= occurrenceCount())
        {
            throw new IndexOutOfBoundsException("occurrence %d, part %d of %d x %d".formatted(aPos,
                    aPart, occurrenceCount(), partCount));
        }
        return rows[aPos * partCount + aPart];
    }


    /**
     * The row-major partner rows, for the JSON form only (internal storage, not copied); readers
     * use {@link #rowAt}.
     *
     * @return the rows.
     */
    @JsonProperty("rows")
    int[] rows()
    {
        return rows;
    }


    @Override
    public boolean equals(Object aObj)
    {
        return this == aObj || (aObj instanceof PartnerRowSlab other && partCount == other.partCount
                && Arrays.equals(rows, other.rows));
    }


    @Override
    public int hashCode()
    {
        return 31 * partCount + Arrays.hashCode(rows);
    }


    @Override
    public String toString()
    {
        return "PartnerRowSlab(occurrences=%d, parts=%d)".formatted(occurrenceCount(), partCount);
    }


    /**
     * A builder for a slab with the given part count.
     *
     * @param aPartCount
     *            the number of parts per occurrence, at least 1.
     * @return the builder.
     */
    public static Builder builder(int aPartCount)
    {
        return new Builder(aPartCount);
    }

    /**
     * Collects (row index, partner rows) occurrences in any order and builds the slab sorted by the
     * row index, stable for ties — the order {@link RowFindingSlab.Builder#build()} gives the same
     * occurrences. Not thread-safe.
     */
    public static final class Builder
    {

        private final int partCount;

        private int[] rowIndices = new int[8];

        private int[] partners;

        private int size;

        Builder(int aPartCount)
        {
            if (aPartCount < 1)
            {
                throw new IllegalArgumentException("partCount must be >= 1, is " + aPartCount);
            }
            partCount = aPartCount;
            partners = new int[8 * aPartCount];
        }


        /**
         * Appends an occurrence, reading its partner rows from a larger array (the engine's
         * columnar collection, no array per occurrence).
         *
         * @param aRowIndex
         *            the occurrence's row index (as given to the finding's row slab).
         * @param aSource
         *            the array holding the partner rows.
         * @param aOffset
         *            the index of the occurrence's first partner row in {@code aSource}.
         * @return this builder.
         * @throws IndexOutOfBoundsException
         *             when {@code aSource} holds fewer than {@code partCount} rows from
         *             {@code aOffset}.
         */
        public Builder addRow(int aRowIndex, int[] aSource, int aOffset)
        {
            if (aOffset < 0 || aOffset + partCount > aSource.length)
            {
                throw new IndexOutOfBoundsException("offset %d + %d parts exceeds %d"
                        .formatted(aOffset, partCount, aSource.length));
            }
            if (size == rowIndices.length)
            {
                rowIndices = Arrays.copyOf(rowIndices, size * 2);
                partners = Arrays.copyOf(partners, size * 2 * partCount);
            }
            rowIndices[size] = aRowIndex;
            System.arraycopy(aSource, aOffset, partners, size * partCount, partCount);
            size++;
            return this;
        }


        /**
         * Appends an occurrence.
         *
         * @param aRowIndex
         *            the occurrence's row index.
         * @param aPartnerRows
         *            its partner rows, one per part.
         * @return this builder.
         * @throws IllegalArgumentException
         *             when the count is not the part count.
         */
        public Builder addRow(int aRowIndex, int... aPartnerRows)
        {
            if (aPartnerRows.length != partCount)
            {
                throw new IllegalArgumentException(
                        "partner rows length must equal partCount=" + partCount);
            }
            return addRow(aRowIndex, aPartnerRows, 0);
        }


        /**
         * Finalise and return the slab, sorted by row index ascending (stable for ties).
         *
         * @return the slab.
         */
        public PartnerRowSlab build()
        {
            Integer[] order = new Integer[size];
            for (int i = 0; i < size; i++)
            {
                order[i] = i;
            }
            Arrays.sort(order, (a, b) -> Integer.compare(rowIndices[a], rowIndices[b]));
            int[] out = new int[size * partCount];
            for (int i = 0; i < size; i++)
            {
                System.arraycopy(partners, order[i] * partCount, out, i * partCount, partCount);
            }
            return new PartnerRowSlab(partCount, out);
        }
    }
}
