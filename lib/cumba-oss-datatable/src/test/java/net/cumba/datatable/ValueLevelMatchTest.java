package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import net.cumba.datatable.ValueLevelCell.State;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * PLAN-vlm-matcher-shared T3 and PLAN-bugfix-vlm-matcher-missing-ne row 3: the value-level
 * where-clause predicate, against hand-written expectations — the equality and ordering families,
 * the four cell states, the blank cells and values, and the cases C1–C14 of the first plan's case
 * table as re-pinned by the second (R0: <i>"A condition that is NE or NOT IN should match a missing
 * value"</i>; R1 (i) an absent own-dataset column reads its default, (ii) another dataset's
 * variable is unread; R2 a blank check value is "no value"; R4 the SAS order, which supersedes
 * C125). The cells reach the matcher through the allocation-free {@link ValueLevelReader} (owner
 * ruling 2026-11-21 on BF-C10): a state, and for a present value its text.
 */
class ValueLevelMatchTest
{

    private static final ValueLevelCell MIS = ValueLevelCell.missing(MissingValue.MIS);

    /** A test cell: a reader's state and, for {@link State#TEXT}, the text it hands over. */
    record Cell(ValueLevelCell state, String text)
    {

        @Override
        public String toString()
        {
            return state == State.TEXT ? "\"" + text + "\"" : state.toString();
        }
    }

    private static final Cell MISSING = new Cell(MIS, "");

    private static final Cell ABSENT = new Cell(State.ABSENT, "");

    private static final Cell UNREAD = new Cell(State.UNREAD, "");

    private static Cell t(String aText)
    {
        return new Cell(State.TEXT, aText);
    }


    /** One check on a test cell, through the overload its state takes. */
    private static boolean compare(@Nullable String aComparator, Cell aCell, List<String> aValues)
    {
        return aCell.state() == State.TEXT
                ? ValueLevelMatch.compare(aComparator, aCell.text(), aValues)
                : ValueLevelMatch.compare(aComparator, aCell.state(), aValues);
    }


    /** A reader over test cells by name (every row alike). */
    private static ValueLevelReader reader(Function<String, Cell> aCells)
    {
        return new ValueLevelReader()
        {

            @Override
            public ValueLevelCell cell(String aVariable, int aRow)
            {
                return aCells.apply(aVariable).state();
            }


            @Override
            public String text(String aVariable, int aRow)
            {
                return aCells.apply(aVariable).text();
            }
        };
    }


    /** {@link ValueLevelMatch#holds} over a reader of test cells, at row 0. */
    private static boolean holds(List<ValueLevelCheck> aSlice, Function<String, Cell> aCells)
    {
        return ValueLevelMatch.holds(aSlice, reader(aCells), 0);
    }


    /** A row of present texts; a name it does not carry is an ABSENT column. */
    private static Function<String, Cell> row(String... aKeyValues)
    {
        Map<String, Cell> m = new HashMap<>();
        for (int i = 0; i + 1 < aKeyValues.length; i += 2)
        {
            m.put(aKeyValues[i], t(aKeyValues[i + 1]));
        }
        return name -> m.getOrDefault(name, ABSENT);
    }


    private static Function<String, Cell> only(Cell aCell)
    {
        return _ -> aCell;
    }


    private static List<ValueLevelCheck> slice(String aComparator, @Nullable String aVariable,
            String... aValues)
    {
        return List.of(new ValueLevelCheck(aVariable, aComparator, List.of(aValues)));
    }


    @Test
    void equalityFamilyComparesStrings()
    {
        assertTrue(holds(slice("EQ", "X", "1"), row("X", "1")));
        assertFalse(holds(slice("EQ", "X", "1"), row("X", "1.0")));
        assertTrue(holds(slice("ne", "X", "1"), row("X", "2")));
        assertTrue(holds(slice("IN", "X", "A", "B"), row("X", "B")));
        assertFalse(holds(slice("IN", "X", "A", "B"), row("X", "C")));
        assertTrue(holds(slice("NOTIN", "X", "A", "B"), row("X", "C")));
        assertFalse(holds(slice("NOTIN", "X", "A", "B"), row("X", "A")));
        // the equality family compares a blank as "" like any value
        assertTrue(holds(slice("EQ", "X", ""), row("X", "")));
        assertFalse(holds(slice("EQ", "X"), row("X", "")));
        // BF-C4: a whitespace-only cell is read as "", on the cell side and the value side
        assertTrue(holds(slice("EQ", "X", ""), row("X", " ")));
        assertTrue(holds(slice("EQ", "X", " "), row("X", "")));
    }


