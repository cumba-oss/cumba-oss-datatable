package net.cumba.datatable.values;

// OSS-IDENTITY datatable-numeric-text: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

/**
 * Exception-free probes in front of the JDK's number parsers
 * (PLAN-engine-exceptions-as-control-flow section 4.2, owner ruling EX-Q2: one probe class below
 * the engine). A per-cell path that asks "is this text a number?" by calling
 * {@link Double#parseDouble(String)} and catching the {@link NumberFormatException} pays an
 * exception object and a stack walk for every text that is not; these predicates answer the common
 * refusals without one.
 *
 * <p>
 * Every {@code cannotBe…} predicate is <b>sound</b>: it answers {@code true} only for a text the
 * guarded JDK call throws on. It is not complete &mdash; a {@code false} means "ask the JDK"
 * &mdash; so a caller keeps its JDK call and its catch behind the predicate, and its answer stays
 * the JDK's by construction. Soundness is proved by {@code NumberTextDifferentialTest} against the
 * JDK calls themselves; completeness is measured (the residual throws), not assumed. The predicates
 * neither allocate nor throw.
 * </p>
 */
public final class NumberText
{

    private NumberText()
    {
        // static helpers only
    }


    /**
     * Whether {@link Double#parseDouble(String)} (= {@link Double#valueOf(String)}) throws on the
     * text. {@code true} only where it throws: a blank text; a text whose first character after an
     * optional sign is not a digit, {@code .}, {@code N} or {@code I}; a character outside the
     * alphabet of the JDK's decimal, hexadecimal, {@code NaN} / {@code Infinity} and type-suffix
     * forms; a sign anywhere but in front or right after an exponent letter ({@code 2012-01-01}).
     * The JDK trims characters up to U+0020 first, and so does this predicate (U+00A0 is not
     * trimmed).
     *
     * @param aText
     *            the text, as the caller would hand it to the parser.
     * @return {@code true} only if the parse throws; {@code false} means the JDK decides.
     */
    public static boolean cannotBeJavaDouble(String aText)
    {
        int from = 0;
        int to = aText.length();
        while (from < to && aText.charAt(from) <= ' ')
        {
            from++;
        }
        while (to > from && aText.charAt(to - 1) <= ' ')
        {
            to--;
        }
        if (from == to)
        {
            return true;
        }
        int first = from;
        char c = aText.charAt(first);
        if (c == '+' || c == '-')
        {
            first++;
            if (first == to)
            {
                return true;
            }
            c = aText.charAt(first);
        }
        if (!(isAsciiDigit(c) || c == '.' || c == 'N' || c == 'I'))
        {
            return true;
        }
        for (int k = first + 1; k < to; k++)
        {
            char d = aText.charAt(k);
            if (!isDoubleAlphabet(d))
            {
                return true;
            }
            if ((d == '+' || d == '-') && !isExponentLetter(aText.charAt(k - 1)))
            {
                return true;
            }
        }
        return false;
    }


    /**
     * {@link Double#parseDouble(String)}, or the given answer where it throws; never throws. Exact
     * wherever the caller's reject answer means what {@code aOnReject} means (for example
     * {@link Double#NaN}, which the text {@code "NaN"} also parses to, where the caller cannot tell
     * the two apart either).
     *
     * @param aText
     *            the text.
     * @param aOnReject
     *            the answer for a text the JDK refuses.
     * @return the parsed value, or {@code aOnReject}.
     */
    public static double parseDoubleOr(String aText, double aOnReject)
    {
        if (cannotBeJavaDouble(aText))
        {
            return aOnReject;
        }
        try
        {
            return Double.parseDouble(aText);
        }
        catch (NumberFormatException e)
        {
            return aOnReject;
        }
    }


