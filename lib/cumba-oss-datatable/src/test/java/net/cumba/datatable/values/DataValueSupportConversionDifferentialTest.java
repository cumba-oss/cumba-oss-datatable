package net.cumba.datatable.values;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.cumba.datatable.ShallowStackExtension;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * {@link DataValueSupport}'s text conversions answer exactly as before the exception-free probes
 * (PLAN-engine-exceptions-as-control-flow EX-A4, EX-A10): {@code getAsDataValue(text, type)} for
 * every {@link DataValueType}, and the typed conversions it routes to, against their verbatim HEAD
 * copies in {@link OldDataValueSupportConversions}, compared on the class, the type and the value
 * ({@link Double#doubleToRawLongBits} for a double, the {@link MissingValue} identity). Input (the
 * section 4.6 {@code DataValueType} arm): the JDK edge forms, every missing value's name, notation
 * and their variants, the measured studies' cell texts
 * ({@code NumberTextDifferentialTest.STUDY_TEXTS}), every string of length &le; 2 over the probe
 * grammar's alphabet, and seeded random strings ({@code -Dex.randomStrings} scales them, default
 * 10&sup4; per type). The oracle throws on every refused text, hence the shallow stack; the class
 * stays out of Pitest.
 */
@ExtendWith(ShallowStackExtension.class)
class DataValueSupportConversionDifferentialTest
{

    private static final int RANDOM = Integer.getInteger("ex.randomStrings", 10_000);

    @Test
    void getAsDataValue_answersAsTheHeadCopy_forEveryType()
    {
        forEachText(text ->
        {
            for (DataValueType type : DataValueType.values())
            {
                assertSame(OldDataValueSupportConversions.getAsDataValue(text, type),
                        DataValueSupport.getAsDataValue(text, type), type + " " + show(text));
            }
        });
    }


    @Test
    void typedConversions_answerAsTheHeadCopies()
    {
        forEachText(text ->
        {
            assertSame(OldDataValueSupportConversions.getAsDataValueLong(text),
                    DataValueSupport.getAsDataValueLong(text), "long " + show(text));
            assertSame(OldDataValueSupportConversions.getAsDataValueDouble(text),
                    DataValueSupport.getAsDataValueDouble(text), "double " + show(text));
            assertSame(OldDataValueSupportConversions.getAsDataValueBoolean(text),
                    DataValueSupport.getAsDataValueBoolean(text), "boolean " + show(text));
            assertSame(OldDataValueSupportConversions.getAsDataValueMissing(text),
                    DataValueSupport.getAsDataValueMissing(text), "missing " + show(text));
        });
    }


    private static void forEachText(Consumer<String> aSink)
    {
        List<String> texts = new ArrayList<>(NumberTextDifferentialTest.EDGE_FORMS);
        texts.addAll(List.of("true", "FALSE", "True ", "0.0", "-0.0", "R_NAN", "NP_NAN", "np.nan",
                "nan", "inf", "+Inf", "-Inf", "1+2i", "MIS", "mis"));
        for (MissingValue mv : MissingValue.values())
        {
            texts.add(mv.name());
            texts.add(mv.getDisplayString());
            texts.add(mv.name().toLowerCase(Locale.ROOT));
            texts.add(" " + mv.getDisplayString());
        }
        texts.forEach(aSink);
        NumberTextDifferentialTest.STUDY_TEXTS.forEach(aSink);
        NumberTextDifferentialTest.forEachExhaustive(2, aSink);
        NumberTextDifferentialTest.forEachRandom(RANDOM, 4_711L, aSink);
    }


    private static void assertSame(@Nullable IDataValue aExpected, @Nullable IDataValue aActual,
            String aWhat)
    {
        assertEquals(describe(aExpected), describe(aActual), aWhat);
    }


    private static String describe(@Nullable IDataValue aValue)
    {
        if (aValue == null)
        {
            return "null";
        }
        Object value = aValue.getValue();
        String shown = aValue instanceof DataValueDouble
                ? Long.toHexString(Double.doubleToRawLongBits(aValue.getValueAsDouble()))
                : value.getClass().getName() + ":" + value;
        return aValue.getClass().getSimpleName() + "/" + aValue.getType() + "/" + shown;
    }


    private static String show(String aText)
    {
        return NumberTextDifferentialTest.show(aText);
    }
}
