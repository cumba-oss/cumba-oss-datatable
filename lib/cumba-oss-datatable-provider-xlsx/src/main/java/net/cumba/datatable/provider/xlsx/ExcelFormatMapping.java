package net.cumba.datatable.provider.xlsx;

// OSS-IDENTITY datatable-xlsx-format-mapping: byte-identical in cumba-datatable and
// cumba-oss-datatable. Edit in cumba-datatable, then copy; check_oss_identity.py fails on any
// divergence.

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.BuiltinFormats;
import org.jspecify.annotations.Nullable;

/**
 * The one table between Excel number formats and SAS display formats (PLAN-xlsx-format-catalog
 * XF-2, owner rulings X1 (a) and F4): the xlsx provider reads an Excel number format into the SAS
 * format a column then carries, and the xlsx exporter writes a SAS format back as the Excel number
 * format. Both directions read this table, so they cannot disagree.
 * <p>
 * <b>Exact equivalences only.</b> A row is in the table only when Excel and SAS show the same text
 * for the same value; everything else is unmapped (General on export, no format on read, and for a
 * date column the provider's {@code E8601DT.} fallback). Every row is accepted by a rendering test
 * that compares POI's {@code DataFormatter} ({@code Locale.ROOT}) with the stack's SAS renderer
 * over a value grid (negatives, 0, -0, 1e9, decimal ties, fractions, times past 24 h), leading
 * blanks of SAS's right-aligned text aside (XC4). {@code COMMA32.d} ({@code #,##0},
 * {@code #,##0.00}, ...) and {@code PERCENTN32.d} ({@code 0%}, {@code 0.00%}, ...) are in since the
 * SAS renderer writes SAS 9.4's text (PLAN-bugfix-sas-comma-family-overflow.md): both show a tie
 * stored just below as rounded up, and a negative that rounds to zero with its {@code -}
 * ({@code -0.00}, {@code -0%}). {@code DOLLAR32.d} is in by the owner's ruling of 2026-11-26 (R-N10
 * M1): it is written as the two-section code {@code $#,##0.00;$-#,##0.00}, which shows SAS's
 * {@code $-1,234.50} exactly, and read from that code and from the one-section {@code $#,##0.00},
 * whose minus Excel puts before the symbol ({@code -$1,234.50}) - a difference the owner ruled "too
 * small to count", waived row by row in the rendering test. {@code PERCENT(8+d).d} is in by the
 * owner's rulings of 2026-11-26 (N10, CF-Q8: <em>"Let the width grow with the decimals" but without
 * leading spaces</em>): it is written as the two-section code {@code 0%;(0%)},
 * {@code 0.00%;(0.00%)}, ..., and read from that code (its escaped spelling {@code 0.00%;\(0.00%\)}
 * normalises to it) as {@code PERCENT8.}, {@code PERCENT9.1}, ... {@code PERCENT17.9}. No display
 * format pads (CF-Q8), so a negative shows {@code (25%)} as in Excel; a percentage too wide for the
 * core ({@code w - 3} characters: four integer digits, the point and the d decimals; five digits
 * without decimals) shows SAS's fallback (fewer decimals, a fraction's leading 0 dropped, E
 * notation) where Excel shows every digit, counted row by row in the rendering test. Measured and
 * therefore NOT in the table: Excel's built-in currency codes 5 to 8 (a negative in parentheses,
 * which no {@code DOLLAR} does; owner ruling 2026-11-26: not mapped, a user switches the column to
 * a mapped code), {@code Zw.} (POI renders the explicit negative section differently and SAS
 * switches to E notation past the width), {@code Ew.} (different digit counts), month-name dates
 * ({@code mmm-yy} shows {@code Mar-23}, SAS {@code MONYY5.} {@code MAR23}) and a date with a time
 * separated by a blank (no SAS format prints that blank).
 * <p>
 * <b>Sub-second fractions.</b> A time or date-time whose seconds carry a fraction of half a second
 * or more is the one measured difference left in the time rows: SAS rounds the second half up
 * (oracle-measured, {@code 23:59:59.9} shows the next day), POI's {@code DataFormatter} truncates
 * it. A time typed into Excel holds whole seconds; only a computed one ({@code =NOW()}) carries a
 * fraction. The rows are kept, the rendering test's grid holds whole seconds and fractions below
 * half a second, and what Excel itself shows for such a fraction is not measured here.
 * <p>
 * <b>Numeric widths (XC4).</b> A number read from Excel gets SAS's widest width, {@code 32}: Excel
 * never cuts a number to a width, so any narrower SAS width is inexact for a large value. On export
 * a {@code w.d}, {@code COMMAw.d}, {@code PERCENTNw.d}, {@code PERCENTw.d} or {@code DOLLARw.d}
 * matches by its family and decimals alone ({@link Row#widthFree}; {@code COMMA10.2} writes
 * {@code #,##0.00}, {@code PERCENTN8.1} {@code 0.0%}, {@code PERCENT8.1} {@code 0.0%;(0.0%)}):
 * Excel has no field width, and within the SAS width the texts agree. A {@code PERCENT} code reads
 * as {@code PERCENT(8+d).d}, the owner's width (N10, CF-Q8). A temporal format matches by its
 * family and its effective width, which selects the text ({@code TOD5.} is {@code hh:mm},
 * {@code TOD8.} {@code hh:mm:ss}).
 * <p>
 * <b>Value kinds (X1's value obligation, XF-1b).</b> A row names the value the SAS format expects,
 * and the provider converts the Excel value to it: {@link ValueKind#IDENTITY} keeps the number;
 * {@link ValueKind#DATE} stores SAS days (1960 epoch) with the time fraction kept;
 * {@link ValueKind#TIME} stores seconds (the Excel serial times 86400, so a duration past 24 h
 * survives); {@link ValueKind#DATETIME} stores SAS seconds.
 * <p>
 * <b>Canonical rows and fallback rows.</b> A canonical row ({@link Use#BOTH}) maps both ways and
 * round-trips; a {@link Use#READ} row only reads (a second Excel spelling of a canonical row's SAS
 * format), a {@link Use#WRITE} row only writes (a second SAS spelling of a canonical row's Excel
 * code). Fallback rows (XC5) are read-only and are detected on the RAW format before normalising,
 * because normalising erases what identifies them: Excel's built-in date {@code 14} and date-time
 * {@code 22}, and the system codes {@code [$-F800]} / {@code [$-x-sysdate]} (long date) and
 * {@code [$-F400]} / {@code [$-x-systime]} (time), which Excel renders in the reader's Windows
 * locale. They map to the ISO family (X3: locale-neutral), never to a US pattern, and a time
 * without {@code [h]} only to the wrapping {@code TOD} (never {@code E8601TM}, which prints
 * asterisks from 24 h).
 * <p>
 * <b>Normalising (XC2).</b> {@link #normalise} lower-cases the code, removes {@code [$-…]} locale
 * prefixes (not a currency prefix such as {@code [$€-407]}), and resolves the escapes {@code \x}
 * and single-character {@code "x"} to {@code x}; {@link #comparisonKey} also resolves a built-in id
 * that carries no format string. The key is both the table's lookup key and the provider's test
 * whether every cell of a column carries the same format (F3).
 */
