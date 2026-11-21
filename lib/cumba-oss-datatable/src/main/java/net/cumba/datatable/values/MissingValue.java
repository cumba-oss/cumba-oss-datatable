package net.cumba.datatable.values;

// OSS-IDENTITY datatable-missing-value: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import lombok.Getter;
import org.jspecify.annotations.Nullable;

/**
 * An enum that contains all known missing values.
 */
public enum MissingValue
{

    // R missing values
    /**
     * The R NA value
     */
    NA(10, "NA", "R NA (Not Available)"),

    // IEEE special values of a source that holds them

    /**
     * NaN (Not a Number) &mdash; the one missing kind for every source's NaN: R's {@code NaN}
     * ({@code is.nan}, apart from {@link #NA}), numpy's and pandas' float {@code nan}, and the NaN
     * of every format that can hold one (owner rulings IF-D1 to IF-D3, 2026-11-15: <i>"agree to new
     * plain text NaN"</i>, R's and numpy's kinds merged into it). Stored like every other constant,
     * as its payload in a quiet NaN ({@link #asDouble()}), so it is never a bare NaN: a bare NaN
     * that reaches a store un-mapped reads as {@link #MIS} ({@link #forNaN(double)}), which is why
     * a reader of a format that holds a NaN maps it first ({@link #forNonFinite(double)}).
     */
    NAN(11, "NaN", "NaN (Not a Number)"),

    /**
     * Negative infinity read from a source that holds one (owner rulings IF-D1 and IF-D4,
     * 2026-11-15). A missing value for comparisons, rules and sorting (IF-D5): it sorts among the
     * missing values by its byte, below every number.
     */
    NEG_INF(12, "-Inf", "Negative infinity"),

    /**
     * Positive infinity read from a source that holds one; see {@link #NEG_INF}.
     */
    POS_INF(13, "Inf", "Positive infinity"),

    // Python missing values

    /**
     * The Python None value for objects.
     */
    // Named after the Python value it mirrors, and referenced by that name outside this repo
    // (cumba-datatable-exporters).
    @SuppressWarnings("PMD.FieldNamingConventions")
    None(20, "None", "Python None"),

    /**
     * The Python pd.NA value from pandas.
     */
    PD_NA(22, "pd.NA", "Pandas NA"),

    /**
     * The Python pd.NaT value from pandas.
     */
    PD_NAT(23, "pd.NaT", "Pandas NaT"),

    /**
     * The SAS special missing ._ &lt;dot&gt;&lt;underscore&gt;
     */
    MIS__(60, "._", "SAS Missing ._"),

    /**
     * The SAS default missing . &lt;dot&gt;&lt;space&gt;
     */
    MIS(64, ".", "SAS Missing ."),

    /**
     * The SAS special missing .A &lt;dot&gt;&lt;A&gt;
     */
    MIS_A(65, ".A", "SAS Missing .A"),

    /**
     * The SAS special missing .B &lt;dot&gt;&lt;B&gt;
     */
    MIS_B(66, ".B", "SAS Missing .B"),

    /**
     * The SAS special missing .C &lt;dot&gt;&lt;C&gt;
     */
    MIS_C(67, ".C", "SAS Missing .C"),

    /**
     * The SAS special missing .D &lt;dot&gt;&lt;D&gt;
     */
    MIS_D(68, ".D", "SAS Missing .D"),

    /**
     * The SAS special missing .E &lt;dot&gt;&lt;E&gt;
     */
    MIS_E(69, ".E", "SAS Missing .E"),

    /**
     * The SAS special missing .F &lt;dot&gt;&lt;F&gt;
     */
    MIS_F(70, ".F", "SAS Missing .F"),

    /**
     * The SAS special missing .G &lt;dot&gt;&lt;G&gt;
     */
    MIS_G(71, ".G", "SAS Missing .G"),

    /**
     * The SAS special missing .H &lt;dot&gt;&lt;H&gt;
     */
    MIS_H(72, ".H", "SAS Missing .H"),

    /**
     * The SAS special missing .I &lt;dot&gt;&lt;I&gt;
     */
    MIS_I(73, ".I", "SAS Missing .I"),

    /**
     * The SAS special missing .J &lt;dot&gt;&lt;J&gt;
     */
    MIS_J(74, ".J", "SAS Missing .J"),

