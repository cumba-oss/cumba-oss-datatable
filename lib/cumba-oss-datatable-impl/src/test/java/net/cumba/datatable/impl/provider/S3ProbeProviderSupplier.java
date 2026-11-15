package net.cumba.datatable.impl.provider;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.io.Property;
import net.cumba.datatable.library.ILibraryMember;
import net.cumba.datatable.metadata.IMetadataLibrary;
import net.cumba.datatable.provider.IDataTableProvider;
import net.cumba.datatable.provider.IProviderSupplier;

/**
 * Test-only {@link IProviderSupplier} used by {@code DataTableProviderFactoryStateClearTest}.
 *
 * <p>
 * Registered via {@code src/test/resources/META-INF/services/} so the singleton
 * {@link DataTableProviderFactory} picks it up alongside any production suppliers. The supplier
 * advertises a single FileInfo with extension {@code s3a9probe} — an extension no other module or
 * test uses — so existing edge-case tests that look for "no supplier matches" results on
 * {@code .unknown} URIs continue to behave unchanged.
 *
 * <p>
 * The supplier exposes the most recently returned provider (per-thread / atomic) so tests can
 * assert that the factory has cleared {@code metadata} / {@code loadingProgressListener} after a
 * failed probe — without needing reflection into the factory's internals.
 */
// The service loader instantiates this supplier reflectively, so the tests can only steer it
// through static control fields; reset() restores them before each test.
@SuppressWarnings("PMD.MutableStaticState")
public class S3ProbeProviderSupplier implements IProviderSupplier
{

    /** Unique FileInfo for the probe — never used by any production code path. */
    public static final FileInfo PROBE_INFO = FileInfo.builder().fileExtension("s3a9probe")
            .fileNamePattern("(?i).*\\.s3a9probe").description("Probe (test)")
            .uuid("d3c9b8e1-7f64-4a92-ba51-1f1a4e90a909").build();

    /** Holds the most recently constructed probe provider for inspection by tests. */
    static final AtomicReference<S3ProbeProvider> LAST_PROVIDER = new AtomicReference<>();

    /** Controls whether the next provider should throw on provide / provideMetaData. */
    static volatile boolean failNext = false;

    /** Controls what type of throwable to raise. */
    enum FailMode
    {
        IO_EXCEPTION, RUNTIME_EXCEPTION, ERROR, OUT_OF_MEMORY, NOT_FOUND
    }

    static volatile FailMode failMode = FailMode.IO_EXCEPTION;

    /** If non-null, used as the successful result of provide() / provideMetaData(). */
    static volatile IDataTable successDataTable;

    static volatile DataTableMeta successMeta;

    /**
     * If true, the provider's set-listener / set-metadata throw — used to test clearProviderState.
     */
    static volatile boolean throwOnSetters = false;

    /**
     * If non-null, returned by the provider's getProviderProperties overloads (both URI and
     * member). Null keeps the interface-default behaviour (empty list).
     */
    static volatile List<Property> providerProperties;

    /**
     * The property map the most recent provider received through one of its {@code Map}-carrying
     * {@code provide} / {@code provideMetaData} overloads; null while none was called.
     */
    static final AtomicReference<Map<Property, String>> LAST_PROPERTIES = new AtomicReference<>();

    /**
     * Reset the static control state to a quiescent default. Tests <b>must</b> call this in
     * {@code @BeforeEach} so they don't pollute subsequent tests.
     */
    static void reset()
    {
        failNext = false;
        failMode = FailMode.IO_EXCEPTION;
        successDataTable = null;
        successMeta = null;
        throwOnSetters = false;
        providerProperties = null;
        LAST_PROVIDER.set(null);
        LAST_PROPERTIES.set(null);
        S3ProbeFallbackSupplier.reset();
    }


    @Override
    public List<FileInfo> getSupportedFileInfos()
    {
        return List.of(PROBE_INFO);
    }


    @Override
    public IDataTableProvider getProvider(URI aUri, FileInfo aFileInfo)
    {
        S3ProbeProvider p = new S3ProbeProvider(failNext, failMode);
        LAST_PROVIDER.set(p);
        return p;
    }