public final class ExcelFormatMapping
{

    /** The value a SAS format expects, and so what an Excel value is converted to on read. */
    public enum ValueKind
    {
        /** The number as Excel stores it. */
        IDENTITY,

        /** SAS days since 1960-01-01, the time of day kept as the fraction. */
        DATE,

        /** Seconds: the Excel serial (days) times 86400, durations past 24 h included. */
        TIME,

        /** SAS seconds since 1960-01-01T00:00. */
        DATETIME
    }


    /** Which direction a row maps. */
    public enum Use
    {
        /** Excel to SAS and back: a canonical row. */
        BOTH,

        /** Excel to SAS only. */
        READ,

        /** SAS to Excel only. */
        WRITE
    }


    /**
     * One row of the table.
     *
     * @param excelCode
     *            the Excel number format code written on export and, normalised, the read key; for
     *            a fallback row the trigger it is detected by ({@code "14"}, {@code "[$-F800]"}).
     * @param sasFormat
     *            the SAS display format, with its width.
     * @param kind
     *            the value the SAS format expects.
     * @param use
     *            the directions the row maps.
     * @param widthFree
     *            whether the export matches the SAS format by family and decimals only (a
     *            {@code w.d}, {@code COMMA}, {@code PERCENTN}, {@code PERCENT} or {@code DOLLAR}),
     *            not by its width.
     * @param fallback
     *            whether this is a fallback row, detected on the raw format (XC5).
     */
    public record Row(String excelCode, String sasFormat, ValueKind kind, Use use,
            boolean widthFree, boolean fallback)
    {

        /** Whether the row maps both ways, so a round trip returns its SAS format (XC7). */
        public boolean canonical()
        {
            return use == Use.BOTH;
        }


        /** Whether the row maps an Excel format to a SAS one. */
        public boolean reads()
        {
            return use != Use.WRITE;
        }


        /** Whether the row maps a SAS format to an Excel one. */
        public boolean writes()
        {
            return use != Use.READ;
        }
    }