    /**
     * The SAS special missing .K &lt;dot&gt;&lt;K&gt;
     */
    MIS_K(75, ".K", "SAS Missing .K"),

    /**
     * The SAS special missing .L &lt;dot&gt;&lt;L&gt;
     */
    MIS_L(76, ".L", "SAS Missing .L"),

    /**
     * The SAS special missing .M &lt;dot&gt;&lt;M&gt;
     */
    MIS_M(77, ".M", "SAS Missing .M"),

    /**
     * The SAS special missing .N &lt;dot&gt;&lt;N&gt;
     */
    MIS_N(78, ".N", "SAS Missing .N"),

    /**
     * The SAS special missing .O &lt;dot&gt;&lt;O&gt;
     */
    MIS_O(79, ".O", "SAS Missing .O"),

    /**
     * The SAS special missing .P &lt;dot&gt;&lt;P&gt;
     */
    MIS_P(80, ".P", "SAS Missing .P"),

    /**
     * The SAS special missing .Q &lt;dot&gt;&lt;Q&gt;
     */
    MIS_Q(81, ".Q", "SAS Missing .Q"),

    /**
     * The SAS special missing .R &lt;dot&gt;&lt;R&gt;
     */
    MIS_R(82, ".R", "SAS Missing .R"),

    /**
     * The SAS special missing .S &lt;dot&gt;&lt;S&gt;
     */
    MIS_S(83, ".S", "SAS Missing .S"),

    /**
     * The SAS special missing .T &lt;dot&gt;&lt;T&gt;
     */
    MIS_T(84, ".T", "SAS Missing .T"),

    /**
     * The SAS special missing .U &lt;dot&gt;&lt;U&gt;
     */
    MIS_U(85, ".U", "SAS Missing .U"),

    /**
     * The SAS special missing .V &lt;dot&gt;&lt;V&gt;
     */
    MIS_V(86, ".V", "SAS Missing .V"),

    /**
     * The SAS special missing .W &lt;dot&gt;&lt;W&gt;
     */
    MIS_W(87, ".W", "SAS Missing .W"),

    /**
     * The SAS special missing .X &lt;dot&gt;&lt;X&gt;
     */
    MIS_X(88, ".X", "SAS Missing .X"),

    /**
     * The SAS special missing .Y &lt;dot&gt;&lt;Y&gt;
     */
    MIS_Y(89, ".Y", "SAS Missing .Y"),

    /**
     * The SAS special missing .Z &lt;dot&gt;&lt;Z&gt;
     */
    MIS_Z(90, ".Z", "SAS Missing .Z"),

    /**
     * A missing value to be used for unexpected values / unknown missing. This should never be used
     * in normal conditions, but can signal an issue when retrieving data.
     */
    MIS_UNKNOWN(101, "<UKN>", "General unknown missing"),

    /**
     * A missing value that is to be used to signal an error condition.
     */
    MIS_ERROR(102, "<ERR>", "General error");

    /**
     * A byte value that is the missing code.
     */
    @Getter
    private final byte value;

    /**
     * The display string to be used to display the missing value.
     */
    @Getter
    private final String displayString;

    /**
     * A description that can be used to explain the missing value.
     */
    @Getter
    private final String description;

    /**
     * Internal constructor to create the enum values.
     *
     * @param aValue
     *            the byte value for the missing value.
     * @param aDisplayString
     *            the display string to be used to display the missing value.
     * @param aDescription
     *            a optional description of the missing value.
     */
    MissingValue(int aValue, String aDisplayString, String aDescription)
    {
        value = (byte) aValue;
        displayString = aDisplayString;
        description = aDescription;
    }

    /**
     * The bit shift used to position the missing-value byte inside a NaN mantissa. The byte is
     * stored in bits [50:43] — the highest 8 bits after the quiet-NaN flag (bit 51). This position
     * survives a {@code double→float→double} round-trip, because IEEE 754 float mantissa (23 bits)
     * maps to double mantissa bits [51:29].
     */
    private static final int NAN_PAYLOAD_SHIFT = 43;

    /**
     * The bits of the canonical quiet NaN with the sign bit cleared &mdash; {@link Double#NaN}'s
     * own pattern. See {@link #isBareNaN(double)}.
     */
    private static final long CANONICAL_NAN_BITS = 0x7FF8_0000_0000_0000L;

