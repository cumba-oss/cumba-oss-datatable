package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/** The composite identity key: content equality over its parts, a stable text for messages. */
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
}
