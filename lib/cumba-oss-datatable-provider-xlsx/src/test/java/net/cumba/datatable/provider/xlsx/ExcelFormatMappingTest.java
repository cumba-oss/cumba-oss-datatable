package net.cumba.datatable.provider.xlsx;

// OSS-IDENTITY datatable-xlsx-format-mapping: byte-identical in cumba-datatable and
// cumba-oss-datatable. Edit in cumba-datatable, then copy; check_oss_identity.py fails on any
// divergence.

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.cumba.datatable.provider.xlsx.ExcelFormatMapping.Row;
import net.cumba.datatable.provider.xlsx.ExcelFormatMapping.Use;
import net.cumba.datatable.provider.xlsx.ExcelFormatMapping.ValueKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * The shape of the Excel / SAS format table and its normaliser (PLAN-xlsx-format-catalog XF-2t):
 * every row names a width, a value kind and its directions; the read keys and the write keys are
 * unique; every canonical row round-trips through the table; the fallback rows (XC5) are found on
 * the raw id or locale prefix, before normalising. Enumerates the table itself (XC7), never a hand
 * list. Whether a row's texts agree is {@code ExcelFormatRenderingAgreementTest}'s claim.
 */
class ExcelFormatMappingTest
{

    /** A SAS format with an explicit width: {@code 32.2}, {@code E8601DA10.}, {@code TOD8.}. */
    private static final Pattern SIZED_SAS = Pattern.compile("[A-Z0-9]*?[A-Z]?\\d+\\.\\d*");

    /** The first custom number format id of a workbook. */
    private static final int CUSTOM_ID = 164;

    /** A {@code PERCENTw.d} spec: its width and its decimals. */
    private static final Pattern PERCENT_SPEC = Pattern.compile("PERCENT(\\d+)\\.(\\d?)");

    @Test
    void everyRowNamesAWidthAKindAndItsDirections()
    {
        List<Executable> claims = new ArrayList<>();
        for (Row r : ExcelFormatMapping.rows())
        {
            claims.add(() -> assertTrue(
                    SIZED_SAS.matcher(r.sasFormat()).matches()
                            || (r.fallback() && "E8601DT.".equals(r.sasFormat())),
                    "no width: " + r));
            claims.add(() -> assertTrue(r.kind() != null && r.use() != null, r.toString()));
            claims.add(() -> assertEquals(r.use() == Use.BOTH, r.canonical(), r.toString()));
            // a fallback row is never canonical and only reads (XC5)
            claims.add(() -> assertTrue(!r.fallback() || r.use() == Use.READ, r.toString()));
            // a w.d, COMMA, PERCENTN or DOLLAR is matched by its decimals alone; it is IDENTITY at
            // width 32 (XC4, R-N10 M1); PERCENT too, at the width 8 + d (owner rulings 2026-11-26,
            // N10 and CF-Q8: the width grows with the decimals)
            claims.add(() -> assertEquals(r.widthFree(),
                    r.sasFormat().matches("(COMMA|PERCENTN|DOLLAR)?32\\.\\d?")
                            || isPercentAtEightPlusD(r.sasFormat()),
                    r.toString()));
            claims.add(() -> assertTrue(!r.widthFree() || r.kind() == ValueKind.IDENTITY,
                    r.toString()));
        }
        assertAll(claims);
    }


    @Test
    void theTableHoldsEveryKindAndBothFallbackFamilies()
    {
        Set<ValueKind> kinds = EnumSet.noneOf(ValueKind.class);
        int fallbacks = 0;
        for (Row r : ExcelFormatMapping.rows())
        {
            kinds.add(r.kind());
            fallbacks += r.fallback() ? 1 : 0;
        }
        assertEquals(Set.of(ValueKind.values()), kinds);
        assertEquals(6, fallbacks, "14, 22, [$-F800], [$-x-sysdate], [$-F400], [$-x-systime]");
    }


    @Test
    void readKeysAndWriteKeysAreUnique()
    {
        Set<String> readKeys = new HashSet<>();
        for (Row r : ExcelFormatMapping.rows())
        {
            if (r.reads() && !r.fallback())
            {
                assertTrue(readKeys.add(ExcelFormatMapping.normalise(r.excelCode())),
                        "second read row for " + r);
            }
        }
        for (Row r : ExcelFormatMapping.rows())
        {
            if (r.writes())
            {
                assertEquals(Optional.of(r), ExcelFormatMapping.forSas(r.sasFormat()),
                        "write lookup of " + r);
            }
        }
    }


