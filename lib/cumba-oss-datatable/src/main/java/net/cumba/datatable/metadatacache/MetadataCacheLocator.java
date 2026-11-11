package net.cumba.datatable.metadatacache;

// OSS-IDENTITY datatable-metadata-cache-locator: byte-identical in cumba-oss-datatable too.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.UnaryOperator;
import org.jspecify.annotations.Nullable;

/**
 * Where an application keeps its unified CDISC metadata store — the single zip that a seeding tool
 * populates and the coreJ engine reads.
 *
 * <p>
 * Deliberately JDK-only and in the contract module: every caller that must resolve this path has to
 * agree on it, and they may not reach one another.
 * </p>
 *
 * <p>
 * ⭐ The default tier is an <b>input</b>, the system property {@link #SP_METADATA_STORE_DEFAULT}
 * ({@code cdisc.metadata.store.default}), read by {@link #configuredDefaultStore()}: the
 * application that ships this library sets it to its own location; a library names no application
 * directory (PLAN-feature-profile-directory rule (A)). Unset, there is no default store. ⚠
 * Transitional (that plan's phases 1-4): the deprecated {@link #defaultStore()} still answers the
 * former home default while the input is unset; phase 5 removes it.
 * </p>
 *
 * <p>
 * ⚠⚠ The default tier is the app's OWN default — the LAST tier of the cascade. It does not consult
 * {@link #ENV_METADATA_STORE} or {@link #SP_METADATA_STORE}; callers check those first (see
 * {@link #configuredStore()}). Duplicating the check here would make "which one wins" unanswerable
 * — and moving this default without the cascade would silently orphan every store an operator
 * explicitly placed: the engine's own resolution reads the environment variable and system property
 * first, and anyone who set them is unaffected by this class entirely.
 * </p>
 *
 * <h2>Two deliberate divergences from {@code DictionaryStoreLocator}</h2>
 *
 * <ul>
 * <li><b>No install-directory fallback.</b> {@link #configuredDefaultStore()} takes no
 * install-directory argument and answers the default tier only. The store is <em>written</em> by
 * the seeder, and a location beside the application is exactly the unwritable {@code Program Files}
 * / signed {@code .app} place the per-user default exists to avoid.</li>
 * <li><b>Not owner-only.</b> {@link #createDirectories(Path)} is a plain
 * {@code Files.createDirectories}: the {@code rwx------} in the dictionary locator exists for
 * licensed third-party terminology, and public CDISC metadata carries no such constraint.</li>
 * </ul>
 *
 * <p>
 * ⚠ The retired per-request web-api cache surface ({@code ENV_API_CACHE} / {@code SP_API_CACHE} /
 * {@code defaultCache()} / {@code configuredCache()}, naming
 * {@code ~/.cumbaDataBrowser/library-cache}) was removed by the 8b-2 GUI migration: the unified
 * store replaced that cache, and nothing read the surface any more. The CDISC Library client's own
 * {@code CDISC_API_CACHE} / {@code cdisc.library.api.cache} channels still exist <em>on the
 * client</em> for live API browsing — this locator just no longer fronts them.
 * </p>
 */
public final class MetadataCacheLocator
{

    /**
     * The coreJ engine's environment variable naming the unified metadata store file, outranking
     * its system property.
     *
     * <p>
     * ⚠ Duplicated as a literal because this module deliberately does not depend on
     * {@code cumba-corej-core}. {@code MetadataCacheSeedServiceTest} in
     * {@code cumba-datatable-manager-local-core} — the nearest module that <em>can</em> see the
     * engine — asserts it still equals {@code StoreMetadataProviderFactory.STORE_ENV}.
     * </p>
     */
    public static final String ENV_METADATA_STORE = "CDISC_METADATA_STORE";

    /** The engine's own system property naming the store file. See {@link #ENV_METADATA_STORE}. */
    public static final String SP_METADATA_STORE = "cdisc.metadata.store";

    /**
     * The system property an application publishes when an administrator locked the metadata store
     * location (PLAN-feature-ui-platform UP2): the locked path — the administrator's value, else
     * the application's own default. {@link #effectiveStore()} reads it before
     * {@link #ENV_METADATA_STORE} and {@link #SP_METADATA_STORE}; {@link #configuredStore()} never
     * does.
     *
     * <p>
     * ⚠ Not an engine channel: only the application's own readers consult it, through
     * {@link #effectiveStore()}. The application sets it at start when the setting is locked and
     * clears it otherwise, so a user {@code -D} of this name does not survive that start step.
     * </p>
     */
    public static final String SP_METADATA_STORE_LOCKED = "cdisc.metadata.store.locked";