    /** R4 (the SAS order) supersedes C125: a blank cell orders below every non-blank bound. */
    @Test
    void orderingFamilyIsNumericAwareAndPutsABlankCellLowest()
    {
        // numeric: 10 > 9; lexical would say "10" < "9"
        assertTrue(holds(slice("GT", "X", "9"), row("X", "10")));
        assertFalse(holds(slice("GT", "X", "9"), row("X", "8.5")));
        // lexical when one side is not a number
        assertTrue(holds(slice("GT", "X", "9"), row("X", "A")));
        assertTrue(holds(slice("LE", "X", "5"), row("X", "5.0")));
        assertTrue(holds(slice("GE", "X", "5"), row("X", "5")));
        assertTrue(holds(slice("LT", "X", "5"), row("X", "-1")));
        assertTrue(holds(slice("LT", "X", "5"), row("X", " ")));
        assertFalse(holds(slice("GT", "X", "5"), row("X", " ")));
        assertFalse(holds(slice("LT", "X"), row("X", "1")));
        assertFalse(holds(slice("XX", "X", "1"), row("X", "1")));
    }


    /**
     * R1 (i): an absent own-dataset column reads its default ({@code ""}); an unread cell, an
     * unresolved variable and a slice without a check never hold.
     */
    @Test
    void anAbsentColumnReadsItsDefaultAndUnreadUnresolvedOrNoCheckNeverMatch()
    {
        assertTrue(holds(slice("NOTIN", "X", "A"), row()));
        assertTrue(holds(slice("NE", "X", "A"), row()));
        assertTrue(holds(slice("EQ", "X", ""), row()));
        assertTrue(holds(slice("LT", "X", "5"), row()));
        assertFalse(holds(slice("EQ", "X", "A"), row()));
        assertFalse(holds(slice("NE", "X", "A"), only(UNREAD)));
        assertFalse(holds(slice("NOTIN", "X", "A"), only(UNREAD)));
        assertFalse(holds(slice("EQ", "X", ""), only(UNREAD)));
        assertFalse(holds(slice("NOTIN", null, "A"), row("X", "B")));
        assertFalse(holds(List.of(), row("X", "B")));
    }


    /**
     * R0 / R2 / R4 on a missing cell (each red against the earlier reading, where a missing cell
     * never held), and the pins that hold before and after.
     */
    @Test
    void aMissingCellIsAValue()
    {
        // R0: NE / NOTIN match a missing cell
        assertTrue(ValueLevelMatch.compare("NE", MIS, List.of("A")));
        assertTrue(ValueLevelMatch.compare("NOTIN", MIS, List.of("A")));
        assertTrue(ValueLevelMatch.compare("NOTIN", MIS, List.of()));
        // R2: a blank check value is "no value" — it equals every missing kind
        assertTrue(ValueLevelMatch.compare("EQ", MIS, List.of("")));
        assertTrue(holds(slice("EQ", "X", " "), only(MISSING)));
        assertTrue(ValueLevelMatch.compare("IN", MIS, List.of("A", "")));
        assertFalse(ValueLevelMatch.compare("NE", MIS, List.of("")));
        assertFalse(ValueLevelMatch.compare("NOTIN", MIS, List.of("A", "")));
        // BF-C3: a non-blank value never equals a missing cell, a marker text included
        assertFalse(ValueLevelMatch.compare("EQ", MIS, List.of(".")));
        assertTrue(ValueLevelMatch.compare("NE", MIS, List.of(".")));
        assertFalse(ValueLevelMatch.compare("IN", MIS, List.of("A")));
        // R4: below every non-blank bound
        assertTrue(ValueLevelMatch.compare("LT", MIS, List.of("5")));
        assertTrue(ValueLevelMatch.compare("LE", MIS, List.of("5")));
        assertTrue(ValueLevelMatch.compare("LT", MIS, List.of("-1E300")));
        assertFalse(ValueLevelMatch.compare("GT", MIS, List.of("5")));
        assertFalse(ValueLevelMatch.compare("GE", MIS, List.of("5")));
        // BF-C16: equal to a blank bound
        assertTrue(ValueLevelMatch.compare("LE", MIS, List.of("")));
        assertTrue(ValueLevelMatch.compare("GE", MIS, List.of("")));
        assertFalse(ValueLevelMatch.compare("LT", MIS, List.of("")));
        assertFalse(ValueLevelMatch.compare("GT", MIS, List.of("")));
        // no bound, no comparator
        assertFalse(ValueLevelMatch.compare("LT", MIS, List.of()));
        assertFalse(ValueLevelMatch.compare("XX", MIS, List.of("A")));
        assertFalse(ValueLevelMatch.compare(null, MIS, List.of("A")));
    }


