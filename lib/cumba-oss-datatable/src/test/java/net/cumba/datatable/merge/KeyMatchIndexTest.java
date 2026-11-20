package net.cumba.datatable.merge;

// Contract-module copy of the implementation module's test of the same name
// (PLAN-datatable-api-for-engine-mq13 T2): the class under test moved into this module, whose
// Pitest sees only this module's tests.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.cumba.datatable.values.GroupKeyPolicy;
import net.cumba.datatable.values.GroupKeyPolicy.KeyPart;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link KeyMatchIndex}, the hand-rolled open-addressing key table and CSR postings
 * behind the key-match join ({@code PLAN-keymatch-shared-join-index}, proposals P1–P3), keyed on
 * the key identity since {@code PLAN-key-match-index-identity-rekey}.
 */
class KeyMatchIndexTest
{

    /** A present text key's identity: the text itself. */
    private static Object p(String aValue)
    {
        return new KeyPart.Present(aValue).identity();
    }


    /** The rows of {@code aKey}, in slice order; empty for a key the index does not carry. */
    private static List<Integer> rowsOf(KeyMatchIndex aIndex, int aId)
    {
        List<Integer> out = new ArrayList<>();
        if (aId == KeyMatchIndex.NOT_FOUND)
        {
            return out;
        }
        for (int pos = aIndex.start(aId); pos < aIndex.end(aId); pos++)
        {
            out.add(aIndex.row(pos));
        }
        return out;
    }


    @Test
    void groupsRowsByKeyInAscendingRowOrder()
    {
        @Nullable
        Object[] keys =
        {
                p("B"), p("A"), p("B"), null, p("A"), p("B")
        };
        KeyMatchIndex index = KeyMatchIndex.build(keys.length, r -> keys[r]);

        assertEquals(List.of(1, 4), rowsOf(index, index.find(p("A"))));
        assertEquals(List.of(0, 2, 5), rowsOf(index, index.find(p("B"))),
                "rows within a key must stay ascending — the order the old List<Long> yielded");
        assertEquals(2, index.keyCount());
        assertEquals(5, index.rowCount(), "the null-keyed row 3 takes no part in the join");
    }


    @Test
    void anAbsentKeyIsNotFound()
    {
        KeyMatchIndex index = KeyMatchIndex.build(2, r -> p("K" + r));
        assertEquals(KeyMatchIndex.NOT_FOUND, index.find(p("nope")));
        assertEquals(KeyMatchIndex.NOT_FOUND, index.findComposite(new Object[]
        {
                p("K0"), p("K1")
        }), "a composite probe never matches a single-component key");
    }


    @Test
    void anEmptyChildBuildsAnEmptyIndex()
    {
        KeyMatchIndex index = KeyMatchIndex.build(0, r -> p("x"));
        assertEquals(0, index.keyCount());
        assertEquals(0, index.rowCount());
        assertEquals(KeyMatchIndex.NOT_FOUND, index.find(p("x")));
    }


    /**
     * Enough distinct keys to grow the slot table many times over, so every probe sequence —
     * including the collisions linear probing resolves — is exercised on both the build and the
     * lookup side.
     */
    @Test
    void survivesManyGrowthsAndFindsEveryKey()
    {
        int n = 50_000;
        KeyMatchIndex index = KeyMatchIndex.build(2 * n, r -> p("S" + (r % n)));
        assertEquals(n, index.keyCount());
        for (int k = 0; k < n; k++)
        {
            assertEquals(List.of(k, k + n), rowsOf(index, index.find(p("S" + k))), "key S" + k);
        }
        assertEquals(KeyMatchIndex.NOT_FOUND, index.find(p("S" + n)));
    }


