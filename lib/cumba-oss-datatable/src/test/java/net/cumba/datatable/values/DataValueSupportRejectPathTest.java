package net.cumba.datatable.values;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.logging.LogRecord;
import net.cumba.datatable.testsupport.LoggerCapture;
import org.junit.jupiter.api.Test;

/**
 * Which path {@link DataValueSupport} takes for a refused text
 * (PLAN-engine-exceptions-as-control-flow EX-A4 / EX-A10, section 4.7): the exception-free probe
 * answers the refusals and writes its TRACE line WITHOUT a throwable (EX-C3); a text only the JDK
 * refuses (a long overflow) still reaches the kept parse and its catch, whose TRACE line carries
 * the exception. The double probe is exact, so every double refusal &mdash; of every rule of the
 * JDK's grammar &mdash; takes the probe's path. So a mutant that drops a probe (the catch would
 * answer the same) or the long catch's log line is observable here, and the conversion's answer is
 * the same on both paths.
 */
class DataValueSupportRejectPathTest
{

    private static final String LOGGER_NAME = DataValueSupport.class.getName();

    @Test
    void probeRejectsWithoutAThrowable()
    {
        assertProbePath(() -> assertNull(DataValueSupport.getAsDataValueLong("Y")),
                "not parseable as long");
        assertProbePath(() -> assertNull(DataValueSupport.getAsDataValueDouble("Y")),
                "not parseable as double");
        assertProbePath(() -> assertNull(DataValueSupport.getAsDataValueBoolean("Y")),
                "not parseable as number");
        assertProbePath(() -> assertNull(DataValueSupport.getAsDataValueMissing("Y")),
                "not a missing-value sentinel; fall through and return null");
        assertProbePath(
                () -> assertTrue(DataValueSupport.getAsDataValue("Y",
                        DataValueType.LONG) instanceof DataValueString),
                "not a missing-value sentinel; keep it as plain string");
    }


    @Test
    void aTextOnlyTheJdkRefusesStillReachesTheCatch()
    {
        // an overflow passes the long probe
        assertCatchPath(
                () -> assertNull(DataValueSupport.getAsDataValueLong("9223372036854775808")),
                "not parseable as long");
    }


    /**
     * Behind the exact double probe no text reaches the double parse only to be refused: a refusal
     * of each rule of the grammar (no binary exponent, a second point, an exponent without digits,
     * a misplaced suffix, a significand without a digit) takes the probe's path.
     */
    @Test
    void everyDoubleRefusalTakesTheProbePath()
    {
        for (String text : List.of("0x10", "1..2", "1e", "1f5", "0x.p1"))
        {
            assertProbePath(() -> assertNull(DataValueSupport.getAsDataValueDouble(text)),
                    "not parseable as double");
            assertProbePath(() -> assertNull(DataValueSupport.getAsDataValueBoolean(text)),
                    "not parseable as number");
        }
    }


    @Test
    void aMissingNameIsReadByName()
    {
        assertEquals(MissingValue.MIS_A,
                DataValueSupport.getAsDataValue("MIS_A", DataValueType.LONG).getValue());
        DataValueMissing missing = DataValueSupport.getAsDataValueMissing("MIS_Z");
        assertNotNull(missing);
        assertEquals(MissingValue.MIS_Z, missing.getValue());
    }


    private static void assertProbePath(Runnable aCall, String aFragment)
    {
        LogRecord line = runAndFind(aCall, aFragment);
        assertNull(line.getThrown(), "the probe answered, no exception: " + aFragment);
    }


    private static void assertCatchPath(Runnable aCall, String aFragment)
    {
        LogRecord line = runAndFind(aCall, aFragment);
        assertTrue(line.getThrown() instanceof NumberFormatException,
                "the JDK's catch: " + aFragment);
    }


    private static LogRecord runAndFind(Runnable aCall, String aFragment)
    {
        try (LoggerCapture log = LoggerCapture.attach(LOGGER_NAME))
        {
            aCall.run();
            List<LogRecord> records = log.records();
            int index = log.indexOfMessageContaining(aFragment);
            assertTrue(index >= 0, "no TRACE line " + aFragment);
            return records.get(index);
        }
    }
}