    /** BF-C3: every missing kind is a missing cell; they answer alike on every check. */
    @Test
    void everyMissingKindAnswersAlike()
    {
        for (MissingValue k : MissingValue.values())
        {
            ValueLevelCell m = ValueLevelCell.missing(k);
            assertTrue(m instanceof ValueLevelCell.Missing mm && mm.kind() == k, k.name());
            for (String op : COMPARATORS)
            {
                for (List<String> values : VALUE_LISTS)
                {
                    assertEquals(ValueLevelMatch.compare(op, MIS, values),
                            ValueLevelMatch.compare(op, m, values),
                            k + " " + op + " " + quoted(values));
                }
            }
        }
    }


    /** A value list as a reader can tell {@code [""]} from {@code []}. */
    private static String quoted(List<String> aValues)
    {
        return aValues.stream().map(v -> "\"" + v + "\"").toList().toString();
    }

    private static final List<String> COMPARATORS = List.of("EQ", "NE", "IN", "NOTIN", "LT", "LE",
            "GT", "GE", "XX");

    private static final List<List<String>> VALUE_LISTS = List.of(List.of(), List.of(""),
            List.of("A"), List.of("5"), List.of("-5"), List.of("", "A"), List.of("A", "B"),
            List.of("A", ""), List.of("."));

    /**
     * The equivalence pin (section 3.2, control K3): an absent column, a stored {@code ""} and a
     * missing cell answer alike on every check of a generated population — the reason no typed
     * absent default is built. An unread cell answers {@code false} on every one.
     */
    @Test
    void anAbsentColumnABlankTextAndAMissingCellAnswerAlike()
    {
        for (String op : COMPARATORS)
        {
            for (List<String> values : VALUE_LISTS)
            {
                String what = op + " " + quoted(values);
                boolean blank = compare(op, t(""), values);
                assertEquals(blank, compare(op, ABSENT, values), what);
                assertEquals(blank, compare(op, MISSING, values), what);
                assertEquals(blank, compare(op, t("  "), values), what);
                assertFalse(compare(op, UNREAD, values), what);
            }
        }
    }


    /**
     * R1 (ii): a variable qualified with another dataset's name is unread; the reader is not asked.
     */
    @Test
    void aForeignVariableIsNeverReadAndNeverHolds()
    {
        List<String> read = new ArrayList<>();
        Function<String, Cell> cells = name ->
        {
            read.add(name);
            return MISSING;
        };
        assertFalse(holds(slice("NE", "DM.ARMCD", "X"), cells));
        assertFalse(holds(slice("NOTIN", "DM.ARMCD", "X"), cells));
        assertFalse(holds(slice("EQ", "DM.ARMCD", ""), cells));
        assertEquals(List.of(), read);
    }