    /**
     * Key identity is the {@link KeyPart}'s own, through its identity object: a present {@code "."}
     * is not a missing value, a {@code MIS} is not a {@code MIS_A}, a character {@code "5"} is not
     * a numeric 5, the text {@code "MIS_A"} is not the marker, and a long no double holds is not
     * its rounded neighbour.
     */
    @Test
    void keyIdentityIsTheSealedKeyPartsNotARendering()
    {
        KeyPart[] parts =
        {
                new KeyPart.Present("."), KeyPart.missing(MissingValue.MIS),
                KeyPart.missing(MissingValue.MIS_A), new KeyPart.Present("MIS_A"),
                new KeyPart.Present("5"), new KeyPart.PresentNumber(5.0), KeyPart.EMPTY,
                new KeyPart.PresentNumber(0x1p53), new KeyPart.PresentExactLong((1L << 53) + 1)
        };
        Object[] keys = new Object[parts.length];
        for (int r = 0; r < parts.length; r++)
        {
            keys[r] = parts[r].identity();
        }
        KeyMatchIndex index = KeyMatchIndex.build(keys.length, r -> keys[r]);
        assertEquals(keys.length, index.keyCount(), "every one of these is its own key");
        for (int r = 0; r < keys.length; r++)
        {
            assertEquals(List.of(r), rowsOf(index, index.find(keys[r])), "key " + parts[r]);
        }
    }


    /**
     * The planted-control shape of the bijection: the identity of a zero is the canonical
     * {@code 0.0} whatever sign the value had, so a probe built from {@code -0.0} through the
     * canonicalising helper finds the {@code 0.0} key — and a raw {@code -0.0} {@link Double},
     * which no producer may hand the index, does not ({@code Double.equals} compares bits). The
     * second assertion is what makes canonical identities a precondition, not a detail.
     */
    @Test
    void aZeroIsOneKeyOnlyBecauseItsIdentityIsCanonical()
    {
        KeyMatchIndex index = KeyMatchIndex.build(1,
                r -> new KeyPart.PresentNumber(0.0).identity());
        assertEquals(List.of(0), rowsOf(index, index.find(GroupKeyPolicy.numberKeyIdentity(-0.0))));
        assertEquals(List.of(0),
                rowsOf(index, index.find(new KeyPart.PresentNumber(-0.0).identity())));
        Object rawNegativeZero = -0.0;
        assertEquals(KeyMatchIndex.NOT_FOUND, index.find(rawNegativeZero),
                "a non-canonical -0.0 is a different key: canonical identities are the contract");
    }


    @Test
    void aCompositeKeyIsFoundFromAReusedScratchArray()
    {
        String[][] rows =
        {
                {
                        "P1", "1"
                },
                {
                        "P1", "2"
                },
                {
                        "P2", "1"
                },
                {
                        "P1", "1"
                }
        };
        KeyMatchIndex index = KeyMatchIndex.build(rows.length,
                r -> new KeyMatchIndex.CompositeKey(new Object[]
                {
                        p(rows[r][0]), p(rows[r][1])
                }));
        Object[] scratch = new Object[2];
        scratch[0] = p("P1");
        scratch[1] = p("1");
        assertEquals(List.of(0, 3), rowsOf(index, index.findComposite(scratch)));
        scratch[1] = p("2");
        assertEquals(List.of(1), rowsOf(index, index.findComposite(scratch)),
                "the scratch array is reused");
        scratch[0] = p("2");
        scratch[1] = p("P1");
        assertEquals(KeyMatchIndex.NOT_FOUND, index.findComposite(scratch),
                "component order is identity");
        assertEquals(KeyMatchIndex.NOT_FOUND, index.find(p("P1")),
                "a single-component probe never matches a composite key");
    }


    /**
     * Keys whose hashes collide share one probe chain ({@code "Aa"} and {@code "BB"} have one
     * String hash, so do the composite keys built from them): each is still found, and
     * {@code key(int)} answers each id's own key and refuses an id the index does not have.
     */
    @Test
    void collidingKeysAreEachFound()
    {
        Object[][] keys =
        {
                {
                        p("Aa"), p("x")
                },
                {
                        p("BB"), p("x")
                }
        };
        assertEquals(new KeyMatchIndex.CompositeKey(keys[0].clone()).hashCode(),
                new KeyMatchIndex.CompositeKey(keys[1].clone()).hashCode());
        KeyMatchIndex index = KeyMatchIndex.build(keys.length,
                r -> new KeyMatchIndex.CompositeKey(keys[r].clone()));
        assertEquals(List.of(0), rowsOf(index, index.findComposite(keys[0].clone())));
        assertEquals(List.of(1), rowsOf(index, index.findComposite(keys[1].clone())));
        KeyMatchIndex single = KeyMatchIndex.build(2, r -> r == 0 ? p("Aa") : p("BB"));
        int bb = single.find(p("BB"));
        assertEquals(List.of(1), rowsOf(single, bb));
        assertEquals(p("BB"), single.key(bb));
        assertEquals(p("Aa"), single.key(single.find(p("Aa"))));
        assertThrows(IllegalArgumentException.class, () -> single.key(7));
    }


