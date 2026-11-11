package net.cumba.datatable.metadatacache;

// OSS-IDENTITY datatable-metadata-cache-locator: byte-identical in cumba-oss-datatable too.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link MetadataCacheLocator}: the user-directory default, the external-configuration cascade,
 * plain directory creation, and the pin's agreement with the root pom.
 */
class MetadataCacheLocatorTest
{

    /**
     * The root pom property the pin must match — see
     * {@link MetadataCacheLocator#DEFAULT_CACHE_REF}'s javadoc.
     */
    private static final Pattern POM_CACHE_TAG = Pattern
            .compile("<dependency\\.cdisc-rules-engine-cache\\.tag>([^<]+)"
                    + "</dependency\\.cdisc-rules-engine-cache\\.tag>");

    /** Environment lookup that reports nothing set — a JVM cannot change its own environment. */
    // The parameter gives this the shape of the env-lookup function the locator takes.
    @SuppressWarnings("PMD.UnusedFormalParameter")
    private static @Nullable String noEnv(String aName)
    {
        return null;
    }


    @Test
    void defaultStore_isTheStoreZipUnderTheUserHomeApplicationDirectory()
    {
        Path store = MetadataCacheLocator.defaultStore();
        assertEquals("metadata-cache.zip", store.getFileName().toString());
        Path parent = store.getParent();
        assertNotNull(parent);
        assertEquals(".cumbaDataBrowser", parent.getFileName().toString());
        assertEquals(Path.of(System.getProperty("user.home", ".")), parent.getParent());
    }


    @Test
    void defaultStore_doesNotConsultTheSystemProperty()
    {
        // The app's own default is the LAST tier, nothing more.
        String saved = System.getProperty(MetadataCacheLocator.SP_METADATA_STORE);
        try
        {
            System.setProperty(MetadataCacheLocator.SP_METADATA_STORE, "/nowhere/at/all.zip");
            Path store = MetadataCacheLocator.defaultStore();
            assertEquals("metadata-cache.zip", store.getFileName().toString());
        }
        finally
        {
            restoreStore(saved);
        }
    }


    @Test
    void configuredStore_environmentVariableOutranksTheSystemProperty(@TempDir Path aTmp)
    {
        String saved = System.getProperty(MetadataCacheLocator.SP_METADATA_STORE);
        try
        {
            System.setProperty(MetadataCacheLocator.SP_METADATA_STORE,
                    aTmp.resolve("sysprop.zip").toString());
            UnaryOperator<String> env = name -> MetadataCacheLocator.ENV_METADATA_STORE.equals(name)
                    ? aTmp.resolve("env.zip").toString()
                    : null;
            assertEquals(aTmp.resolve("env.zip"), MetadataCacheLocator.configuredStore(env));
        }
        finally
        {
            restoreStore(saved);
        }
    }


    @Test
    void configuredStore_nothingSet_isNull()
    {
        String saved = System.getProperty(MetadataCacheLocator.SP_METADATA_STORE);
        try
        {
            System.clearProperty(MetadataCacheLocator.SP_METADATA_STORE);
            assertNull(MetadataCacheLocator.configuredStore(MetadataCacheLocatorTest::noEnv));
        }
        finally
        {
            restoreStore(saved);
        }
    }


    @Test
    void configuredStore_blankSystemProperty_isNull()
    {
        String saved = System.getProperty(MetadataCacheLocator.SP_METADATA_STORE);
        try
        {
            System.setProperty(MetadataCacheLocator.SP_METADATA_STORE, "   ");
            assertNull(MetadataCacheLocator.configuredStore(MetadataCacheLocatorTest::noEnv));
        }
        finally
        {
            restoreStore(saved);
        }
    }


    @Test
    void configuredStore_blankEnvironmentVariableFallsThroughToTheSystemProperty(@TempDir Path aTmp)
    {
        String saved = System.getProperty(MetadataCacheLocator.SP_METADATA_STORE);
        try
        {
            System.setProperty(MetadataCacheLocator.SP_METADATA_STORE,
                    aTmp.resolve("sysprop.zip").toString());
            assertEquals(aTmp.resolve("sysprop.zip"),
                    MetadataCacheLocator.configuredStore(_ -> "  "));
        }
        finally
        {
            restoreStore(saved);
        }
    }


