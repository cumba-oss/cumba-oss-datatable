package net.cumba.datatable.io;

import java.util.Collections;
import java.util.List;

/**
 * A base for {@link IGenericSupplier} implementations that holds the fixed list of supported
 * {@link FileInfo}s given at construction; subclasses implement only the provider creation.
 *
 * @param <T>
 *            the provider type that can be retrieved by this supplier.
 */
public abstract class AbstractGenericSupplier<T extends IGenericProvider<?>>
        implements
        IGenericSupplier<T>
{

    private final List<FileInfo> supportedFiles;

    protected AbstractGenericSupplier(List<FileInfo> aSupportedFiles)
    {
        supportedFiles = aSupportedFiles != null ? Collections.unmodifiableList(aSupportedFiles)
                : Collections.emptyList();
    }


    @Override
    public List<FileInfo> getSupportedFileInfos()
    {
        return supportedFiles;
    }

}
