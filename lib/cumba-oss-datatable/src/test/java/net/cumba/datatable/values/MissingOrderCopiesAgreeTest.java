package net.cumba.datatable.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * PLAN-bugfix-vlm-matcher-missing-ne row 1d (BF-C15), the OSS twin's share: the SAS order of a
 * missing value (every missing below every present value; two missings by their byte) is written
 * down once in {@link MissingValue#compareTotal} &mdash; the engine and the value-level matcher
 * delegate there &mdash; and once more in this module, in its own code:
 * {@link DataValueSupport#compare}. (The internal twin has two further copies, the filter's
 * {@code ConditionSupport.compareOrdering} and {@code DataTableRowComparator}; this twin has
 * neither, measured at P6, so its cross-check covers the one copy it has.) This test runs both over
 * every ordered pair with at least one missing side, drawn from every {@link MissingValue} kind, a
 * blank string, a non-blank string and a number, and asserts the same sign, so a change to one copy
 * (a kind out of byte order, a change of the ruling) reds here instead of drifting silently.
 */
class MissingOrderCopiesAgreeTest
{

    private static List<IDataValue> population()
    {
        List<IDataValue> out = new ArrayList<>();
        for (MissingValue k : MissingValue.values())
        {
            out.add(new DataValueMissing(k));
        }
        out.add(new DataValueString(""));
        out.add(new DataValueString("B"));
        out.add(new DataValueDouble(5.0));
        return out;
    }


    private static @Nullable MissingValue kindOf(IDataValue aValue)
    {
        return aValue.getValue() instanceof MissingValue m ? m : null;
    }


    @Test
    void theTwoCopiesOfTheMissingOrderAgreeOnEveryPair()
    {
        DataValueSupport dvs = new DataValueSupport();
        List<IDataValue> all = population();
        int pairs = 0;
        for (IDataValue a : all)
        {
            for (IDataValue b : all)
            {
                MissingValue ka = kindOf(a);
                MissingValue kb = kindOf(b);
                if (ka == null && kb == null)
                {
                    continue; // two present values are not the missing order's business
                }
                int expected = Integer.signum(MissingValue.compareTotal(ka, kb));
                assertEquals(expected, Integer.signum(dvs.compare(a, b)),
                        "DataValueSupport.compare " + a + " vs " + b);
                pairs++;
            }
        }
        // every value against every value, minus the 3 * 3 pairs of two present values
        int n = all.size();
        assertEquals(n * n - 9, pairs);
        assertTrue(n >= 40, "every missing kind is in the population");
    }
}
