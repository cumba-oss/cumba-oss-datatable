package net.cumba.datatable.values;

// OSS-IDENTITY datatable-numeric-text: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Branch pins of {@link NumberText} (PLAN-engine-exceptions-as-control-flow section 4.7): every
 * reject branch has a completeness pin (the probe answers {@code true} without asking the JDK) and
 * every accept path a soundness pin (a text the JDK accepts is never rejected); the double probe is
 * exact, so its pins name every rule of the JDK's grammar on both sides. Small and throw-light, so
 * these &mdash; not the large differential &mdash; kill the probe's mutants.
 */
class NumberTextPinsTest
{

    @ParameterizedTest
    @ValueSource(strings =
    {
            "", " ", "\t\n", "-", "+", " - ", "Y", "e5", "nan", "inf", "x1", "a", "_1", "1_000",
            "1,000", "1 2", "2012-01-01", "1-2", "1e+-5", "+-1", "--1", "1.5.6:7", "12:30", "1/2",
            "١٢٣", "１２３", "1\u00A0", "\u00A01", "N/A", "1Z", "1eZ"
    })
    void cannotBeJavaDouble_rejectsWhatTheJdkRefuses(String aText)
    {
        assertTrue(NumberText.cannotBeJavaDouble(aText), aText);
        assertTrue(OldJdkNumberParse.doubleThrows(aText), "pin premise: the JDK refuses " + aText);
    }


