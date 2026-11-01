package net.cumba.datatable.provider.cdt;

// OSS-IDENTITY datatable-sas-calendar: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import net.cumba.datatable.IDataTable;
import org.junit.jupiter.api.Test;

/**
 * CDT dates in SAS's calendar (PLAN-feature-formats-catalogs FC1-Q3): SAS counts the years
 * divisible by 4000 as common years, so 01MAR4000 is day 745154 and 31DEC9999 (the usual "open end"
 * sentinel) day 2936547 — both read and written exactly, a round trip text → count → text is the
 * identity, and 4000-02-29, a date SAS does not have, fails as any invalid CDT date does.
 */
class CdtSasCalendarTest
{

    private static final String DATES = """
            dataset T
            col D type=Date
            col DT type=DateTime
            ---
            9999-12-31 | 9999-12-31T23:59:59
            4000-03-01 | 4000-03-01T00:00:00
            4000-02-28 | 4000-02-28T12:00:00
            ---
            """;

    @Test
    void sasCalendarDatesReadAsSasCounts()
    {
        IDataTable t = CdtTableBuilder.build(CdtParser.parseFirst(DATES, "t"),
                URI.create("test:t"));
        assertEquals(2_936_547.0, t.getValue(0, 0));
        assertEquals(2_936_547.0 * 86_400 + 86_399, t.getValue(0, 1));
        assertEquals(745_154.0, t.getValue(1, 0));
        assertEquals(745_154.0 * 86_400, t.getValue(1, 1));
        assertEquals(745_153.0, t.getValue(2, 0));
        assertEquals(745_153.0 * 86_400 + 43_200, t.getValue(2, 1));
    }


    @Test
    void aRoundTripKeepsEveryDate()
    {
        IDataTable t = CdtTableBuilder.build(CdtParser.parseFirst(DATES, "t"),
                URI.create("test:t"));
        String text = CdtWriter.toString(t);
        assertTrue(text.contains("9999-12-31 | 9999-12-31T23:59:59"), text);
        assertTrue(text.contains("4000-03-01 | 4000-03-01T00:00:00"), text);
        assertTrue(text.contains("4000-02-28 | 4000-02-28T12:00:00"), text);
        IDataTable back = CdtTableBuilder.build(CdtParser.parseFirst(text, "t"),
                URI.create("test:t"));
        for (int r = 0; r < 3; r++)
        {
            assertEquals(t.getValue(r, 0), back.getValue(r, 0), "row " + r);
            assertEquals(t.getValue(r, 1), back.getValue(r, 1), "row " + r);
        }
    }


    @Test
    void aDateSasDoesNotHaveIsAnInvalidCdtDate()
    {
        assertThrows(CdtParseException.class,
                () -> CdtValues.parseValue("4000-02-29", CdtType.DATE));
        assertThrows(CdtParseException.class,
                () -> CdtValues.parseValue("8000-02-29T00:00:00", CdtType.DATETIME));
        // a leap day SAS has reads as before
        assertEquals(14_669.0, CdtValues.parseValue("2000-02-29", CdtType.DATE));
    }
}
