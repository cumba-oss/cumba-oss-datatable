package net.cumba.datatable.impl;

// OSS-IDENTITY datatable-boolean-value: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * A BOOLEAN column answers its values in their native type: {@code getValue} is the {@link Boolean}
 * (or the {@link MissingValue}) it was given, {@code hashCodeAt} is that value's hash (the
 * {@code IDataTable.hashCodeAt} contract ties it to {@code getValue(row, col).hashCode()}), and
 * {@code getDataValue} agrees with both. The two twins answer alike (FL-b W1 finding A6-5: the OSS
 * twin answered {@code Long} 1 / 0 and {@code Long.hashCode}).
 */
class BooleanColumnValueContractTest
{

    private static CachedDataTableColumn column()
    {
        CachedDataTableColumn c = new CachedDataTableColumn(0, DataValueType.BOOLEAN);
        c.addElement(true);
        c.addElement(false);
        c.addElement(MissingValue.MIS);
        c.addElement(MissingValue.MIS_ERROR);
        c.complete();
        return c;
    }


    @Test
    void getValueAnswersTheBooleanOrTheMissingValue()
    {
        CachedDataTableColumn c = column();

        assertSame(true, c.getValue(0));
        assertSame(false, c.getValue(1));
        assertSame(MissingValue.MIS, c.getValue(2));
        assertSame(MissingValue.MIS_ERROR, c.getValue(3));
    }


    @Test
    void hashCodeAtIsTheHashOfTheValue()
    {
        CachedDataTableColumn c = column();

        assertEquals(Boolean.hashCode(true), c.hashCodeAt(0));
        assertEquals(Boolean.hashCode(false), c.hashCodeAt(1));
        assertEquals(MissingValue.MIS.hashCodeStable(), c.hashCodeAt(2));
        assertEquals(MissingValue.MIS_ERROR.hashCodeStable(), c.hashCodeAt(3));
    }


    @Test
    void getDataValueAgreesWithGetValue()
    {
        CachedDataTableColumn c = column();

        for (int r = 0; r < 2; r++)
        {
            IDataValue v = c.getDataValue(r);
            assertEquals(DataValueType.BOOLEAN, v.getType());
            assertEquals(c.getValue(r), v.getValue());
        }
        assertSame(MissingValue.MIS, c.getDataValue(2).getValue());
        assertSame(MissingValue.MIS_ERROR, c.getDataValue(3).getValue());
    }


    @Test
    void onlyTheMissingRowsAreMissing()
    {
        CachedDataTableColumn c = column();

        assertFalse(c.isMissingOrNull(0));
        assertFalse(c.isMissingOrNull(1));
        assertTrue(c.isMissingOrNull(2));
        assertTrue(c.isMissingOrNull(3));
        assertFalse(c.isEmptyOrMissing(0));
        assertFalse(c.isEmptyOrMissing(1));
        assertTrue(c.isEmptyOrMissing(2));
        assertTrue(c.isEmptyOrMissing(3));
    }
}
