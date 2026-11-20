package net.cumba.datatable.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.CharBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The three kinds a source's non-finite number becomes &mdash; {@link MissingValue#NAN},
 * {@link MissingValue#NEG_INF}, {@link MissingValue#POS_INF} &mdash; their codes, their notations,
 * the retired numpy code and names, and the two lookups a reader uses
 * ({@link MissingValue#forNonFinite(double)}, {@link MissingValue#forNumberToken(CharSequence)}). ⭐
 * Owner rulings 2026-11-15 (PLAN-feature-infinity-missing-values): <b>IF-D1</b> <i>"add +- infinity
 * and normal NaN as MissingValue enums"</i>, <b>IF-D3</b> R's and numpy's NaN kinds merged into the
 * plain NaN (old code 21 is read, never written), <b>IF-D5</b> <i>"for now they are missing values
 * and sorted as such"</i>.
 *
 * <p>
 * The store side of the alias ({@code DataValueDouble.normalizeForStore}) is pinned in
 * {@code DataValueDoubleNormalizeForStoreTest}, the buffers in the impl module's
 * {@code NonFiniteKindsInBuffersTest}; the bare-NaN predicate both lookups share in
 * {@code MissingValueBareNaNTest}.
 * </p>
 */
class MissingValueNonFiniteTest
{

    /** The retired code of numpy's NaN: no constant carries it, every decode answers NAN. */
    private static final int RETIRED_NP_NAN_CODE = 21;

    /** A quiet NaN carrying the retired code where a constant's byte sits, bits [50:43]. */
    private static final double RETIRED_PAYLOAD = Double
            .longBitsToDouble(0x7FF8_0000_0000_0000L | ((long) RETIRED_NP_NAN_CODE << 43));

    /**
     * Decodes to no constant and is not bare: it starts {@code 0xFFFF}, like an in-file SAS code.
     */
    private static final double UNRECOGNISED = Double.longBitsToDouble(0xFFFF_0000_0000_0000L);

    /** R's {@code NA_real_}: a signalling-range NaN whose payload byte is 0, no constant. */
    private static final double R_NA_REAL = Double.longBitsToDouble(0x7FF0_0000_0000_07A2L);

    private static final DataValueSupport SUPPORT = new DataValueSupport();

    private static long bits(double aValue)
    {
        return Double.doubleToRawLongBits(aValue);
    }

    // ==================== the kinds ====================


    /** Codes, display strings and descriptions: what a wire and a cell show. */
    @Test
    void theThreeKindsTheirCodesAndTheirDisplayStrings()
    {
        assertEquals(11, MissingValue.NAN.getValue());
        assertEquals(12, MissingValue.NEG_INF.getValue());
        assertEquals(13, MissingValue.POS_INF.getValue());

        assertEquals("NaN", MissingValue.NAN.getDisplayString());
        assertEquals("-Inf", MissingValue.NEG_INF.getDisplayString());
        assertEquals("Inf", MissingValue.POS_INF.getDisplayString());
        assertEquals("-Inf", MissingValue.NEG_INF.toString());
        assertEquals("Inf", MissingValue.POS_INF.toString());

        assertEquals("NaN (Not a Number)", MissingValue.NAN.getDescription());
        assertEquals("Negative infinity", MissingValue.NEG_INF.getDescription());
        assertEquals("Positive infinity", MissingValue.POS_INF.getDescription());

        assertSame(MissingValue.NAN, MissingValue.forValue(11));
        assertSame(MissingValue.NEG_INF, MissingValue.forValue(12));
        assertSame(MissingValue.POS_INF, MissingValue.forValue(13));
    }


    /**
     * The whole enum as a roster of {@code NAME=code=display}: a code is what the compute wire and
     * a NaN payload carry and a name what the remote wire carries, so neither may move. A roster,
     * not a count: a re-keyed constant keeps every count.
     */
    @Test
    void theRosterOfNamesCodesAndDisplayStrings()
    {
        List<String> expected = new ArrayList<>(List.of("NA=10=NA", "NAN=11=NaN", "NEG_INF=12=-Inf",
                "POS_INF=13=Inf", "None=20=None", "PD_NA=22=pd.NA", "PD_NAT=23=pd.NaT",
                "MIS__=60=._", "MIS=64=."));
        for (char letter = 'A'; letter <= 'Z'; letter++)
        {
            expected.add("MIS_" + letter + "=" + (int) letter + "=." + letter);
        }
        expected.add("MIS_UNKNOWN=101=<UKN>");
        expected.add("MIS_ERROR=102=<ERR>");

        List<String> actual = new ArrayList<>();
        for (MissingValue mv : MissingValue.values())
        {
            actual.add(mv.name() + "=" + mv.getValue() + "=" + mv.getDisplayString());
        }
        assertEquals(expected, actual);
    }


    /**
     * The payload bits, as bits: the byte in [50:43] of a quiet NaN. A kind is a NaN payload like
     * every other constant &mdash; never an IEEE infinity, never a bare NaN &mdash; and the byte
     * survives the float narrowing the float buffer applies.
     */
    @Test
    void theKindsAreNaNPayloadsThatSurviveTheFloatNarrowing()
    {
        assertEquals(0x7FF8_5800_0000_0000L, bits(MissingValue.NAN.asDouble()));
        assertEquals(0x7FF8_6000_0000_0000L, bits(MissingValue.NEG_INF.asDouble()));
        assertEquals(0x7FF8_6800_0000_0000L, bits(MissingValue.POS_INF.asDouble()));
        for (MissingValue kind : List.of(MissingValue.NAN, MissingValue.NEG_INF,
                MissingValue.POS_INF))
        {
            double payload = kind.asDouble();
            assertTrue(Double.isNaN(payload), kind.name() + " is carried by a NaN");
            assertFalse(Double.isInfinite(payload), kind.name() + " is not an IEEE infinity");
            assertFalse(MissingValue.isBareNaN(payload), kind.name() + " is not a bare NaN");

            double narrowed = (float) payload;
            assertEquals(bits(payload), bits(narrowed), kind.name() + ": bits after the float");
            assertSame(kind, MissingValue.forNaN(narrowed), kind.name() + ": kind after the float");
            assertEquals(kind.hashCodeStable(), MissingValue.hashCodeForNan(narrowed),
                    kind.name() + ": hash after the float");
        }
    }

    // ==================== the retired numpy code and names ====================


    /**
     * IF-D3, the byte tables: the retired code 21 decodes to {@code NAN} and hashes as {@code NAN},
     * on every lookup that reads a code or a payload &mdash; asserted on each table by itself,
     * since a join keys on the hash and then compares the decoded value. ⚠ Sensitivity: without the
     * alias slot of {@code VALUES_BY_BYTE} the decode rows red ({@code MIS_ERROR}, {@code null},
     * {@code MIS_UNKNOWN}); without the slot of {@code HASHES_BY_BYTE} the two hash rows red (0).
     */
    @Test
    void theRetiredNumpyCodeDecodesAndHashesAsNan()
    {
        // the decode table
        assertSame(MissingValue.NAN, MissingValue.forValue(RETIRED_NP_NAN_CODE));
        assertSame(MissingValue.NAN, MissingValue.forValue(RETIRED_NP_NAN_CODE, null));
        assertSame(MissingValue.NAN, MissingValue.forValue(RETIRED_PAYLOAD, null));
        assertSame(MissingValue.NAN, MissingValue.forNaN(RETIRED_PAYLOAD));
        assertSame(MissingValue.NAN, MissingValue.forNaN((float) RETIRED_PAYLOAD));
        assertSame(MissingValue.NAN, MissingValue.forNonFinite(RETIRED_PAYLOAD));
        assertSame(MissingValue.NAN, new DataValueMissing(RETIRED_NP_NAN_CODE).getValue());
        // a raw carrier that passed no store (a non-buffer table, a wire double): one kind, one key
        DataValueDouble carrier = new DataValueDouble(RETIRED_PAYLOAD);
        assertSame(MissingValue.NAN, DataValueSupport.getMissingValue(carrier));
        assertEquals(0, SUPPORT.compare(carrier, new DataValueMissing(MissingValue.NAN)));
        assertEquals(0, SUPPORT.compare(carrier, new DataValueDouble(MissingValue.NAN.asDouble())));

        // the hash table
        assertEquals(MissingValue.NAN.hashCodeStable(),
                MissingValue.HASHES_BY_BYTE[RETIRED_NP_NAN_CODE]);
        assertEquals(MissingValue.NAN.hashCodeStable(),
                MissingValue.hashCodeForNan(RETIRED_PAYLOAD));
        assertEquals(MissingValue.NAN.hashCodeStable(),
                MissingValue.hashCodeForNan((float) RETIRED_PAYLOAD));
    }


    /** IF-D3, "never written": no constant carries the retired code, and NAN writes its own. */
    @Test
    void noConstantCarriesTheRetiredCode()
    {
        for (MissingValue mv : MissingValue.values())
        {
            assertNotEquals(RETIRED_NP_NAN_CODE, mv.getValue() & 0xFF, mv.name());
            assertNotEquals(bits(RETIRED_PAYLOAD), bits(mv.asDouble()), mv.name());
        }
        assertEquals(11, MissingValue.forValue(RETIRED_NP_NAN_CODE).getValue());
        assertNotEquals(bits(RETIRED_PAYLOAD), bits(MissingValue.NAN.asDouble()),
                "the control: the retired payload is a bit pattern of its own");
    }


    /**
     * {@link MissingValue#canonicalAlias(double)}: a NaN with the retired byte becomes
     * {@code NAN}'s exact bit pattern, whatever else its bits hold; every other value keeps its
     * bits.
     */
    @Test
    void canonicalAliasAnswersTheRetiredPayloadAsNansBitsAndKeepsEverythingElse()
    {
        long nan = bits(MissingValue.NAN.asDouble());
        assertEquals(nan, bits(MissingValue.canonicalAlias(RETIRED_PAYLOAD)));
        assertEquals(nan, bits(MissingValue.canonicalAlias((float) RETIRED_PAYLOAD)),
                "after the float narrowing");
        assertEquals(nan,
                bits(MissingValue.canonicalAlias(
                        Double.longBitsToDouble(bits(RETIRED_PAYLOAD) | Long.MIN_VALUE))),
                "with the sign bit");
        assertEquals(nan,
                bits(MissingValue
                        .canonicalAlias(Double.longBitsToDouble(bits(RETIRED_PAYLOAD) | 0x7A2L))),
                "with low mantissa bits");

        for (MissingValue mv : MissingValue.values())
        {
            assertEquals(bits(mv.asDouble()), bits(MissingValue.canonicalAlias(mv.asDouble())),
                    mv.name() + "'s payload is kept");
        }
        for (long kept : new long[]
        {
                // the bare NaNs (the bare-NaN rule is another function's), a foreign payload, R's
                // NA
                0x7FF8_0000_0000_0000L, 0xFFF8_0000_0000_0000L, 0xFFFF_0000_0000_0000L,
                0x7FF0_0000_0000_07A2L,
                // the byte next to the retired one on either side: 20 (None) and 22 (pd.NA)
                0x7FF8_A000_0000_0000L, 0x7FF8_B000_0000_0000L,
                // the infinities, -0.0, 0.0, 21.0 and -1.5
                0x7FF0_0000_0000_0000L, 0xFFF0_0000_0000_0000L, 0x8000_0000_0000_0000L, 0L,
                0x4035_0000_0000_0000L, 0xBFF8_0000_0000_0000L
        })
        {
            assertEquals(kept, bits(MissingValue.canonicalAlias(Double.longBitsToDouble(kept))),
                    "kept as given: 0x" + Long.toHexString(kept));
        }
    }


    /** The retired constant names are read as the constant they were merged into, IF-D3. */
    @Test
    void theRetiredNamesAreNan()
    {
        assertSame(MissingValue.NAN, MissingValue.forRetiredName("R_NAN"));
        assertSame(MissingValue.NAN, MissingValue.forRetiredName("NP_NAN"));
        for (String other : List.of("NAN", "NA", "MIS", "NEG_INF", "POS_INF", "r_nan", "R_NAN ",
                "NaN", "np.nan", ""))
        {
            assertNull(MissingValue.forRetiredName(other), '"' + other + '"');
        }
        // the enum itself no longer knows them: a reader of names asks forRetiredName beside it
        assertThrows(IllegalArgumentException.class, () -> MissingValue.valueOf("R_NAN"));
        assertThrows(IllegalArgumentException.class, () -> MissingValue.valueOf("NP_NAN"));
        assertSame(MissingValue.NAN, MissingValue.valueOf("NAN"));
    }

    // ==================== notations: forValue(String) ====================


    /**
     * The exact notations (IF-D2, coordinator call IF-C2): the display strings {@code NaN},
     * {@code Inf}, {@code -Inf}, and the aliases {@code np.nan}, {@code Infinity},
     * {@code +Infinity}, {@code +Inf}, {@code -Infinity}.
     */
    @Test
    void forValueReadsTheDisplayStringsAndTheAliases()
    {
        assertSame(MissingValue.NAN, MissingValue.forValue("NaN"));
        assertSame(MissingValue.NAN, MissingValue.forValue("np.nan"));
        assertSame(MissingValue.POS_INF, MissingValue.forValue("Inf"));
        assertSame(MissingValue.POS_INF, MissingValue.forValue("+Inf"));
        assertSame(MissingValue.POS_INF, MissingValue.forValue("Infinity"));
        assertSame(MissingValue.POS_INF, MissingValue.forValue("+Infinity"));
        assertSame(MissingValue.NEG_INF, MissingValue.forValue("-Inf"));
        assertSame(MissingValue.NEG_INF, MissingValue.forValue("-Infinity"));
    }


    /**
     * Typed text is matched exactly &mdash; case and white space included &mdash; as every other
     * notation is; the case-insensitive reading belongs to a file
     * ({@link MissingValue#forNumberToken(CharSequence)}). A constant's name is no notation.
     */
    @Test
    void forValueIsExact()
    {
        for (String text : List.of("inf", "INF", "-inf", "+inf", "infinity", "INFINITY",
                "-infinity", "nan", "NAN", "Nan", "np.NaN", "NP.NAN", " Inf", "Inf ", " NaN",
                "-Inf ", "+NaN", "-NaN", "++Inf", "+-Inf", "Infinit", "Infinityy", "1e400",
                "NEG_INF", "POS_INF", "R_NAN", "NP_NAN", ""))
        {
            assertNull(MissingValue.forValue(text, null), '"' + text + '"');
            assertSame(MissingValue.MIS_ERROR, MissingValue.forValue(text), '"' + text + '"');
        }
        assertSame(MissingValue.MIS_UNKNOWN,
                MissingValue.forValue("inf", MissingValue.MIS_UNKNOWN));
    }


    /**
     * The notation table as a whole: every constant's display string reads back as that constant
     * (so no two share one, and no alias shadows one), and the aliases are exactly the five.
     */
    @Test
    void everyDisplayStringReadsBackAndNoAliasShadowsOne()
    {
        Map<String, MissingValue> seen = new HashMap<>();
        for (MissingValue mv : MissingValue.values())
        {
            assertNull(seen.put(mv.getDisplayString(), mv),
                    "two constants share the display string " + mv.getDisplayString());
            assertSame(mv, MissingValue.forValue(mv.getDisplayString(), null), mv.name());
        }
        for (String alias : List.of("np.nan", "Infinity", "+Infinity", "+Inf", "-Infinity"))
        {
            assertFalse(seen.containsKey(alias), alias + " is an alias, no display string");
        }
    }

    // ==================== a reader's two lookups ====================


    /**
     * {@link MissingValue#forNonFinite(double)}, the reading of a format that holds NaN and the
     * infinities (IF-D4): the infinities are their kinds, a bare NaN of either sign is {@code NAN},
     * a payload its constant, any other payload {@code MIS_UNKNOWN} (BNM N1), a finite number
     * nothing.
     */
    @Test
    void forNonFiniteMapsTheInfinitiesAndTheBareNaNAndDecodesAPayload()
    {
        assertSame(MissingValue.POS_INF, MissingValue.forNonFinite(Double.POSITIVE_INFINITY));
        assertSame(MissingValue.NEG_INF, MissingValue.forNonFinite(Double.NEGATIVE_INFINITY));
        assertSame(MissingValue.POS_INF, MissingValue.forNonFinite(Float.POSITIVE_INFINITY));
        assertSame(MissingValue.NEG_INF, MissingValue.forNonFinite(Float.NEGATIVE_INFINITY));
        assertSame(MissingValue.POS_INF, MissingValue.forNonFinite(Double.parseDouble("1e400")),
                "the function cannot tell an overflow: the reader asks for the token first");

        assertSame(MissingValue.NAN, MissingValue.forNonFinite(Double.NaN));
        assertSame(MissingValue.NAN, MissingValue.forNonFinite(Float.NaN));
        assertSame(MissingValue.NAN,
                MissingValue.forNonFinite(Double.longBitsToDouble(0xFFF8_0000_0000_0000L)),
                "the arithmetic NaN, which carries the sign bit");

        for (MissingValue mv : MissingValue.values())
        {
            assertSame(mv, MissingValue.forNonFinite(mv.asDouble()), mv.name() + "'s payload");
        }
        assertSame(MissingValue.MIS_UNKNOWN, MissingValue.forNonFinite(UNRECOGNISED));
        assertSame(MissingValue.MIS_UNKNOWN, MissingValue.forNonFinite(R_NA_REAL),
                "R's NA is no bare NaN: its reader maps it to NA before it asks");

        for (double finite : new double[]
        {
                0.0, -0.0, 1.5, -1.5, Double.MAX_VALUE, -Double.MAX_VALUE, Double.MIN_VALUE, 1e308
        })
        {
            assertNull(MissingValue.forNonFinite(finite), "finite: " + finite);
        }
    }


    /** Every upper / lower case spelling of a word, e.g. 8 for {@code nan}, 256 for infinity. */
    private static List<String> everyCase(String aLowerCaseWord)
    {
        List<String> out = new ArrayList<>();
        int n = aLowerCaseWord.length();
        for (int mask = 0; mask < 1 << n; mask++)
        {
            StringBuilder sb = new StringBuilder(n);
            for (int i = 0; i < n; i++)
            {
                char c = aLowerCaseWord.charAt(i);
                sb.append((mask & (1 << i)) != 0 ? Character.toUpperCase(c) : c);
            }
            out.add(sb.toString());
        }
        return out;
    }


    /**
     * {@link MissingValue#forNumberToken(CharSequence)}, coordinator call IF-C2: the seven
     * spellings {@code nan}, {@code inf}, {@code +inf}, {@code -inf}, {@code infinity},
     * {@code +infinity}, {@code -infinity} in every case (R writes {@code Inf} / {@code NaN},
     * pandas {@code inf} / {@code nan}). The count pins that the loops ran over every variant.
     */
    @Test
    void forNumberTokenReadsTheSevenSpellingsInEveryCase()
    {
        int variants = 0;
        for (String nan : everyCase("nan"))
        {
            assertSame(MissingValue.NAN, MissingValue.forNumberToken(nan), nan);
            variants++;
        }
        for (String word : List.of("inf", "infinity"))
        {
            for (String inf : everyCase(word))
            {
                assertSame(MissingValue.POS_INF, MissingValue.forNumberToken(inf), inf);
                assertSame(MissingValue.POS_INF, MissingValue.forNumberToken("+" + inf), inf);
                assertSame(MissingValue.NEG_INF, MissingValue.forNumberToken("-" + inf), inf);
                variants += 3;
            }
        }
        assertEquals(8 + 3 * (8 + 256), variants);
    }


    /**
     * The token is matched on the text {@code Double.parseDouble} would read: white space around it
     * is skipped as {@code String.trim()} does (every char up to U+0020), so {@code " Infinity"} is
     * the token and not an overflow. Any {@code CharSequence} is read, not only a {@code String}.
     */
    @Test
    void forNumberTokenSkipsTheWhiteSpaceParseDoubleSkips()
    {
        assertSame(MissingValue.POS_INF, MissingValue.forNumberToken(" Infinity"));
        assertSame(MissingValue.POS_INF, MissingValue.forNumberToken("Infinity "));
        assertSame(MissingValue.NEG_INF, MissingValue.forNumberToken("\t-inf\r\n"));
        assertSame(MissingValue.NAN, MissingValue.forNumberToken("  NaN  "));
        assertSame(MissingValue.NAN, MissingValue.forNumberToken("\u0000nan\u001F"));
        assertSame(MissingValue.POS_INF, MissingValue.forNumberToken(" +Inf"));
        // the control: each of them is what parseDouble reads too, where it knows the spelling
        assertEquals(Double.POSITIVE_INFINITY, Double.parseDouble(" Infinity"));
        assertTrue(Double.isNaN(Double.parseDouble("\u0000NaN\u001F")));

        assertSame(MissingValue.NEG_INF,
                MissingValue.forNumberToken(CharBuffer.wrap(" -Infinity ".toCharArray())));
        assertSame(MissingValue.NAN, MissingValue.forNumberToken(CharBuffer.wrap("xNaNx", 1, 4)));
    }


    /**
     * Everything else is no token: an overflowing number (IF-Q3: an overflow stays an error, it is
     * no source infinity), a signed NaN (the number parse reads it), a word that only starts or
     * ends like a token, white space inside it or a no-break space around it, a non-ASCII letter
     * that case-folds to one of the token's.
     */
    @Test
    void forNumberTokenAnswersNullForEverythingElse()
    {
        for (String text : List.of("1e400", "-1e400", "Info", "-", "+", "", " ", "   ", "na", "NA",
                "in", "+in", "-in", "nan1", "1nan", "+nan", "-nan", "+NaN", "-NaN", "inff", "infi",
                "infinit", "infinityy", "+infinit", "-infinityy", "i nf", "in f", "infin ity",
                "--inf", "+-inf", "-+inf", "++infinity", "inf-", "inf+", ".", ".A", "1.5", "0",
                "NaN.", ".NaN", "np.nan", "nan()", "NaN(1)", " inf", "inf ", "ınf", "İnf",
                "ınfınıty", "ｉnf", "nän", "NEG_INF", "POS_INF", "NAN ", "<ERR>", "None", "pd.NA"))
        {
            if ("NAN ".equals(text))
            {
                // the control inside the list: this one IS a token (trailing blank, any case)
                assertSame(MissingValue.NAN, MissingValue.forNumberToken(text));
                continue;
            }
            assertNull(MissingValue.forNumberToken(text), '"' + text + '"');
        }
    }

    // ==================== order ====================


    /**
     * IF-D5, <i>"missing values and sorted as such"</i>: the three kinds sort among the missing
     * values by their byte ({@code D34 #5-1}) &mdash; {@code NA} &lt; {@code NaN} &lt; {@code -Inf}
     * &lt; {@code Inf} &lt; {@code None} &mdash; whether a cell carries the constant or its NaN
     * payload, and every missing value sorts below every number, the most negative one and a real
     * infinity included.
     */
    @Test
    void theKindsSortAmongTheMissingValuesBelowEveryNumber()
    {
        List<MissingValue> ascending = List.of(MissingValue.NA, MissingValue.NAN,
                MissingValue.NEG_INF, MissingValue.POS_INF, MissingValue.None, MissingValue.PD_NA,
                MissingValue.MIS__, MissingValue.MIS, MissingValue.MIS_A, MissingValue.MIS_ERROR);
        for (int i = 0; i < ascending.size(); i++)
        {
            for (int j = 0; j < ascending.size(); j++)
            {
                MissingValue a = ascending.get(i);
                MissingValue b = ascending.get(j);
                int expected = Integer.signum(Integer.compare(i, j));
                String pair = a.name() + " vs " + b.name();
                assertEquals(expected,
                        Integer.signum(
                                SUPPORT.compare(new DataValueMissing(a), new DataValueMissing(b))),
                        pair);
                assertEquals(expected,
                        Integer.signum(SUPPORT.compare(new DataValueDouble(a.asDouble()),
                                new DataValueDouble(b.asDouble()))),
                        pair + " as NaN payloads");
                assertEquals(expected,
                        Integer.signum(SUPPORT.compare(new DataValueMissing(a),
                                new DataValueDouble(b.asDouble()))),
                        pair + " as a constant against a payload");
            }
        }

        List<IDataValue> numbers = List.of(new DataValueDouble(-1e308),
                new DataValueDouble(-Double.MAX_VALUE),
                new DataValueDouble(Double.NEGATIVE_INFINITY), new DataValueDouble(0.0),
                new DataValueDouble(Double.POSITIVE_INFINITY), new DataValueLong(Long.MIN_VALUE),
                new DataValueString(""));
        for (MissingValue mv : MissingValue.values())
        {
            for (IDataValue number : numbers)
            {
                String pair = mv.name() + " vs " + number.getValueAsString();
                assertTrue(SUPPORT.compare(new DataValueMissing(mv), number) < 0, pair);
                assertTrue(SUPPORT.compare(number, new DataValueMissing(mv)) > 0, pair);
                assertTrue(SUPPORT.compare(new DataValueDouble(mv.asDouble()), number) < 0,
                        pair + " as a NaN payload");
            }
        }
    }
}
