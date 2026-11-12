package net.cumba.cdisc.metadata.store;

import java.nio.file.Files;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/**
 * Where the unified metadata store file is configured for an <b>engine run</b> — the engine run's
 * store-location rule plus the names both rules share ({@link #STORE_ENV},
 * {@link #STORE_PROPERTY}). There are two location rules, different on purpose
 * (PLAN-metadata-store-split MS-Q9 (8)): this one (explicit → environment → system property,
 * {@code null} unless the file exists) serves the engine run, while the managers and the clients
 * resolve through {@code cumba-datatable}'s {@code MetadataCacheLocator} cascade (an administrator
 * lock first, an explicit path returned even when missing, then the app default).
 */
public final class MetadataStoreLocation
{

    /** Environment variable naming the store file; see {@link #resolveConfiguredFile(String)}. */
    public static final String STORE_ENV = "CDISC_METADATA_STORE";

    /** System property naming the store file. */
    public static final String STORE_PROPERTY = "cdisc.metadata.store";

    private MetadataStoreLocation()
    {
    }


    /**
     * Resolves the configured store file with explicit-first precedence: a non-blank
     * {@code aExplicit} wins, otherwise the {@link #STORE_ENV} environment variable, then the
     * {@link #STORE_PROPERTY} system property. Returns {@code null} when nothing resolves to an
     * existing regular file.
     *
     * <p>
     * ⭐ {@code aExplicit} is the tier a surface's own store field/flag belongs on: a store the user
     * <em>named</em> must outrank an ambient {@code CDISC_METADATA_STORE}. Publishing the user's
     * choice into {@link #STORE_PROPERTY} instead ranks it BELOW the environment — the F2
     * precedence inversion. The env-over-property order of the two ambient tiers is deliberate and
     * must stay: operators set the environment variable on purpose, and the system property doubles
     * as the app-default publication channel (the application's default tier,
     * {@code cdisc.metadata.store.default}, via the datatable repository's
     * {@code MetadataCacheLocator} cascade — that cascade lives downstream, so this rule has no
     * app-default tier of its own).
     * </p>
     *
     * @param aExplicit
     *            an explicit file (a CLI flag value, a run's own store parameter); may be
     *            {@code null}/blank
     * @return the resolved file, or {@code null} when none is configured or it is not a file
     */
    public static @Nullable Path resolveConfiguredFile(@Nullable String aExplicit)
    {
        String configured = (aExplicit != null && !aExplicit.isBlank()) ? aExplicit
                : System.getenv(STORE_ENV);
        if (configured == null || configured.isBlank())
        {
            configured = System.getProperty(STORE_PROPERTY);
        }
        if (configured == null || configured.isBlank())
        {
            return null;
        }
        Path file = Path.of(configured);
        return Files.isRegularFile(file) ? file : null;
    }
}