    @Test
    void configuredStore_noArgOverload_readsTheRealEnvironmentAndTheSystemProperty(
            @TempDir Path aTmp)
    {
        String saved = System.getProperty(MetadataCacheLocator.SP_METADATA_STORE);
        try
        {
            System.setProperty(MetadataCacheLocator.SP_METADATA_STORE, aTmp.toString());
            // ⚠ The environment variable outranks the property, so the assertion is only
            // meaningful when it is unset — and this JVM cannot unset it. Assert whichever of the
            // two actually wins rather than skipping, so the no-arg overload is genuinely covered.
            String env = System.getenv(MetadataCacheLocator.ENV_METADATA_STORE);
            Path expected = env != null && !env.isBlank() ? Path.of(env) : aTmp;
            assertEquals(expected, MetadataCacheLocator.configuredStore());
        }
        finally
        {
            restoreStore(saved);
        }
    }


    /**
     * ⚠ Review finding 3: {@code configuredStore} runs during startup before any frame exists and
     * inside {@code CoreCheckProperties.buildFor} (which also answers JSON-RPC on a server), so an
     * unusable configured value must be logged and treated as unset — never thrown.
     */
    @Test
    void configuredStore_unusableSystemPropertyIsIgnoredNotThrown()
    {
        String saved = System.getProperty(MetadataCacheLocator.SP_METADATA_STORE);
        try
        {
            System.setProperty(MetadataCacheLocator.SP_METADATA_STORE, "bad\0path");
            assertNull(MetadataCacheLocator.configuredStore(MetadataCacheLocatorTest::noEnv));
        }
        finally
        {
            restoreStore(saved);
        }
    }


    @Test
    void configuredStore_unusableEnvironmentValueFallsThroughToTheSystemProperty(@TempDir Path aTmp)
    {
        String saved = System.getProperty(MetadataCacheLocator.SP_METADATA_STORE);
        try
        {
            System.setProperty(MetadataCacheLocator.SP_METADATA_STORE, aTmp.toString());
            assertEquals(aTmp, MetadataCacheLocator.configuredStore(_ -> "bad\0path"));
        }
        finally
        {
            restoreStore(saved);
        }
    }


    /**
     * ⚠ The sibling of {@code DictionaryStoreLocatorTest.userStore_unusableUserHome…}:
     * {@code user.home} is operator-settable through the data browser's {@code databrowser.conf},
     * which its launcher applies before {@code ViewerMain.main} reaches the startup call that lands
     * here, so an unparseable value must degrade rather than throw.
     */
    @Test
    void defaultStore_unusableUserHomeFallsBackToTheWorkingDirectory()
    {
        String saved = System.getProperty("user.home");
        try
        {
            System.setProperty("user.home", "bad\0home");
            assertEquals(Path.of(".").resolve(".cumbaDataBrowser").resolve("metadata-cache.zip"),
                    MetadataCacheLocator.defaultStore());
        }
        finally
        {
            if (saved == null)
            {
                System.clearProperty("user.home");
            }
            else
            {
                System.setProperty("user.home", saved);
            }
        }
    }


    @Test
    void createDirectories_createsNestedDirectories(@TempDir Path aTmp) throws IOException
    {
        Path cache = aTmp.resolve("nested").resolve("library-cache");
        MetadataCacheLocator.createDirectories(cache);
        assertTrue(Files.isDirectory(cache));
    }


    @Test
    void createDirectories_existingDirectoryIsLeftExactlyAsItIs(@TempDir Path aTmp)
        throws IOException
    {
        Path cache = aTmp.resolve("library-cache");
        Files.createDirectory(cache);
        Files.writeString(cache.resolve("keep.txt"), "untouched");
        MetadataCacheLocator.createDirectories(cache);
        assertTrue(Files.isRegularFile(cache.resolve("keep.txt")));
    }


    @Test
    void createDirectories_pathOccupiedByARegularFile_throws(@TempDir Path aTmp) throws IOException
    {
        Path cache = aTmp.resolve("library-cache");
        Files.writeString(cache, "a file, not a cache");
        assertThrows(IOException.class, () -> MetadataCacheLocator.createDirectories(cache));
        assertFalse(Files.isDirectory(cache));
    }


