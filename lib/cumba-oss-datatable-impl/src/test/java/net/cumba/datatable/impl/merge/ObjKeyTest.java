package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * The composite identity key: content equality over its parts, a stable text for messages, and a
 * hash that mixes every part but the last before the combine
 * ({@code PLAN-datatable-objkey-hash-spread}).
 */
class ObjKeyTest
{

    @Test
    void equalsByContent_notByArrayIdentity()
    {
        ObjKey a = new ObjKey(new Object[]
        {
                "S1", "01-001", MissingValue.MIS
        });
        ObjKey same = new ObjKey(new Object[]
        {
                "S1", "01-001", MissingValue.MIS
        });
        ObjKey other = new ObjKey(new Object[]
        {
                "S1", "01-002", MissingValue.MIS
        });
        ObjKey shorter = new ObjKey(new Object[]
        {
                "S1", "01-001"
        });
        assertEquals(a, same);
        assertEquals(a.hashCode(), same.hashCode());
        assertNotEquals(a, other);
        assertNotEquals(a, shorter);
        assertNotEquals(a, "S1");
        assertNotEquals(a, null);
        assertEquals("[S1, 01-001, .]", a.toString());
    }


    /**
     * Keys stepping in two parts at once — ordinary CDISC numbering, a subject one further on and a
     * sequence number 31 hash-steps back — keep their hashes apart. {@code Arrays.hashCode} gives
     * 40 284 distinct hashes for these 108 000 keys (max 6 per hash); the mixed hash 108 000 (max
     * 1).
     */
    @Test
    void spreadsKeysSteppingInTwoParts()
    {
        Map<Integer, Integer> perHash = new HashMap<>();
        int keys = 0;
        for (int subject = 0; subject < 18; subject++)
        {
            for (int copy = 0; copy < 100; copy++)
            {
                String usubjid = String.format("01-7%02d-%04d", subject, copy);
                for (int seq = 1; seq <= 60; seq++)
                {
                    ObjKey key = new ObjKey(new Object[]
                    {
                            "STUDY1", usubjid, Integer.toString(seq)
                    });
                    perHash.merge(key.hashCode(), 1, Integer::sum);
                    keys++;
                }
            }
        }
        int distinct = perHash.size();
        int max = perHash.values().stream().mapToInt(Integer::intValue).max().orElseThrow();
        assertTrue(distinct >= 107_000 && max <= 3,
                "distinct hashes " + distinct + " of " + keys + ", max keys per hash " + max);
    }


    /** The hash is the specified mix (golden values computed from the formula). */
    @Test
    void hashIsTheSpecifiedMix()
    {
        assertEquals(0xe241ab63, new ObjKey(new Object[]
        {
                "S1", "01-001", "1"
        }).hashCode());
        assertEquals(0x852a5f2c, new ObjKey(new Object[]
        {
                "CDISC01", "CDISC01-1001"
        }).hashCode());
        assertEquals(0xe241ab32, new ObjKey(new Object[]
        {
                "S1", "01-001", ""
        }).hashCode());
        // a single part is the last part, unmixed; no part is the seed alone
        assertEquals(31 + "S1".hashCode(), new ObjKey(new Object[]
        {
                "S1"
        }).hashCode());
        assertEquals(1, new ObjKey(new Object[0]).hashCode());
    }


    /**
     * A missing-value part hashes by its stable hash, not its enum identity hash, so the key's hash
     * is the same in every JVM; {@code MIS}, {@code MIS_A} and {@code ""} in one position stay
     * three hashes.
     */
    @Test
    void missingPartHashIsStable()
    {
        int mis = new ObjKey(new Object[]
        {
                "S1", "01-001", MissingValue.MIS
        }).hashCode();
        int misA = new ObjKey(new Object[]
        {
                "S1", "01-001", MissingValue.MIS_A
        }).hashCode();
        int empty = new ObjKey(new Object[]
        {
                "S1", "01-001", ""
        }).hashCode();
        assertEquals(0x70201772, mis);
        assertEquals(0x0e579123, misA);
        assertNotEquals(mis, misA);
        assertNotEquals(mis, empty);
        assertNotEquals(misA, empty);
    }


    /**
     * The last part enters the combine unmixed, so keys that differ only in it — the rows of one
     * subject in sorted order — differ in hash by their last parts' hashes and fill neighbouring
     * {@code HashMap} buckets. A mixed last part scattered sorted input across the table and made
     * the merge index slower than the colliding linear hash (the plan's M3 microbench).
     */
    @Test
    void lastPartEntersUnmixed()
    {
        int one = new ObjKey(new Object[]
        {
                "S1", "01-001", "1"
        }).hashCode();
        int two = new ObjKey(new Object[]
        {
                "S1", "01-001", "2"
        }).hashCode();
        int ten = new ObjKey(new Object[]
        {
                "S1", "01-001", "10"
        }).hashCode();
        int empty = new ObjKey(new Object[]
        {
                "S1", "01-001", ""
        }).hashCode();
        int mis = new ObjKey(new Object[]
        {
                "S1", "01-001", MissingValue.MIS
        }).hashCode();
        assertEquals("2".hashCode() - "1".hashCode(), two - one);
        assertEquals("10".hashCode() - "1".hashCode(), ten - one);
        assertEquals(MissingValue.MIS.hashCodeStable(), mis - empty);
    }
}
