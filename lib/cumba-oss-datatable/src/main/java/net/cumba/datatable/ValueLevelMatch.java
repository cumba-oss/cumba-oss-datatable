package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.List;
import java.util.Locale;
import net.cumba.datatable.values.MissingValue;
import net.cumba.datatable.values.NumberText;
import org.jspecify.annotations.Nullable;

/**
 * The Define-XML <b>value-level where-clause predicate</b>: whether a slice (the range checks of
 * one {@code WhereClauseDef}) selects a row. It is the one statement of the semantics; the engine's
 * value-level resolver and the data browser's value-level reader both evaluate through it, each
 * over its own index of the define (PLAN-vlm-matcher-shared VM-1 (b)).
 *
 * <p>
 * <b>A missing value is a value</b> (owner ruling, 2026-11-17: <i>"A condition that is NE or NOT IN
 * should match a missing value. [...] A missing value is a value like any other, it can be matched
 * with eq and any other value is ne to a missing value."</i>; PLAN-bugfix-vlm-matcher-missing-ne).
 * A {@link ValueLevelReader} hands each check variable's cell over as a {@link ValueLevelCell}
 * state: a present value (its text read separately), a missing cell of one kind, an
 * {@link ValueLevelCell.State#ABSENT absent} column of the value list's own dataset (it reads its
 * absent-column default, ruling BF-Q1 (i)), or {@link ValueLevelCell.State#UNREAD unread} (never
 * holds, BF-Q1 (ii)). Reading a row allocates nothing (owner ruling 2026-11-21 on BF-C10).
 * </p>
 *
 * <ul>
 * <li>The range checks of a slice are a logical <b>AND</b>, evaluated in order, short-circuit; a
 * slice without a range check never holds (Define-XML 2.1 section 5.3.10.1 requires one).</li>
 * <li>A check whose variable the define does not resolve ({@code null}) never holds; nor does a
 * variable qualified with another dataset's name ({@code DM.ARMCD}): no cross-dataset lookup exists
 * (BF-Q1 (ii)), so it is read as UNREAD without calling the reader.</li>
 * <li><b>"Blank" means {@link String#isBlank()}.</b> A blank text cell is compared as {@code ""};
 * the check values arrive normalised the same way ({@link ValueLevelCheck}'s contract). A blank
 * check value is the define's spelling of "no value" (ruling BF-Q2): it equals {@code ""} <b>and
 * every missing kind</b>. A non-blank check value never equals a missing cell, even when its text
 * is a marker such as {@code "."}.</li>
 * <li>The comparator is trimmed and upper-cased; {@code null}, blank or unknown never holds.</li>
 * <li>{@code EQ} / {@code NE} compare the cell with the <b>first</b> check value, and are
 * {@code false} without one; {@code IN} / {@code NOTIN} test membership (no values: {@code IN}
 * {@code false}, {@code NOTIN} {@code true}). So on a missing cell: {@code EQ ""} and
 * {@code IN (..., "")} hold, {@code NE v} and {@code NOTIN (...)} hold unless {@code v} / the list
 * is or contains the blank value.</li>
 * <li>{@code LT LE GT GE} need a bound. They follow <b>the SAS order</b> (ruling BF-Q4 (b), which
 * supersedes the ruling C125 for value-level where clauses: <i>"missing is lower than all non
 * missing values and missings compared to missings order as their byte value"</i>): a missing cell
 * is below every non-blank bound ({@link MissingValue#compareTotal}); a blank text cell is below
 * every non-blank bound too (lexically, as {@code ""}); a blank bound compares <b>equal</b> to a
 * blank cell and to a missing cell, and below every non-blank cell (BF-C16: an order and an
 * equality cannot both hold for one pair). Two present texts compare numerically when both parse as
 * numbers, else lexically ({@link String#compareTo}).</li>
 * <li>The numeric parse is {@link Double#valueOf(String)} of the trimmed text: it admits the
 * Java-only number forms ({@code 10d}, {@code 0x1p3}) and {@code NaN} / {@code Infinity}. This is
 * the comparison family's plain text coercion (PLAN-vlm-matcher-shared VM-4, ruling GS4 (b)): the
 * refusal of those forms applies to the numeric predicates, not to a comparison.</li>
 * <li>An absent column reads {@code ""} (a numeric column's default {@code MIS} answers alike on
 * every check: equal to a blank value, below every non-blank bound).</li>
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
     * Whether every check of a slice holds for a row.
     *
     * @param aSlice
     *            the range checks of one where clause, AND-ed.
     * @param aReader
     *            reads the row's cell of a check variable ({@link ValueLevelReader}'s protocol).
     * @param aRow
     *            the row.
     * @return {@code true} when every check holds; never for an empty slice.
     */
    public static boolean holds(List<ValueLevelCheck> aSlice, ValueLevelReader aReader, int aRow)
    {
        if (aSlice.isEmpty())
        {
            return false;
        }
        for (ValueLevelCheck c : aSlice)
        {
            String var = c.variable();
            // unresolved (C13), or another dataset's variable (BF-Q1 (ii)): read nothing
            if (var == null || var.indexOf('.') > 0)
            {
                return false;
            }
            ValueLevelCell cell = aReader.cell(var, aRow);
            // a present value's text is read only now, directly after its state (the protocol)
            boolean holds = cell == ValueLevelCell.State.TEXT
                    ? compare(c.comparator(), aReader.text(var, aRow), c.values())
                    : compare(c.comparator(), cell, c.values());
            if (!holds)
            {
                return false;
            }
        }
        return true;
    }


    /**
     * One range check on a present value's text (class comment).
     *
     * @param aComparator
     *            the comparator.
     * @param aText
     *            the text; a blank one is compared as {@code ""}.
     * @param aValues
     *            the check values, normalised as {@link ValueLevelCheck} carries them (a blank
     *            value is {@code ""}).
     * @return whether the check holds.
     */
    public static boolean compare(@Nullable String aComparator, String aText, List<String> aValues)
    {
        return aComparator != null && compareText(aComparator.trim().toUpperCase(Locale.ROOT),
                aText.isBlank() ? "" : aText, aValues);
    }


    /**
     * One range check on a cell that is not a present value (class comment): a missing cell, an
     * absent column (its default) or an unread one (never holds).
     *
     * @param aComparator
     *            the comparator.
     * @param aCell
     *            the cell; a present value is compared by its text
     *            ({@link #compare(String, String, List)}).
     * @param aValues
     *            the check values, normalised as {@link ValueLevelCheck} carries them.
     * @return whether the check holds.
     * @throws IllegalArgumentException
     *             for {@link ValueLevelCell.State#TEXT}, which carries no text.
     */
    public static boolean compare(@Nullable String aComparator, ValueLevelCell aCell,
            List<String> aValues)
    {
        if (aCell == ValueLevelCell.State.TEXT)
        {
            throw new IllegalArgumentException(
                    "a present value is compared by its text: compare(String, String, List)");
        }
        if (aComparator == null)
        {
            return false;
        }
        String op = aComparator.trim().toUpperCase(Locale.ROOT);
        return switch (aCell)
        {
        case ValueLevelCell.Missing m -> compareMissing(op, m.kind(), aValues);
        case ValueLevelCell.State s -> s == ValueLevelCell.State.ABSENT
                && compareText(op, "", aValues);
        };
    }


    private static boolean compareText(String aOp, String aActual, List<String> aValues)
    {
        return switch (aOp)
        {
        case "EQ" -> !aValues.isEmpty() && aActual.equals(aValues.get(0));
        case "NE" -> !aValues.isEmpty() && !aActual.equals(aValues.get(0));
        case "IN" -> aValues.contains(aActual);
        case "NOTIN" -> !aValues.contains(aActual);
        case "LT", "LE", "GT", "GE" -> !aValues.isEmpty()
                && ordering(aOp, numericAware(aActual, aValues.get(0)));
        default -> false;
        };
    }


    /** A missing cell (class comment): equal to the blank value only, below every other bound. */
    private static boolean compareMissing(String aOp, MissingValue aKind, List<String> aValues)
    {
        if (aValues.isEmpty())
        {
            return "NOTIN".equals(aOp);
        }
        String v0 = aValues.get(0);
        return switch (aOp)
        {
        case "EQ" -> v0.isEmpty();
        case "NE" -> !v0.isEmpty();
        case "IN" -> aValues.contains("");
        case "NOTIN" -> !aValues.contains("");
        case "LT", "LE", "GT", "GE" -> ordering(aOp,
                v0.isEmpty() ? 0 : MissingValue.compareTotal(aKind, null));
        default -> false;
        };
    }


    private static boolean ordering(String aOp, int aCmp)
    {
        return switch (aOp)
        {
        case "LT" -> aCmp < 0;
        case "LE" -> aCmp <= 0;
        case "GT" -> aCmp > 0;
        default -> aCmp >= 0; // GE: the callers pass the four ordering comparators only
        };
    }


    private static int numericAware(String aActual, String aBound)
    {
        Double a = parseDouble(aActual);
        Double b = parseDouble(aBound);
        if (a != null && b != null)
        {
            return Double.compare(a, b);
        }
        return aActual.compareTo(aBound);
    }


    private static @Nullable Double parseDouble(String aText)
    {
        if (aText.isBlank() || NumberText.cannotBeJavaDouble(aText))
        {
            // the probe trims what trim() trims, so it judges the text the parse is handed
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