    /**
     * ⚠ The pin exists in two places on purpose — a build-time record beside the rules-corpus pin
     * in the root pom, and the runtime literal the dialog defaults to — and this is the guard that
     * keeps them from drifting apart (plans/done/PLAN-core-check-followups.md §3.5).
     *
     * <p>
     * Read straight from the pom file rather than a filtered test resource, because this module's
     * test resources are not filtered and enabling filtering for one guard would be a heavier
     * change than the guard itself.
     * </p>
     *
     * <p>
     * ⚠ The repo root is taken from the {@code repoRoot} system property ({@code repo.root.dir},
     * each pom's own {@code project.basedir}-relative anchor), which surefire exports in this tree
     * <em>and</em> in the split repositories — <b>not</b> from a CWD-relative path. Surefire's
     * {@code workingDirectory} is not the module directory everywhere: the split roots redirect it
     * to {@code target/test-cwd}, where {@code ../../pom.xml} silently resolves to the module pom
     * instead of the repo root and the guard then checks the wrong file. Outside surefire (a bare
     * IDE run) the property is unset and the guard is skipped, not failed.
     * </p>
     */
    @Test
    void defaultCacheRef_matchesTheRootPomPin() throws IOException
    {
        String repoRoot = System.getProperty("repoRoot");
        assumeTrue(repoRoot != null && !repoRoot.isBlank(),
                "repoRoot system property not set — not a surefire run, guard not applicable");
        Path rootPom = Path.of(repoRoot, "pom.xml");
        assertTrue(Files.isRegularFile(rootPom),
                "the repo root pom must exist at " + rootPom.toAbsolutePath());
        Matcher matcher = POM_CACHE_TAG.matcher(Files.readString(rootPom));
        assertTrue(matcher.find(), "the repo root pom (" + rootPom.toAbsolutePath()
                + ") must record the cache pin beside <dependency.corej-rules.tag>");
        assertEquals(MetadataCacheLocator.DEFAULT_CACHE_REF, matcher.group(1),
                "bump MetadataCacheLocator.DEFAULT_CACHE_REF and the root pom's "
                        + "<dependency.cdisc-rules-engine-cache.tag> together");
    }

    // ------------------------------------------------------------------ administrator lock (UP2)


    /**
     * Runs the body with the given system properties set (a {@code null} value clears one) and puts
     * every previous value back afterwards.
     */
    private static void withProperties(java.util.Map<String, @Nullable String> aValues,
            Runnable aBody)
    {
        java.util.Map<String, @Nullable String> saved = new java.util.HashMap<>();
        for (String key : aValues.keySet())
        {
            saved.put(key, System.getProperty(key));
        }
        try
        {
            aValues.forEach((key, value) ->
            {
                if (value == null)
                {
                    System.clearProperty(key);
                }
                else
                {
                    System.setProperty(key, value);
                }
            });
            aBody.run();
        }
        finally
        {
            saved.forEach((key, value) ->
            {
                if (value == null)
                {
                    System.clearProperty(key);
                }
                else
                {
                    System.setProperty(key, value);
                }
            });
        }
    }


    /**
     * ⭐ UP2: the locked property beats a set environment variable and the engine's system property
     * in {@code effectiveStore}.
     */
    @Test
    void effectiveStore_theLockedPropertyBeatsTheEnvironmentAndTheSystemProperty(@TempDir Path aTmp)
    {
        java.util.Map<String, @Nullable String> props = new java.util.HashMap<>();
        props.put(MetadataCacheLocator.SP_METADATA_STORE_LOCKED,
                aTmp.resolve("locked.zip").toString());
        props.put(MetadataCacheLocator.SP_METADATA_STORE, aTmp.resolve("sysprop.zip").toString());
        withProperties(props, () ->
        {
            UnaryOperator<String> env = name -> MetadataCacheLocator.ENV_METADATA_STORE.equals(name)
                    ? aTmp.resolve("env.zip").toString()
                    : null;
            assertEquals(aTmp.resolve("locked.zip"), MetadataCacheLocator.effectiveStore(env));
            assertEquals(aTmp.resolve("locked.zip"), MetadataCacheLocator.lockedStore());
        });
    }