    @Test
    void compositeKeyEqualityIsComponentWise()
    {
        KeyMatchIndex.CompositeKey a = new KeyMatchIndex.CompositeKey(new Object[]
        {
                p("P1"), KeyPart.EMPTY.identity()
        });
        KeyMatchIndex.CompositeKey b = new KeyMatchIndex.CompositeKey(new Object[]
        {
                String.valueOf("P1".toCharArray()), ""
        });
        KeyMatchIndex.CompositeKey c = new KeyMatchIndex.CompositeKey(new Object[]
        {
                p("P1"), KeyPart.missing(MissingValue.MIS).identity()
        });
        KeyMatchIndex.CompositeKey d = new KeyMatchIndex.CompositeKey(new Object[]
        {
                p("P1"), new KeyPart.Present("MIS").identity()
        });
        assertEquals(a, b, "equal identities, distinct objects");
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c, "EMPTY and MIS are different keys (JKM R5)");
        assertNotEquals(c, d, "the marker MIS is not the text \"MIS\"");
        assertNotEquals(a, p("P1"));
        assertEquals("[P1, ]", a.toString());
    }


    /**
     * Composite keys stepping in two components at once keep their hashes apart, and every one is
     * found from one reused scratch array — which pins
     * {@link KeyMatchIndex#findComposite(Object[])} to the constructor's hash.
     * {@code Arrays.hashCode} gives 40 284 distinct hashes for these 108 000 keys (max 6 per hash);
     * the mixed hash 107 998 (max 2). The distribution is asserted before the build, so a constant
     * hash fails here instead of crawling one probe chain. This tests the mixer: the keyed merges'
     * numeric components are {@code Double} identities, which collide far less.
     */
    @Test
    void compositeKeysSteppingInTwoPartsSpreadAndAreFound()
    {
        Object[][] keys = new Object[108_000][];
        int k = 0;
        for (int subject = 0; subject < 18; subject++)
        {
            for (int copy = 0; copy < 100; copy++)
            {
                String usubjid = String.format("01-7%02d-%04d", subject, copy);
                for (int seq = 1; seq <= 60; seq++)
                {
                    keys[k++] = new Object[]
                    {
                            "STUDY1", usubjid, Integer.toString(seq)
                    };
                }
            }
        }
        Map<Integer, Integer> perHash = new HashMap<>();
        for (Object[] key : keys)
        {
            perHash.merge(new KeyMatchIndex.CompositeKey(key.clone()).hashCode(), 1, Integer::sum);
        }
        int distinct = perHash.size();
        int max = perHash.values().stream().mapToInt(Integer::intValue).max().orElseThrow();
        assertTrue(distinct >= 107_000 && max <= 3, "distinct hashes " + distinct + " of "
                + keys.length + ", max keys per hash " + max);
        KeyMatchIndex index = KeyMatchIndex.build(keys.length,
                r -> new KeyMatchIndex.CompositeKey(keys[r].clone()));
        Object[] scratch = new Object[3];
        for (int r = 0; r < keys.length; r++)
        {
            System.arraycopy(keys[r], 0, scratch, 0, 3);
            int id = index.findComposite(scratch);
            assertEquals(r, id, "key " + r);
        }
    }


    /** The composite hash is the specified mix (golden values from the plan's reference script). */
    @Test
    void compositeHashIsTheSpecifiedMix()
    {
        assertEquals(0xcf2816ba, new KeyMatchIndex.CompositeKey(new Object[]
        {
                "S1", "01-001", "1"
        }).hashCode());
        int mis = new KeyMatchIndex.CompositeKey(new Object[]
        {
                "S1", "01-001", MissingValue.MIS
        }).hashCode();
        int misA = new KeyMatchIndex.CompositeKey(new Object[]
        {
                "S1", "01-001", MissingValue.MIS_A
        }).hashCode();
        int empty = new KeyMatchIndex.CompositeKey(new Object[]
        {
                "S1", "01-001", ""
        }).hashCode();
        assertEquals(0x0fae004f, mis);
        assertEquals(0x6ae3f16e, misA);
        assertEquals(0xe241ab32, empty);
    }
}
