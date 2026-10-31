package net.cumba.datatable.impl.databuffer;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.cumba.datatable.values.DataValueType;
import org.junit.jupiter.api.Test;

class DefaultDataBufferFactoryTest
{

    private static final DefaultDataBufferFactory FACTORY = DefaultDataBufferFactory.INSTANCE;

    @Test
    void testCreateColumnBufferDouble()
    {
        assertTrue(FACTORY.createColumnBuffer(DataValueType.DOUBLE) instanceof DataBufferDouble);
    }


    @Test
    void testCreateColumnBufferLong()
    {
        assertTrue(FACTORY.createColumnBuffer(DataValueType.LONG) instanceof DataBufferLong);
    }


    @Test
    void testCreateColumnBufferBoolean()
    {
        // FL-b W1 A6-5: an any-object buffer that answers the Boolean it was given, as internal
        assertTrue(FACTORY.createColumnBuffer(DataValueType.BOOLEAN) instanceof DataBufferObject);
    }


    @Test
    void testCreateColumnBufferString()
    {
        assertTrue(FACTORY.createColumnBuffer(DataValueType.STRING) instanceof DataBufferObject);
    }


    @Test
    void testCreateColumnBufferOther()
    {
        assertTrue(FACTORY.createColumnBuffer(DataValueType.OTHER) instanceof DataBufferObject);
    }


    @Test
    void testCreateColumnBufferMissing()
    {
        assertTrue(FACTORY.createColumnBuffer(DataValueType.MISSING) instanceof DataBufferObject);
    }


    @Test
    void testCreateColumnBufferNull()
    {
        assertTrue(FACTORY.createColumnBuffer(null) instanceof DataBufferObject);
    }


    @Test
    void testCreateForRangeFitsInInt()
    {
        // Both endpoints fit comfortably inside int range -> int-backed buffer.
        assertTrue(FACTORY.createForRange(0, 100) instanceof DataBufferInt);
    }


    @Test
    void testCreateForRangeMinAtIntMinForcesLong()
    {
        // aMin == Integer.MIN_VALUE collides with the int missing sentinel -> long-backed.
        assertTrue(FACTORY.createForRange(Integer.MIN_VALUE, 0) instanceof DataBufferLong);
    }


    @Test
    void testCreateForRangeJustAboveIntMinFitsInt()
    {
        assertTrue(FACTORY.createForRange((long) Integer.MIN_VALUE + 1,
                Integer.MAX_VALUE) instanceof DataBufferInt);
    }


    @Test
    void testCreateForRangeMaxBeyondIntForcesLong()
    {
        assertTrue(
                FACTORY.createForRange(0, (long) Integer.MAX_VALUE + 1) instanceof DataBufferLong);
    }


    @Test
    void testCreateForRangeMaxAtIntMaxFitsInt()
    {
        assertTrue(FACTORY.createForRange(1, Integer.MAX_VALUE) instanceof DataBufferInt);
    }


    @Test
    void testCreateForRangeInvertedThrows()
    {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> FACTORY.createForRange(10, 5));
        assertTrue(ex.getMessage().contains("10"));
        assertTrue(ex.getMessage().contains("5"));
    }
}