    /**
     * Whether {@link Long#parseLong(String)} (radix 10) throws on the text. {@code true} only where
     * it throws: an empty text, a lone sign, or a character after the optional leading sign that is
     * no decimal digit by {@link Character#digit(char, int)} &mdash; so Unicode decimal digits are
     * accepted as the JDK accepts them ({@code "١٢٣"} is 123), and no white space is trimmed. An
     * overflow is left to the JDK.
     *
     * @param aText
     *            the text.
     * @return {@code true} only if the parse throws; {@code false} means the JDK decides.
     */
    public static boolean cannotBeJavaLong(String aText)
    {
        int length = aText.length();
        if (length == 0)
        {
            return true;
        }
        int i = 0;
        char c = aText.charAt(0);
        if (c == '+' || c == '-')
        {
            if (length == 1)
            {
                return true;
            }
            i = 1;
        }
        for (; i < length; i++)
        {
            if (Character.digit(aText.charAt(i), 10) < 0)
            {
                return true;
            }
        }
        return false;
    }


    /**
     * Whether {@code new BigDecimal(String)} throws on the text. {@code true} only where it throws:
     * an empty text; a character that is neither a sign, {@code .}, {@code e} / {@code E} nor a
     * digit by {@link Character#isDigit(char)} (no white space is trimmed); a sign anywhere but in
     * front or right after the exponent letter; a second {@code .} or a {@code .} in the exponent;
     * a second exponent letter; a significand or an exponent without a digit. Unicode decimal
     * digits are accepted in both parts as the JDK accepts them ({@code "1e١"} is 1E+1); the
     * exponent's range is left to the JDK.
     *
     * @param aText
     *            the text.
     * @return {@code true} only if the constructor throws; {@code false} means the JDK decides.
     */
    public static boolean cannotBeBigDecimal(String aText)
    {
        int length = aText.length();
        if (length == 0)
        {
            return true;
        }
        int i = 0;
        char c = aText.charAt(0);
        if (c == '+' || c == '-')
        {
            i = 1;
        }
        boolean dot = false;
        boolean significandDigit = false;
        for (; i < length; i++)
        {
            c = aText.charAt(i);
            if (c == '.')
            {
                if (dot)
                {
                    return true;
                }
                dot = true;
            }
            else if (c == 'e' || c == 'E')
            {
                return !significandDigit || cannotBeExponent(aText, i + 1);
            }
            else if (Character.isDigit(c))
            {
                significandDigit = true;
            }
            else
            {
                return true;
            }
        }
        return !significandDigit;
    }


    /** The exponent after {@code e} / {@code E}: an optional sign, then at least one digit. */
    private static boolean cannotBeExponent(String aText, int aFrom)
    {
        int length = aText.length();
        int i = aFrom;
        if (i < length && (aText.charAt(i) == '+' || aText.charAt(i) == '-'))
        {
            i++;
        }
        if (i == length)
        {
            return true;
        }
        for (; i < length; i++)
        {
            if (!Character.isDigit(aText.charAt(i)))
            {
                return true;
            }
        }
        return false;
    }


    private static boolean isAsciiDigit(char aChar)
    {
        return aChar >= '0' && aChar <= '9';
    }


    private static boolean isExponentLetter(char aChar)
    {
        return aChar == 'e' || aChar == 'E' || aChar == 'p' || aChar == 'P';
    }


    /**
     * The characters of every form {@link Double#parseDouble(String)} accepts after the first:
     * digits, the point, signs, the hexadecimal digits (which cover the exponent letter {@code e}
     * and the type suffixes {@code f} / {@code d}), {@code x}, {@code p}, and the letters of
     * {@code NaN} and {@code Infinity}.
     */
    private static boolean isDoubleAlphabet(char aChar)
    {
        return isAsciiDigit(aChar) || (aChar >= 'a' && aChar <= 'f')
                || (aChar >= 'A' && aChar <= 'F') || switch (aChar)
                {
                case '.', '+', '-', 'x', 'X', 'p', 'P', 'N', 'I', 'n', 'i', 't', 'y' -> true;
                default -> false;
                };
    }
}
