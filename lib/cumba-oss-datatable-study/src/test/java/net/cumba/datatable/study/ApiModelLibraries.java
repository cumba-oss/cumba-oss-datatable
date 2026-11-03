package net.cumba.datatable.study;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.cumba.cdisc.library.api.model.adam.AdamProduct;
import net.cumba.cdisc.library.api.model.sdtm.SdtmProduct;
import net.cumba.cdisc.metadata.store.ApiModelProjection;
import net.cumba.cdisc.metadata.store.CtPackageRef;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import org.jspecify.annotations.Nullable;

/**
 * Test-only construction glue for api-model-typed fixtures (cache 8g): the deleted api-model
 * factories of {@link CdiscLibraryMetadataLibrary}, verbatim — each projects the api-model fixture
 * one-way through {@link ApiModelProjection} (the store's test fixture) and calls the surviving
 * stored-typed factory, so the tests keep exercising exactly the code the engine runs. Moved with
 * the library from the engine's test glue of the same name, which forwards to this one
 * (PLAN-metadata-store-split MS-Q9 (7)); published in this module's test-jar.
 *
 * <p>
 * ⚠ Do not use from production code, and do not add behaviour: anything beyond
 * project-then-delegate belongs in the stored-typed factories themselves.
 * </p>
 */
public final class ApiModelLibraries
{

    private ApiModelLibraries()
    {
    }


    /**
     * The deleted {@code CdiscLibraryMetadataLibrary.fromSdtm(name, version, product, ct)}:
     * {@code PUBLISHED_CT_PACKAGES} is just the single requested package's id.
     */
    public static CdiscLibraryMetadataLibrary fromSdtm(String aStandardName,
            String aStandardVersion, SdtmProduct aProduct, CtPackageRef aCtPackage)
    {
        Objects.requireNonNull(aCtPackage, "ctPackage");
        List<String> single = new ArrayList<>();
        if (aCtPackage.id() != null)
        {
            single.add(aCtPackage.id());
        }
        return fromSdtm(aStandardName, aStandardVersion, aProduct, List.of(aCtPackage), single);
    }


    /** The deleted five-arg {@code fromSdtm} with an explicit published-CT-packages list. */
    public static CdiscLibraryMetadataLibrary fromSdtm(String aStandardName,
            String aStandardVersion, SdtmProduct aProduct, CtPackageRef aCtPackage,
            List<String> aPublishedCtPackages)
    {
        Objects.requireNonNull(aCtPackage, "ctPackage");
        return fromSdtm(aStandardName, aStandardVersion, aProduct, List.of(aCtPackage),
                aPublishedCtPackages);
    }


    /** The deleted multi-package {@code fromSdtm}. */
    public static CdiscLibraryMetadataLibrary fromSdtm(String aStandardName,
            String aStandardVersion, SdtmProduct aProduct, List<CtPackageRef> aCtPackages,
            List<String> aPublishedCtPackages)
    {
        Objects.requireNonNull(aProduct, "product");
        Objects.requireNonNull(aCtPackages, "ctPackages");
        return CdiscLibraryMetadataLibrary.fromStoredSdtm(aStandardName, aStandardVersion,
                ApiModelProjection.product(aProduct), projectRefs(aCtPackages),
                aPublishedCtPackages);
    }


    /** The deleted {@code fromAdam(name, version, product, adamCt, sdtmCt)}. */
    public static CdiscLibraryMetadataLibrary fromAdam(String aStandardName,
            String aStandardVersion, AdamProduct aProduct, CtPackageRef aAdamCtPackage,
            @Nullable CtPackageRef aSdtmCtPackage)
    {
        Objects.requireNonNull(aAdamCtPackage, "adamCtPackage");
        return fromAdam(aStandardName, aStandardVersion, aProduct, List.of(aAdamCtPackage),
                aSdtmCtPackage == null ? List.of() : List.of(aSdtmCtPackage));
    }


    /**
     * The deleted multi-package {@code fromAdam}: {@code PUBLISHED_CT_PACKAGES} keeps the legacy
     * requested-ids derivation (the store-backed production path passes the store's whole
     * enumeration instead — plan §1.1-1).
     */
    public static CdiscLibraryMetadataLibrary fromAdam(String aStandardName,
            String aStandardVersion, AdamProduct aProduct, List<CtPackageRef> aAdamCtPackages,
            List<CtPackageRef> aSdtmCtPackages)
    {
        Objects.requireNonNull(aProduct, "product");
        Objects.requireNonNull(aAdamCtPackages, "adamCtPackages");
        Objects.requireNonNull(aSdtmCtPackages, "sdtmCtPackages");
        List<String> requestedIds = new ArrayList<>();
        for (CtPackageRef ref : aAdamCtPackages)
        {
            if (ref.id() != null)
            {
                requestedIds.add(ref.id());
            }
        }
        for (CtPackageRef ref : aSdtmCtPackages)
        {
            if (ref.id() != null)
            {
                requestedIds.add(ref.id());
            }
        }
        return CdiscLibraryMetadataLibrary.fromStoredAdam(aStandardName, aStandardVersion,
                ApiModelProjection.product(aProduct), projectRefs(aAdamCtPackages),
                projectRefs(aSdtmCtPackages), requestedIds);
    }


    /** The deleted {@code projectRefs} helper, verbatim. */
    private static List<StoredCtPackage> projectRefs(List<CtPackageRef> aRefs)
    {
        List<StoredCtPackage> out = new ArrayList<>(aRefs.size());
        for (CtPackageRef ref : aRefs)
        {
            out.add(ApiModelProjection.ctPackage(ref.id(), ref.pkg()));
        }
        return out;
    }
}