    /** The decimals of the {@code w.d} rows: {@code 0} up to this. */
    static final int MAX_FIXED_DECIMALS = 9;

    /** SAS's widest numeric width, the width every number read from Excel gets (XC4). */
    static final int NUMERIC_WIDTH = 32;

    /**
     * The width a {@code PERCENT} code without decimals reads into; each decimal adds one
     * ({@code PERCENT8.}, {@code PERCENT10.2}, {@code PERCENT17.9}; owner rulings 2026-11-26, N10
     * and CF-Q8: "Let the width grow with the decimals" but without leading spaces).
     */
    static final int PERCENT_BASE_WIDTH = 8;

    /** Excel's built-in short date, rendered in the reader's locale. */
    static final int BUILTIN_SHORT_DATE = 14;

    /** Excel's built-in short date-time, rendered in the reader's locale. */
    static final int BUILTIN_SHORT_DATE_TIME = 22;

    /** The comparison key prefix of a fallback row: no normalised code can start with it. */
    private static final String FALLBACK_KEY_PREFIX = "\u0000fallback:";

    /**
     * The families an export matches by their decimals alone ({@link Row#widthFree}): {@code w.d}
     * ({@code F}), {@code COMMA}, {@code PERCENTN} and {@code DOLLAR} (R-N10 M1), {@code PERCENT}
     * (N10).
     */
    private static final Set<String> WIDTH_FREE = Set.of("F", "COMMA", "PERCENTN", "DOLLAR",
            "PERCENT");

    /** {@code [$-…]}: a locale prefix without a currency symbol. */
    private static final Pattern LOCALE_PREFIX = Pattern.compile("\\[\\$-[^\\]]*\\]");

    /** A SAS format: optional name, optional width, optional {@code .d}. */
    private static final Pattern SAS_FORMAT = Pattern
            .compile("([A-Z_][A-Z_0-9]*[A-Z_]|[A-Z_])?(\\d*)(\\.(\\d*))?");

    /**
     * The width a temporal SAS family takes when its format names none ({@code E8601DA.} is
     * {@code E8601DA10.}); the internal rendering test checks each against the SAS renderer.
     */
    private static final Map<String, Integer> DEFAULT_WIDTHS = Map.ofEntries(
            Map.entry("E8601DA", 10), Map.entry("IS8601DA", 10), Map.entry("YYMMDD", 8),
            Map.entry("YYMMDDD", 8), Map.entry("YYMMDDS", 8), Map.entry("YYMMDDN", 8),
            Map.entry("DDMMYY", 8), Map.entry("DDMMYYP", 8), Map.entry("DDMMYYD", 8),
            Map.entry("MMDDYY", 8), Map.entry("MMDDYYD", 8), Map.entry("YYMMD", 7),
            Map.entry("YEAR", 4), Map.entry("TOD", 8), Map.entry("TIME", 8),
            Map.entry("E8601DT", 19), Map.entry("IS8601DT", 19));

    private static final List<Row> ROWS;

    /** Read rows by comparison key. */
    private static final Map<String, Row> BY_KEY;

    /** Write rows by SAS key ({@link #sasKey}). */
    private static final Map<String, Row> BY_SAS;

