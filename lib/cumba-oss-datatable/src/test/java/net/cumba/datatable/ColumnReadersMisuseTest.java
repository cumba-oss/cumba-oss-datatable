package net.cumba.datatable;

// OSS-IDENTITY datatable-column-reader: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import net.cumba.datatable.values.DataValueLong;
import net.cumba.datatable.values.DataValueMissing;
import net.cumba.datatable.values.DataValueString;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * A boxing column reader names how it was misused: a typed read of another type than the reader's
 * says so before it looks at the cell, and a typed read of a missing cell says to ask
 * {@code isMissing} first - neither is reported as a cell that contradicts its type.
 */
class ColumnReadersMisuseTest
{

    /** A one-row column holding the given value. */
    private static IDataTableColumn holding(IDataValue aValue)
    {
        return new AbstractDataTableColumn(0)
        {

            @Override
            public long getRowCount()
            {
                return 1;
            }


            @Override
            public @Nullable Object getValue(long aRow)
            {
                return getDataValue(aRow).getValue();
            }


            @Override
            public IDataValue getDataValue(long aRow)
            {
                return aValue;
            }
        };
    }


    @Test
    void readOfAnotherTypeNamesBothTypes()
    {
        IColumnReader text = ColumnReaders.column(holding(new DataValueString("abc")),
                DataValueType.STRING);
        IllegalStateException asLong = assertThrows(IllegalStateException.class,
                () -> text.longValue(0));
        assertEquals("a LONG read on a STRING reader", asLong.getMessage());

        IColumnReader number = ColumnReaders.column(holding(new DataValueLong(5L)),
                DataValueType.LONG);
        IllegalStateException asString = assertThrows(IllegalStateException.class,
                () -> number.stringValue(0));
        assertEquals("a STRING read on a LONG reader", asString.getMessage());
    }


    @Test
    void readOfAMissingCellSaysToAskIsMissingFirst()
    {
        IDataValue missing = new DataValueMissing(MissingValue.MIS_A);
        IColumnReader number = ColumnReaders.column(holding(missing), DataValueType.LONG);
        IllegalStateException asLong = assertThrows(IllegalStateException.class,
                () -> number.longValue(0));
        assertEquals("row 0 is missing (" + missing + "): ask isMissing first",
                asLong.getMessage());

        IColumnReader text = ColumnReaders.column(holding(missing), DataValueType.STRING);
        IllegalStateException asString = assertThrows(IllegalStateException.class,
                () -> text.stringValue(0));
        assertEquals("row 0 is missing (" + missing + "): ask isMissing first",
                asString.getMessage());
    }
}