    /** XC7: SAS -> Excel -> SAS returns the SAS format of every canonical row, and only those. */
    @Test
    void everyCanonicalRowRoundTrips()
    {
        int canonical = 0;
        for (Row r : ExcelFormatMapping.rows())
        {
            if (!r.canonical())
            {
                continue;
            }
            canonical++;
            Row written = ExcelFormatMapping.forSas(r.sasFormat()).orElseThrow();
            Row read = ExcelFormatMapping.forExcel(CUSTOM_ID, written.excelCode()).orElseThrow();
            assertEquals(r, read, r.toString());
        }
        assertTrue(canonical > 0);
        for (Row r : ExcelFormatMapping.rows())
        {
            if (r.use() == Use.WRITE)
            {
                Row read = ExcelFormatMapping.forExcel(CUSTOM_ID, r.excelCode()).orElseThrow();
                assertTrue(read.canonical(), r + " writes a code no canonical row reads");
                assertNotEquals(r.sasFormat(), read.sasFormat());
            }
        }
    }


    @Test
    void theNormaliserFoldsCaseLocalePrefixesAndEscapes()
    {
        assertAll(() -> assertEquals("dd.mm.yyyy", ExcelFormatMapping.normalise("DD.MM.YYYY")),
                () -> assertEquals("dd.mm.yyyy", ExcelFormatMapping.normalise("[$-407]dd.mm.yyyy")),
                () -> assertEquals("dd.mm.yyyy",
                        ExcelFormatMapping.normalise("[$-de-DE]dd\\.mm\\.yyyy")),
                () -> assertEquals("yyyy-mm-ddthh:mm:ss",
                        ExcelFormatMapping.normalise("yyyy-mm-dd\"T\"hh:mm:ss")),
                () -> assertEquals("yyyy-mm-ddthh:mm:ss",
                        ExcelFormatMapping.normalise("yyyy-mm-dd\\Thh:mm:ss")),
                // a currency prefix is no locale prefix: the symbol is part of the text
                () -> assertEquals("[$€-407]#,##0.00",
                        ExcelFormatMapping.normalise("[$€-407]#,##0.00")),
                // quoted text of more than one character keeps its quotes
                () -> assertEquals("0\" kg\"", ExcelFormatMapping.normalise("0\" kg\"")),
                () -> assertEquals("0;-0;\"\"", ExcelFormatMapping.normalise("0;-0;\"\"")),
                () -> assertEquals("general", ExcelFormatMapping.comparisonKey(0, null)),
                () -> assertEquals("general", ExcelFormatMapping.comparisonKey(0, "General")),
                // a built-in id without a string resolves to its code
                () -> assertEquals("0.00", ExcelFormatMapping.comparisonKey(2, null)),
                () -> assertEquals("h:mm:ss", ExcelFormatMapping.comparisonKey(21, null)));
    }


