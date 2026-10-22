package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.cumba.datatable.values.DataValueType;
import org.junit.jupiter.api.Test;

/** The two join-key kinds: text is one, LONG and DOUBLE the other, every other type neither. */
class ColumnKindTest
{

    @Test
    void stringIsCharacter_longAndDoubleAreNumeric_othersAreNeither()
    {
        assertEquals(ColumnKind.CHARACTER, ColumnKind.of(DataValueType.STRING));
        assertEquals(ColumnKind.NUMERIC, ColumnKind.of(DataValueType.LONG));
        assertEquals(ColumnKind.NUMERIC, ColumnKind.of(DataValueType.DOUBLE));
        assertNull(ColumnKind.of(DataValueType.BOOLEAN));
        assertNull(ColumnKind.of(DataValueType.MISSING));
        assertTrue(ColumnKind.isNumeric(DataValueType.LONG));
        assertTrue(ColumnKind.isNumeric(DataValueType.DOUBLE));
        assertFalse(ColumnKind.isNumeric(DataValueType.STRING));
        assertFalse(ColumnKind.isNumeric(DataValueType.BOOLEAN));
    }
}