    /**
     * One range check per row: comparator, cell, check values, the hand-written expectation, and
     * the case of the plan's table it stands for.
     */
    static Stream<Arguments> checks()
    {
        return Stream.of(
                // C1 (re-pinned, R0 / R4): a missing cell is a value — NE / NOTIN hold, it orders
                // lowest
                Arguments.of("EQ", MISSING, List.of("A"), false, "C1 EQ missing"),
                Arguments.of("NE", MISSING, List.of("A"), true, "C1 NE missing"),
                Arguments.of("IN", MISSING, List.of("A"), false, "C1 IN missing"),
                Arguments.of("NOTIN", MISSING, List.of("A"), true, "C1 NOTIN missing"),
                Arguments.of("LT", MISSING, List.of("5"), true, "C1 LT missing"),
                Arguments.of("GE", MISSING, List.of("5"), false, "C1 GE missing"),
                // C2 comparator null, blank or unknown
                Arguments.of(null, t("A"), List.of("A"), false, "C2 null comparator"),
                Arguments.of("", t("A"), List.of("A"), false, "C2 blank comparator"),
                Arguments.of("BETWEEN", t("5"), List.of("1", "9"), false, "C2 unknown comparator"),
                // C3 comparator case and padding
                Arguments.of(" eq ", t("A"), List.of("A"), true, "C3 padded lower eq"),
                Arguments.of("NotIn", t("B"), List.of("A"), true, "C3 mixed-case notin"),
                Arguments.of(" ge", t("5"), List.of("5"), true, "C3 padded ge"),
                // C4 EQ / NE without a check value
                Arguments.of("EQ", t("A"), List.of(), false, "C4 EQ no value"),
                Arguments.of("NE", t("A"), List.of(), false, "C4 NE no value"),
                // C5 EQ / NE read the first value only
                Arguments.of("EQ", t("B"), List.of("A", "B"), false, "C5 EQ second value"),
                Arguments.of("EQ", t("A"), List.of("A", "B"), true, "C5 EQ first value"),
                Arguments.of("NE", t("B"), List.of("A", "B"), true, "C5 NE second value"),
                Arguments.of("NE", t("A"), List.of("A", "B"), false, "C5 NE first value"),
                // C6 IN / NOTIN without values
                Arguments.of("IN", t("A"), List.of(), false, "C6 IN no values"),
                Arguments.of("NOTIN", t("A"), List.of(), true, "C6 NOTIN no values"),
                // C8 a blank cell: the equality family compares ""; ordering puts it below every
                // non-blank bound and equal to a blank one (R4, superseding C125)
                Arguments.of("EQ", t(""), List.of(""), true, "C8 EQ blank"),
                Arguments.of("NE", t(""), List.of("A"), true, "C8 NE blank"),
                Arguments.of("IN", t(""), List.of("", "A"), true, "C8 IN blank"),
                Arguments.of("NOTIN", t(""), List.of("A"), true, "C8 NOTIN blank"),
                Arguments.of("LT", t(""), List.of("5"), true, "C8 LT blank"),
                Arguments.of("GT", t("  "), List.of("5"), false, "C8 GT spaces"),
                Arguments.of("LE", t(""), List.of(""), true, "C8 LE blank, blank bound"),
                Arguments.of("LT", t(""), List.of(""), false, "C8 LT blank, blank bound"),
                Arguments.of("LT", t(""), List.of("B"), true, "C8 LT blank below a letter"),
                Arguments.of("GT", t("A"), List.of(""), true, "C8 GT a text above a blank bound"),
                // C9 ordering without a bound
                Arguments.of("LT", t("1"), List.of(), false, "C9 LT no bound"),
                Arguments.of("GE", t("1"), List.of(), false, "C9 GE no bound"),
                // C10 numeric when both parse, else lexical on the untrimmed cell
                Arguments.of("GT", t("10"), List.of("9"), true, "C10 numeric 10 > 9"),
                Arguments.of("LT", t("10"), List.of("9"), false, "C10 numeric 10 < 9"),
                Arguments.of("LE", t("5.0"), List.of("5"), true, "C10 numeric 5.0 <= 5"),
                Arguments.of("GE", t("-0.5"), List.of("-1"), true, "C10 numeric -0.5 >= -1"),
                Arguments.of("GT", t("A"), List.of("9"), true, "C10 lexical A > 9"),
                Arguments.of("LT", t("10"), List.of("9A"), true, "C10 lexical 10 < 9A"),
                Arguments.of("LT", t(" 9A"), List.of("10"), true, "C10 lexical untrimmed cell"),
                Arguments.of("GT", t("b"), List.of("B"), true, "C10 lexical case-sensitive"),
                // C11 Java-only number forms, NaN and Infinity parse (VM-4)
                Arguments.of("GT", t(" 50"), List.of("9"), true, "C11 leading blank parses"),
                Arguments.of("EQ", t(" 50"), List.of("50"), false, "C11 equality stays textual"),
                Arguments.of("GT", t("10d"), List.of("9"), true, "C11 10d parses"),
                Arguments.of("LT", t("0x1p3"), List.of("9"), true, "C11 0x1p3 is 8"),
                Arguments.of("GT", t("NaN"), List.of("1"), true, "C11 NaN sorts above"),
                Arguments.of("GT", t("Infinity"), List.of("1E300"), true, "C11 Infinity"),
                Arguments.of("LT", t("-Infinity"), List.of("-1"), true, "C11 -Infinity"));
    }