    /**
     * The retired code of numpy's NaN (the former constant {@code NP_NAN}, written {@code np.nan}),
     * merged into {@link #NAN} (owner ruling IF-D3, 2026-11-15): wherever a code or a NaN payload
     * is decoded it reads as {@code NAN}, and nothing writes it &mdash; no constant carries it. A
     * peer or a transcript older than the merge can still send it.
     */
    private static final int RETIRED_NP_NAN_CODE = 21;

    /**
     * Fast decode-free lookup for the NaN-payload hash path in numeric buffers. Indexed by the
     * unsigned byte value (0..255). Slot contains the pre-computed {@link #hashCodeStable()} for
     * known missing constants ({@link #NAN}'s in the slot of the retired code 21 too); 0 means "not
     * a recognized missing payload" (safe sentinel because no {@link MissingValue} constant has
     * {@code value == 0} — lowest is {@link #NA} with 10).
     */
    static final int[] HASHES_BY_BYTE;

    /**
     * Precomputed lookup from the unsigned byte value (0..255) to the {@link MissingValue} constant
     * with that {@code value} ({@link #NAN} for the retired code 21 too), or {@code null} for
     * unknown payloads. Used by {@link #forValue(int, MissingValue)} to avoid a per-call
     * {@code values()} allocation and linear scan over every constant — this method sits on the
     * per-cell numeric value path, so shaving any overhead matters.
     */
    private static final MissingValue[] VALUES_BY_BYTE;

    /**
     * Every notation {@link #forValue(String, MissingValue)} reads: each constant's display string,
     * and the aliases {@code np.nan} (numpy's spelling of {@link #NAN}), {@code Infinity},
     * {@code +Infinity} and {@code +Inf} ({@link #POS_INF}) and {@code -Infinity}
     * ({@link #NEG_INF}). Built once; a lookup neither clones {@code values()} nor scans them.
     */
    private static final Map<String, MissingValue> BY_NOTATION;

    /**
     * Every constant by its {@link #name()}, for {@link #forName(String, MissingValue)}: the lookup
     * {@link #valueOf(String)} makes, without its exception for a text that is no name
     * (PLAN-engine-exceptions-as-control-flow EX-A4). Built once.
     */
    private static final Map<String, MissingValue> BY_NAME;
    static
    {
        HASHES_BY_BYTE = new int[256];
        VALUES_BY_BYTE = new MissingValue[256];
        // a HashMap inside: its get(null) answers null, as a text that is no notation does
        Map<String, MissingValue> notations = new HashMap<>();
        Map<String, MissingValue> names = new HashMap<>();
        for (MissingValue mv : values())
        {
            HASHES_BY_BYTE[mv.value & 0xFF] = mv.hashCodeStable();
            VALUES_BY_BYTE[mv.value & 0xFF] = mv;
            notations.put(mv.displayString, mv);
            names.put(mv.name(), mv);
        }
        BY_NAME = Collections.unmodifiableMap(names);
        // ⚠ Both tables, or one NaN is two identities: the decode and the hash of a payload-21
        // NaN must answer NAN alike (a join or a group keys on the hash, then compares the value).
        HASHES_BY_BYTE[RETIRED_NP_NAN_CODE] = NAN.hashCodeStable();
        VALUES_BY_BYTE[RETIRED_NP_NAN_CODE] = NAN;
        notations.put("np.nan", NAN);
        notations.put("Infinity", POS_INF);
        notations.put("+Infinity", POS_INF);
        notations.put("+Inf", POS_INF);
        notations.put("-Infinity", NEG_INF);
        BY_NOTATION = Collections.unmodifiableMap(notations);
    }

    /**
     * Returns a double value that is a NaN and contains the encoded missing value.
     *
     * @return a double value that is a NaN and contains the encoded missing value.
     */
    public double asDouble()
    {
        long l = 0x7f_f8_00_00_00_00_00_00L | ((long) (value & 0xFF) << NAN_PAYLOAD_SHIFT);
        return Double.longBitsToDouble(l);
    }


    /**
     * A stable, deterministic hash for this missing-value constant. Derived from the
     * manually-assigned {@link #value} byte so it is robust against enum reordering and consistent
     * across JVM runs. Spread via a golden-ratio multiplier to avoid clustering with small
     * {@code long}/{@code int} hashes in a mixed-type hash space.
     *
     * @return the stable hash for this missing value. Never 0 for any existing constant (lowest
     *         value is {@link #NA} with {@code value = 10}).
     */
    public int hashCodeStable()
    {
        return (value & 0xFF) * 0x9E3779B1;
    }