    static
    {
        List<Row> rows = new ArrayList<>();
        // numbers: w.d <-> 0, 0.0, 0.00, ... (identity)
        for (int d = 0; d <= MAX_FIXED_DECIMALS; d++)
        {
            rows.add(new Row(d == 0 ? "0" : "0." + "0".repeat(d),
                    NUMERIC_WIDTH + (d == 0 ? "." : "." + d), ValueKind.IDENTITY, Use.BOTH, true,
                    false));
        }
        // grouped numbers and percents: COMMA32.d <-> #,##0, #,##0.0, ... and PERCENTN32.d <->
        // 0%, 0.0%, ... (identity: Excel stores 25% as 0.25, the value PERCENTN expects), written
        // for any width by their decimals; DOLLAR32.d <-> $#,##0.00;$-#,##0.00 (SAS's minus after
        // the symbol), also read from the one-section $#,##0.00 (owner ruling 2026-11-26, class
        // comment); PERCENT(8+d).d <-> 0%;(0%), 0.00%;(0.00%), ... (identity; owner rulings
        // 2026-11-26, N10 and CF-Q8: the width grows with the decimals, the negative in
        // parentheses as SAS writes it, never padded)
        for (int d = 0; d <= MAX_FIXED_DECIMALS; d++)
        {
            String decimals = d == 0 ? "" : "." + "0".repeat(d);
            String sasDecimals = d == 0 ? "." : "." + d;
            rows.add(new Row("#,##0" + decimals, "COMMA" + NUMERIC_WIDTH + sasDecimals,
                    ValueKind.IDENTITY, Use.BOTH, true, false));
            rows.add(new Row("0" + decimals + "%", "PERCENTN" + NUMERIC_WIDTH + sasDecimals,
                    ValueKind.IDENTITY, Use.BOTH, true, false));
            rows.add(new Row("$#,##0" + decimals + ";$-#,##0" + decimals,
                    "DOLLAR" + NUMERIC_WIDTH + sasDecimals, ValueKind.IDENTITY, Use.BOTH, true,
                    false));
            rows.add(new Row("$#,##0" + decimals, "DOLLAR" + NUMERIC_WIDTH + sasDecimals,
                    ValueKind.IDENTITY, Use.READ, true, false));
            rows.add(new Row("0" + decimals + "%;(0" + decimals + "%)",
                    "PERCENT" + (PERCENT_BASE_WIDTH + d) + sasDecimals, ValueKind.IDENTITY,
                    Use.BOTH, true, false));
        }
        // dates (SAS days)
        date(rows, "yyyy-mm-dd", "E8601DA10.", Use.BOTH);
        date(rows, "yyyy-mm-dd", "IS8601DA10.", Use.WRITE);
        date(rows, "yyyy-mm-dd", "YYMMDD10.", Use.WRITE);
        date(rows, "yyyy-mm-dd", "YYMMDDD10.", Use.WRITE);
        date(rows, "dd.mm.yyyy", "DDMMYYP10.", Use.BOTH);
        date(rows, "dd.mm.yy", "DDMMYYP8.", Use.BOTH);
        date(rows, "dd/mm/yyyy", "DDMMYY10.", Use.BOTH);
        date(rows, "dd/mm/yy", "DDMMYY8.", Use.BOTH);
        date(rows, "dd-mm-yyyy", "DDMMYYD10.", Use.BOTH);
        date(rows, "mm/dd/yyyy", "MMDDYY10.", Use.BOTH);
        date(rows, "mm/dd/yy", "MMDDYY8.", Use.BOTH);
        date(rows, "mm-dd-yyyy", "MMDDYYD10.", Use.BOTH);
        date(rows, "yyyy/mm/dd", "YYMMDDS10.", Use.BOTH);
        date(rows, "yyyymmdd", "YYMMDDN8.", Use.BOTH);
        date(rows, "yyyy-mm", "YYMMD7.", Use.BOTH);
        date(rows, "yyyy", "YEAR4.", Use.BOTH);
        // times (seconds); a time without [h] wraps at 24 h, so only TOD (XC4)
        rows.add(new Row("hh:mm:ss", "TOD8.", ValueKind.TIME, Use.BOTH, false, false));
        rows.add(new Row("hh:mm", "TOD5.", ValueKind.TIME, Use.BOTH, false, false));
        rows.add(new Row("[h]:mm:ss", "TIME20.", ValueKind.TIME, Use.BOTH, false, false));
        // date-times (SAS seconds); POI renders the escaped T, not a quoted one
        rows.add(new Row("yyyy-mm-dd\\Thh:mm:ss", "E8601DT19.", ValueKind.DATETIME, Use.BOTH, false,
                false));
        rows.add(new Row("yyyy-mm-dd\\Thh:mm:ss", "IS8601DT19.", ValueKind.DATETIME, Use.WRITE,
                false, false));
        rows.add(new Row("yyyy-mm-dd\\Thh:mm", "E8601DT16.", ValueKind.DATETIME, Use.BOTH, false,
                false));
        // fallback rows (XC5): detected on the raw id / locale prefix, ISO family, read only
        rows.add(new Row(String.valueOf(BUILTIN_SHORT_DATE), "E8601DA10.", ValueKind.DATE, Use.READ,
                false, true));
        rows.add(new Row(String.valueOf(BUILTIN_SHORT_DATE_TIME), "E8601DT.", ValueKind.DATETIME,
                Use.READ, false, true));
        rows.add(new Row("[$-F800]", "E8601DA10.", ValueKind.DATE, Use.READ, false, true));
        rows.add(new Row("[$-x-sysdate]", "E8601DA10.", ValueKind.DATE, Use.READ, false, true));
        rows.add(new Row("[$-F400]", "TOD8.", ValueKind.TIME, Use.READ, false, true));
        rows.add(new Row("[$-x-systime]", "TOD8.", ValueKind.TIME, Use.READ, false, true));
        ROWS = Collections.unmodifiableList(rows);

        Map<String, Row> byKey = new HashMap<>();
        Map<String, Row> bySas = new LinkedHashMap<>();
        for (Row r : ROWS)
        {
            if (r.reads())
            {
                String key = r.fallback() ? FALLBACK_KEY_PREFIX + r.excelCode()
                        : normalise(r.excelCode());
                if (byKey.put(key, r) != null)
                {
                    throw new IllegalStateException("two read rows for " + key);
                }
            }
            if (r.writes())
            {
                String key = sasKey(r.sasFormat(), r.widthFree());
                if (key == null || bySas.put(key, r) != null)
                {
                    throw new IllegalStateException("bad or second write row for " + key);
                }
            }
        }
        BY_KEY = Map.copyOf(byKey);
        BY_SAS = Collections.unmodifiableMap(bySas);
    }

