package net.cumba.datatable.provider.csv;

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
 * SPI supplier that creates a {@link CsvTableProvider} for {@code .csv} URIs, matched by the given
 * {@link FileInfo} or, without one, by the file extension.
 */
public class CsvProviderSupplier extends AbstractProviderSupplier
{

    private static final String ID_FI_CSV = "211e8abb-734a-4be5-88b9-d37a94b10374";

    public static final FileInfo FI_CSV = FileInfo.createFor("csv", "Comma Separated Values",
            ID_FI_CSV);

    public static final List<FileInfo> FIS = List.of(FI_CSV);

    /**
     * Creates the supplier for {@link #FIS}; instantiated by the {@link java.util.ServiceLoader}
     * through its {@code META-INF/services} registration.
     */
    public CsvProviderSupplier()
    {
        super(FIS);
    }


    @Override
    public @Nullable IDataTableProvider getProvider(URI aUri, @Nullable FileInfo aFileInfo)
    {
        if (canProvideFor(aUri, aFileInfo))
        {
            return new CsvTableProvider();
        }
        return null;
    }


    /**
     * Loaded only with the {@code csv} entitlement (PLAN-license-feature-gating LF1): without it
     * the factory drops this supplier, as if its jar were not installed.
     */
    @Override
    public List<String> requiredEntitlements()
    {
        return List.of(EntitledFeature.CSV);
    }
}