    /**
     * Compute the stable hash for a NaN-encoded missing value without allocating or running a
     * linear enum scan. Extracts the byte payload from the NaN bits and looks it up in
     * {@link #HASHES_BY_BYTE}.
     *
     * @param aNan
     *            a NaN double whose payload should be decoded. Callers must have already checked
     *            {@link Double#isNaN(double)}.
     * @return the stable hash for the encoded missing value, or 0 if the payload does not match a
     *         known missing constant.
     */
    public static int hashCodeForNan(double aNan)
    {
        long bits = Double.doubleToRawLongBits(aNan);
        int byteVal = (int) ((bits >>> NAN_PAYLOAD_SHIFT) & 0xFF);
        return HASHES_BY_BYTE[byteVal];
    }


    /**
     * ⭐ <b>The total order of a missing value against another operand, written down ONCE</b>
     * &mdash; the SAS order: every missing value is <b>below</b> every present value, and two
     * missing values order by their byte ({@code getValue()}) ({@code ._} 60 &lt; {@code .} 64 &lt;
     * {@code .A} 65 &hellip; {@code .Z} 90), so they are equal iff they are the same missing
     * (rulings D34 #5 / #5-1; the owner's BF-Q4 (b), 2026-11-17: <i>"missing is lower than all non
     * missing values and missings compared to missings order as their byte value"</i>). The
     * engine's comparator ({@code Primitives.compareWithMissing}) and the value-level where-clause
     * matcher ({@code ValueLevelMatch}) both delegate here (PLAN-bugfix-vlm-matcher-missing-ne
     * BF-C15).
     *
     * @param aLeft
     *            the left operand's missing identity, or {@code null} when it is a present value.
     * @param aRight
     *            the right operand's missing identity, or {@code null} when it is a present value.
     * @return negative / zero / positive, as {@link Integer#compare}.
     * @throws NullPointerException
     *             when both are {@code null}: two present values are not this order's business
     *             (precondition: at least one operand is a missing value).
     */
    public static int compareTotal(@Nullable MissingValue aLeft, @Nullable MissingValue aRight)
    {
        if (aLeft == null)
        {
            Objects.requireNonNull(aRight, "compareTotal needs at least one missing value");
            return 1;
        }
        return aRight == null ? -1 : Integer.compare(aLeft.getValue(), aRight.getValue());
    }


    @Override
    public String toString()
    {
        return displayString != null ? displayString : super.toString();
    }


    /**
     * Retrieve the missing value for the given byte value. The retired code 21 (numpy's NaN, owner
     * ruling IF-D3) answers {@link #NAN}.
     *
     * @param aValue
     *            the value to retrieve the missing value for.
     * @return the missing value for the given byte value or {@link #MIS_ERROR} if the given value
     *         does not refer a valid missing value.
     */
    public static MissingValue forValue(int aValue)
    {
        // MIS_ERROR is a non-null default, so the two-arg overload never returns null here.
        return Objects.requireNonNull(forValue(aValue, MIS_ERROR));
    }


    /**
     * Retrieve the missing value for the given byte value. The retired code 21 (numpy's NaN, owner
     * ruling IF-D3) answers {@link #NAN}.
     *
     * @param aValue
     *            the value to retrieve the missing value for.
     * @param aDefault
     *            the default value to be returned in case the given value is invalid.
     * @return the missing value for the given byte value or aDefault if the given value does not
     *         refer a valid missing value. If aDefault is null, this method might return null!
     */
    public static @Nullable MissingValue forValue(int aValue, @Nullable MissingValue aDefault)
    {
        MissingValue mv = VALUES_BY_BYTE[aValue & 0xFF];
        return mv != null ? mv : aDefault;
    }