    /**
     * The system property naming the default tier of the store, the last tier of the cascade: the
     * library input of PLAN-feature-profile-directory rule (A). An application sets it to the store
     * it keeps when nothing outside says where it is; {@link #configuredDefaultStore()} reads it.
     *
     * <p>
     * ⚠ Not an engine channel, like {@link #SP_METADATA_STORE_LOCKED}: the engine knows only
     * {@link #ENV_METADATA_STORE} and {@link #SP_METADATA_STORE}, so an application that wants the
     * engine to read the default store still publishes it into {@link #SP_METADATA_STORE}.
     * </p>
     */
    public static final String SP_METADATA_STORE_DEFAULT = "cdisc.metadata.store.default";

    /**
     * The pinned tag of {@code cdisc-org/cdisc-rules-engine} whose {@code resources/cache} seeds
     * the cache — the maintenance dialog's default, editable there so a user can move ahead of a
     * release.
     *
     * <p>
     * ⚠ The same pin is recorded as {@code <dependency.cdisc-rules-engine-cache.tag>} in the root
     * {@code pom.xml}, beside the rules-corpus pin it must be checked against on every corpus bump.
     * {@code MetadataCacheLocatorTest} guards the two against drifting apart.
     * </p>
     */
    public static final String DEFAULT_CACHE_REF = "v0.17.1";

    /** JDK-only on purpose — this module carries no logging framework. */
    private static final System.Logger LOGGER = System
            .getLogger(MetadataCacheLocator.class.getName());

    /** The per-user application directory the cache lives under. */
    private static final String APP_DIR_NAME = ".cumbaDataBrowser";

    /** The unified metadata store's file name — one zip, versioned and replaced as a unit. */
    private static final String STORE_FILE_NAME = "metadata-cache.zip";

    private MetadataCacheLocator()
    {
    }


    /**
     * The default tier of the store: {@link #SP_METADATA_STORE_DEFAULT}, the store the application
     * keeps when nothing outside has said where it is.
     *
     * <p>
     * ⚠ This is the app's OWN default — the last tier of the cascade, nothing more. It does
     * <b>not</b> consult {@link #SP_METADATA_STORE} or {@link #ENV_METADATA_STORE}; callers check
     * those first (see {@link #configuredStore()}), and duplicating the check here would make
     * "which one wins" unanswerable.
     * </p>
     *
     * @return the configured default store, whether or not the file exists; empty when the property
     *         is unset, blank or not a usable path (logged) — then there is no default store.
     */
    public static Optional<Path> configuredDefaultStore()
    {
        return Optional.ofNullable(parseTier(System.getProperty(SP_METADATA_STORE_DEFAULT),
                SP_METADATA_STORE_DEFAULT));
    }


    /**
     * The default tier with the former home fallback: {@link #configuredDefaultStore()} when set,
     * else {@code ~/.cumbaDataBrowser/metadata-cache.zip}, whether or not it exists — the answer
     * before PLAN-feature-profile-directory.
     *
     * @return the default store, never {@code null}.
     * @deprecated a library names no application directory (PLAN-feature-profile-directory rule
     *             (A)): use {@link #configuredDefaultStore()}; the application sets
     *             {@link #SP_METADATA_STORE_DEFAULT}. Removed in that plan's phase 5.
     */
    @Deprecated
    public static Path defaultStore()
    {
        return configuredDefaultStore()
                .orElseGet(() -> userHome().resolve(APP_DIR_NAME).resolve(STORE_FILE_NAME));
    }


    /**
     * The store an operator configured from outside this application: the engine's own environment
     * variable first (it outranks the system property inside the engine), then its system property.
     *
     * <p>
     * Separate from {@link #configuredDefaultStore()} on purpose — the two answer different
     * questions, and a single method answering both is what makes "which one wins" unanswerable.
     * </p>
     *
     * @return the configured path, or {@code null} when neither is set to a non-blank, usable value
     *         — an unusable one is logged and treated as unset, never thrown, because this runs
     *         during startup before any frame exists.
     */
    public static @Nullable Path configuredStore()
    {
        return configuredStore(System::getenv);
    }


    /**
     * {@link #configuredStore()} with the environment lookup injected, because a JVM cannot set its
     * own environment and a test that pretends to cover that branch is worse than none.
     *
     * @param aEnv
     *            the environment-variable lookup.
     * @return the configured path, or {@code null}.
     */
    static @Nullable Path configuredStore(UnaryOperator<String> aEnv)
    {
        Path env = parseTier(aEnv.apply(ENV_METADATA_STORE), ENV_METADATA_STORE);
        if (env != null)
        {
            return env;
        }
        return parseTier(System.getProperty(SP_METADATA_STORE), SP_METADATA_STORE);
    }