    @Test
    void theReadSideMapsTheCommonCodes()
    {
        assertAll(() -> assertEquals("32.", sasOf(1, "0")),
                () -> assertEquals("32.1", sasOf(CUSTOM_ID, "0.0")),
                () -> assertEquals("32.2", sasOf(2, null)),
                () -> assertEquals("E8601DA10.", sasOf(CUSTOM_ID, "yyyy-mm-dd")),
                () -> assertEquals("DDMMYYP10.", sasOf(CUSTOM_ID, "dd.mm.yyyy")),
                () -> assertEquals("DDMMYYP10.", sasOf(CUSTOM_ID, "[$-407]DD.MM.YYYY")),
                () -> assertEquals("TOD8.", sasOf(CUSTOM_ID, "hh:mm:ss")),
                () -> assertEquals("TIME20.", sasOf(CUSTOM_ID, "[h]:mm:ss")),
                () -> assertEquals("E8601DT19.", sasOf(CUSTOM_ID, "yyyy-mm-dd\"T\"hh:mm:ss")),
                // grouped numbers and percents, as Excel's built-ins 3, 4, 9, 10 and as custom
                // codes
                () -> assertEquals("COMMA32.", sasOf(3, null)),
                () -> assertEquals("COMMA32.2", sasOf(4, null)),
                () -> assertEquals("COMMA32.1", sasOf(CUSTOM_ID, "#,##0.0")),
                () -> assertEquals("PERCENTN32.", sasOf(9, null)),
                () -> assertEquals("PERCENTN32.2", sasOf(10, null)),
                () -> assertEquals("PERCENTN32.2", sasOf(CUSTOM_ID, "[$-407]0.00%")),
                // currency (owner ruling 2026-11-26, R-N10 M1): the one-section code, whose
                // minus Excel puts before the symbol ("too small to count"), and the two-section
                // code the export writes, SAS's $-1.00 exactly
                () -> assertEquals("DOLLAR32.", sasOf(CUSTOM_ID, "$#,##0")),
                () -> assertEquals("DOLLAR32.2", sasOf(CUSTOM_ID, "$#,##0.00")),
                () -> assertEquals("DOLLAR32.9", sasOf(CUSTOM_ID, "$#,##0.000000000")),
                () -> assertEquals("DOLLAR32.", sasOf(CUSTOM_ID, "$#,##0;$-#,##0")),
                () -> assertEquals("DOLLAR32.2", sasOf(CUSTOM_ID, "$#,##0.00;$-#,##0.00")),
                () -> assertEquals("DOLLAR32.9",
                        sasOf(CUSTOM_ID, "$#,##0.000000000;$-#,##0.000000000")),
                // a percent with the negative in parentheses (owner rulings 2026-11-26, N10 and
                // CF-Q8): PERCENT(8+d).d, the width growing with the decimals, also from the
                // escaped parentheses
                () -> assertEquals("PERCENT8.", sasOf(CUSTOM_ID, "0%;(0%)")),
                () -> assertEquals("PERCENT9.1", sasOf(CUSTOM_ID, "0.0%;(0.0%)")),
                () -> assertEquals("PERCENT10.2", sasOf(CUSTOM_ID, "0.00%;(0.00%)")),
                () -> assertEquals("PERCENT10.2", sasOf(CUSTOM_ID, "0.00%;\\(0.00%\\)")),
                () -> assertEquals("PERCENT17.9", sasOf(CUSTOM_ID, "0.000000000%;(0.000000000%)")));
        // unmapped: General, zero-hiding, currency with the negative in parentheses (Excel's
        // built-ins 5 to 8, owner ruling 2026-11-26: not mapped) or the minus before the symbol
        // in its own section, a percent with a minus in its own section or a third section,
        // month names, a blank-separated date-time, a bare h:mm:ss (POI's built-in 21 prints no
        // leading zero, TOD8. does)
        for (int builtin = 5; builtin <= 8; builtin++)
        {
            assertEquals(Optional.empty(), ExcelFormatMapping.forExcel(builtin, null),
                    "built-in " + builtin);
        }
        for (String code : List.of("General", "0;-0;\"\"", "#,##0;-#,##0;\"\"", "$#,##0.0000000000",
                "$#,##0.00;-$#,##0.00", "\"$\"#,##0.00_);(\"$\"#,##0.00)", "#,##0_);(#,##0)",
                "0%;-0%", "0%;(0%);\"\"", "0.0000000000%;(0.0000000000%)", "mmm-yy",
                "yyyy-mm-dd hh:mm", "yyyy-mm-dd hh:mm:ss", "h:mm:ss", "m/d/yy", "00000;-0000",
                "0.00E+00", "[$€-407]#,##0.00"))
        {
            assertEquals(Optional.empty(), ExcelFormatMapping.forExcel(CUSTOM_ID, code), code);
        }
    }


    /** XC5: the locale-rendered codes map to the ISO family, found before normalising. */
    @Test
    void theFallbackRowsAreFoundOnTheRawIdAndLocalePrefix()
    {
        assertAll(() -> assertFallback("E8601DA10.", ValueKind.DATE, 14, "m/d/yy"),
                () -> assertFallback("E8601DA10.", ValueKind.DATE, 14, null),
                () -> assertFallback("E8601DT.", ValueKind.DATETIME, 22, "m/d/yy h:mm"),
                () -> assertFallback("E8601DA10.", ValueKind.DATE, CUSTOM_ID,
                        "[$-F800]dddd\\,\\ mmmm\\ dd\\,\\ yyyy"),
                () -> assertFallback("E8601DA10.", ValueKind.DATE, CUSTOM_ID,
                        "[$-x-sysdate]dddd, mmmm dd, yyyy"),
                () -> assertFallback("TOD8.", ValueKind.TIME, CUSTOM_ID, "[$-F400]h:mm:ss\\ AM/PM"),
                () -> assertFallback("TOD8.", ValueKind.TIME, CUSTOM_ID,
                        "[$-x-systime]h:mm:ss AM/PM"));
        // the same text as a custom code is not the built-in: m/d/yy is a US pattern, unmapped
        assertEquals(Optional.empty(), ExcelFormatMapping.forExcel(CUSTOM_ID, "m/d/yy"));
        assertNotEquals(ExcelFormatMapping.comparisonKey(14, "m/d/yy"),
                ExcelFormatMapping.comparisonKey(CUSTOM_ID, "m/d/yy"));
    }


