package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.ArrayList;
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
 *            the check values, in order. <b>Contract:</b> a blank value ({@link String#isBlank()})
 *            is normalised to {@code ""} here, once, so every consumer (the matcher,
 *            {@link #describe()}, the codec, a translator) sees the define's "no value" as
 *            {@code ""} (PLAN-bugfix-vlm-matcher-missing-ne BF-C4; a text-less
 *            {@code <CheckValue/>} is read as {@code ""}, ruling BF-Q2).
 */
public record ValueLevelCheck(@Nullable String variable, String comparator, List<String> values)
{

    /** Normalises each blank value to {@code ""} and copies the values. */
    public ValueLevelCheck
    {
        List<String> normalised = new ArrayList<>(values.size());
        for (String v : values)
        {
            normalised.add(v.isBlank() ? "" : v);
        }
        values = List.copyOf(normalised);
    }


    /**
     * The check as a reader would say it, e.g. {@code VSTESTCD = SYSBP}; a blank value prints as
     * {@code ""}.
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
        List<String> shown = values.stream().map(v -> v.isEmpty() ? "\"\"" : v).toList();
        String vals = shown.size() == 1 ? shown.get(0) : "(" + String.join(", ", shown) + ")";
        return var + " " + op + " " + vals;
    }
}