    /**
     * The store an administrator locked: {@link #SP_METADATA_STORE_LOCKED}, parsed like a tier —
     * except that an unusable value <b>fails closed</b>.
     *
     * <p>
     * ⛔ An unusable locked value (a Windows path pasted with its quotes, a NUL) is refused, never
     * read as "not locked": falling through would let the user's own environment variable or
     * {@code -D} stand in for the location the administrator locked (PLAN-feature-ui-platform
     * UP2-D3; the licence lock's precedent, {@code LicenseLoader}: an unparseable locked path is
     * refused, never treated as unset). A blank value is no lock — the application clears the
     * property when the setting is not locked.
     * </p>
     *
     * @return the locked path, or {@code null} when the location is not locked (the property is
     *         unset or blank).
     * @throws IllegalStateException
     *             when the property is set to a value that is not a usable path; the message names
     *             the property and the value.
     */
    public static @Nullable Path lockedStore()
    {
        String value = System.getProperty(SP_METADATA_STORE_LOCKED);
        if (value == null || value.isBlank())
        {
            return null;
        }
        try
        {
            // No trim, as for every tier: the locked value is used as given.
            return Path.of(value);
        }
        catch (InvalidPathException ex)
        {
            throw new IllegalStateException(
                    "The metadata store location locked by the administrator ("
                            + SP_METADATA_STORE_LOCKED + " = \"" + value
                            + "\") is not a usable path: " + ex.getMessage()
                            + " -- refusing to fall back to another location; correct"
                            + " or remove the lock.",
                    ex);
        }
    }


    /**
     * The store the application's own readers resolve: the {@linkplain #lockedStore() locked}
     * store, else {@link #configuredStore()}.
     *
     * <p>
     * ⚠⚠ Kept apart from {@link #configuredStore()} on purpose (PLAN-feature-ui-platform UP2-D5):
     * that method is the engine's ambient chain, and the coreJ clients call it — an application
     * lock must not change what they resolve. Only the application-side readers switch to this one.
     * </p>
     *
     * @return the effective configured path, or {@code null} when nothing is locked or configured.
     * @throws IllegalStateException
     *             when the location is locked to an unusable value ({@link #lockedStore()}): a
     *             broken lock never falls back to the user's tiers.
     */
    public static @Nullable Path effectiveStore()
    {
        return effectiveStore(System::getenv);
    }


    /**
     * {@link #effectiveStore()} with the environment lookup injected (see
     * {@link #configuredStore(UnaryOperator)}).
     *
     * @param aEnv
     *            the environment-variable lookup.
     * @return the effective configured path, or {@code null}.
     * @throws IllegalStateException
     *             when the location is locked to an unusable value.
     */
    static @Nullable Path effectiveStore(UnaryOperator<String> aEnv)
    {
        Path locked = lockedStore();
        return locked != null ? locked : configuredStore(aEnv);
    }


    /**
     * The user's home directory, falling back to the working directory when {@code user.home} is
     * absent <b>or unparseable</b>. Mirrors {@code DictionaryStoreLocator.userHome()}, whose
     * javadoc records which processes this actually protects — the headless backend and CLI, where
     * {@code AppConfig} never initialises, plus {@code -Duser.home}; <b>not</b> the desktop, where
     * {@code AppConfig.initialize()} dies on the same value first.
     *
     * @return the home directory, never {@code null}.
     */
    private static Path userHome()
    {
        String home = System.getProperty("user.home", ".");
        try
        {
            return Path.of(home);
        }
        catch (InvalidPathException ex)
        {
            LOGGER.log(System.Logger.Level.WARNING, "Ignoring unusable user.home \"" + home + "\": "
                    + ex.getMessage() + " Falling back to the working directory.");
            return Path.of(".");
        }
    }


    /**
     * One cascade tier's value as a path, or {@code null} when it is unset, blank, or not a usable
     * path — logged, never thrown: this runs during startup before any frame exists, and inside
     * {@code CoreCheckProperties.buildFor}, which also answers JSON-RPC on a server.
     */
    private static @Nullable Path parseTier(@Nullable String aValue, String aTierName)
    {
        if (aValue == null || aValue.isBlank())
        {
            return null;
        }
        try
        {
            // No trim, deliberately: CdiscLibraryClient uses the raw value, and this locator
            // must resolve the same location the client reads.
            return Path.of(aValue);
        }
        catch (InvalidPathException ex)
        {
            LOGGER.log(System.Logger.Level.WARNING, "Ignoring unusable metadata-cache location \""
                    + aValue + "\" from " + aTierName + ": " + ex.getMessage());
            return null;
        }
    }


    /**
     * Creates the cache directory, with default permissions.
     *
     * <p>
     * ⚠ Deliberately <b>not</b> owner-only — see the class comment. An existing directory is left
     * exactly as it is.
     * </p>
     *
     * @param aCache
     *            the cache directory.
     * @throws IOException
     *             when the directory does not exist and cannot be created — a regular file already
     *             sitting at the path included. The caller must then leave the configuration
     *             unchanged rather than pointing the client at a path that is not a directory.
     */
    public static void createDirectories(Path aCache) throws IOException
    {
        Files.createDirectories(aCache);
    }
}
