package net.cumba.datatable.provider.xlsx.library;

// OSS-IDENTITY datatable-entitlement: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.net.URI;
import java.util.List;
import net.cumba.datatable.help.CDT;
import net.cumba.datatable.impl.library.AbstractLibrarySupplier;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.library.ILibraryProvider;
import net.cumba.datatable.provider.xlsx.ExcelProviderSupplier;
import net.cumba.entitlement.EntitledFeature;
import org.jspecify.annotations.Nullable;

/**
 * SPI supplier that creates an {@link ExcelLibraryProvider} for {@code .xlsx} workbooks. Without a
 * {@link FileInfo}, a URI carrying a fragment is rejected: it names a single sheet, which the table
 * provider handles.
 */
public class ExcelLibrarySupplier extends AbstractLibrarySupplier
{

    // Only OOXML is offered; legacy .xls was removed here and in ExcelProviderSupplier because
    // excel-streaming-reader cannot read it at all. See ExcelProviderSupplier's javadoc.
    public static final List<FileInfo> FIS = List.of(ExcelProviderSupplier.FI_XLSX);

    /**
     * Creates the supplier for {@link #FIS}; instantiated by the {@link java.util.ServiceLoader}
     * through its {@code META-INF/services} registration.
     */
    public ExcelLibrarySupplier()
    {
        super(FIS);
    }


    @Override
    public boolean canProvideFor(URI aUri, @Nullable FileInfo aFileInfo)
    {
        if (aFileInfo != null)
        {
            return FIS.contains(aFileInfo);
        }

        return CDT.isBlankOrNull(aUri.getFragment()) && super.canProvideFor(aUri, null);
    }


    @Override
    public @Nullable ILibraryProvider getProvider(URI aUri, @Nullable FileInfo aFileInfo)
    {
        if (canProvideFor(aUri, aFileInfo))
        {
            return new ExcelLibraryProvider();
        }
        return null;
    }


    /**
     * Loaded only with the {@code xlsx} entitlement (PLAN-license-feature-gating LF1): without it
     * the factory drops this supplier, as if its jar were not installed.
     */
    @Override
    public List<String> requiredEntitlements()
    {
        return List.of(EntitledFeature.XLSX);
    }
}
