package net.cumba.datatable.provider.xlsx;

// OSS-IDENTITY datatable-xlsx-format-mapping: byte-identical in cumba-datatable and
// cumba-oss-datatable. Edit in cumba-datatable, then copy; check_oss_identity.py fails on any
// divergence.

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The edges of {@link ExcelFormatMapping}'s normaliser and comparison key that a workbook can hold
 * but the table never names: a code ending in a lone backslash, and a custom format id whose style
 * carries no format string.
 */
class ExcelFormatMappingEdgeTest
{

    /** The first custom number format id of a workbook. */
    private static final int CUSTOM_ID = 164;

    /** A trailing backslash escapes nothing: it is kept as it is, and the code stays unmapped. */
    @Test
    void aTrailingBackslashIsKeptAsItIs()
    {
        assertAll(() -> assertEquals("0\\", ExcelFormatMapping.normalise("0\\")),
                () -> assertEquals("\\", ExcelFormatMapping.normalise("\\")),
                () -> assertEquals("yyyy-mm-dd\\", ExcelFormatMapping.normalise("YYYY-MM-DD\\")),
                () -> assertEquals("0\\", ExcelFormatMapping.comparisonKey(CUSTOM_ID, "0\\")),
                () -> assertEquals(Optional.empty(),
                        ExcelFormatMapping.forExcel(CUSTOM_ID, "0\\")));
    }


    /**
     * A custom id that is no built-in and whose style carries no format string names no format: its
     * key is {@code "general"}, the key of a General cell, so the two compare as the same format
     * (F3).
     */
    @Test
    void aCustomIdWithoutAFormatStringComparesAsGeneral()
    {
        assertEquals("general", ExcelFormatMapping.comparisonKey(CUSTOM_ID, null));
        assertEquals(ExcelFormatMapping.comparisonKey(0, "General"),
                ExcelFormatMapping.comparisonKey(CUSTOM_ID, null));
    }
}