    /**
     * Retrieve the missing value for the given double (if this is a NaN double with encoded missing
     * value) or return the given default.
     *
     * @param aDouble
     *            the double to retrieve the missing value from.
     * @param aDefault
     *            the default to be returned if the given double has not a valid missing value
     *            encoded.
     * @return the missing value that is encoded in the given double or the given missing value.
     */
    public static @Nullable MissingValue forValue(double aDouble, @Nullable MissingValue aDefault)
    {
        if (!Double.isNaN(aDouble))
        {
            return aDefault;
        }

        long bits = Double.doubleToRawLongBits(aDouble);
        int value = (int) ((bits >>> NAN_PAYLOAD_SHIFT) & 0xFF);
        return forValue(value, aDefault);
    }


    /**
     * Whether the given double is a <b>bare</b> NaN: the canonical quiet NaN of either sign, a NaN
     * that carries nothing at all. Two bit patterns, and only these two:
     * <ul>
     * <li>{@code 0x7FF8000000000000} &mdash; {@link Double#NaN} itself, and numpy's / pandas'
     * {@code nan};</li>
     * <li>{@code 0xFFF8000000000000} &mdash; the NaN x86 arithmetic produces ({@code 0.0 / 0.0},
     * {@code sqrt(-1)}), which carries the sign bit.</li>
     * </ul>
     * Every other NaN is <b>not</b> bare: a payload this enum encodes ({@link #asDouble()}), an
     * in-file SAS missing code (those all start {@code 0xFFFF}), or any other payload.
     *
     * <p>
     * ⭐ Owner rulings 2026-09-25 (PLAN-bare-nan-is-mis): <b>E5</b> <i>"NaN should get mis"</i> and
     * <b>N1</b> <i>"SAS: canonical only"</i> &mdash; this predicate is N1, stated as bits, and it
     * is the one test every reader and buffer applies. An unrecognised code keeps
     * {@link #MIS_UNKNOWN}.
     * </p>
     *
     * @param aDouble
     *            the double to test.
     * @return true for the canonical quiet NaN of either sign, false for everything else.
     */
    public static boolean isBareNaN(double aDouble)
    {
        return (Double.doubleToRawLongBits(aDouble) & Long.MAX_VALUE) == CANONICAL_NAN_BITS;
    }


    /**
     * The {@link MissingValue} a NaN stands for: the constant its payload encodes; {@link #MIS} for
     * a bare NaN ({@link #isBareNaN(double)}, ruling E5); {@link #MIS_UNKNOWN} for any other
     * payload &mdash; an unrecognised code is an unexpected state, not an ordinary missing (ruling
     * N1). A NaN is only the physical carrier of a missing value, never a value (D85a / D99c), so
     * there is no fourth answer. ⚠ This is the reading of a NaN that was <b>not mapped</b> by its
     * source: the reader of a format that holds a NaN asks {@link #forNonFinite(double)}, where a
     * bare NaN is {@link #NAN}.
     *
     * @param aNaN
     *            a NaN double.
     * @return the missing value the NaN carries, never null.
     * @throws IllegalArgumentException
     *             if the argument is not a NaN &mdash; a number carries no missing value.
     */
    public static MissingValue forNaN(double aNaN)
    {
        if (!Double.isNaN(aNaN))
        {
            throw new IllegalArgumentException("Not a NaN: " + aNaN);
        }
        MissingValue mv = forValue(aNaN, null);
        if (mv != null)
        {
            return mv;
        }
        return isBareNaN(aNaN) ? MIS : MIS_UNKNOWN;
    }


    /**
     * The form in which a numeric store keeps the given double: a bare NaN
     * ({@link #isBareNaN(double)}) becomes {@link #MIS}'s payload; every other value &mdash; every
     * other NaN included &mdash; is returned unchanged.
     *
     * <p>
     * ⭐ Owner ruling N2 (b), 2026-09-25: the normalisation happens <b>at store time</b>, in the
     * double-backed buffers, so a bare NaN's raw value, its hash and its typed reading are one
     * identity by construction, whichever shape the column's buffer takes. ⚠ The NaN a {@code null}
     * is stored as is {@link #MIS_UNKNOWN}'s payload, never the canonical NaN, which is what keeps
     * a null from reading as {@code MIS} here (ruling F-RS9: a null numeric cell is an unexpected
     * state).
     * </p>
     *
     * @param aValue
     *            the value about to be stored.
     * @return {@code MIS.asDouble()} for a bare NaN, else {@code aValue} itself.
     */
    public static double normalizeBareNaN(double aValue)
    {
        return isBareNaN(aValue) ? MIS.asDouble() : aValue;
    }