    /**
     * The {@code N} / {@code I} start is exact: after the optional sign the JDK reads only the
     * whole words {@code NaN} and {@code Infinity} there, so the CDISC flags and codes that start
     * with those letters ({@code N}, {@code NA}, {@code ND}, {@code NE}, {@code I}) never reach it,
     * nor a near miss of a word (its case, a type suffix, a missing or extra letter), nor the word
     * letters after a digit.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "N", "NA", "ND", "NE", "NO", "NY", "I", "IN", " NA ", "-N", "+N", "+I", "-NA", "Nan",
            "NAN", "nan", "Na", "NaNN", "NaN0", "NaN.", "NaNe1", "NaNNaN", "NaNf", "NaND", "Inf",
            "INFINITY", "Infinit", "Infinityy", "Infinityd", "InfinityF", "Infinity0", "N a N",
            "NaN\u00A0", "\u00A0NaN", "+-NaN", "-+Infinity", "++NaN", "1NaN", "1Infinity", "2n",
            "0x1Ip1", "1.5y", "1e1t"
    })
    void cannotBeJavaDouble_rejectsEveryWordStartTheJdkRefuses(String aText)
    {
        assertTrue(NumberText.cannotBeJavaDouble(aText), aText);
        assertTrue(OldJdkNumberParse.doubleThrows(aText), "pin premise: the JDK refuses " + aText);
    }


    @ParameterizedTest
    @ValueSource(strings =
    {
            "0", "1", "-1", "+1", " 1 ", "\t-2.5\n", "1.", ".5", "-0", "1e3", "1E-5", "1.5e+10",
            "NaN", "-NaN", "+NaN", "Infinity", "-Infinity", "1e3f", "1d", "1.5E-3D", "0x1p3",
            "0X1.8P1", "0x.8p+1", "0x1p-3", "1e400", "1e-400", "4.9e-324", "\u0000 7 \u001F",
            " NaN ", "\tInfinity\n", "-Infinity ", "+Infinity", "\u0000NaN\u001F", " +NaN"
    })
    void cannotBeJavaDouble_acceptsWhatTheJdkReads(String aText)
    {
        assertFalse(NumberText.cannotBeJavaDouble(aText), aText);
        assertFalse(OldJdkNumberParse.doubleThrows(aText), "pin premise: the JDK reads " + aText);
    }


    /**
     * The double probe is exact off the word start too: one pin set per rule of the JDK's grammar
     * ({@code FloatingDecimal.readJavaFormatString}), each text refused for that rule alone. A
     * significand needs a digit: a lone point, a bare {@code 0x}, a hexadecimal point without a
     * digit.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            ".", "-.", " . ", "+.", ".e1", "+.e5", ".f", ".d", "0x", "-0X", "0x.", "0xp1", "0x.p1",
            "-0X.P-1", "0xf", "0x.e"
    })
    void cannotBeJavaDouble_rejectsASignificandWithoutADigit(String aText)
    {
        assertRefused(aText);
    }


    /** A significand has at most one point, in either radix. */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "1..2", "1.5.6", "..", "..5", ".1.", "1.2.", "1.2.e3", "0x1..8p1", "0x.1.p0", "1.2.3",
            "-1.0.0", "1.5.6:7"
    })
    void cannotBeJavaDouble_rejectsASecondPoint(String aText)
    {
        assertRefused(aText);
    }


    /**
     * An exponent letter needs at least one decimal digit after its optional sign, in either radix;
     * a hexadecimal letter is no exponent digit.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "1e", "1E", "1e+", "1E-", ".5e", "1ee2", "1e+f", "1ed", "1eA", "1e+e1", "1e1.5", "0x1p",
            "0x1P+", "0x1p-d", "0x1pf", "0x1pA", "0x1p0x1", "0x1p1.5"
    })
    void cannotBeJavaDouble_rejectsAnExponentWithoutDigits(String aText)
    {
        assertRefused(aText);
    }


    /**
     * A hexadecimal significand needs its binary exponent ({@code p} / {@code P}); the letters
     * {@code e}, {@code f} and {@code d} are hexadecimal digits there, not an exponent or a suffix.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "0x10", "0x1", "0X1.8", "0x1f", "0x1d", "0xA", "-0x1e1", "0x1.8e1", "0xAbC",
            "0x1000ffff", " 0x10 "
    })
    void cannotBeJavaDouble_rejectsAHexFormWithoutABinaryExponent(String aText)
    {
        assertRefused(aText);
    }


    /**
     * A decimal significand takes no hexadecimal letter and no {@code p}; {@code 0x} opens a
     * hexadecimal form only as the significand's first two characters.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "1a", "1A5", "5c", "1b", "1p3", "1.5P-3", "00x1p0", "1x1p0", "0x0x1p0", "0xg1p0",
            ".0x1p0", "-00x1p0", "0x1p1x"
    })
    void cannotBeJavaDouble_rejectsALetterOfTheOtherRadix(String aText)
    {
        assertRefused(aText);
    }


    /** At most one type suffix, and only at the end (white space up to U+0020 may follow). */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "1f5", "1fd", "1dd", "1fF", "1f.", "1fe1", "1df", "1f1", "f", "d", "-D", "0x1p1ff",
            "0x1p1fd", "1e1f1", "1f\u00A0"
    })
    void cannotBeJavaDouble_rejectsAMisplacedOrSecondSuffix(String aText)
    {
        assertRefused(aText);
    }


    /** The JDK trims only around the number: white space up to U+0020 inside it refuses. */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "1 2", "1 e5", "1e 5", "1e- 5", "0 x1p0", "0x 1p0", "0x1 p0", "1 f", "- 1", "1.\t5",
            "1\u00002", "0x1p1 d"
    })
    void cannotBeJavaDouble_rejectsWhiteSpaceInsideTheNumber(String aText)
    {
        assertRefused(aText);
    }


    /** A sign goes in front of the significand or right after the exponent letter, once. */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "1-2", "1e+-5", "+-1", "--1", "1+", "1e5-", "0x1p+-1", "0x1-p1", "1.-5", "1e5+1",
            "0x-1p1", "-0x+1p1"
    })
    void cannotBeJavaDouble_rejectsASignOutOfPlace(String aText)
    {
        assertRefused(aText);
    }


    /**
     * The accepting side of the same rules: both radixes with every optional part, one suffix,
     * leading zeros, an exponent of any size (the JDK rounds it to zero or infinity, it never
     * throws), the trim around a hexadecimal form.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "0x1p0d", "0XAp-1F", "0x0p0", "0x.0p0", "0xAbC.dEfp+10D", "1e0f ", "1.e1", ".5E5d",
            "-0x1P1", "0x1p99999999999", "1e99999999999", "-1e-99999999999",
            "1.0e+00000000000000000005", "00.5", "0.", "0x00.0p0", "007", "0x1p1\t", "\u00000x1p1",
            "+0x.8p1f", "0x1.p1", "0xe.ep+1", "1E1D", "-.5e-0", "0x1e1p1"
    })
    void cannotBeJavaDouble_acceptsEveryFormOfTheGrammar(String aText)
    {
        assertFalse(NumberText.cannotBeJavaDouble(aText), aText);
        assertFalse(OldJdkNumberParse.doubleThrows(aText), "pin premise: the JDK reads " + aText);
    }


    @Test
    void parseDoubleOr_answersTheJdkValueOrTheRejectAnswer()
    {
        assertEquals(Double.doubleToRawLongBits(-0.0),
                Double.doubleToRawLongBits(NumberText.parseDoubleOr("-0", 7.0)));
        assertEquals(Double.doubleToRawLongBits(Double.NaN),
                Double.doubleToRawLongBits(NumberText.parseDoubleOr("NaN", 7.0)));
        assertEquals(1000.0, NumberText.parseDoubleOr(" 1e3 ", 7.0));
        assertEquals(8.0, NumberText.parseDoubleOr("0x1p3", 7.0));
        assertEquals(7.0, NumberText.parseDoubleOr("Y", 7.0)); // the probe rejects
        assertEquals(7.0, NumberText.parseDoubleOr("0x10", 7.0)); // the probe rejects (no p)
        assertEquals(7.0, NumberText.parseDoubleOr("1..2", 7.0)); // the probe rejects (two points)
        assertEquals(7.0, NumberText.parseDoubleOr("NaNf", 7.0)); // the probe rejects (word start)
        assertEquals(7.0, NumberText.parseDoubleOr("NA", 7.0)); // the probe rejects (word start)
        assertEquals(Double.doubleToRawLongBits(Double.NEGATIVE_INFINITY),
                Double.doubleToRawLongBits(NumberText.parseDoubleOr(" -Infinity\t", 7.0)));
    }


    /** The probe refuses the text, and the JDK does (the pin's premise). */
    private static void assertRefused(String aText)
    {
        assertTrue(NumberText.cannotBeJavaDouble(aText), aText);
        assertTrue(OldJdkNumberParse.doubleThrows(aText), "pin premise: the JDK refuses " + aText);
    }


    @ParameterizedTest
    @ValueSource(strings =
    {
            "", "-", "+", " 1", "1 ", "1.0", "1e3", "x", "1-", "--1", "+-1", "1_0", "0x10"
    })
    void cannotBeJavaLong_rejectsWhatTheJdkRefuses(String aText)
    {
        assertTrue(NumberText.cannotBeJavaLong(aText), aText);
        assertTrue(OldJdkNumberParse.longThrows(aText), "pin premise: the JDK refuses " + aText);
    }


    @ParameterizedTest
    @ValueSource(strings =
    {
            "0", "-1", "+1", "007", "١٢٣", "１２３", "9223372036854775807", "-9223372036854775808"
    })
    void cannotBeJavaLong_acceptsWhatTheJdkReads(String aText)
    {
        assertFalse(NumberText.cannotBeJavaLong(aText), aText);
        assertFalse(OldJdkNumberParse.longThrows(aText), "pin premise: the JDK reads " + aText);
    }


    @Test
    void cannotBeJavaLong_leavesAnOverflowToTheJdk()
    {
        assertFalse(NumberText.cannotBeJavaLong("9223372036854775808"));
        assertTrue(OldJdkNumberParse.longThrows("9223372036854775808"));
    }


    @ParameterizedTest
    @ValueSource(strings =
    {
            "", "-", "+", ".", "-.", " 1", "1 ", "1..2", "1.2.3", "1e", "1e+", "1E-", "e5", ".e1",
            "1e1.5", "1e1e1", "1e--1", "1-2", "+-1", "x", "1x", "1_0", "1,0", "NaN", "Infinity",
            "0x10", "1e1 "
    })
    void cannotBeBigDecimal_rejectsWhatTheJdkRefuses(String aText)
    {
        assertTrue(NumberText.cannotBeBigDecimal(aText), aText);
        assertTrue(OldJdkNumberParse.bigDecimalThrows(aText),
                "pin premise: the JDK refuses " + aText);
    }


    @ParameterizedTest
    @ValueSource(strings =
    {
            "0", "-1", "+1.5", "1.", ".5", "1e3", "1E+3", "-1.5e-3", "١٢٣", "1e١", "1E2147483648"
    })
    void cannotBeBigDecimal_acceptsWhatTheJdkReads(String aText)
    {
        assertFalse(NumberText.cannotBeBigDecimal(aText), aText);
        assertFalse(OldJdkNumberParse.bigDecimalThrows(aText),
                "pin premise: the JDK reads " + aText);
    }


    @Test
    void cannotBeBigDecimal_leavesTheExponentRangeToTheJdk()
    {
        assertFalse(NumberText.cannotBeBigDecimal("1e9999999999"));
        assertTrue(OldJdkNumberParse.bigDecimalThrows("1e9999999999"));
        assertFalse(NumberText.cannotBeBigDecimal("1E-2147483649"));
        assertTrue(OldJdkNumberParse.bigDecimalThrows("1E-2147483649"));
    }
}
