package net.cumba.datatable.values;

import static java.lang.System.Logger.Level.TRACE;

import lombok.CustomLog;
import org.jspecify.annotations.Nullable;

/**
 * The permanent oracle of {@link DataValueSupport}'s text conversions
 * (PLAN-engine-exceptions-as-control-flow EX-C5, the OSS twin's own copy): {@code getAsDataValue}
 * and every conversion it calls, copied VERBATIM from {@code cumba-oss-datatable} {@code 5f0a50e}
 * (lines 422&ndash;739 of {@code values/DataValueSupport.java}: javadocs and bodies unchanged; only
 * the class around them differs). It keeps the {@code valueOf} / parse calls and their catches, so
 * it throws on every refused text. Never edited to follow {@link DataValueSupport}.
 */
@CustomLog
@SuppressWarnings("PMD")
class OldDataValueSupportConversions
{

    private OldDataValueSupportConversions()
    {
        // oracle only
    }


    /**
     * Create a {@link IDataValue} instance from the given value object by aiming for the given
     * type.
     *
     * @param aValue
     *            the value to wrap into a {@link IDataValue}.
     * @param aType
     *            the type to aim for. If possible, the value will be wrapped into a data value of
     *            this type.
     * @return a IDataValue that wraps the given object. If aValue is null, this is a
     *         {@link DataValueMissing} for {@link MissingValue#MIS}; if aValue already is a
     *         {@link MissingValue} it is a {@link DataValueMissing} for that value, whatever the
     *         requested type — a missing cell stays missing on a character column too. Text aimed
     *         at a type other than {@code STRING} or {@code OTHER} that spells a missing value's
     *         notation ({@link #missingByNotation}) is that missing value.
     */
    public static IDataValue getAsDataValue(@Nullable Object aValue, DataValueType aType)
    {
        if (aValue == null)
        {
            // null is wrapped as DataValueMissing
            return new DataValueMissing(MissingValue.MIS);
        }

        if (aValue instanceof MissingValue missingvalue)
        {
            // ⭐ A stored MissingValue keeps its identity for EVERY target type: whether a cell
            // is missing cannot depend on the column's type. Resolved BEFORE the switch on
            // purpose. getAsDataValueString wraps anything non-null through toString() (as every
            // text-wrapping arm does), so a missing cell used to become the plain string ".",
            // ".A" or "NA" and answered "not missing" — on exactly the character columns that
            // store a MissingValue.
            return new DataValueMissing(missingvalue);
        }

        if (aValue instanceof String str && readsNotation(aType))
        {
            // A missing value's notation is read BEFORE the type's own parse (owner ruling #11,
            // PLAN-databrowser-ui-test-campaign): "NaN" is the NaN kind, not the number parse's
            // bare NaN (which reads as MIS) nor the boolean parse's true, and "Infinity" /
            // "-Infinity" are the infinity kinds, not the number parse's infinite double (owner
            // rulings IF-D1 / IF-D5: they are missing values). No other notation parses as a
            // number, so for every other text the order changes nothing.
            MissingValue byNotation = missingByNotation(str);
            if (byNotation != null)
            {
                return new DataValueMissing(byNotation);
            }
        }

        IDataValue res = switch (aType)
        {
        case LONG -> getAsDataValueLong(aValue);
        case DOUBLE -> getAsDataValueDouble(aValue);
        case STRING -> getAsDataValueString(aValue);
        case BOOLEAN -> getAsDataValueBoolean(aValue);
        case MISSING -> getAsDataValueMissing(aValue);
        // The null guard this arm used to carry is gone: null is answered above the switch, so
        // Error Prone reports the check as AlreadyChecked (-Werror).
        case OTHER -> new DataValueOther(aValue);
        };

        if (res != null)
        {
            // we wrapped it into the requested type!
            return res;
        }

        if (aValue instanceof String str)
        {
            // here this is a STRING but should be wrapped into something else (e.g. LONG or DOUBLE)

            // try to parse as missing by its constant's name (its notation was read above); a
            // retired name (R_NAN, NP_NAN) is the constant it was merged into
            MissingValue retired = MissingValue.forRetiredName(str);
            if (retired != null)
            {
                return new DataValueMissing(retired);
            }
            try
            {
                MissingValue mv = MissingValue.valueOf(str);
                return new DataValueMissing(mv);
            }
            catch (Exception e)
            {
                LOGGER.log(TRACE, "not a missing-value sentinel; keep it as plain string", e);
            }

            // keep it as string
            return new DataValueString(str);
        }

        // last fallback is to be wrapped into OTHER.
        return new DataValueOther(aValue);
    }


    /**
     * Retrieve a IDataValue from the given object and try to convert it into a
     * {@link DataValueLong}.
     *
     * @param aValue
     *            the value to wrap into a IDataValue.
     * @return a IDataValue for the given value or null, if this
     */
    protected static @Nullable DataValueLong getAsDataValueLong(@Nullable Object aValue)
    {
        if (aValue instanceof Number num)
        {
            // number can be accessed as long
            return new DataValueLong(num.longValue());
        }

        if (aValue instanceof String str)
        {
            // try to parse as long
            try
            {
                return new DataValueLong(Long.parseLong(str));
            }
            catch (Exception e)
            {
                LOGGER.log(TRACE, "not parseable as long; fall through and return null", e);
            }
        }
        // no way to access as long
        return null;
    }