    /** Without the locked property {@code effectiveStore} is exactly {@code configuredStore}. */
    @Test
    void effectiveStore_notLocked_equalsConfiguredStore(@TempDir Path aTmp)
    {
        java.util.Map<String, @Nullable String> props = new java.util.HashMap<>();
        props.put(MetadataCacheLocator.SP_METADATA_STORE_LOCKED, null);
        props.put(MetadataCacheLocator.SP_METADATA_STORE, aTmp.resolve("sysprop.zip").toString());
        withProperties(props, () ->
        {
            UnaryOperator<String> env = name -> MetadataCacheLocator.ENV_METADATA_STORE.equals(name)
                    ? aTmp.resolve("env.zip").toString()
                    : null;
            assertNull(MetadataCacheLocator.lockedStore());
            assertEquals(MetadataCacheLocator.configuredStore(env),
                    MetadataCacheLocator.effectiveStore(env));
            assertEquals(aTmp.resolve("env.zip"), MetadataCacheLocator.effectiveStore(env));
            assertEquals(aTmp.resolve("sysprop.zip"),
                    MetadataCacheLocator.effectiveStore(MetadataCacheLocatorTest::noEnv));
            assertEquals(MetadataCacheLocator.configuredStore(),
                    MetadataCacheLocator.effectiveStore());
        });
    }


    /** A blank locked property is not a lock. */
    @Test
    void lockedStore_blank_isNotALock(@TempDir Path aTmp)
    {
        java.util.Map<String, @Nullable String> props = new java.util.HashMap<>();
        props.put(MetadataCacheLocator.SP_METADATA_STORE_LOCKED, "  ");
        props.put(MetadataCacheLocator.SP_METADATA_STORE, aTmp.resolve("sysprop.zip").toString());
        withProperties(props, () ->
        {
            assertNull(MetadataCacheLocator.lockedStore());
            assertEquals(aTmp.resolve("sysprop.zip"),
                    MetadataCacheLocator.effectiveStore(MetadataCacheLocatorTest::noEnv));
        });
    }


    /**
     * ⚠⚠ UP2-D5: {@code configuredStore} — the engine's ambient chain, which the coreJ clients call
     * — ignores the locked property.
     */
    @Test
    void configuredStore_ignoresTheLockedProperty(@TempDir Path aTmp)
    {
        java.util.Map<String, @Nullable String> props = new java.util.HashMap<>();
        props.put(MetadataCacheLocator.SP_METADATA_STORE_LOCKED,
                aTmp.resolve("locked.zip").toString());
        props.put(MetadataCacheLocator.SP_METADATA_STORE, null);
        withProperties(props, () ->
        {
            assertNull(MetadataCacheLocator.configuredStore(MetadataCacheLocatorTest::noEnv));
            UnaryOperator<String> env = name -> MetadataCacheLocator.ENV_METADATA_STORE.equals(name)
                    ? aTmp.resolve("env.zip").toString()
                    : null;
            assertEquals(aTmp.resolve("env.zip"), MetadataCacheLocator.configuredStore(env));
        });
    }


    private static void restoreStore(@Nullable String aSaved)
    {
        if (aSaved == null)
        {
            System.clearProperty(MetadataCacheLocator.SP_METADATA_STORE);
        }
        else
        {
            System.setProperty(MetadataCacheLocator.SP_METADATA_STORE, aSaved);
        }
    }


    /**
     * ⛔ UP2-D3, fail closed (U7 part 2 review MED-1): a locked value that is not a usable path (a
     * Windows path pasted with its quotes, a NUL) is refused LOUDLY, naming the property — never
     * read as "not locked", which would let the user's own environment variable or {@code -D} stand
     * in for the location the administrator locked (the licence lock's precedent: an unparseable
     * locked path is refused, never treated as unset).
     */
    @Test
    void lockedStore_unusable_failsClosedNamingTheProperty(@TempDir Path aTmp)
    {
        java.util.Map<String, @Nullable String> props = new java.util.HashMap<>();
        props.put(MetadataCacheLocator.SP_METADATA_STORE_LOCKED, "bad\0path");
        props.put(MetadataCacheLocator.SP_METADATA_STORE, aTmp.resolve("user").toString());
        withProperties(props, () ->
        {
            UnaryOperator<String> env = name -> MetadataCacheLocator.ENV_METADATA_STORE.equals(name)
                    ? aTmp.resolve("env").toString()
                    : null;
            IllegalStateException locked = assertThrows(IllegalStateException.class,
                    MetadataCacheLocator::lockedStore);
            assertTrue(locked.getMessage().contains(MetadataCacheLocator.SP_METADATA_STORE_LOCKED),
                    locked.getMessage());
            IllegalStateException effective = assertThrows(IllegalStateException.class,
                    () -> MetadataCacheLocator.effectiveStore(env));
            assertTrue(
                    effective.getMessage().contains(MetadataCacheLocator.SP_METADATA_STORE_LOCKED),
                    effective.getMessage());
            // the engine's ambient chain is untouched by the lock (UP2-D5)
            assertEquals(aTmp.resolve("env"), MetadataCacheLocator.configuredStore(env));
        });
    }

