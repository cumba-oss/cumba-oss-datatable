package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The growable int list the merge builder's odometers and tuple lists are made of. */
class IntListTest
{

    @Test
    void addGrowsPastTheInitialCapacity_getBoundsCheck()
    {
        IntList list = new IntList(1);
        assertTrue(list.isEmpty());
        list.add(7);
        list.add(8);
        list.add(9);
        assertEquals(3, list.size());
        assertFalse(list.isEmpty());
        assertEquals(7, list.get(0));
        assertEquals(9, list.get(2));
        assertThrows(IndexOutOfBoundsException.class, () -> list.get(3));
        assertThrows(IndexOutOfBoundsException.class, () -> list.get(-1));
        list.clear();
        assertTrue(list.isEmpty());
        assertThrows(IndexOutOfBoundsException.class, () -> list.get(0));
    }


    @Test
    void truncateShortensNeverLengthens()
    {
        IntList list = new IntList();
        list.add(1);
        list.add(2);
        list.add(3);
        list.truncate(5);
        assertEquals(3, list.size(), "a larger size keeps every element");
        list.truncate(3);
        assertEquals(3, list.size(), "the size itself keeps every element");
        list.truncate(1);
        assertEquals(1, list.size());
        assertEquals(1, list.get(0));
        assertThrows(IndexOutOfBoundsException.class, () -> list.get(1));
        assertThrows(IndexOutOfBoundsException.class, () -> list.truncate(-1));
        list.truncate(0);
        assertTrue(list.isEmpty());
    }


    @Test
    void sliceEqualsComparesTheWidthsContent()
    {
        IntList list = new IntList();
        for (int v : new int[]
        {
                1, 2, 1, 2, 1, 3
        })
        {
            list.add(v);
        }
        assertTrue(list.sliceEquals(0, 2, 2), "[1, 2] and [1, 2]");
        assertFalse(list.sliceEquals(0, 4, 2), "[1, 2] and [1, 3]");
        assertFalse(list.sliceEquals(0, 1, 2), "[1, 2] and [2, 1]");
        assertTrue(list.sliceEquals(0, 4, 1), "[1] and [1]");
        assertEquals(list.sliceHash(0, 2), list.sliceHash(2, 2), "equal slices hash alike");
    }
}