    /**
     * Retrieve a IDataValue from the given object and try to convert it into a
     * {@link DataValueDouble}.
     *
     * @param aValue
     *            the value to wrap into a IDataValue.
     * @return a IDataValue for the given value or null, if this
     */
    protected static @Nullable DataValueDouble getAsDataValueDouble(@Nullable Object aValue)
    {
        if (aValue instanceof Number num)
        {
            // number can be accessed as double
            return new DataValueDouble(num.doubleValue());
        }

        if (aValue instanceof String str)
        {
            // try to parse as long
            try
            {
                return new DataValueDouble(Double.parseDouble(str));
            }
            catch (Exception e)
            {
                LOGGER.log(TRACE, "not parseable as double; fall through and return null", e);
            }
        }
        // no way to access as double
        return null;
    }


    /**
     * Retrieve a IDataValue from the given object and try to convert it into a
     * {@link DataValueBoolean}.
     *
     * @param aValue
     *            the value to wrap into a IDataValue.
     * @return a IDataValue for the given value or null, if this
     */
    protected static @Nullable DataValueBoolean getAsDataValueBoolean(@Nullable Object aValue)
    {
        if (aValue instanceof Boolean b)
        {
            // this is a boolean
            return new DataValueBoolean(b);
        }

        if (aValue instanceof Number num)
        {
            // we can convert numbers to boolean values
            return new DataValueBoolean(num.doubleValue() != 0);
        }

        if (aValue instanceof String str)
        {
            // we can convert some strings to boolean
            if (str.equalsIgnoreCase("true"))
            {
                return new DataValueBoolean(true);
            }
            if (str.equalsIgnoreCase("false"))
            {
                return new DataValueBoolean(false);
            }

            // try to parse as number and convert from number to boolean
            try
            {
                double val = Double.parseDouble(str);
                return new DataValueBoolean(val != 0);
            }
            catch (Exception e)
            {
                LOGGER.log(TRACE, "not parseable as number; fall through and return null", e);
            }
        }
        // no way to access as boolean
        return null;
    }


    /**
     * Whether text aimed at the type is read as a missing value by its notation: every type whose
     * own parse can fail over to a missing value - not {@code STRING} and {@code OTHER}, which wrap
     * any text as it is.
     */
    private static boolean readsNotation(DataValueType aType)
    {
        return aType != DataValueType.STRING && aType != DataValueType.OTHER;
    }


    /**
     * The missing value a text spells by its notation - the display string a person types and a
     * cell shows, of EVERY missing value: {@code .}, {@code ._}, {@code .A} &hellip; {@code .Z},
     * {@code NA}, {@code NaN}, {@code -Inf}, {@code Inf}, {@code None}, {@code pd.NA},
     * {@code pd.NaT}, {@code <UKN>} and {@code <ERR>} (owner ruling #11, 2026-11-15,
     * PLAN-databrowser-ui-test-campaign; it reverses the coordinator's U18-R10, which read only the
     * SAS forms and {@code NA}) - and the aliases {@link MissingValue#forValue(String)} reads:
     * {@code np.nan} for {@code NaN}, {@code Infinity} / {@code +Infinity} / {@code +Inf} for
     * {@code Inf}, {@code -Infinity} for {@code -Inf}. The parse used to read a missing value by
     * its enum NAME only, so {@code "."} never parsed as missing. The match is exact - case and
     * white space included ({@code "nan"}, {@code "inf"} and {@code " NA"} are no notation): a
     * caller that takes typed text trims it first. The enum name ({@code "MIS"}, {@code "MIS_A"},
     * {@code "NAN"}) is still read after the type's parse, for a caller that passes the name, and
     * so are the retired names {@code "R_NAN"} and {@code "NP_NAN"} (as {@code NAN}). No display
     * string is another constant's name; {@code NA} and {@code None} are their own constant's name
     * too.
     *
     * @param aText
     *            the text, taken as it is (not trimmed).
     * @return the missing value, or {@code null} when the text is no missing value's notation.
     */
    private static @Nullable MissingValue missingByNotation(String aText)
    {
        return MissingValue.forValue(aText, null);
    }


    /**
     * Retrieve a IDataValue from the given object and try to convert it into a
     * {@link DataValueMissing}.
     *
     * @param aValue
     *            the value to wrap into a IDataValue.
     * @return a IDataValue for the given value or null, if this
     */
    protected static @Nullable DataValueMissing getAsDataValueMissing(@Nullable Object aValue)
    {
        if (aValue instanceof MissingValue m)
        {
            // this is a missing
            return new DataValueMissing(m);
        }

        if (aValue instanceof Number num)
        {
            // we can convert a number to a missing
            return new DataValueMissing(num.byteValue());
        }

        if (aValue instanceof String str)
        {
            // try to parse String as missing: first by its notation, then by its constant's name
            // (a retired name is the constant it was merged into)
            MissingValue byNotation = missingByNotation(str);
            if (byNotation != null)
            {
                return new DataValueMissing(byNotation);
            }
            MissingValue retired = MissingValue.forRetiredName(str);
            if (retired != null)
            {
                return new DataValueMissing(retired);
            }
            try
            {
                return new DataValueMissing(MissingValue.valueOf(str));
            }
            catch (Exception e)
            {
                LOGGER.log(TRACE, "not a missing-value sentinel; fall through and return null", e);
            }
        }
        // no way to access as boolean
        return null;
    }


    /**
     * Retrieve a IDataValue from the given object and try to convert it into a
     * {@link DataValueString}.
     *
     * @param aValue
     *            the value to wrap into a IDataValue.
     * @return a IDataValue for the given value or null, if this
     */
    protected static @Nullable DataValueString getAsDataValueString(@Nullable Object aValue)
    {
        if (aValue == null)
        {
            return null;
        }
        return new DataValueString(aValue.toString());
    }
}