    @ParameterizedTest(name = "{4}")
    @MethodSource("checks")
    void oneRangeCheck(@Nullable String aComparator, Cell aCell, List<String> aValues,
            boolean aExpected, String aCase)
    {
        assertEquals(aExpected, compare(aComparator, aCell, aValues), aCase);
        // the same check as a one-check slice over a row carrying the cell
        Function<String, Cell> cell = name -> "X".equals(name) ? aCell : UNREAD;
        String comparator = aComparator != null ? aComparator : "";
        boolean viaSlice = holds(List.of(new ValueLevelCheck("X", comparator, aValues)), cell);
        assertEquals(aComparator != null && aExpected, viaSlice, aCase);
    }


    @Test
    void aCheckCopiesItsValuesInOrder()
    {
        // C7 (BF-C7): a CheckValue without text reaches the check as "" — the define's "no value"
        List<String> values = new ArrayList<>(List.of("B", "A"));
        ValueLevelCheck c = new ValueLevelCheck("X", "EQ", values);
        values.set(0, "Z");
        assertEquals(List.of("B", "A"), c.values());
        assertTrue(holds(List.of(c), row("X", "B")));
        assertFalse(holds(List.of(c), row("X", "A")));
    }


    @Test
    void theChecksOfASliceAreAndedInOrderAndShortCircuit()
    {
        // C12
        List<String> read = new ArrayList<>();
        ValueLevelReader cells = recording(read, Map.of("A", t("1"), "B", t("2")));
        List<ValueLevelCheck> both = List.of(new ValueLevelCheck("A", "EQ", List.of("1")),
                new ValueLevelCheck("B", "EQ", List.of("2")));
        assertTrue(ValueLevelMatch.holds(both, cells, 4));
        assertEquals(List.of("cell A 4", "text A 4", "cell B 4", "text B 4"), read);
        read.clear();
        List<ValueLevelCheck> firstFails = List.of(new ValueLevelCheck("A", "EQ", List.of("0")),
                new ValueLevelCheck("B", "EQ", List.of("2")));
        assertFalse(ValueLevelMatch.holds(firstFails, cells, 4));
        assertEquals(List.of("cell A 4", "text A 4"), read);
    }


    @Test
    void anUnresolvedOrNamelessVariableReadsNothing()
    {
        // C13 an unresolved RangeCheck/@ItemOID or a nameless condition ItemDef: variable null
        List<String> read = new ArrayList<>();
        Function<String, Cell> cells = name ->
        {
            read.add(name);
            return t("B");
        };
        assertFalse(holds(slice("NE", null, "A"), cells));
        assertFalse(holds(slice("NOTIN", null, "A"), cells));
        assertEquals(List.of(), read);
        // C14 a condition ItemDef with Name="": the cell of "" is whatever the caller answers
        // (no column: ABSENT, which reads its default "", R1 (i))
        assertTrue(holds(slice("NOTIN", "", "A"), row("X", "B")));
        assertFalse(holds(slice("NOTIN", "", "A"), only(UNREAD)));
        assertTrue(holds(slice("EQ", "", "B"), row("", "B")));
    }


    /** A reader that records every call ({@code "cell A 4"}, {@code "text A 4"}). */
    private static ValueLevelReader recording(List<String> aRead, Map<String, Cell> aCells)
    {
        return new ValueLevelReader()
        {

            @Override
            public ValueLevelCell cell(String aVariable, int aRow)
            {
                aRead.add("cell " + aVariable + " " + aRow);
                return aCells.getOrDefault(aVariable, ABSENT).state();
            }


            @Override
            public String text(String aVariable, int aRow)
            {
                aRead.add("text " + aVariable + " " + aRow);
                return aCells.getOrDefault(aVariable, ABSENT).text();
            }
        };
    }