    /**
     * The given double with a retired payload replaced by its successor's: a NaN that carries the
     * retired code 21 (numpy's NaN, merged into {@link #NAN} by owner ruling IF-D3, 2026-11-15) is
     * answered as {@code NAN.asDouble()}; every other value &mdash; every other NaN included
     * &mdash; is returned unchanged.
     *
     * <p>
     * The byte tables already decode and hash a payload-21 NaN as {@code NAN}
     * ({@link #forNaN(double)}, {@link #hashCodeForNan(double)}); this is for a consumer that keys
     * on a double's <b>raw bits</b>, where the two payloads of the one kind would be two keys. The
     * numeric stores apply it at store time ({@code DataValueDouble.normalizeForStore}), so no
     * stored double carries the retired payload.
     * </p>
     *
     * @param aValue
     *            the value about to be stored or keyed.
     * @return {@code NAN.asDouble()} for a NaN with the retired payload, else {@code aValue}
     *         itself.
     */
    public static double canonicalAlias(double aValue)
    {
        if (!Double.isNaN(aValue))
        {
            return aValue;
        }
        long bits = Double.doubleToRawLongBits(aValue);
        return ((bits >>> NAN_PAYLOAD_SHIFT) & 0xFF) == RETIRED_NP_NAN_CODE ? NAN.asDouble()
                : aValue;
    }


    /**
     * The missing kind of a non-finite double <b>read from a format that holds NaN and the
     * infinities</b> (owner rulings IF-D4 and IF-D6, 2026-11-15: <i>"handled like normal and mapped
     * accordingly"</i>, one rule in every reader): {@link #POS_INF} and {@link #NEG_INF} for the
     * infinities; for a NaN the constant its payload encodes, {@link #NAN} for a bare NaN
     * ({@link #isBareNaN(double)}) and {@link #MIS_UNKNOWN} for any other payload (ruling N1);
     * {@code null} for a finite number.
     *
     * <p>
     * ⚠ The mapping belongs to the reader, before the value reaches a store: a bare NaN that is
     * stored un-mapped is {@link #MIS} ({@link #normalizeBareNaN(double)}, ruling N2), and an
     * infinity that is stored un-mapped stays a number. A computed value and an overflowing text
     * are no source infinity and do not come here.
     * </p>
     *
     * @param aValue
     *            the double a reader took from its source.
     * @return the missing kind, or {@code null} when the value is a finite number.
     */
    public static @Nullable MissingValue forNonFinite(double aValue)
    {
        if (aValue == Double.POSITIVE_INFINITY)
        {
            return POS_INF;
        }
        if (aValue == Double.NEGATIVE_INFINITY)
        {
            return NEG_INF;
        }
        if (!Double.isNaN(aValue))
        {
            return null;
        }
        MissingValue coded = forValue(aValue, null);
        if (coded != null)
        {
            return coded;
        }
        return isBareNaN(aValue) ? NAN : MIS_UNKNOWN;
    }


    /**
     * Retrieve the instance for the given notation; see {@link #forValue(String, MissingValue)}.
     *
     * @param aValue
     *            the notation to retrieve the missing value for.
     * @return the missing value for the given notation or {@link #MIS_ERROR} if no matching missing
     *         value is found.
     */
    public static MissingValue forValue(String aValue)
    {
        return Objects.requireNonNull(forValue(aValue, MIS_ERROR));
    }


    /**
     * Retrieve the instance for the given notation: a constant's display string, or one of the
     * aliases {@code np.nan} ({@link #NAN}), {@code Infinity}, {@code +Infinity}, {@code +Inf}
     * ({@link #POS_INF}) and {@code -Infinity} ({@link #NEG_INF}). The match is <b>exact</b>
     * &mdash; case and white space included ({@code nan}, {@code inf} and {@code " NA"} are no
     * notation) &mdash; which is the rule for text a person types; a file written by another tool
     * is read with {@link #forNumberToken(CharSequence)}.
     *
     * @param aValue
     *            the notation to retrieve the missing value for.
     * @param aDefault
     *            the default to return in case no matching value is found.
     * @return the missing value for the given notation or aDefault if no matching missing value is
     *         found.
     */
    public static @Nullable MissingValue forValue(String aValue, @Nullable MissingValue aDefault)
    {
        MissingValue mv = BY_NOTATION.get(aValue);
        return mv != null ? mv : aDefault;
    }


