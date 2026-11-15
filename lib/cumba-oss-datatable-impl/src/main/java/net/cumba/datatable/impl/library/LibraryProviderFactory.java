package net.cumba.datatable.impl.library;

import java.io.IOException;
import java.lang.System.Logger.Level;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.CustomLog;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.io.GenericProviderFactory;
import net.cumba.datatable.io.Property;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.library.ILibraryProvider;
import net.cumba.datatable.library.ILibrarySupplier;
import org.jspecify.annotations.Nullable;

/**
 * The shared factory that loads libraries through the {@link ILibrarySupplier}s registered as
 * services ({@code META-INF/services}); obtained via {@link #getInstance()}.
 */
@CustomLog
public final class LibraryProviderFactory
        extends GenericProviderFactory<ILibrarySupplier, ILibraryProvider, IDataTableLibrary>
{

    // Lazily-initialised double-checked-locking singleton; null until first getInstance().
    private static volatile @Nullable LibraryProviderFactory instance;

    public static LibraryProviderFactory getInstance()
    {
        LibraryProviderFactory res = instance;

        if (res == null)
        {
            synchronized (LibraryProviderFactory.class)
            {
                res = instance;
                if (res == null)
                {
                    res = instance = new LibraryProviderFactory();
                }
            }
        }
        return res;
    }


    private LibraryProviderFactory()
    {
        super(ILibrarySupplier.class);
    }


    /**
     * Resolve a {@link FileInfo} for the given file name from the registered library providers by
     * matching the file extension (case insensitive). With ambiguous extensions the first match in
     * supplier iteration order wins.
     *
     * @param aFileName
     *            the file name (may be {@code null}).
     * @return the matching FileInfo, or {@code null} when the extension is missing or not
     *         supported.
     */
    public @Nullable FileInfo resolveFormatFromFileName(@Nullable String aFileName)
    {
        return FileInfo.findByFileName(aFileName, getFileInfos());
    }


    /**
     * Retrieve the provider properties for the given URI and file info.
     *
     * @param aUri
     *            the URI to retrieve the properties for.
     * @param aFileInfo
     *            the optional FileInfo.
     * @return the list of provider properties. This might be empty but never null.
     */
    public List<Property> getProviderProperties(URI aUri, @Nullable FileInfo aFileInfo)
    {
        Optional<ILibraryProvider> provider = getFirstProviderFor(aUri, aFileInfo);
        return provider.map(p -> p.getProviderProperties(aUri, aFileInfo))
                .orElse(Collections.emptyList());
    }


    /**
     * Records a provider's failure at DEBUG (UT-A3-3 / UT-A3-4). An {@link IOException} is a
     * refusal stated in words (a library that does not exist, a metadata store that is not seeded):
     * its message only, without the stack - the first failure is rethrown, a later one travels as
     * its suppressed exception. Any other throwable is a defect and keeps its stack.
     *
     * @param aFailure
     *            the provider's failure.
     */
    private static void logProbeFailure(Throwable aFailure)
    {
        if (aFailure instanceof IOException)
        {
            LOGGER.log(Level.DEBUG, aFailure.getMessage());
        }
        else
        {
            LOGGER.log(Level.DEBUG, aFailure.getMessage(), aFailure);
        }
    }


    /**
     * Provide a library for the given URI and file info with the given properties.
     *
     * @param aUri
     *            the URI to be loaded.
     * @param aFileInfo
     *            the optional FileInfo.
     * @param aProperties
     *            the provider properties to be used.
     * @return the loaded library. This might be null.
     * @throws IOException
     *             in case no library can be provided.
     */
    public @Nullable IDataTableLibrary provide(URI aUri, @Nullable FileInfo aFileInfo,
            Map<Property, String> aProperties)
        throws IOException
    {
        Throwable t = null;

        for (ILibrarySupplier ps : getSuppliers())
        {
            if (ps.canProvideFor(aUri, aFileInfo))
            {
                ILibraryProvider provider = ps.getProvider(aUri, aFileInfo);
                if (provider != null)
                {
                    try
                    {
                        IDataTableLibrary res = provider.provide(aUri, aFileInfo, aProperties);
                        if (res != null)
                        {
                            return res;
                        }
                    }
                    catch (Throwable ex)
                    {
                        logProbeFailure(ex);
                        if (t == null)
                        {
                            t = ex;
                        }
                        else
                        {
                            t.addSuppressed(ex);
                        }
                    }
                }
            }
        }

        if (t == null)
        {
            return null;
        }
        if (t instanceof IOException ioexception)
        {
            throw ioexception;
        }
        if (t instanceof RuntimeException runtimeexception)
        {
            throw runtimeexception;
        }
        throw new IOException(t);
    }
}
