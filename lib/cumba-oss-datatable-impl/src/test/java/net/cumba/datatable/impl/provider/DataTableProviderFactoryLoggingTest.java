package net.cumba.datatable.impl.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.util.Collections;
import java.util.Map;
import net.cumba.datatable.impl.provider.S3ProbeProviderSupplier.FailMode;
import net.cumba.datatable.metadata.IMetadataLibrary;
import net.cumba.datatable.testkit.LoggerCapture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/**
 * Two failures inside {@link DataTableProviderFactory} are deliberately swallowed - a probe that
 * threw while another supplier may still succeed, and a provider that refuses to be reset. Each is
 * recorded at DEBUG, and that record is the only trace they leave, so this pins what the records
 * say rather than that they exist.
 */
class DataTableProviderFactoryLoggingTest
{

    private static final URI PROBE_URI = URI.create("file:///tmp/log-probe.s3a9probe");

    private final DataTableProviderFactory factory = DataTableProviderFactory.getFactory();

    @BeforeEach
    void resetProbe()
    {
        S3ProbeProviderSupplier.reset();
    }


    @AfterEach
    void resetAfter()
    {
        S3ProbeProviderSupplier.reset();
    }


    @Test
    void aFailedMetadataProbeIsRecordedWithItsOwnMessageAndThrowable()
    {
        S3ProbeProviderSupplier.failNext = true;
        S3ProbeProviderSupplier.failMode = FailMode.IO_EXCEPTION;
        IMetadataLibrary metadata = Mockito.mock(IMetadataLibrary.class);

        try (LoggerCapture log = LoggerCapture.attach(DataTableProviderFactory.class.getName()))
        {
            assertThrows(IOException.class, () -> factory.provideMetaData(PROBE_URI,
                    S3ProbeProviderSupplier.PROBE_INFO, metadata, Collections.emptyMap()));

            int i = log.indexOfMessageContaining("probe forced failure at provideMetaData");
            assertTrue(i >= 0, "the suppressed probe failure must be recorded: " + log.messages());
            Throwable thrown = log.records().get(i).getThrown();
            assertInstanceOf(IOException.class, thrown,
                    "the throwable itself must travel with the record, not just its text");
            assertEquals(thrown.getMessage(), log.messages().get(i));
        }
    }


    /**
     * UT-A3-3: a data set that does not exist (every merge with a partner that is not there) is
     * recorded by its message only - the failure is rethrown to the caller, which reports it, so a
     * stack at DEBUG says nothing new. The planted control is the test above: any other probe
     * failure keeps its throwable.
     */
    @Test
    void aDataSetThatDoesNotExistIsRecordedByItsMessageWithoutTheStack()
    {
        S3ProbeProviderSupplier.failNext = true;
        S3ProbeProviderSupplier.failMode = FailMode.NOT_FOUND;

        try (LoggerCapture log = LoggerCapture.attach(DataTableProviderFactory.class.getName()))
        {
            assertThrows(FileNotFoundException.class, () -> factory.provide(PROBE_URI,
                    S3ProbeProviderSupplier.PROBE_INFO, (IMetadataLibrary) null, Map.of()));

            int i = log.indexOfMessageContaining("probe forced failure at provide");
            assertTrue(i >= 0, "the missing data set must still be recorded: " + log.messages());
            assertNull(log.records().get(i).getThrown(),
                    "a missing data set is recorded without its stack");
            assertTrue(log.records().stream().allMatch(r -> r.getThrown() == null),
                    "no record carries a throwable: " + log.messages());
        }
    }


    @Test
    void aProviderThatRefusesToBeResetIsRecordedWithTheResetFailure()
    {
        S3ProbeProviderSupplier.failNext = true;
        S3ProbeProviderSupplier.failMode = FailMode.IO_EXCEPTION;
        // The tripwire fires only on null writes, so the initial wiring succeeds and only
        // clearProviderState's reset throws.
        S3ProbeProviderSupplier.throwOnSetters = true;
        IMetadataLibrary metadata = Mockito.mock(IMetadataLibrary.class);

        try (LoggerCapture log = LoggerCapture.attach(DataTableProviderFactory.class.getName()))
        {
            assertThrows(IOException.class, () -> factory.provide(PROBE_URI,
                    S3ProbeProviderSupplier.PROBE_INFO, metadata, Map.of()));

            int i = log.indexOfMessageContaining("Provider state clear failed");
            assertTrue(i >= 0, "the failed reset must be recorded: " + log.messages());
            assertEquals("Provider state clear failed: setMetadata(null) boom",
                    log.messages().get(i));
            assertInstanceOf(IllegalStateException.class, log.records().get(i).getThrown());
        }
    }
}
