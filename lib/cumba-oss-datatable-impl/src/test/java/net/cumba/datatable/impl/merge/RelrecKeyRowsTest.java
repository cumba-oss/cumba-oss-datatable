package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.cumba.datatable.impl.merge.RelrecPairer.KeyRows;
import net.cumba.datatable.impl.merge.RelrecPairer.RelrecKey;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The RELREC merge's value index ({@code PLAN-shared-key-identity} P-R1: {@code int[]} CSR, the
 * engine twin's {@code RelrecRowExpander.KeyRows} shape), checked against the
 * {@code Map<key, List<rows>>} it replaced: for every key, the same rows in the same ascending
 * order, whatever the table's size (the slot table grows past its first 16 slots at the ninth key).
 * The engine carries the same test. The pairing semantics on top of it are pinned end to end by
 * {@code RelrecPairerTest} and {@code RelrecMissingKeyIdentityTest}.
 */
class RelrecKeyRowsTest
{

    /** A key per row: 3 studies (one a missing marker), 40 subjects, one skipped row in 7. */
    private static @Nullable RelrecKey keyOf(int aRow)
    {
        if (aRow % 7 == 3)
        {
            return null;
        }
        Object study = switch (aRow % 3)
        {
        case 0 -> "S1";
        case 1 -> "S2";
        default -> MissingValue.MIS_A;
        };
        return new RelrecKey(study, "SUBJ-" + (aRow % 40), aRow % 2 == 0 ? "1" : "");
    }


    @Test
    void theIndexHoldsWhatAMapOfListsWould()
    {
        int rowCount = 1000;
        Map<RelrecKey, List<Integer>> oracle = new HashMap<>();
        List<RelrecKey> firstSeen = new ArrayList<>();
        List<Object> studies = new ArrayList<>();
        for (int r = 0; r < rowCount; r++)
        {
            RelrecKey key = keyOf(r);
            if (key == null)
            {
                continue;
            }
            if (!oracle.containsKey(key))
            {
                firstSeen.add(key);
            }
            if (!studies.contains(key.study()))
            {
                studies.add(key.study());
            }
            oracle.computeIfAbsent(key, _ -> new ArrayList<>()).add(r);
        }

        KeyRows index = KeyRows.build(rowCount, RelrecKeyRowsTest::keyOf);

        assertTrue(oracle.size() > 16, "the population must outgrow the first slot table");
        assertEquals(oracle.size(), index.keyCount());
        assertEquals(studies, index.studies(), "distinct studies, first-appearance order");
        for (int id = 0; id < index.keyCount(); id++)
        {
            RelrecKey key = index.key(id);
            assertEquals(firstSeen.get(id), key, "ids run in first-appearance order");
            assertEquals(id, index.find(key));
            // an equal key built afresh finds the same id
            assertEquals(id, index.find(new RelrecKey(key.study(), key.subject(), key.value())));
            List<Integer> rows = new ArrayList<>();
            for (int pos = index.start(id); pos < index.end(id); pos++)
            {
                rows.add(index.row(pos));
            }
            assertEquals(oracle.get(key), rows, () -> "rows of " + key);
        }
    }


    @Test
    void anAbsentKeyIsNotFound()
    {
        KeyRows index = KeyRows.build(100, RelrecKeyRowsTest::keyOf);
        assertEquals(KeyRows.NOT_FOUND, index.find(new RelrecKey("S9", "SUBJ-1", "1")));
        // a missing marker never finds the text that spells it, nor another marker
        assertNotEquals(KeyRows.NOT_FOUND,
                index.find(new RelrecKey(MissingValue.MIS_A, "SUBJ-2", "1")));
        assertEquals(KeyRows.NOT_FOUND, index.find(new RelrecKey("MIS_A", "SUBJ-2", "1")));
        assertEquals(KeyRows.NOT_FOUND,
                index.find(new RelrecKey(MissingValue.MIS_B, "SUBJ-2", "1")));
    }


    @Test
    void anEmptyTableHasNoKeys()
    {
        KeyRows none = KeyRows.build(0, _ -> null);
        assertEquals(0, none.keyCount());
        assertTrue(none.studies().isEmpty());
        assertEquals(KeyRows.NOT_FOUND, none.find(new RelrecKey("S1", "SUBJ-1", "1")));

        KeyRows skipped = KeyRows.build(50, _ -> null);
        assertEquals(0, skipped.keyCount());
        assertEquals(KeyRows.NOT_FOUND, skipped.find(new RelrecKey("S1", "SUBJ-1", "1")));
    }


    @Test
    void aKeyIsEqualByItsThreeComponentsOnly()
    {
        RelrecKey key = new RelrecKey("S1", MissingValue.MIS_A, "1");
        RelrecKey same = new RelrecKey(String.valueOf("S1".toCharArray()), MissingValue.MIS_A, "1");
        assertEquals(key, same);
        assertEquals(key.hashCode(), same.hashCode());
        assertNotEquals(key, new RelrecKey("S2", MissingValue.MIS_A, "1"));
        assertNotEquals(key, new RelrecKey("S1", MissingValue.MIS_B, "1"));
        assertNotEquals(key, new RelrecKey("S1", "MIS_A", "1"));
        assertNotEquals(key, new RelrecKey("S1", MissingValue.MIS_A, "2"));
        assertNotEquals(key, (Object) "S1");
        assertEquals("(S1, " + MissingValue.MIS_A + ", 1)", key.toString());
    }


