package net.cumba.datatable.testkit;

// OSS-IDENTITY datatable-testkit: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.jspecify.annotations.Nullable;

/**
 * Capture what production code writes through {@link java.lang.System.Logger}.
 * <p>
 * Production classes declare their loggers either explicitly as
 * {@code System.getLogger(<fully qualified class name>)} or through Lombok's {@code @CustomLog},
 * which expands to the same call. On a standard JDK the default {@code System.LoggerFinder} is
 * backed by {@code java.util.logging}, so attaching a JUL {@link Handler} to the logger of the same
 * name sees every record the production code emits - message, level and parameters - without a
 * {@code LoggerFinder} service file, which would be global to the whole test JVM.
 * <p>
 * This exists so that {@code removed call to java/lang/System$Logger::log} mutants are killable:
 * without an observation point a removed log call changes nothing a test can see. Log statements
 * that report a <em>computed</em> value (a duration, a size) additionally make the arithmetic that
 * feeds them observable through {@link #parametersOf(int)}.
 * <p>
 * The one shared copy for every module that can depend on this testkit (consumers declare it at
 * {@code <scope>test</scope>}). A module this testkit itself depends on cannot use it (a test
 * dependency the other way would be a cycle) and keeps its own test-scoped copy; in
 * {@code cumba-datatable} that is the API module.
 * <p>
 * Usage - always in try-with-resources, so the logger's level and handler are restored even when
 * the assertion fails:
 *
 * <pre>
 * try (LoggerCapture log = LoggerCapture.attach(SomeProductionClass.class.getName()))
 * {
 *     new SomeProductionClass().doWork();
 *     assertTrue(log.containsMessageContaining("expected log text"));
 * }
 * </pre>
 */
public final class LoggerCapture implements AutoCloseable
{

    private final Logger logger;

    private final Handler handler;

    private final List<LogRecord> records = Collections.synchronizedList(new ArrayList<>());

    /** The logger's own level before the capture; {@code null} when it inherited its parent's. */
    private final @Nullable Level previousLevel;

    private LoggerCapture(Logger aLogger)
    {
        logger = aLogger;
        previousLevel = aLogger.getLevel();
        // A plain Handler starts at Level.ALL, so it needs no level of its own; the logger's level
        // is what filters.
        handler = new Handler()
        {

            @Override
            public void publish(LogRecord aRecord)
            {
                records.add(aRecord);
            }


            @Override
            public void flush()
            {
                // nothing buffered
            }


            @Override
            public void close()
            {
                // nothing to release
            }
        };
        aLogger.addHandler(handler);
        aLogger.setLevel(Level.ALL);
    }


    /**
     * Start capturing everything logged to the logger of the given name.
     *
     * @param aLoggerName
     *            the logger name, which for {@code System.getLogger} / {@code @CustomLog} classes
     *            is the fully qualified class name.
     * @return the capture; close it to restore the logger.
     */
    public static LoggerCapture attach(String aLoggerName)
    {
        return new LoggerCapture(Logger.getLogger(aLoggerName));
    }


    /**
     * Start capturing everything that reaches the root logger, whatever logger name it was written
     * to. Use this when the emitting class is not nameable from the test - a private nested holder,
     * for instance.
     *
     * @return the capture; close it to restore the root logger.
     */
    public static LoggerCapture attachRoot()
    {
        return new LoggerCapture(Logger.getLogger(""));
    }


    /**
     * The captured log records.
     *
     * @return the captured records, in the order they were logged.
     */
    public List<LogRecord> records()
    {
        return List.copyOf(records);
    }


    /**
     * The raw messages of the captured records.
     *
     * @return the raw message of every captured record - the pattern, not the formatted text, so a
     *         parameterised message reads as {@code "took {0}ms"}.
     */
    public List<String> messages()
    {
        return records().stream().map(LogRecord::getMessage).toList();
    }


    /**
     * Whether any captured message contains the given text fragment.
     *
     * @param aFragment
     *            the text to look for.
     * @return true when any captured message contains the given fragment.
     */
    public boolean containsMessageContaining(String aFragment)
    {
        return messages().stream().anyMatch(m -> m != null && m.contains(aFragment));
    }


    /**
     * The parameters of one captured record.
     *
     * @param aIndex
     *            the index of the record.
     * @return the parameter array of that record, never null - an empty array when the record
     *         carried none.
     */
    public Object[] parametersOf(int aIndex)
    {
        Object[] params = records().get(aIndex).getParameters();
        return params != null ? params : new Object[0];
    }


    /**
     * Find the first record whose message contains the given fragment.
     *
     * @param aFragment
     *            the text to look for.
     * @return the index of that record, or -1 when no record matches.
     */
    public int indexOfMessageContaining(String aFragment)
    {
        List<String> msgs = messages();
        for (int i = 0; i < msgs.size(); i++)
        {
            String m = msgs.get(i);
            if (m != null && m.contains(aFragment))
            {
                return i;
            }
        }
        return -1;
    }


    /**
     * Drop everything captured so far, so a later assertion is not confused by earlier records.
     */
    public void clear()
    {
        records.clear();
    }


    @Override
    public void close()
    {
        logger.removeHandler(handler);
        logger.setLevel(previousLevel);
    }
}
