package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.Arrays;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * A composite key over identity objects (a {@link String} or a {@code MissingValue} per component,
 * as {@code RelrecLinks.keyCell} classifies a cell), its hash computed once and compared first. A
 * class and not a record: a record's generated {@code equals} would compare the array by identity.
 *
 * <p>
 * Every part's hash but the last is mixed (MurmurHash3 {@code fmix32}) before the base-31 combine —
 * {@link Arrays#hashCode(Object[])} is linear in the parts and collides on keys stepping in two
 * parts at once, such as a subject one further on with a sequence number 31 hash-steps back
 * ({@code PLAN-datatable-objkey-hash-spread}). The last part, the pointer token of a merge key,
 * enters unmixed: the rows of one subject in sorted order then fill neighbouring {@code HashMap}
 * buckets, and a mixed last part, scattering them over the whole table, measured slower than the
 * colliding linear hash. A missing-value part hashes by {@link MissingValue#hashCodeStable()}, so
 * the hash is the same in every JVM.
 * </p>
 */
final class ObjKey
{

    private final Object[] parts;

    private final int hash;

    /**
     * @param aParts
     *            the components; owned by the key from here on.
     */
    ObjKey(Object[] aParts)
    {
        parts = aParts;
        int h = 1;
        int last = aParts.length - 1;
        for (int i = 0; i < last; i++)
        {
            h = 31 * h + mix(partHash(aParts[i]));
        }
        hash = last < 0 ? h : 31 * h + partHash(aParts[last]);
    }


    /** A part's own hash; a missing value's is stable across JVMs (its enum hash is not). */
    private static int partHash(@Nullable Object aPart)
    {
        if (aPart == null)
        {
            return 0;
        }
        return aPart instanceof MissingValue missing ? missing.hashCodeStable() : aPart.hashCode();
    }


    /** MurmurHash3's 32-bit finaliser: every input bit reaches every output bit. */
    private static int mix(int aHash)
    {
        int h = aHash;
        h ^= h >>> 16;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        h *= 0xc2b2ae35;
        return h ^ (h >>> 16);
    }


    @Override
    public boolean equals(@Nullable Object aOther)
    {
        return aOther instanceof ObjKey other && other.hash == hash
                && Arrays.equals(parts, other.parts);
    }


    @Override
    public int hashCode()
    {
        return hash;
    }


    @Override
    public String toString()
    {
        return Arrays.toString(parts);
    }
}
