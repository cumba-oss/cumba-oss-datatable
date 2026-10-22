package net.cumba.datatable.testkit;

// OSS-IDENTITY datatable-testkit: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;

/**
 * {@link LoggerCapture} — the helper every module's log-statement tests stand on, so its own
 * contract is asserted here: what it captures (and at which level), what each query answers, and
 * that closing it puts the logger back exactly as it was. Every test but the root-logger one logs
 * to its own logger name, so no two of them share JUL state.
 */
class LoggerCaptureTest
{

    private static final String PREFIX = LoggerCaptureTest.class.getName() + ".";

    @Test
    void attachCapturesEveryLevelOfItsLoggerInOrder()
    {
        String name = PREFIX + "levels";
        Logger logger = Logger.getLogger(name);
        try (LoggerCapture log = LoggerCapture.attach(name))
        {
            // FINEST sits below the JUL default (INFO): it is captured only because the capture
            // lowered the logger's level to ALL.
            logger.log(Level.FINEST, "finest {0}", 7);
            logger.log(Level.INFO, "info");

            List<LogRecord> records = log.records();
            assertEquals(2, records.size());
            assertEquals(Level.FINEST, records.get(0).getLevel());
            assertEquals(Level.INFO, records.get(1).getLevel());
            assertEquals(List.of("finest {0}", "info"), log.messages());
        }
    }


    @Test
    void attachCapturesOnlyItsOwnLogger()
    {
        String name = PREFIX + "own";
        try (LoggerCapture log = LoggerCapture.attach(name))
        {
            Logger.getLogger(PREFIX + "other").info("not mine");
            Logger.getLogger(name).info("mine");

            assertEquals(List.of("mine"), log.messages());
        }
    }


    @Test
    void attachRootCapturesARecordWrittenToAnyChildLogger()
    {
        try (LoggerCapture log = LoggerCapture.attachRoot())
        {
            Logger.getLogger(PREFIX + "child.of.root").log(Level.FINE, "from a child");

            assertTrue(log.containsMessageContaining("from a child"));
            capturingHandler(Logger.getLogger(""));
        }
    }


    @Test
    void containsMessageContainingMatchesAFragmentAndSkipsANullMessage()
    {
        String name = PREFIX + "contains";
        Logger logger = Logger.getLogger(name);
        try (LoggerCapture log = LoggerCapture.attach(name))
        {
            assertFalse(log.containsMessageContaining("anything"), "nothing captured yet");

            // A record without a message must neither match nor break the scan.
            logger.log(new LogRecord(Level.INFO, null));
            assertFalse(log.containsMessageContaining("took"));

            logger.info("First round took 12ms");
            assertTrue(log.containsMessageContaining("round took"));
            assertFalse(log.containsMessageContaining("second round"));
        }
    }


    @Test
    void indexOfMessageContainingAnswersTheFirstMatchingIndexOrMinusOne()
    {
        String name = PREFIX + "index";
        Logger logger = Logger.getLogger(name);
        try (LoggerCapture log = LoggerCapture.attach(name))
        {
            assertEquals(-1, log.indexOfMessageContaining("x"), "nothing captured yet");

            logger.log(new LogRecord(Level.INFO, null));
            logger.info("alpha");
            logger.info("beta one");
            logger.info("beta two");

            assertEquals(2, log.indexOfMessageContaining("beta"), "the FIRST match");
            assertEquals(1, log.indexOfMessageContaining("alpha"));
            assertEquals(-1, log.indexOfMessageContaining("gamma"));
        }
    }


    @Test
    void parametersOfAnswersTheRecordsParametersOrAnEmptyArray()
    {
        String name = PREFIX + "params";
        Logger logger = Logger.getLogger(name);
        try (LoggerCapture log = LoggerCapture.attach(name))
        {
            logger.info("no parameters");
            logger.log(Level.INFO, "took {0}ms for {1}", new Object[]
            {
                    42L, "DM"
            });

            assertArrayEquals(new Object[0], log.parametersOf(0));
            assertArrayEquals(new Object[]
            {
                    42L, "DM"
            }, log.parametersOf(1));
            assertThrows(IndexOutOfBoundsException.class, () -> log.parametersOf(2));
        }
    }


    @Test
    void recordsIsASnapshotTheCallerCannotChange()
    {
        String name = PREFIX + "snapshot";
        Logger logger = Logger.getLogger(name);
        try (LoggerCapture log = LoggerCapture.attach(name))
        {
            logger.info("one");
            List<LogRecord> snapshot = log.records();
            logger.info("two");

            assertEquals(1, snapshot.size(), "a snapshot does not grow with later records");
            assertEquals(2, log.records().size());
            assertThrows(UnsupportedOperationException.class, snapshot::clear);
        }
    }


    @Test
    void clearDropsWhatWasCapturedAndKeepsCapturing()
    {
        String name = PREFIX + "clear";
        Logger logger = Logger.getLogger(name);
        try (LoggerCapture log = LoggerCapture.attach(name))
        {
            logger.info("before");
            log.clear();
            assertEquals(List.of(), log.records());

            logger.info("after");
            assertEquals(List.of("after"), log.messages());
        }
    }


    @Test
    void closeRestoresAnInheritedLevelAndDetachesTheHandler()
    {
        String name = PREFIX + "restore.inherited";
        Logger logger = Logger.getLogger(name);
        assertNull(logger.getLevel(), "precondition: the logger inherits its level");
        int handlersBefore = logger.getHandlers().length;

        try (LoggerCapture log = LoggerCapture.attach(name))
        {
            assertEquals(Level.ALL, logger.getLevel());
            assertEquals(handlersBefore + 1, logger.getHandlers().length);
            log.close();

            assertNull(logger.getLevel(), "the inherited (null) level is restored");
            assertEquals(handlersBefore, logger.getHandlers().length);
            logger.info("after close");
            assertEquals(List.of(), log.records(), "a closed capture sees nothing more");
        }
        // The try-with-resources closed it a second time: closing is idempotent.
        assertNull(logger.getLevel());
        assertEquals(handlersBefore, logger.getHandlers().length);
    }


    @Test
    void closeRestoresAnExplicitLevel()
    {
        String name = PREFIX + "restore.explicit";
        Logger logger = Logger.getLogger(name);
        logger.setLevel(Level.SEVERE);
        try
        {
            try (LoggerCapture log = LoggerCapture.attach(name))
            {
                logger.fine("captured although the logger said SEVERE");
                assertEquals(1, log.records().size());
            }
            assertEquals(Level.SEVERE, logger.getLevel());
        }
        finally
        {
            logger.setLevel(null);
        }
    }


    @Test
    void theCapturingHandlerFlushesAndClosesWithoutSideEffects()
    {
        String name = PREFIX + "handler";
        Logger logger = Logger.getLogger(name);
        try (LoggerCapture log = LoggerCapture.attach(name))
        {
            logger.info("kept");
            Handler handler = capturingHandler(logger);
            handler.flush();
            handler.close();

            assertEquals(Level.ALL, handler.getLevel(), "a plain Handler accepts every level");
            assertEquals(List.of("kept"), log.messages());
        }
    }


    /** The handler a capture added: the only one of the logger's handlers that is anonymous. */
    private static Handler capturingHandler(Logger aLogger)
    {
        List<Handler> anonymous = Arrays.stream(aLogger.getHandlers())
                .filter(h -> h.getClass().isAnonymousClass()
                        && h.getClass().getEnclosingClass() == LoggerCapture.class)
                .toList();
        assertEquals(1, anonymous.size(), "exactly one capturing handler on " + aLogger.getName());
        return anonymous.get(0);
    }
}