    // ---------------------------------------- the default tier, an input
    // (PLAN-feature-profile-directory)

    /** The public spelling of the default-tier input, written out. */
    private static final String DEFAULT_TIER = "cdisc.metadata.store.default";

    @Test
    void configuredDefaultStore_thePropertyIsTheDocumentedOne()
    {
        assertEquals(DEFAULT_TIER, MetadataCacheLocator.SP_METADATA_STORE_DEFAULT);
    }


    /** Rule (A): unset, the library has no default store at all. */
    @Test
    void configuredDefaultStore_unset_isEmpty()
    {
        java.util.Map<String, @Nullable String> props = new java.util.HashMap<>();
        props.put(DEFAULT_TIER, null);
        withProperties(props,
                () -> assertTrue(MetadataCacheLocator.configuredDefaultStore().isEmpty()));
    }


    @Test
    void configuredDefaultStore_blankOrUnusable_isEmptyNeverThrown()
    {
        for (String value : new String[]
        {
                "   ", "bad\0path"
        })
        {
            java.util.Map<String, @Nullable String> props = new java.util.HashMap<>();
            props.put(DEFAULT_TIER, value);
            withProperties(props,
                    () -> assertTrue(MetadataCacheLocator.configuredDefaultStore().isEmpty(),
                            value));
        }
    }


    @Test
    void configuredDefaultStore_set_isThatFileWhetherOrNotItExists(@TempDir Path aTmp)
    {
        Path store = aTmp.resolve("profile").resolve("metadata-cache.zip");
        java.util.Map<String, @Nullable String> props = new java.util.HashMap<>();
        props.put(DEFAULT_TIER, store.toString());
        withProperties(props, () ->
        {
            assertEquals(java.util.Optional.of(store),
                    MetadataCacheLocator.configuredDefaultStore());
            assertFalse(Files.exists(store));
        });
    }


    /**
     * The default tier is the last tier only: it never reads the engine's channels, and they never
     * read it.
     */
    @Test
    void theDefaultTierAndTheEngineChannelsNeverReadEachOther(@TempDir Path aTmp)
    {
        java.util.Map<String, @Nullable String> props = new java.util.HashMap<>();
        props.put(DEFAULT_TIER, null);
        props.put(MetadataCacheLocator.SP_METADATA_STORE, aTmp.resolve("engine.zip").toString());
        props.put(MetadataCacheLocator.SP_METADATA_STORE_LOCKED, null);
        withProperties(props,
                () -> assertTrue(MetadataCacheLocator.configuredDefaultStore().isEmpty()));

        props.put(DEFAULT_TIER, aTmp.resolve("default.zip").toString());
        props.put(MetadataCacheLocator.SP_METADATA_STORE, null);
        withProperties(props, () ->
        {
            assertNull(MetadataCacheLocator.configuredStore(MetadataCacheLocatorTest::noEnv));
            assertNull(MetadataCacheLocator.effectiveStore(MetadataCacheLocatorTest::noEnv));
        });
    }


    /**
     * ⚠ Transitional (phases 1-4): the deprecated accessor answers the configured default when one
     * is set, and the former home default only while it is unset.
     */
    @Test
    @SuppressWarnings("deprecation")
    void defaultStore_deprecated_answersTheConfiguredDefaultWhenSet(@TempDir Path aTmp)
    {
        Path store = aTmp.resolve("profile").resolve("metadata-cache.zip");
        java.util.Map<String, @Nullable String> props = new java.util.HashMap<>();
        props.put("cdisc.metadata.store.default", store.toString());
        withProperties(props, () -> assertEquals(store, MetadataCacheLocator.defaultStore()));
    }

}
