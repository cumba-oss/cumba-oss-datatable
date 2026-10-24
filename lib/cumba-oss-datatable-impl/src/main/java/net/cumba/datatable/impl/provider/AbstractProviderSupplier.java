package net.cumba.datatable.impl.provider;

import java.util.List;

import lombok.NonNull;
import net.cumba.datatable.io.AbstractGenericSupplier;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.provider.IDataTableProvider;
import net.cumba.datatable.provider.IProviderSupplier;

/**
 * Base class for an {@link IProviderSupplier} that hands out {@link IDataTableProvider}s for a
 * fixed list of supported file types given at construction.
 */
public abstract class AbstractProviderSupplier extends AbstractGenericSupplier<IDataTableProvider>
        implements
        IProviderSupplier
{

    protected AbstractProviderSupplier(@NonNull List<FileInfo> aSupportedFiles)
    {
        super(aSupportedFiles);
    }

}
