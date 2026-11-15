package net.cumba.datatable.impl.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.Map;
import net.cumba.datatable.testkit.LoggerCapture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link LibraryProviderFactory#provide} keeps probing after a supplier throws, and only the first
 * failure is ever rethrown - every later one survives as a suppressed exception plus this DEBUG
 * record. A refusal stated as an {@link java.io.IOException} (a library that does not exist, a
 * metadata store that is not seeded) is recorded by its message only (UT-A3-3 / UT-A3-4); a defect
 * (any other throwable) keeps its stack.
 */
class LibraryProviderFactoryLoggingTest
{

    @Test
    void aMissingLibraryIsRecordedByItsMessageWithoutTheStack(@TempDir Path tempDir)
    {
        URI missing = tempDir.resolve("absent.dblib").toUri();

        try (LoggerCapture log = LoggerCapture.attach(LibraryProviderFactory.class.getName()))
        {
            FileNotFoundException ex = assertThrows(FileNotFoundException.class,
                    () -> LibraryProviderFactory.getInstance().provide(missing, null, Map.of()));

            assertEquals(1, log.records().size(), "one record: " + log.messages());
            assertNull(log.records().get(0).getThrown(), "a refusal is recorded without its stack");
            assertEquals(ex.getMessage(), log.messages().get(0));
            assertTrue(log.containsMessageContaining("absent.dblib"),
                    "the record must name the library that failed: " + log.messages());
        }
    }


    /**
     * UT-A3-4's shape: a provider refusing the open with an {@code IOException} in words (the
     * unseeded metadata store). Two refusing suppliers: each recorded by its message, no stack.
     */
    @Test
    void aRefusedOpenIsRecordedByItsMessageWithoutTheStack()
    {
        try (LoggerCapture log = LoggerCapture.attach(LibraryProviderFactory.class.getName()))
        {
            assertThrows(IOException.class,
                    () -> LibraryProviderFactory.getInstance().provide(
                            URI.create(B2ThrowingFirstLibrarySupplier.SCHEME + ":study"), null,
                            Map.of()));

            assertTrue(log.containsMessageContaining(B2ThrowingFirstLibrarySupplier.MESSAGE),
                    log.messages().toString());
            assertTrue(log.containsMessageContaining(B2ThrowingSecondLibrarySupplier.MESSAGE),
                    log.messages().toString());
            assertTrue(log.records().stream().allMatch(r -> r.getThrown() == null),
                    "no refusal carries its stack: " + log.messages());
        }
    }


    /** The planted control: a defect (a RuntimeException) keeps its stack. */
    @Test
    void aProviderDefectIsRecordedWithItsStack()
    {
        try (LoggerCapture log = LoggerCapture.attach(LibraryProviderFactory.class.getName()))
        {
            // A relative URI reaches the provider (the extension matches) and fails in toURL().
            assertThrows(IllegalArgumentException.class, () -> LibraryProviderFactory.getInstance()
                    .provide(URI.create("relative.dblib"), null, Map.of()));

            assertEquals(1, log.records().size(), "one record: " + log.messages());
            assertInstanceOf(IllegalArgumentException.class, log.records().get(0).getThrown(),
                    "a defect's throwable travels with the record");
        }
    }
}
