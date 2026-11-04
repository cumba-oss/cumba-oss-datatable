package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * PLAN-vlm-matcher-shared T3: the value-level where-clause predicate, against hand-written
 * expectations — the equality and ordering families, the {@code null} and blank cells, and the
 * cases C1–C14 of the plan's case table.
 */
class ValueLevelMatchTest
{

    private static Function<String, @Nullable String> row(String... aKeyValues)
    {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i + 1 < aKeyValues.length; i += 2)
        {
            m.put(aKeyValues[i], aKeyValues[i + 1]);
        }
        return m::get;
    }


    private static List<ValueLevelCheck> slice(String aComparator, @Nullable String aVariable,
            String... aValues)
    {
        return List.of(new ValueLevelCheck(aVariable, aComparator, List.of(aValues)));
    }


    @Test
    void equalityFamilyComparesStrings()
    {
        assertTrue(ValueLevelMatch.holds(slice("EQ", "X", "1"), row("X", "1")));
        assertFalse(ValueLevelMatch.holds(slice("EQ", "X", "1"), row("X", "1.0")));
        assertTrue(ValueLevelMatch.holds(slice("ne", "X", "1"), row("X", "2")));
        assertTrue(ValueLevelMatch.holds(slice("IN", "X", "A", "B"), row("X", "B")));
        assertFalse(ValueLevelMatch.holds(slice("IN", "X", "A", "B"), row("X", "C")));
        assertTrue(ValueLevelMatch.holds(slice("NOTIN", "X", "A", "B"), row("X", "C")));
        assertFalse(ValueLevelMatch.holds(slice("NOTIN", "X", "A", "B"), row("X", "A")));
        // the equality family compares a blank as "" like any value
        assertTrue(ValueLevelMatch.holds(slice("EQ", "X", ""), row("X", "")));
        assertFalse(ValueLevelMatch.holds(slice("EQ", "X"), row("X", "")));
    }


    @Test
    void orderingFamilyIsNumericAwareAndRefusesABlankOrAMissingBound()
    {
        // numeric: 10 > 9; lexical would say "10" < "9"
        assertTrue(ValueLevelMatch.holds(slice("GT", "X", "9"), row("X", "10")));
        assertFalse(ValueLevelMatch.holds(slice("GT", "X", "9"), row("X", "8.5")));
        // lexical when one side is not a number
        assertTrue(ValueLevelMatch.holds(slice("GT", "X", "9"), row("X", "A")));
        assertTrue(ValueLevelMatch.holds(slice("LE", "X", "5"), row("X", "5.0")));
        assertTrue(ValueLevelMatch.holds(slice("GE", "X", "5"), row("X", "5")));
        assertTrue(ValueLevelMatch.holds(slice("LT", "X", "5"), row("X", "-1")));
        assertFalse(ValueLevelMatch.holds(slice("LT", "X", "5"), row("X", " ")));
        assertFalse(ValueLevelMatch.holds(slice("LT", "X"), row("X", "1")));
        assertFalse(ValueLevelMatch.holds(slice("XX", "X", "1"), row("X", "1")));
    }


    @Test
    void aNullCellAnUnresolvedVariableAndNoCheckNeverMatch()
    {
        assertFalse(ValueLevelMatch.holds(slice("NOTIN", "X", "A"), row()));
        assertFalse(ValueLevelMatch.holds(slice("NOTIN", null, "A"), row("X", "B")));
        assertFalse(ValueLevelMatch.holds(List.of(), row("X", "B")));
    }


    /**
     * One range check per row: comparator, cell, check values, the hand-written expectation, and
     * the case of the plan's table it stands for.
     */
    static Stream<Arguments> checks()
    {
        return Stream.of(
                // C1 a null cell never holds, NE / NOTIN included
                Arguments.of("EQ", null, List.of("A"), false, "C1 EQ null"),
                Arguments.of("NE", null, List.of("A"), false, "C1 NE null"),
                Arguments.of("IN", null, List.of("A"), false, "C1 IN null"),
                Arguments.of("NOTIN", null, List.of("A"), false, "C1 NOTIN null"),
                Arguments.of("LT", null, List.of("5"), false, "C1 LT null"),
                Arguments.of("GE", null, List.of("5"), false, "C1 GE null"),
                // C2 comparator null, blank or unknown
                Arguments.of(null, "A", List.of("A"), false, "C2 null comparator"),
                Arguments.of("", "A", List.of("A"), false, "C2 blank comparator"),
                Arguments.of("BETWEEN", "5", List.of("1", "9"), false, "C2 unknown comparator"),
                // C3 comparator case and padding
                Arguments.of(" eq ", "A", List.of("A"), true, "C3 padded lower eq"),
                Arguments.of("NotIn", "B", List.of("A"), true, "C3 mixed-case notin"),
                Arguments.of(" ge", "5", List.of("5"), true, "C3 padded ge"),
                // C4 EQ / NE without a check value
                Arguments.of("EQ", "A", List.of(), false, "C4 EQ no value"),
                Arguments.of("NE", "A", List.of(), false, "C4 NE no value"),
                // C5 EQ / NE read the first value only
                Arguments.of("EQ", "B", List.of("A", "B"), false, "C5 EQ second value"),
                Arguments.of("EQ", "A", List.of("A", "B"), true, "C5 EQ first value"),
                Arguments.of("NE", "B", List.of("A", "B"), true, "C5 NE second value"),
                Arguments.of("NE", "A", List.of("A", "B"), false, "C5 NE first value"),
                // C6 IN / NOTIN without values
                Arguments.of("IN", "A", List.of(), false, "C6 IN no values"),
                Arguments.of("NOTIN", "A", List.of(), true, "C6 NOTIN no values"),
                // C8 a blank cell: the equality family compares "", ordering never holds
                Arguments.of("EQ", "", List.of(""), true, "C8 EQ blank"),
                Arguments.of("NE", "", List.of("A"), true, "C8 NE blank"),
                Arguments.of("IN", "", List.of("", "A"), true, "C8 IN blank"),
                Arguments.of("NOTIN", "", List.of("A"), true, "C8 NOTIN blank"),
                Arguments.of("LT", "", List.of("5"), false, "C8 LT blank"),
                Arguments.of("GT", "  ", List.of("5"), false, "C8 GT spaces"),
                Arguments.of("LE", "", List.of(""), false, "C8 LE blank, blank bound"),
                // C9 ordering without a bound
                Arguments.of("LT", "1", List.of(), false, "C9 LT no bound"),
                Arguments.of("GE", "1", List.of(), false, "C9 GE no bound"),
                // C10 numeric when both parse, else lexical on the untrimmed cell
                Arguments.of("GT", "10", List.of("9"), true, "C10 numeric 10 > 9"),
                Arguments.of("LT", "10", List.of("9"), false, "C10 numeric 10 < 9"),
                Arguments.of("LE", "5.0", List.of("5"), true, "C10 numeric 5.0 <= 5"),
                Arguments.of("GE", "-0.5", List.of("-1"), true, "C10 numeric -0.5 >= -1"),
                Arguments.of("GT", "A", List.of("9"), true, "C10 lexical A > 9"),
                Arguments.of("LT", "10", List.of("9A"), true, "C10 lexical 10 < 9A"),
                Arguments.of("LT", " 9A", List.of("10"), true, "C10 lexical untrimmed cell"),
                Arguments.of("GT", "b", List.of("B"), true, "C10 lexical case-sensitive"),
                // C11 Java-only number forms, NaN and Infinity parse (VM-4)
                Arguments.of("GT", " 50", List.of("9"), true, "C11 leading blank parses"),
                Arguments.of("EQ", " 50", List.of("50"), false, "C11 equality stays textual"),
                Arguments.of("GT", "10d", List.of("9"), true, "C11 10d parses"),
                Arguments.of("LT", "0x1p3", List.of("9"), true, "C11 0x1p3 is 8"),
                Arguments.of("GT", "NaN", List.of("1"), true, "C11 NaN sorts above"),
                Arguments.of("GT", "Infinity", List.of("1E300"), true, "C11 Infinity"),
                Arguments.of("LT", "-Infinity", List.of("-1"), true, "C11 -Infinity"));
    }


    @ParameterizedTest(name = "{4}")
    @MethodSource("checks")
    void oneRangeCheck(@Nullable String aComparator, @Nullable String aCell, List<String> aValues,
            boolean aExpected, String aCase)
    {
        assertEquals(aExpected, ValueLevelMatch.compare(aComparator, aCell, aValues), aCase);
        // the same check as a one-check slice over a row carrying the cell
        Function<String, @Nullable String> cell = name -> "X".equals(name) ? aCell : null;
        String comparator = aComparator != null ? aComparator : "";
        boolean viaSlice = ValueLevelMatch
                .holds(List.of(new ValueLevelCheck("X", comparator, aValues)), cell);
        assertEquals(aComparator != null && aExpected, viaSlice, aCase);
    }


    @Test
    void aCheckCopiesItsValuesInOrder()
    {
        // C7: a CheckValue without text is dropped by the readers before the check is built, so the
        // first value is the first one with text
        List<String> values = new ArrayList<>(List.of("B", "A"));
        ValueLevelCheck c = new ValueLevelCheck("X", "EQ", values);
        values.set(0, "Z");
        assertEquals(List.of("B", "A"), c.values());
        assertTrue(ValueLevelMatch.holds(List.of(c), row("X", "B")));
        assertFalse(ValueLevelMatch.holds(List.of(c), row("X", "A")));
    }


    @Test
    void theChecksOfASliceAreAndedInOrderAndShortCircuit()
    {
        // C12
        List<String> read = new ArrayList<>();
        Function<String, @Nullable String> cells = name ->
        {
            read.add(name);
            return Map.of("A", "1", "B", "2").get(name);
        };
        List<ValueLevelCheck> both = List.of(new ValueLevelCheck("A", "EQ", List.of("1")),
                new ValueLevelCheck("B", "EQ", List.of("2")));
        assertTrue(ValueLevelMatch.holds(both, cells));
        assertEquals(List.of("A", "B"), read);
        read.clear();
        List<ValueLevelCheck> firstFails = List.of(new ValueLevelCheck("A", "EQ", List.of("0")),
                new ValueLevelCheck("B", "EQ", List.of("2")));
        assertFalse(ValueLevelMatch.holds(firstFails, cells));
        assertEquals(List.of("A"), read);
    }


    @Test
    void anUnresolvedOrNamelessVariableReadsNothing()
    {
        // C13 an unresolved RangeCheck/@ItemOID or a nameless condition ItemDef: variable null
        List<String> read = new ArrayList<>();
        Function<String, @Nullable String> cells = name ->
        {
            read.add(name);
            return "B";
        };
        assertFalse(ValueLevelMatch.holds(slice("NE", null, "A"), cells));
        assertFalse(ValueLevelMatch.holds(slice("NOTIN", null, "A"), cells));
        assertEquals(List.of(), read);
        // C14 a condition ItemDef with Name="": the cell of "" is whatever the caller answers
        // (no column: null, so nothing holds)
        assertFalse(ValueLevelMatch.holds(slice("NOTIN", "", "A"), row("X", "B")));
        assertTrue(ValueLevelMatch.holds(slice("EQ", "", "B"), row("", "B")));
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
    }
}