    /** Every key id of a study, in id order, read through the index's per-study slice. */
    private static List<Integer> studyKeys(KeyRows aIndex, int aOrdinal)
    {
        List<Integer> ids = new ArrayList<>();
        for (int pos = aIndex.studyKeyStart(aOrdinal); pos < aIndex.studyKeyEnd(aOrdinal); pos++)
        {
            ids.add(aIndex.studyKeyId(pos));
        }
        return ids;
    }


    @Test
    void theStudySlicesHoldEachStudysKeysInIdOrder()
    {
        KeyRows index = KeyRows.build(1000, RelrecKeyRowsTest::keyOf);
        assertEquals(3, index.studies().size());
        int total = 0;
        for (int s = 0; s < index.studies().size(); s++)
        {
            Object study = index.studies().get(s);
            assertEquals(s, index.studyOrdinal(study));
            List<Integer> expected = new ArrayList<>();
            for (int id = 0; id < index.keyCount(); id++)
            {
                if (index.key(id).study().equals(study))
                {
                    expected.add(id);
                }
            }
            assertEquals(expected, studyKeys(index, s), () -> "keys of study " + study);
            total += expected.size();
        }
        assertEquals(index.keyCount(), total, "every key sits in exactly one study slice");
        assertEquals(KeyRows.NOT_FOUND, index.studyOrdinal("S9"));
        // the text spelling a marker's name is not the marker
        assertEquals(KeyRows.NOT_FOUND, index.studyOrdinal("MIS_A"));
    }


    @Test
    void theSparseBuildIsTheDenseBuild()
    {
        KeyRows dense = KeyRows.build(1000, RelrecKeyRowsTest::keyOf);
        KeyRows sparse = KeyRows.buildSparse(1000, RelrecKeyRowsTest::keyOf);
        assertEquals(dense.keyCount(), sparse.keyCount());
        assertEquals(dense.studies(), sparse.studies());
        for (int id = 0; id < dense.keyCount(); id++)
        {
            assertEquals(dense.key(id), sparse.key(id));
            assertEquals(id, sparse.find(dense.key(id)));
            assertEquals(dense.end(id) - dense.start(id), sparse.end(id) - sparse.start(id));
            for (int k = 0; k < dense.end(id) - dense.start(id); k++)
            {
                assertEquals(dense.row(dense.start(id) + k), sparse.row(sparse.start(id) + k));
            }
        }
        for (int s = 0; s < dense.studies().size(); s++)
        {
            assertEquals(studyKeys(dense, s), studyKeys(sparse, s));
        }
        assertEquals(0, KeyRows.buildSparse(50, _ -> null).keyCount());
    }


    /**
     * Keys stepping in subject and value at once keep their hashes apart, and every one is found.
     * The plain base-31 combine gives 40 284 distinct hashes for these 108 000 keys (max 6 per
     * hash); the mixed hash 107 998 (max 2). The distribution is asserted before the build, so a
     * constant hash fails here instead of crawling one probe chain.
     */
    @Test
    void relrecKeysSteppingInTwoPartsSpread()
    {
        RelrecKey[] keys = new RelrecKey[108_000];
        int k = 0;
        for (int subject = 0; subject < 18; subject++)
        {
            for (int copy = 0; copy < 100; copy++)
            {
                String usubjid = String.format("01-7%02d-%04d", subject, copy);
                for (int seq = 1; seq <= 60; seq++)
                {
                    keys[k++] = new RelrecKey("STUDY1", usubjid, Integer.toString(seq));
                }
            }
        }
        Map<Integer, Integer> perHash = new HashMap<>();
        for (RelrecKey key : keys)
        {
            perHash.merge(key.hashCode(), 1, Integer::sum);
        }
        int distinct = perHash.size();
        int max = perHash.values().stream().mapToInt(Integer::intValue).max().orElseThrow();
        assertTrue(distinct >= 107_000 && max <= 3, "distinct hashes " + distinct + " of "
                + keys.length + ", max keys per hash " + max);
        KeyRows index = KeyRows.build(keys.length, r -> keys[r]);
        for (int r = 0; r < keys.length; r++)
        {
            RelrecKey probe = new RelrecKey(keys[r].study(), keys[r].subject(), keys[r].value());
            assertEquals(r, index.find(probe), "key " + r);
        }
    }


    /**
     * The hash is the specified mix (golden values from the plan's reference script); a missing
     * study or subject hashes by its stable hash, so the key's hash is the same in every JVM (except
     * a List subject holding a missing value, which keeps List.hashCode: gap G4).
     */
    @Test
    void relrecHashIsTheSpecifiedMix()
    {
        assertEquals(0xcf27a25b, new RelrecKey("S1", "01-001", "1").hashCode());
        assertEquals(0x7fc8b5e0, new RelrecKey(MissingValue.MIS_A, "01-001", "1").hashCode());
        assertEquals(0xb1158083, new RelrecKey("S1", MissingValue.MIS_A, "1").hashCode());
    }
}
