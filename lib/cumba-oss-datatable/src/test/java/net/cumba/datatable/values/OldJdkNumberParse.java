package net.cumba.datatable.values;

// OSS-IDENTITY datatable-numeric-text: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.math.BigDecimal;
import java.util.regex.Pattern;

/**
 * The permanent oracles of {@link NumberText} (PLAN-engine-exceptions-as-control-flow EX-C5): the
 * JDK calls the probes stand in front of, verbatim, each answering "threw" by a sentinel, and the
 * regular expression of {@link Double#valueOf(String)}'s javadoc as a third, independent oracle.
 * Never edited to follow {@link NumberText}: a predicate that rejects what these accept is unsound.
 */
final class OldJdkNumberParse
{

    /** Whether {@link Double#parseDouble(String)} throws. */
    static boolean doubleThrows(String aText)
    {
        try
        {
            Double.parseDouble(aText);
            return false;
        }
        catch (NumberFormatException e)
        {
            return true;
        }
    }


    /** {@link Double#parseDouble(String)}'s raw bits, or {@code aOnReject}'s where it throws. */
    static long doubleBitsOr(String aText, double aOnReject)
    {
        try
        {
            return Double.doubleToRawLongBits(Double.parseDouble(aText));
        }
        catch (NumberFormatException e)
        {
            return Double.doubleToRawLongBits(aOnReject);
        }
    }


    /** Whether {@link Long#parseLong(String)} throws. */
    static boolean longThrows(String aText)
    {
        try
        {
            Long.parseLong(aText);
            return false;
        }
        catch (NumberFormatException e)
        {
            return true;
        }
    }


    /** Whether {@code new BigDecimal(String)} throws. */
    static boolean bigDecimalThrows(String aText)
    {
        try
        {
            new BigDecimal(aText);
            return false;
        }
        catch (NumberFormatException e)
        {
            return true;
        }
    }

    private static final String DIGITS = "(\\p{Digit}+)";

    private static final String HEX_DIGITS = "(\\p{XDigit}+)";

    private static final String EXP = "[eE][+-]?" + DIGITS;

    /** The regular expression of {@link Double#valueOf(String)}'s javadoc, verbatim. */
    static final Pattern DOUBLE_VALUE_OF_REGEX = Pattern.compile("[\\x00-\\x20]*" // leading space
            + "[+-]?(" // optional sign
            + "NaN|" // "NaN"
            + "Infinity|" // "Infinity"
            + "(((" + DIGITS + "(\\.)?(" + DIGITS + "?)(" + EXP + ")?)|" //
            + "(\\.(" + DIGITS + ")(" + EXP + ")?)|" //
            + "((" //
            + "(0[xX]" + HEX_DIGITS + "(\\.)?)|" //
            + "(0[xX]" + HEX_DIGITS + "?(\\.)" + HEX_DIGITS + ")" //
            + ")[pP][+-]?" + DIGITS + "))" //
            + "[fFdD]?))" //
            + "[\\x00-\\x20]*");

    private OldJdkNumberParse()
    {
        // oracle helpers only
    }
}