    /**
     * The reader protocol (owner ruling 2026-11-21 on BF-C10): the matcher reads a cell's state
     * first and the text only for a present value, directly after its state and with the same
     * variable and row; a missing, absent or unread cell is never asked for a text.
     */
    @Test
    void theTextIsReadOnlyDirectlyAfterAPresentState()
    {
        List<String> read = new ArrayList<>();
        ValueLevelReader cells = recording(read,
                Map.of("A", t("1"), "M", MISSING, "U", UNREAD, "C", t("3")));
        List<ValueLevelCheck> slice = List.of(new ValueLevelCheck("A", "EQ", List.of("1")),
                new ValueLevelCheck("M", "NE", List.of("x")),
                new ValueLevelCheck("Z", "NE", List.of("x")),
                new ValueLevelCheck("C", "IN", List.of("2", "3")));
        assertTrue(ValueLevelMatch.holds(slice, cells, 9));
        assertEquals(
                List.of("cell A 9", "text A 9", "cell M 9", "cell Z 9", "cell C 9", "text C 9"),
                read);
        read.clear();
        assertFalse(ValueLevelMatch.holds(List.of(new ValueLevelCheck("U", "NE", List.of("x")),
                new ValueLevelCheck("A", "EQ", List.of("1"))), cells, 2));
        assertEquals(List.of("cell U 2"), read,
                "an unread cell stops the slice, unasked for a text");
    }


    /** The row reaches the reader: a table-backed reader answers each row's own cell. */
    @Test
    void theRowReachesTheReader()
    {
        String[] codes =
        {
                "GLUC", "HGB", ""
        };
        ValueLevelReader table = new ValueLevelReader()
        {

            @Override
            public ValueLevelCell cell(String aVariable, int aRow)
            {
                return aRow == 3 ? MIS : State.TEXT;
            }


            @Override
            public String text(String aVariable, int aRow)
            {
                return codes[aRow];
            }
        };
        List<ValueLevelCheck> gluc = slice("EQ", "LBTESTCD", "GLUC");
        List<ValueLevelCheck> blank = slice("EQ", "LBTESTCD", "");
        assertTrue(ValueLevelMatch.holds(gluc, table, 0));
        assertFalse(ValueLevelMatch.holds(gluc, table, 1));
        assertTrue(ValueLevelMatch.holds(blank, table, 2), "a stored \"\" is no value");
        assertTrue(ValueLevelMatch.holds(blank, table, 3), "so is a missing cell (R2)");
        assertFalse(ValueLevelMatch.holds(blank, table, 1));
    }


    /** A present value carries its text separately; the state overload refuses it. */
    @Test
    void theStateOverloadRefusesAPresentValue()
    {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ValueLevelMatch.compare("EQ", State.TEXT, List.of("A")));
        assertEquals("a present value is compared by its text: compare(String, String, List)",
                e.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> ValueLevelMatch.compare(null, State.TEXT, List.of("A")));
        assertTrue(ValueLevelMatch.compare("EQ", "A", List.of("A")));
        assertFalse(ValueLevelMatch.compare(null, "A", List.of("A")));
    }


    @Test
    void describeSaysTheCheck()
    {
        assertEquals("VSTESTCD = SYSBP",
                new ValueLevelCheck("VSTESTCD", "EQ", List.of("SYSBP")).describe());
        assertEquals("? not in (A, B)",
                new ValueLevelCheck(null, " notin ", List.of("A", "B")).describe());
        assertEquals("X BETWEEN (1, 9)",
                new ValueLevelCheck("X", "BETWEEN", List.of("1", "9")).describe());
        // BF-C4 / BF-C9: a blank value is normalised to "" and printed as ""
        ValueLevelCheck blank = new ValueLevelCheck("DSSCAT", "NE", List.of(" "));
        assertEquals(List.of(""), blank.values());
        assertEquals("DSSCAT ≠ \"\"", blank.describe());
        assertEquals("X in (A, \"\")",
                new ValueLevelCheck("X", "IN", List.of("A", "\t")).describe());
        // a foreign variable (R1 (ii)) prints qualified
        assertEquals("DM.ARMCD ≠ SCRNFAIL",
                new ValueLevelCheck("DM.ARMCD", "NE", List.of("SCRNFAIL")).describe());
    }
}
