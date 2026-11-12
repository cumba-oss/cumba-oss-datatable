package net.cumba.datatable.report;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/**
 * {@link PartnerRowSlab} ({@code PLAN-feature-finding-merge-view} FMV-T3): the row-major layout,
 * the {@link PartnerRowSlab#NONE} marker, the JSON round trip, and the alignment with the finding's
 * {@link RowFindingSlab} when both are built from the same occurrences in the same order.
 */
class PartnerRowSlabTest
{

    @Test
    void layout_isRowMajor_partCountPerOccurrence()
    {
        PartnerRowSlab s = new PartnerRowSlab(2, new int[]
        {
                5, -1, 7, 3
        });
        assertEquals(2, s.partCount());
        assertEquals(2, s.occurrenceCount());
        assertEquals(5, s.rowAt(0, 0));
        assertEquals(PartnerRowSlab.NONE, s.rowAt(0, 1));
        assertEquals(7, s.rowAt(1, 0));
        assertEquals(3, s.rowAt(1, 1));
        assertThrows(IndexOutOfBoundsException.class, () -> s.rowAt(2, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> s.rowAt(0, 2));
        assertThrows(IndexOutOfBoundsException.class, () -> s.rowAt(-1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> s.rowAt(0, -1));
        assertEquals("PartnerRowSlab(occurrences=2, parts=2)", s.toString());
        assertEquals(0, new PartnerRowSlab(3, null).occurrenceCount());
    }


    @Test
    void malformedStorage_isRefused()
    {
        assertThrows(IllegalArgumentException.class, () -> new PartnerRowSlab(0, new int[0]));
        assertThrows(IllegalArgumentException.class, () -> new PartnerRowSlab(2, new int[]
        {
                1, 2, 3
        }));
        assertThrows(IllegalArgumentException.class, () -> new PartnerRowSlab(1, new int[]
        {
                -2
        }));
        assertThrows(IllegalArgumentException.class, () -> PartnerRowSlab.builder(0));
        assertThrows(IllegalArgumentException.class,
                () -> PartnerRowSlab.builder(2).addRow(0, 1, 2, 3));
        assertThrows(IndexOutOfBoundsException.class,
                () -> PartnerRowSlab.builder(2).addRow(0, new int[]
                {
                        1, 2, 3
                }, 2));
        assertThrows(IndexOutOfBoundsException.class,
                () -> PartnerRowSlab.builder(2).addRow(0, new int[]
                {
                        1, 2
                }, -1));
    }


    @Test
    void jsonRoundTrip_andContentEquality() throws Exception
    {
        PartnerRowSlab s = new PartnerRowSlab(2, new int[]
        {
                5, -1, 7, 3
        });
        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(s);
        assertEquals("{\"partCount\":2,\"rows\":[5,-1,7,3]}", json);
        PartnerRowSlab back = mapper.readValue(json, PartnerRowSlab.class);
        assertEquals(s, back);
        assertEquals(s.hashCode(), back.hashCode());
        assertNotEquals(s, new PartnerRowSlab(1, s.rows()));
        assertNotEquals(s, new PartnerRowSlab(2, new int[]
        {
                5, -1, 7, 4
        }));
        assertNotEquals(s, (Object) "x");
    }


    /**
     * The slab built beside the finding's row slab from the same occurrences, in an unsorted order
     * with ties, stays aligned: occurrence {@code i}'s partner rows belong to the values at
     * position {@code i}.
     */
    @Test
    void builder_sortsLikeTheRowSlab_stableForTies()
    {
        int[] rowIndex =
        {
                9, 2, 9, 0, 2, 9
        };
        RowFindingSlab.Builder rows = RowFindingSlab.builder(1);
        PartnerRowSlab.Builder partners = PartnerRowSlab.builder(2);
        int[] columnar = new int[rowIndex.length * 2];
        for (int i = 0; i < rowIndex.length; i++)
        {
            rows.addRow(rowIndex[i], new String[]
            {
                    "v" + i
            });
            columnar[2 * i] = 100 + i;
            columnar[2 * i + 1] = i % 2 == 0 ? PartnerRowSlab.NONE : 200 + i;
            partners.addRow(rowIndex[i], columnar, 2 * i);
        }
        RowFindingSlab built = rows.build();
        PartnerRowSlab slab = partners.build();
        assertEquals(built.rowCount(), slab.occurrenceCount());
        for (int pos = 0; pos < built.rowCount(); pos++)
        {
            int i = Integer.parseInt(built.valueAt(pos, 0).substring(1));
            assertEquals(100 + i, slab.rowAt(pos, 0), "position " + pos);
            assertEquals(i % 2 == 0 ? PartnerRowSlab.NONE : 200 + i, slab.rowAt(pos, 1));
        }
        assertArrayEquals(new int[]
        {
                103, 203, 101, 201, 104, -1, 100, -1, 102, -1, 105, 205
        }, slab.rows());
        assertEquals(0, PartnerRowSlab.builder(3).build().occurrenceCount());
    }


    @Test
    void builder_growsPastItsInitialCapacity_inDescendingInput()
    {
        PartnerRowSlab.Builder b = PartnerRowSlab.builder(1);
        for (int r = 20; r > 0; r--)
        {
            b.addRow(r, r * 10);
        }
        PartnerRowSlab slab = b.build();
        assertEquals(20, slab.occurrenceCount());
        for (int pos = 0; pos < 20; pos++)
        {
            assertEquals((pos + 1) * 10, slab.rowAt(pos, 0));
        }
    }
}