    /**
     * The missing kind a numeric text cell of a <b>file</b> spells as a NaN or infinity token:
     * {@code NaN} &rarr; {@link #NAN}; {@code Inf}, {@code +Inf}, {@code Infinity},
     * {@code +Infinity} &rarr; {@link #POS_INF}; {@code -Inf}, {@code -Infinity} &rarr;
     * {@link #NEG_INF} &mdash; in <b>any case</b> (R writes {@code Inf} / {@code NaN}, pandas
     * {@code inf} / {@code nan}), on the text {@link Double#parseDouble(String)} would read: white
     * space around it is skipped as {@link String#trim()} does. Everything else answers
     * {@code null}, a signed NaN included ({@code +NaN} is no token; the number parse reads it).
     *
     * <p>
     * A reader asks this <b>before</b> its number parse, which is how an infinity token is told
     * from an overflowing number ({@code 1e400} parses to an infinity and is no token). Neither
     * allocates nor throws, on a hit or a miss: it runs once per numeric text cell.
     * </p>
     *
     * @param aText
     *            the cell text, taken as it is.
     * @return the kind the token spells, or {@code null} when the text is no such token.
     */
    public static @Nullable MissingValue forNumberToken(CharSequence aText)
    {
        int start = 0;
        int end = aText.length();
        while (start < end && aText.charAt(start) <= ' ')
        {
            start++;
        }
        while (end > start && aText.charAt(end - 1) <= ' ')
        {
            end--;
        }
        if (end - start < 3)
        {
            return null;
        }
        char first = aText.charAt(start);
        boolean negative = first == '-';
        boolean signed = negative || first == '+';
        if (signed)
        {
            start++;
        }
        int length = end - start;
        if (length == 3)
        {
            if (spells(aText, start, "nan"))
            {
                return signed ? null : NAN;
            }
            return spells(aText, start, "inf") ? infinity(negative) : null;
        }
        return length == 8 && spells(aText, start, "infinity") ? infinity(negative) : null;
    }


    private static MissingValue infinity(boolean aNegative)
    {
        return aNegative ? NEG_INF : POS_INF;
    }


    /**
     * Whether the text holds the given lower-case ASCII word at the given position, in any case.
     * The caller has checked that the text is long enough.
     */
    private static boolean spells(CharSequence aText, int aStart, String aLowerCaseWord)
    {
        for (int i = 0; i < aLowerCaseWord.length(); i++)
        {
            char expected = aLowerCaseWord.charAt(i);
            char actual = aText.charAt(aStart + i);
            if (actual != expected && actual != (char) (expected - ('a' - 'A')))
            {
                return false;
            }
        }
        return true;
    }


    /**
     * The constant named exactly {@code aName} &mdash; the lookup {@link #valueOf(String)} makes
     * (exact and case-sensitive), but answering {@code aDefault} for a text that names no constant
     * instead of throwing (PLAN-engine-exceptions-as-control-flow EX-A4: a per-cell path asked
     * {@code valueOf} and caught the exception for every text that is no name). A retired name
     * ({@code R_NAN}, {@code NP_NAN}) is no name here, as for {@code valueOf}; see
     * {@link #forRetiredName(String)}.
     *
     * @param aName
     *            a constant name, or any other text.
     * @param aDefault
     *            the answer for a text that names no constant.
     * @return the constant, or {@code aDefault}.
     */
    public static @Nullable MissingValue forName(String aName, @Nullable MissingValue aDefault)
    {
        MissingValue mv = BY_NAME.get(aName);
        return mv != null ? mv : aDefault;
    }


    /**
     * The constant a <b>retired constant name</b> stands for: {@code R_NAN} and {@code NP_NAN}, the
     * two kinds merged into {@link #NAN} (owner ruling IF-D3, 2026-11-15). Text written before the
     * merge names them &mdash; an expectation file, a peer's enum name &mdash; and a reader of
     * constant names asks this beside {@link #valueOf(String)}, which no longer knows them.
     *
     * @param aName
     *            a constant name.
     * @return {@link #NAN} for a retired name, {@code null} for every other text (a current
     *         constant's name included).
     */
    public static @Nullable MissingValue forRetiredName(String aName)
    {
        return "R_NAN".equals(aName) || "NP_NAN".equals(aName) ? NAN : null;
    }
}
