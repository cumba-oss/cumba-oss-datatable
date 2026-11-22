package net.cumba.datatable.values;

// OSS-IDENTITY datatable-numeric-text: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

/**
 * Exception-free probes in front of the JDK's number parsers
 * (PLAN-engine-exceptions-as-control-flow section 4.2, owner ruling EX-Q2: one probe class below
 * the engine). A per-cell path that asks "is this text a number?" by calling
 * {@link Double#parseDouble(String)} and catching the {@link NumberFormatException} pays an
 * exception object and a stack walk for every text that is not; these predicates answer the
 * refusals without one.
 *
 * <p>
 * Every {@code cannotBe…} predicate is <b>sound</b>: it answers {@code true} only for a text the
 * guarded JDK call throws on. {@link #cannotBeJavaDouble} is moreover <b>exact</b>: it reads the
 * whole grammar of {@link Double#valueOf(String)} (JDK 25's {@code FloatingDecimal}), so a
 * {@code false} means the JDK reads the text. The other two are not complete &mdash; a
 * {@code false} means "ask the JDK" (an overflow, an exponent out of range) &mdash; so a caller
 * keeps its JDK call and its catch behind them; behind the double probe the caller's catch only
 * guards that promise. Soundness and the double probe's exactness are proved by
 * {@code NumberTextDifferentialTest} against the JDK calls themselves; the residual throws of the
 * other two are measured, not assumed. The predicates neither allocate nor throw.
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
     * text. Exact: {@code true} exactly where it throws, by the JDK's grammar. Around the number
     * the characters up to U+0020 are trimmed (U+00A0 is not). Then an optional sign and either the
     * whole word {@code NaN} or {@code Infinity} (case-sensitive, no type suffix), or a number: a
     * decimal significand (ASCII digits with at most one point, at least one digit) with an
     * optional exponent ({@code e} / {@code E}, an optional sign, at least one digit), or a
     * hexadecimal significand after {@code 0x} / {@code 0X} (hexadecimal digits with at most one
     * point, at least one digit) with its MANDATORY binary exponent ({@code p} / {@code P}, an
     * optional sign, at least one decimal digit); at most one type suffix {@code f} / {@code F} /
     * {@code d} / {@code D}; then the end. The exponent's size never makes the JDK throw (it rounds
     * to zero or infinity).
     *
     * @param aText
     *            the text, as the caller would hand it to the parser.
     * @return {@code true} exactly if the parse throws.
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
        int i = from;
        char c = aText.charAt(i);
        if (c == '+' || c == '-')
        {
            i++;
            if (i == to)
            {
                return true;
            }
            c = aText.charAt(i);
        }
        if (c == 'N')
        {
            return !isExactly(aText, i, to, "NaN");
        }
        if (c == 'I')
        {
            return !isExactly(aText, i, to, "Infinity");
        }
        boolean hex = c == '0' && i + 1 < to && isHexMark(aText.charAt(i + 1));
        if (hex)
        {
            i += 2;
        }
        i = endOfSignificand(aText, i, to, hex);
        if (i < 0)
        {
            return true;
        }
        if (i < to && isExponentLetter(aText.charAt(i), hex))
        {
            i = endOfExponent(aText, i + 1, to);
            if (i < 0)
            {
                return true;
            }
        }
        else if (hex)
        {
            return true;
        }
        if (i < to && isTypeSuffix(aText.charAt(i)))
        {
            i++;
        }
        return i != to;
    }


    /**
     * {@link Double#parseDouble(String)}, or the given answer where it throws. Exact wherever the
     * caller's reject answer means what {@code aOnReject} means (for example {@link Double#NaN},
     * which the text {@code "NaN"} also parses to, where the caller cannot tell the two apart
     * either). A text {@link #cannotBeJavaDouble} refuses is answered without the JDK; every other
     * text goes to the parse, which on JDK 25 reads it (the probe is exact). The catch behind it
     * keeps the answer {@code aOnReject} on a runtime whose double grammar differs from the one the
     * probe reads: the promise it guards is the running JDK's grammar, which
     * {@code NumberTextDifferentialTest} proves only on the build's JDK.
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
        catch (NumberFormatException _)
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


    /** Whether {@code aText} holds exactly {@code aWord} from {@code aFrom} to {@code aTo}. */
    private static boolean isExactly(String aText, int aFrom, int aTo, String aWord)
    {
        return aTo - aFrom == aWord.length() && aText.startsWith(aWord, aFrom);
    }


    /**
     * The end of the significand that starts at {@code aFrom}: digits of the radix with at most one
     * point and at least one digit; {@code -1} where it has a second point or no digit.
     */
    private static int endOfSignificand(String aText, int aFrom, int aTo, boolean aHex)
    {
        boolean point = false;
        boolean digit = false;
        int i = aFrom;
        for (; i < aTo; i++)
        {
            char c = aText.charAt(i);
            if (c == '.')
            {
                if (point)
                {
                    return -1;
                }
                point = true;
            }
            else if (isAsciiDigit(c) || (aHex && isHexLetter(c)))
            {
                digit = true;
            }
            else
            {
                break;
            }
        }
        return digit ? i : -1;
    }


    /**
     * The end of the exponent digits after the exponent letter: an optional sign, then at least one
     * decimal digit; {@code -1} where there is none.
     */
    private static int endOfExponent(String aText, int aFrom, int aTo)
    {
        int i = aFrom;
        if (i < aTo && (aText.charAt(i) == '+' || aText.charAt(i) == '-'))
        {
            i++;
        }
        int digits = i;
        while (i < aTo && isAsciiDigit(aText.charAt(i)))
        {
            i++;
        }
        return i > digits ? i : -1;
    }


    private static boolean isHexMark(char aChar)
    {
        return aChar == 'x' || aChar == 'X';
    }


    private static boolean isHexLetter(char aChar)
    {
        return (aChar >= 'a' && aChar <= 'f') || (aChar >= 'A' && aChar <= 'F');
    }


    /** {@code e} / {@code E} after a decimal significand, {@code p} / {@code P} after a hex one. */
    private static boolean isExponentLetter(char aChar, boolean aHex)
    {
        return aHex ? aChar == 'p' || aChar == 'P' : aChar == 'e' || aChar == 'E';
    }


    private static boolean isTypeSuffix(char aChar)
    {
        return aChar == 'f' || aChar == 'F' || aChar == 'd' || aChar == 'D';
    }
}
