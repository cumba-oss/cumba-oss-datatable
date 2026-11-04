package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * The Define-XML <b>value-level where-clause predicate</b>: whether a slice (the range checks of
 * one {@code WhereClauseDef}) selects a row. It is the one statement of the semantics; the engine's
 * value-level resolver and the data browser's value-level reader both evaluate through it, each
 * over its own index of the define (PLAN-vlm-matcher-shared VM-1 (b)).
 *
 * <ul>
 * <li>The range checks of a slice are a logical <b>AND</b>, evaluated in order, short-circuit; a
 * slice without a range check never holds (Define-XML 2.1 section 5.3.10.1 requires one).</li>
 * <li>A {@code null} cell (an absent column, a missing value) and a check whose variable the define
 * does not resolve never hold, for every comparator. That {@code NE} and {@code NOTIN} are also
 * {@code false} on a {@code null} cell is the current where-clause behaviour, not a ruling: a
 * {@code null} here conflates an absent column with a missing value.</li>
 * <li>The comparator is trimmed and upper-cased; {@code null}, blank or unknown never holds.</li>
 * <li>{@code EQ} / {@code NE} compare the cell with the <b>first</b> check value as strings, and
 * are {@code false} without one; {@code IN} / {@code NOTIN} test membership (no values: {@code IN}
 * {@code false}, {@code NOTIN} {@code true}). The equality family compares a blank cell as
 * {@code ""} like any value.</li>
 * <li>{@code LT LE GT GE} need a bound and a non-blank cell, and compare numerically when both the
 * cell and the first check value parse as numbers, else lexically ({@link String#compareTo}) on the
 * untrimmed cell.</li>
 * <li>The numeric parse is {@link Double#valueOf(String)} of the trimmed text: it admits the
 * Java-only number forms ({@code 10d}, {@code 0x1p3}) and {@code NaN} / {@code Infinity}. This is
 * the comparison family's plain text coercion (PLAN-vlm-matcher-shared VM-4, ruling GS4 (b)): the
 * refusal of those forms applies to the numeric predicates, not to a comparison.</li>
 * <li>The navigation around the predicate is the callers': several {@code WhereClauseRef}s of one
 * value-level {@code ItemRef} are alternative slices (a logical OR), a dangling or check-less where
 * clause is no slice, and the first {@code ItemRef} by {@code OrderNumber} (none last, ties in
 * define order) that has a holding slice wins.</li>
 * </ul>
 * <p>
 * Stateless and thread-safe.
 * </p>
 */
public final class ValueLevelMatch
{

    private ValueLevelMatch()
    {
    }


    /**
     * Whether every check of a slice holds for the row.
     *
     * @param aSlice
     *            the range checks of one where clause, AND-ed.
     * @param aCell
     *            the row's value of a variable by name, {@code null} for an absent variable or a
     *            missing value.
     * @return {@code true} when every check holds; never for an empty slice.
     */
    public static boolean holds(List<ValueLevelCheck> aSlice,
            Function<String, @Nullable String> aCell)
    {
        if (aSlice.isEmpty())
        {
            return false;
        }
        for (ValueLevelCheck c : aSlice)
        {
            String var = c.variable();
            String actual = var == null ? null : aCell.apply(var);
            if (!compare(c.comparator(), actual, c.values()))
            {
                return false;
            }
        }
        return true;
    }


    /**
     * One range check (class comment): {@code EQ NE IN NOTIN} by string, {@code LT LE GT GE}
     * numeric-aware, never on a blank cell or without a bound.
     *
     * @param aComparator
     *            the comparator.
     * @param aActual
     *            the cell, {@code null} for an absent variable or a missing value.
     * @param aValues
     *            the check values.
     * @return whether the check holds.
     */
    public static boolean compare(@Nullable String aComparator, @Nullable String aActual,
            List<String> aValues)
    {
        if (aActual == null || aComparator == null)
        {
            return false;
        }
        return switch (aComparator.trim().toUpperCase(Locale.ROOT))
        {
        case "EQ" -> !aValues.isEmpty() && aActual.equals(aValues.get(0));
        case "NE" -> !aValues.isEmpty() && !aActual.equals(aValues.get(0));
        case "IN" -> aValues.contains(aActual);
        case "NOTIN" -> !aValues.contains(aActual);
        case "LT" -> ordered(aActual, aValues) && numericAware(aActual, aValues) < 0;
        case "LE" -> ordered(aActual, aValues) && numericAware(aActual, aValues) <= 0;
        case "GT" -> ordered(aActual, aValues) && numericAware(aActual, aValues) > 0;
        case "GE" -> ordered(aActual, aValues) && numericAware(aActual, aValues) >= 0;
        default -> false;
        };
    }


    private static boolean ordered(String aActual, List<String> aValues)
    {
        return !aValues.isEmpty() && !aActual.isBlank();
    }


    private static int numericAware(String aActual, List<String> aValues)
    {
        String bound = aValues.get(0);
        Double a = parseDouble(aActual);
        Double b = parseDouble(bound);
        if (a != null && b != null)
        {
            return Double.compare(a, b);
        }
        return aActual.compareTo(bound);
    }


    private static @Nullable Double parseDouble(@Nullable String aText)
    {
        if (aText == null || aText.isBlank())
        {
            return null;
        }
        try
        {
            return Double.valueOf(aText.trim());
        }
        catch (NumberFormatException _)
        {
            return null;
        }
    }
}