    private ExcelFormatMapping()
    {
    }


    private static void date(List<Row> aRows, String aExcel, String aSas, Use aUse)
    {
        aRows.add(new Row(aExcel, aSas, ValueKind.DATE, aUse, false, false));
    }


    /**
     * Every row of the table, fallback rows included, in table order: the roster the tests
     * enumerate.
     *
     * @return the rows, unmodifiable.
     */
    public static List<Row> rows()
    {
        return ROWS;
    }


    /**
     * An Excel number format code, normalised: lower case, {@code [$-…]} locale prefixes removed,
     * {@code \x} and single-character {@code "x"} resolved to {@code x}. Quoted text of more than
     * one character is kept as it is (with its quotes).
     *
     * @param aCode
     *            the format code.
     * @return the normalised code.
     */
    public static String normalise(String aCode)
    {
        String s = LOCALE_PREFIX.matcher(aCode).replaceAll("");
        StringBuilder b = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length())
        {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length())
            {
                b.append(s.charAt(i + 1));
                i += 2;
            }
            else if (c == '"' && i + 2 < s.length() && s.charAt(i + 2) == '"')
            {
                b.append(s.charAt(i + 1));
                i += 3;
            }
            else
            {
                b.append(c);
                i++;
            }
        }
        return b.toString().toLowerCase(Locale.ROOT);
    }


    /**
     * The key a cell's number format is compared and looked up by (XC2): a fallback row's own key
     * when the raw format is one (built-in {@code 14} / {@code 22}, a {@code [$-F800]} /
     * {@code [$-F400]} / {@code [$-x-sysdate]} / {@code [$-x-systime]} code), otherwise the
     * {@link #normalise normalised} format string, the built-in id's code when the cell's style
     * carries no string, and {@code "general"} when neither names a format.
     *
     * @param aFormatIndex
     *            the style's number format id.
     * @param aFormatString
     *            the style's format string, {@code null} when it has none.
     * @return the comparison key.
     */
    public static String comparisonKey(int aFormatIndex, @Nullable String aFormatString)
    {
        String raw = aFormatString;
        if (raw == null)
        {
            raw = BuiltinFormats.getBuiltinFormat(aFormatIndex);
        }
        if (aFormatIndex == BUILTIN_SHORT_DATE || aFormatIndex == BUILTIN_SHORT_DATE_TIME)
        {
            return FALLBACK_KEY_PREFIX + aFormatIndex;
        }
        if (raw == null)
        {
            return "general";
        }
        String upper = raw.toUpperCase(Locale.ROOT);
        for (Row r : ROWS)
        {
            if (r.fallback() && r.excelCode().startsWith("[")
                    && upper.contains(r.excelCode().toUpperCase(Locale.ROOT)))
            {
                return FALLBACK_KEY_PREFIX + r.excelCode();
            }
        }
        return normalise(raw);
    }


    /**
     * The row a comparison key reads into ({@link #comparisonKey}).
     *
     * @param aComparisonKey
     *            the key.
     * @return the read row, empty when the format is unmapped.
     */
    public static Optional<Row> forKey(String aComparisonKey)
    {
        return Optional.ofNullable(BY_KEY.get(aComparisonKey));
    }


    /**
     * The row an Excel number format reads into.
     *
     * @param aFormatIndex
     *            the style's number format id.
     * @param aFormatString
     *            the style's format string, {@code null} when it has none.
     * @return the read row, empty when the format is unmapped.
     */
    public static Optional<Row> forExcel(int aFormatIndex, @Nullable String aFormatString)
    {
        return forKey(comparisonKey(aFormatIndex, aFormatString));
    }


    /**
     * The row a SAS display format writes as: a {@code w.d}, {@code COMMAw.d}, {@code PERCENTNw.d},
     * {@code PERCENTw.d} or {@code DOLLARw.d} by its family and decimals, any other family by its
     * name and effective width (a missing width is the family's default). Case and surrounding
     * blanks are ignored; a {@code $} format, a code-list name and anything the table does not hold
     * have none.
     *
     * @param aSasFormat
     *            the display format, may be {@code null}.
     * @return the write row, empty when the format is unmapped.
     */
    public static Optional<Row> forSas(@Nullable String aSasFormat)
    {
        if (aSasFormat == null)
        {
            return Optional.empty();
        }
        String free = sasKey(aSasFormat, true);
        Row r = free == null ? null : BY_SAS.get(free);
        if (r == null)
        {
            String sized = sasKey(aSasFormat, false);
            r = sized == null ? null : BY_SAS.get(sized);
        }
        return Optional.ofNullable(r);
    }


    /**
     * The width a temporal family of the table takes when its format names none.
     *
     * @param aFamily
     *            the family name, upper case.
     * @return the default width, empty for a family the table does not size.
     */
    static Optional<Integer> defaultWidth(String aFamily)
    {
        return Optional.ofNullable(DEFAULT_WIDTHS.get(aFamily));
    }


    /**
     * The write key of a SAS format: {@code <FAMILY>.<d>} for a width-free family
     * ({@link #WIDTH_FREE}) with a width ({@code F.2} for {@code 8.2}, {@code COMMA.2} for
     * {@code COMMA10.2}), else {@code <FAMILY><width>.<d>} with the family's default width when
     * none is given; {@code null} for a spec that is no plain SAS numeric format name or names no
     * width the table can supply.
     */
    private static @Nullable String sasKey(String aSasFormat, boolean aWidthFree)
    {
        Matcher m = SAS_FORMAT.matcher(aSasFormat.strip().toUpperCase(Locale.ROOT));
        if (!m.matches())
        {
            return null;
        }
        String family = m.group(1) == null ? "F" : m.group(1);
        String d = m.group(4) == null || m.group(4).isEmpty() ? "0" : m.group(4);
        if (aWidthFree)
        {
            return WIDTH_FREE.contains(family) && !m.group(2).isEmpty()
                    ? family + "." + Integer.parseInt(d)
                    : null;
        }
        Integer width = m.group(2) == null || m.group(2).isEmpty() ? DEFAULT_WIDTHS.get(family)
                : Integer.valueOf(m.group(2));
        return width == null ? null : family + width + "." + Integer.parseInt(d);
    }
}
