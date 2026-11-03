package net.cumba.cdisc.metadata.store.seed;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import net.cumba.cdisc.metadata.store.StoreProvenance;
import org.jspecify.annotations.Nullable;

/**
 * Inputs for one store seed run ({@link PickleStoreSeeder#seed(StoreSeedOptions)} /
 * {@link WebApiStoreSeeder#seed(StoreSeedOptions)}).
 *
 * @param target
 *            the store file to (re)build, e.g. {@code ~/.cumbaDataBrowser/metadata-cache.zip}. An
 *            existing store here is the re-seed baseline (plan §5.2): content the source already
 *            provided is carried forward instead of re-fetched, and the file is only ever replaced
 *            atomically as a whole.
 * @param refresh
 *            {@code true} ignores the existing store entirely — every entry is re-acquired from the
 *            source. This is the {@code --refresh} of plan §5.2; the default {@code false} skips
 *            re-fetching CT packages already present (they are immutable once published).
 * @param fetchedAt
 *            the acquisition timestamp recorded in the manifest's provenance line, as a
 *            caller-supplied display string. The seeders never read a clock themselves — that is
 *            what keeps a seed from identical input byte-identical (plan §5.1); the default is the
 *            empty string. Pass e.g. {@code Instant.now().toString()} when provenance should carry
 *            a date.
 * @param provenanceOverride
 *            when non-null, recorded in the manifest VERBATIM in place of the provenance the seeder
 *            would derive (its own source line merged with the existing store's). This is for
 *            callers that know the origin better than the seeder does — and it is what lets the
 *            byte-identity conformance test drive both seeders to a fully identical file,
 *            provenance included. The one line the seed appends regardless is the errata register's
 *            digest ({@code errata-register}, {@code sha256:<hex>}): it records how the products
 *            were corrected, which the next re-seed reads (PLAN-store-library-content-errata F3).
 * @param codetablesDir
 *            the folder of the user's CDISC codetable mapping files
 *            (PLAN-corej-engine-sdtm-increment-gaps G-350, ENG-D21), or {@code null}. When given,
 *            the store's codetables are rebuilt from it — the folder governs; an empty or
 *            unrecognised folder seeds zero editions. When {@code null}, the existing store's
 *            codetables are carried forward like its CT packages, unless {@link #refresh()} ignores
 *            the existing store (then the store holds no codetables).
 */
public record StoreSeedOptions(Path target, boolean refresh, String fetchedAt,
        @Nullable List<StoreProvenance> provenanceOverride, @Nullable Path codetablesDir)
{

    /**
     * Options without a codetables folder (the form before G-350; kept so callers that build the
     * options component by component compile unchanged).
     *
     * @param target
     *            the store file to (re)build
     * @param refresh
     *            whether to ignore the existing store
     * @param fetchedAt
     *            the provenance timestamp display string
     * @param provenanceOverride
     *            the manifest provenance to record verbatim, or {@code null} to derive
     */
    public StoreSeedOptions(Path target, boolean refresh, String fetchedAt,
            @Nullable List<StoreProvenance> provenanceOverride)
    {
        this(target, refresh, fetchedAt, provenanceOverride, null);
    }


    /** Validates the mandatory fields and defensively copies the override. */
    public StoreSeedOptions
    {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(fetchedAt, "fetchedAt");
        provenanceOverride = provenanceOverride == null ? null : List.copyOf(provenanceOverride);
    }


    /**
     * Options with the defaults: no refresh, empty {@link #fetchedAt()}, seeder-derived provenance.
     *
     * @param aTarget
     *            the store file to (re)build
     * @return the options
     */
    public static StoreSeedOptions of(Path aTarget)
    {
        return new StoreSeedOptions(aTarget, false, "", null, null);
    }


    /**
     * These options with the {@link #refresh()} component replaced.
     *
     * @param aRefresh
     *            whether to ignore the existing store
     * @return the derived options
     */
    public StoreSeedOptions withRefresh(boolean aRefresh)
    {
        return new StoreSeedOptions(target, aRefresh, fetchedAt, provenanceOverride, codetablesDir);
    }


    /**
     * These options with the {@link #fetchedAt()} component replaced.
     *
     * @param aFetchedAt
     *            the provenance timestamp display string
     * @return the derived options
     */
    public StoreSeedOptions withFetchedAt(String aFetchedAt)
    {
        return new StoreSeedOptions(target, refresh, aFetchedAt, provenanceOverride, codetablesDir);
    }


    /**
     * These options with the provenance override replaced.
     *
     * @param aProvenance
     *            the manifest provenance to record verbatim, or {@code null} to derive
     * @return the derived options
     */
    public StoreSeedOptions withProvenanceOverride(@Nullable List<StoreProvenance> aProvenance)
    {
        return new StoreSeedOptions(target, refresh, fetchedAt, aProvenance, codetablesDir);
    }


    /**
     * These options with the codetables folder replaced.
     *
     * @param aCodetablesDir
     *            the folder of CDISC codetable mapping files, or {@code null} for none
     * @return the derived options
     */
    public StoreSeedOptions withCodetablesDir(@Nullable Path aCodetablesDir)
    {
        return new StoreSeedOptions(target, refresh, fetchedAt, provenanceOverride, aCodetablesDir);
    }
}
