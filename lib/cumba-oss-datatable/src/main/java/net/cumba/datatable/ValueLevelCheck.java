package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * One range check of a Define-XML value-level where clause, as {@link ValueLevelMatch} evaluates
 * it.
 *
 * @param variable
 *            the variable the check reads, or {@code null} when the define does not resolve it
 *            (such a check never matches).
 * @param comparator
 *            the comparator ({@code EQ}, {@code NE}, {@code IN}, {@code NOTIN}, {@code LT},
 *            {@code LE}, {@code GT}, {@code GE}).
 * @param values
 *            the check values, in order.
 */
public record ValueLevelCheck(@Nullable String variable, String comparator, List<String> values)
{

    /** Copies the values. */
    public ValueLevelCheck
    {
        values = List.copyOf(values);
    }


    /**
     * The check as a reader would say it, e.g. {@code VSTESTCD = SYSBP}.
     *
     * @return the check text.
     */
    public String describe()
    {
        String var = variable != null ? variable : "?";
        String op = switch (comparator.trim().toUpperCase(Locale.ROOT))
        {
        case "EQ" -> "=";
        case "NE" -> "≠";
        case "LT" -> "<";
        case "LE" -> "≤";
        case "GT" -> ">";
        case "GE" -> "≥";
        case "IN" -> "in";
        case "NOTIN" -> "not in";
        default -> comparator;
        };
        String vals = values.size() == 1 ? values.get(0) : "(" + String.join(", ", values) + ")";
        return var + " " + op + " " + vals;
    }
}
