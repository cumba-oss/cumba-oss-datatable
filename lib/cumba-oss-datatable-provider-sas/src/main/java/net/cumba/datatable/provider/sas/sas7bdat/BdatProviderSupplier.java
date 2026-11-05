package net.cumba.datatable.provider.sas.sas7bdat;

// OSS-IDENTITY datatable-entitlement: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.net.URI;
import java.util.List;
import net.cumba.datatable.impl.provider.AbstractProviderSupplier;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.provider.IDataTableProvider;
import net.cumba.datatable.provider.IProviderSupplier;
import net.cumba.entitlement.EntitledFeature;
import org.jspecify.annotations.Nullable;

/**
 * A {@link IProviderSupplier} for SAS sas7bdat (BDAT) files using the sas-utils library, registered
 * with the {@code ServiceLoader} in
 * {@code META-INF/services/net.cumba.datatable.provider.IProviderSupplier} (the class comment used
 * to say it was disabled there — DL24). Creates {@link BdatTableProvider} instances for matching
 * URIs.
 */
public class BdatProviderSupplier extends AbstractProviderSupplier
{

    private static final String ID_FI_BDAT = "98d09254-476c-4971-8b8a-8fc382d5a3db";

    /**
     * The {@link FileInfo} descriptor for .sas7bdat files.
     */
    public static final FileInfo FI_BDAT = FileInfo.createFor("sas7bdat", "SAS DataSet v7",
            ID_FI_BDAT);

    /**
     * An unmodifiable list containing the single supported file info.
     */
    public static final List<FileInfo> FIS = List.of(FI_BDAT);

    /**
     * Creates the supplier for {@link #FIS}; instantiated by the {@link java.util.ServiceLoader}
     * through its {@code META-INF/services} registration.
     */
    public BdatProviderSupplier()
    {
        super(FIS);
    }


    /**
     * {@inheritDoc}
     */
    @Override
    public @Nullable IDataTableProvider getProvider(URI aUri, @Nullable FileInfo aFileInfo)
    {
        if (!canProvideFor(aUri, aFileInfo))
        {
            return null;
        }

        return new BdatTableProvider();
    }


    /**
     * Loaded only with the {@code sas7bdat} entitlement (PLAN-license-feature-gating LF1): without
     * it the factory drops this supplier, as if its jar were not installed.
     */
    @Override
    public List<String> requiredEntitlements()
    {
        return List.of(EntitledFeature.SAS7BDAT);
    }
}