    @Test
    void theWriteSideMatchesWdByDecimalsAndTemporalFormatsByWidth()
    {
        assertAll(() -> assertEquals("0.00", excelOf("8.2")),
                () -> assertEquals("0.00", excelOf("F8.2")), () -> assertEquals("0", excelOf("8.")),
                () -> assertEquals("0", excelOf(" 12 ")),
                () -> assertEquals("yyyy-mm-dd", excelOf("E8601DA.")),
                () -> assertEquals("yyyy-mm-dd", excelOf("e8601da10.")),
                () -> assertEquals("yyyy-mm-dd", excelOf("YYMMDD10.")),
                () -> assertEquals("dd.mm.yyyy", excelOf("DDMMYYP10.")),
                () -> assertEquals("dd.mm.yy", excelOf("DDMMYYP.")),
                () -> assertEquals("hh:mm", excelOf("TOD5.")),
                () -> assertEquals("hh:mm:ss", excelOf("TOD.")),
                () -> assertEquals("yyyy-mm-dd\\Thh:mm:ss", excelOf("E8601DT.")),
                () -> assertEquals("yyyy-mm-dd\\Thh:mm:ss", excelOf("E8601DT19.")),
                () -> assertEquals("#,##0.00", excelOf("COMMA32.2")),
                () -> assertEquals("#,##0", excelOf("comma32.")),
                () -> assertEquals("0%", excelOf("PERCENTN32.0")),
                () -> assertEquals("0.000%", excelOf("PERCENTN32.3")),
                // COMMA and PERCENTN match by their decimals, width-free, as a w.d does (R-N10 M1)
                () -> assertEquals("#,##0.00", excelOf("COMMA10.2")),
                () -> assertEquals("#,##0.00", excelOf("COMMA8.2")),
                () -> assertEquals("#,##0", excelOf("comma5.")),
                () -> assertEquals("0.0%", excelOf("PERCENTN8.1")),
                () -> assertEquals("0.00%", excelOf("PERCENTN8.2")),
                // DOLLAR too, as the two-section code (owner ruling 2026-11-26)
                () -> assertEquals("$#,##0.00;$-#,##0.00", excelOf("DOLLAR32.2")),
                () -> assertEquals("$#,##0.00;$-#,##0.00", excelOf("DOLLAR10.2")),
                () -> assertEquals("$#,##0;$-#,##0", excelOf("dollar8.")),
                // PERCENT as the two-section code with parentheses, by its decimals (owner ruling
                // 2026-11-26, N10)
                () -> assertEquals("0%;(0%)", excelOf("PERCENT10.")),
                () -> assertEquals("0%;(0%)", excelOf("PERCENT8.")),
                () -> assertEquals("0.000000000%;(0.000000000%)", excelOf("PERCENT17.9")),
                () -> assertEquals("0.00%;(0.00%)", excelOf("PERCENT10.2")),
                () -> assertEquals("0.0%;(0.0%)", excelOf("PERCENT8.1")),
                () -> assertEquals("0%;(0%)", excelOf("percent32.")));
        // no exact Excel code: these keep the exporter's own handling (General or its ISO pattern);
        // a COMMA, DOLLAR or PERCENT without a width names none to match by; DOLLARX and COMMAX
        // stay unmapped
        for (String sas : List.of("DATE9.", "TIME8.", "E8601DT26.6", "BEST12.", "COMMA.", "COMMA.2",
                "PERCENTN.", "DOLLAR.", "PERCENT.", "PERCENT.2", "DOLLARX10.2", "COMMAX10.2",
                "PERCENT8.10", "COMMA8.10", "Z5.", "$SEXF.", "SEXF.", "$CHAR20.", "8.10",
                "YYMMDD8.", ""))
        {
            assertEquals(Optional.empty(), ExcelFormatMapping.forSas(sas), sas);
        }
        assertEquals(Optional.empty(), ExcelFormatMapping.forSas(null));
    }


    @Test
    void defaultWidthsAreKnownOnlyForTheTablesTemporalFamilies()
    {
        assertEquals(Optional.of(10), ExcelFormatMapping.defaultWidth("E8601DA"));
        assertEquals(Optional.of(8), ExcelFormatMapping.defaultWidth("TOD"));
        assertFalse(ExcelFormatMapping.defaultWidth("DATE").isPresent());
    }


    private static String sasOf(int aId, String aCode)
    {
        return ExcelFormatMapping.forExcel(aId, aCode).orElseThrow().sasFormat();
    }


    private static String excelOf(String aSas)
    {
        return ExcelFormatMapping.forSas(aSas).orElseThrow().excelCode();
    }


    private static void assertFallback(String aSas, ValueKind aKind, int aId, String aCode)
    {
        Row r = ExcelFormatMapping.forExcel(aId, aCode).orElseThrow();
        assertTrue(r.fallback() && !r.canonical(), r.toString());
        assertEquals(aSas, r.sasFormat());
        assertEquals(aKind, r.kind());
    }


    /** {@code PERCENTw.d} with {@code w = 8 + d} ({@code PERCENT8.}, {@code PERCENT10.2}). */
    private static boolean isPercentAtEightPlusD(String aSas)
    {
        Matcher m = PERCENT_SPEC.matcher(aSas);
        return m.matches() && Integer.parseInt(m.group(1)) == 8
                + (m.group(2).isEmpty() ? 0 : Integer.parseInt(m.group(2)));
    }
}
