package net.cumba.datatable.provider.cdt;

// OSS-IDENTITY datatable-entitlement: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.net.URI;
import java.util.List;
import net.cumba.datatable.impl.provider.AbstractProviderSupplier;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.provider.IDataTableProvider;
import net.cumba.entitlement.EntitledFeature;
import org.jspecify.annotations.Nullable;

/**
 * SPI supplier that creates {@link CdtTableProvider} instances for {@code .cdt} URIs. Accepts URIs
 * with and without a fragment: a fragment selects a specific dataset within a multi-dataset file; a
 * bare URI returns the first dataset.
 */
public class CdtProviderSupplier extends AbstractProviderSupplier
{

    private static final String ID_FI_CDT = "a1d7c0f8-2e2b-4b6a-9e3a-1f3ef4e6b9c1";

    /**
     * The {@link FileInfo} descriptor for {@code .cdt} files.
     */
    public static final FileInfo FI_CDT = FileInfo.createFor("cdt", "Cumba Data Table", ID_FI_CDT);

    /**
     * Unmodifiable list containing the single supported file info.
     */
    public static final List<FileInfo> FIS = List.of(FI_CDT);

    /**
     * Creates the supplier for {@link #FIS}; instantiated by the {@link java.util.ServiceLoader}
     * through its {@code META-INF/services} registration.
     */
    public CdtProviderSupplier()
    {
        super(FIS);
    }


    @Override
    public @Nullable IDataTableProvider getProvider(URI aUri, @Nullable FileInfo aFileInfo)
    {
        if (canProvideFor(aUri, aFileInfo))
        {
            return new CdtTableProvider();
        }
        return null;
    }


    /**
     * Loaded only with the {@code cdt} entitlement (PLAN-license-feature-gating LF1): without it
     * the factory drops this supplier, as if its jar were not installed.
     */
    @Override
    public List<String> requiredEntitlements()
    {
        return List.of(EntitledFeature.CDT);
    }
}
