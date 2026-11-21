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
 * every accept path a soundness pin (a text the JDK accepts is never rejected). Small and
 * throw-light, so these &mdash; not the large differential &mdash; kill the probe's mutants.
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
     * Shapes the probe leaves to the JDK although the JDK refuses them (the probe is sound, not
     * complete off the word start): a lone point, a hexadecimal letter where no form allows it, an
     * exponent without digits, a second point. They reach the kept catch; the residual throw count
     * measures them.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            ".", "-.", ".A", "0x10", "1e", "0x", "1.5.6", "1f5", "0x1p"
    })
    void cannotBeJavaDouble_leavesSomeRefusalsToTheJdk(String aText)
    {
        assertFalse(NumberText.cannotBeJavaDouble(aText), aText);
        assertTrue(OldJdkNumberParse.doubleThrows(aText), "pin premise: the JDK refuses " + aText);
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
        assertEquals(7.0, NumberText.parseDoubleOr("0x10", 7.0)); // the JDK rejects
        assertEquals(7.0, NumberText.parseDoubleOr("NaNf", 7.0)); // the probe rejects (word start)
        assertEquals(7.0, NumberText.parseDoubleOr("NA", 7.0)); // the probe rejects (word start)
        assertEquals(Double.doubleToRawLongBits(Double.NEGATIVE_INFINITY),
                Double.doubleToRawLongBits(NumberText.parseDoubleOr(" -Infinity\t", 7.0)));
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