    /**
     * Provider returned by the test supplier. Captures its set-listener / set-metadata calls and
     * optionally throws when asked to provide.
     */
    public static final class S3ProbeProvider implements IDataTableProvider
    {

        private final boolean failOnProvide;

        private final FailMode mode;

        private volatile IMetadataLibrary metadata;

        S3ProbeProvider(boolean aFailOnProvide, FailMode aMode)
        {
            this.failOnProvide = aFailOnProvide;
            this.mode = aMode;
        }


        public IMetadataLibrary metadata()
        {
            return metadata;
        }


        @Override
        public String getName()
        {
            return "probe";
        }


        @Override
        public List<Property> getProviderProperties(URI aUri, FileInfo aFileInfo)
        {
            List<Property> props = providerProperties;
            return props != null ? props : List.of();
        }


        @Override
        public List<Property> getProviderProperties(ILibraryMember aMember, FileInfo aFileInfo)
        {
            List<Property> props = providerProperties;
            return props != null ? props : List.of();
        }


        @Override
        public String getDescription()
        {
            return "probe";
        }


        @Override
        public List<FileInfo> getSupportedFileInfos()
        {
            return List.of(PROBE_INFO);
        }


        @Override
        public void setMetadata(IMetadataLibrary aMetadata)
        {
            if (throwOnSetters && aMetadata == null)
            {
                throw new IllegalStateException("setMetadata(null) boom");
            }
            this.metadata = aMetadata;
        }


        @Override
        public IDataTable provide(URI aUri, FileInfo aFileInfo) throws IOException
        {
            if (failOnProvide)
            {
                throwForMode("provide");
            }
            return successDataTable;
        }


        @Override
        public IDataTable provide(ILibraryMember aMember, FileInfo aFileInfo) throws IOException
        {
            if (failOnProvide)
            {
                throwForMode("provide(member)");
            }
            return successDataTable;
        }


        @Override
        public DataTableMeta provideMetaData(URI aUri, FileInfo aFileInfo) throws IOException
        {
            if (failOnProvide)
            {
                throwForMode("provideMetaData");
            }
            return successMeta;
        }


        @Override
        public IDataTable provide(URI aUri, FileInfo aFileInfo, Map<Property, String> aProperties)
            throws IOException
        {
            LAST_PROPERTIES.set(aProperties);
            return provide(aUri, aFileInfo);
        }


        @Override
        public IDataTable provide(ILibraryMember aMember, FileInfo aFileInfo,
                Map<Property, String> aProperties)
            throws IOException
        {
            LAST_PROPERTIES.set(aProperties);
            return provide(aMember, aFileInfo);
        }


        @Override
        public DataTableMeta provideMetaData(URI aUri, FileInfo aFileInfo,
                Map<Property, String> aProperties)
            throws IOException
        {
            LAST_PROPERTIES.set(aProperties);
            return provideMetaData(aUri, aFileInfo);
        }


        @Override
        public DataTableMeta provideMetaData(ILibraryMember aMember, FileInfo aFileInfo,
                Map<Property, String> aProperties)
            throws IOException
        {
            LAST_PROPERTIES.set(aProperties);
            return provideMetaData(aMember, aFileInfo);
        }


        private void throwForMode(String aSite) throws IOException
        {
            if (mode == FailMode.IO_EXCEPTION)
            {
                throw new IOException("probe forced failure at " + aSite);
            }
            if (mode == FailMode.NOT_FOUND)
            {
                // the shape of a data set that is not there (a merge partner that does not exist)
                throw new FileNotFoundException("probe forced failure at " + aSite);
            }
            if (mode == FailMode.ERROR)
            {
                // Neither an IOException nor a RuntimeException: the shape a NoClassDefFoundError
                // from a half-present provider takes, which the factory must survive per supplier.
                throw new NoClassDefFoundError("probe forced failure at " + aSite);
            }
            if (mode == FailMode.OUT_OF_MEMORY)
            {
                // A VirtualMachineError: the factory must let it propagate at once, unwrapped,
                // never record it and try the next supplier.
                throw new OutOfMemoryError("probe forced failure at " + aSite);
            }
            throw new IllegalStateException("probe forced failure at " + aSite);
        }
    }
}
