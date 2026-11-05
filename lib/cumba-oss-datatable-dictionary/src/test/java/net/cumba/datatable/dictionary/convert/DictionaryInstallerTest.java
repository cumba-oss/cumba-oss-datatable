package net.cumba.datatable.dictionary.convert;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import net.cumba.datatable.dictionary.house.DictionaryStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The installer's two contracts: <b>validate before writing</b>, and <b>never silently re-point an
 * existing selection</b>.
 *
 * <p>
 * Both are tested through a stub converter, because the point is the installer's behaviour, not any
 * vendor's format. The vendor converters get their own tests where the format knowledge lives.
 * </p>
 */
class DictionaryInstallerTest
{

    private static final ObjectMapper MAPPER = new ObjectMapper();

    // ------------------------------------------------------------------
    // Validate before writing
    // ------------------------------------------------------------------

    @Test
    void aValidDictionaryIsWrittenWithItsProvenanceAndLicence(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(dir);

        String version = installer.install(source(dir),
                converter("medrt", "2026.07.06", medrtJson("A", "N1")),
                "MED-RT terms of use: none published.", false);

        assertEquals("2026.07.06", version);
        Path written = dir.resolve("medrt").resolve("2026.07.06").resolve("medrt.json");
        assertTrue(Files.isRegularFile(written));
        ObjectNode doc = (ObjectNode) MAPPER.readTree(Files.readAllBytes(written));
        assertEquals("medrt", doc.get("type").asText());
        assertEquals("2026.07.06", doc.get("version").asText());
        assertTrue(doc.hasNonNull("source"), "provenance records where it came from");
        assertTrue(doc.hasNonNull("retrieved"), "and when");
        assertEquals(3, doc.get("house_format").asInt(),
                "every file the installer writes is house format 3 (PLAN-engine-corpus-unowned-gaps"
                        + " UG-D3; one format for every type, F5-10)");
        assertTrue(Files.isRegularFile(dir.resolve("medrt").resolve("2026.07.06")
                .resolve("LICENSES").resolve("MEDRT.txt")), "the licence travels with the data");
    }


    /**
     * ⛔ The contract that matters: a dictionary failing validation is <b>not written at all</b>.
     * Writing first and checking after would hand the operator the exact artefact the design exists
     * to prevent — one that loads cleanly and answers wrongly.
     */
    @Test
    void anIncompleteDictionaryIsNeverWritten(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(dir);

        // unii requires levels UNII + SRS and pairs.unii; this carries only one level.
        String version = installer.install(source(dir),
                converter("unii", "4Aug2026", "{\"levels\":{\"UNII\":{\"X\":\"X\"}}}"), "FDA",
                false);

        assertNull(version);
        assertFalse(Files.exists(dir.resolve("unii").resolve("4Aug2026").resolve("unii.json")),
                "nothing may be written when validation failed");
        assertFalse(Files.exists(dir.resolve(DictionaryStore.MANIFEST)),
                "and it must not be bound in the manifest either");
        assertEquals(1, installer.getReport().getSkipped().size());
        assertTrue(
                installer.getReport().getWarnings().stream()
                        .anyMatch(w -> w.contains("pairs[unii]")),
                installer.getReport().getWarnings().toString());
    }


    /** A case-contract breach is caught by the same gate, before any write. */
    @Test
    void aCaseContractBreachIsNeverWritten(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(dir);

        String version = installer.install(source(dir), converter("medrt", "2026.07.06",
                // key is not the case-fold of its value
                "{\"levels\":{\"MEDRT\":{\"Aspirin\":\"Aspirin\"},\"MEDRTCD\":{\"N1\":\"N1\"}},"
                        + "\"pairs\":{\"medrt\":{\"N1\":\"Aspirin\"}}}"),
                null, false);

        assertNull(version);
        assertFalse(Files.exists(dir.resolve("medrt")), "no directory is even created");
    }


    @Test
    void aDistributionWithNoVersionCannotBeInstalled(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(dir);

        assertNull(installer.install(source(dir), converter("medrt", "", "{}"), null, false));
        assertTrue(installer.getReport().getSkipped().get(0).contains("no version"));
    }


    /**
     * PLAN-whodrug-format-guard-and-c3 T2b (review H1): the installer asks {@code versionOf} first,
     * so a {@code .csv} package (March 2026 on) must fail THERE with its real reason — before, it
     * ended as "declares no version". And a B3 {@code DD.txt} beside a C3-shaped
     * {@code version.txt} fails naming the version file.
     */
    @Test
    void aWhoDrugCsvPackageIsRefusedOnTheInstallPathWithTheCsvReason(@TempDir Path aStore,
            @TempDir Path aRaw)
        throws IOException
    {
        Files.writeString(aRaw.resolve("DD.csv"), "DrugRecordNumber;Seq1;Seq2\n",
                StandardCharsets.UTF_8);
        Files.writeString(aRaw.resolve("INA.csv"), "ATC;Level;Text\n", StandardCharsets.UTF_8);
        Files.writeString(aRaw.resolve("version.csv"), "Release;Mar26\n", StandardCharsets.UTF_8);
        DictionaryInstaller installer = new DictionaryInstaller(aStore);

        IOException e = assertThrows(IOException.class,
                () -> installer.install(source(aRaw), new WhoDrugConverter(), null, false));
        assertTrue(e.getMessage().contains(".csv") && e.getMessage().contains("March 2026"),
                e.getMessage());
        assertFalse(e.getMessage().contains("declares no version"), e.getMessage());
        assertTrue(installer.getReport().getSkipped().isEmpty(),
                "not reported as a versionless skip: " + installer.getReport().getSkipped());
        assertFalse(Files.exists(aStore.resolve("whodrug")), "nothing written");
    }


    /**
     * P9 (owner ruling 2026-11-02): a primary {@code mdhier.asc} row naming a SOC that
     * {@code soc.asc} lacks aborts the install with file, line and code, and writes nothing.
     */
    @Test
    void aMedDraHierarchyCodeAbsentFromItsLevelFileAbortsTheInstall(@TempDir Path aStore,
            @TempDir Path aRaw)
        throws IOException
    {
        writeMedDra(aRaw);
        writeLines(aRaw, "mdhier.asc",
                "10019211$10019231$10019233$10029205$Headache$Headaches NEC"
                        + "$Headaches$Nervous system disorders$Nerv$$10029205$Y$",
                "10019211$10019231$10019233$10099999$Headache$Headaches NEC"
                        + "$Headaches$Orphan$Orph$$10099999$Y$");
        DictionaryInstaller installer = new DictionaryInstaller(aStore);

        IOException e = assertThrows(IOException.class,
                () -> installer.install(source(aRaw), new MedDraConverter(), "licence", false));
        assertTrue(
                e.getMessage().startsWith(
                        "mdhier.asc line 2: field 3 (the SOC code) 10099999 is not in soc.asc"),
                e.getMessage());
        assertFalse(Files.exists(aStore.resolve("meddra")), "nothing written");
    }


    @Test
    void aB3DrugFileBesideAC3VersionFileFailsNamingTheVersionFile(@TempDir Path aStore,
            @TempDir Path aRaw)
        throws IOException
    {
        Files.writeString(aRaw.resolve("DD.txt"),
                "00000101001" + "4" + " ".repeat(18) + "ASPIRIN\n", StandardCharsets.UTF_8);
        Files.writeString(aRaw.resolve("version.txt"), "WHODrug Global C3 Format 2026\n",
                StandardCharsets.UTF_8);
        DictionaryInstaller installer = new DictionaryInstaller(aStore);

        IOException e = assertThrows(IOException.class,
                () -> installer.install(source(aRaw), new WhoDrugConverter(), null, false));
        assertTrue(
                e.getMessage().contains("version.txt") && e.getMessage().contains("not supported"),
                e.getMessage());
        assertFalse(e.getMessage().contains("March 2026"), e.getMessage());
        assertFalse(e.getMessage().contains("declares no version"), e.getMessage());
    }

    // ------------------------------------------------------------------
    // A7: the version becomes a path segment and manifest key — police it
    // ------------------------------------------------------------------


    /**
     * A1 showed a real vendor file yielding a 44-character version with a BOM, spaces and parens.
     * Installing it creates a directory name and manifest key that cannot be typed back, so every
     * later {@code --medrt-version} lookup answers "not installed". The installer must refuse,
     * naming the offending value.
     */
    @Test
    void aVersionThatIsNotAConservativeTokenIsRefused(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(dir);

        String version = installer.install(source(dir), converter("medrt",
                "\uFEFF" + "July 2026 MED-RT (version name 2026.07.06)", medrtJson("A", "N1")),
                null, false);

        assertNull(version);
        assertFalse(Files.exists(dir.resolve("medrt")), "nothing is written");
        assertTrue(
                installer.getReport().getSkipped().get(0)
                        .contains("July 2026 MED-RT (version name 2026.07.06)"),
                "the skip names the offending value: " + installer.getReport().getSkipped());
    }


    /** And a traversing version can never become a path. */
    @Test
    void aTraversingVersionIsRefused(@TempDir Path dir) throws IOException
    {
        // The store sits one level down, so the surrounding directory is owned by this test and
        // an escaping write (store/medrt/../..) would be visible in it.
        Path store = dir.resolve("store");
        DictionaryInstaller installer = new DictionaryInstaller(store);

        assertNull(installer.install(source(dir), converter("medrt", "..", medrtJson("A", "N1")),
                null, false));
        assertFalse(Files.exists(store.resolve("medrt")), "nothing is written in the store");
        assertFalse(Files.exists(dir.resolve("medrt")), "and nothing escapes it");
        assertEquals(1, installer.getReport().getSkipped().size());
    }


    /** The six real vendor version vocabularies all pass the token check. */
    @Test
    void everyRealVendorVersionShapeIsAccepted()
    {
        for (String version : new String[]
        {
                "27.0", "SEP_2020", "2026.07.06", "4Aug2026", "2.80", "20240901"
        })
        {
            assertTrue(DictionaryInstaller.isValidVersionToken(version), version);
        }
        assertFalse(DictionaryInstaller.isValidVersionToken("a/b"));
        assertFalse(DictionaryInstaller.isValidVersionToken("."));
    }


    /**
     * A5b — the cardinality floors are ADVISORY: a suspiciously small (likely truncated) dictionary
     * still installs, but the operator is warned with the actual entry count. A heuristic bound
     * must never hard-refuse a lawful release it was not calibrated on, and there is no override
     * flag it could hide behind.
     */
    @Test
    void aSuspiciouslySmallDictionaryInstallsWithALoudWarning(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(dir);

        String version = installer
                .install(source(dir),
                        converter("medrt", "2026.07.06",
                                "{\"levels\":{\"MEDRT\":{\"A\":\"A\"},\"MEDRTCD\":{\"N1\":\"N1\"}},"
                                        + "\"pairs\":{\"medrt\":{\"N1\":\"A\"}}}"),
                        "licence", false);

        assertEquals("2026.07.06", version, "the install is not blocked");
        assertTrue(
                Files.isRegularFile(
                        dir.resolve("medrt").resolve("2026.07.06").resolve("medrt.json")),
                "the document is written");
        assertEquals(1, installer.getReport().getWarnings().size(),
                installer.getReport().getWarnings().toString());
        String warning = installer.getReport().getWarnings().get(0);
        assertTrue(warning.contains("levels.MEDRTCD: 1"), warning);
        assertTrue(warning.contains("at least 1000"), warning);
        assertTrue(warning.contains("installed anyway"), warning);
    }


    /**
     * Runbook W4 DI2 as the W4 fold corrected it (R5 P3-D2, Q3: "is REPORTED", not refused): a
     * meddra file without {@code hierarchy_by_level} installs — its membership and pair rules
     * answer — with a warning naming the gap and the remedy; at run time its hierarchy rules SKIP
     * with the reason.
     */
    @Test
    void aMeddraFileWithoutTheLevelScopedHierarchyInstallsWithAWarning(@TempDir Path dir)
        throws IOException
    {
        StringBuilder levels = new StringBuilder();
        for (String level : new String[]
        {
                "PT", "PTCD", "LLT", "LLTCD", "HLT", "HLTCD", "HLGT", "HLGTCD", "SOC", "SOCCD"
        })
        {
            levels.append(levels.length() == 0 ? "" : ",").append('"').append(level)
                    .append("\":{\"A\":\"A\"}");
        }
        DictionaryInstaller installer = new DictionaryInstaller(dir);
        String version = installer.install(source(dir),
                converter("meddra", "27.0",
                        "{\"levels\":{" + levels + "},\"hierarchy\":{\"A\":[\"A\"]}}"),
                "licence", false);
        assertEquals("27.0", version,
                "the install is not blocked: " + installer.getReport().getSkipped());
        assertTrue(
                Files.isRegularFile(dir.resolve("meddra").resolve("27.0").resolve("meddra.json")),
                "the document is written");
        assertTrue(
                installer.getReport().getWarnings().stream()
                        .anyMatch(w -> w.contains("hierarchy_by_level[PT] is missing or empty")
                                && w.contains("installed anyway")),
                installer.getReport().getWarnings().toString());
        assertTrue(installer.getReport().summary().contains("1 installed"),
                installer.getReport().summary());
        // house format 2: the file carries no decodes section either — advisory too
        assertTrue(
                installer.getReport().getWarnings().stream()
                        .anyMatch(w -> w.contains("decodes[PTCD] is missing or empty")
                                && w.contains("installed anyway; membership answers")),
                installer.getReport().getWarnings().toString());
    }

    // ------------------------------------------------------------------
    // A8: dropped term spellings are surfaced, exactly like replaced bytes
    // ------------------------------------------------------------------


    /**
     * A converter that refuses case-colliding spellings (SNOMED, UNII, MED-RT) tallies each
     * refusal; the installer must surface the total — a concept whose only spelling was refused is
     * code-only, and nothing else would ever tell the operator.
     */
    @Test
    void droppedTermSpellingsAreSurfacedAsAWarning(@TempDir Path dir) throws IOException
    {
        DictionaryConverter dropping = new DictionaryConverter()
        {

            @Override
            public String type()
            {
                return "medrt";
            }


            @Override
            public ObjectNode convert(Path aRawDir) throws IOException
            {
                RawDictionaryFiles.countDroppedTerm();
                RawDictionaryFiles.countDroppedTerm();
                RawDictionaryFiles.countDroppedTerm();
                return (ObjectNode) MAPPER.readTree(medrtJson("A", "N1"));
            }


            @Override
            public String versionOf(Path aRawDir)
            {
                return "2026.07.06";
            }
        };

        DictionaryInstaller installer = new DictionaryInstaller(dir);
        assertEquals("2026.07.06", installer.install(source(dir), dropping, "licence", false));
        assertEquals(1, installer.getReport().getWarnings().size(),
                installer.getReport().getWarnings().toString());
        String warning = installer.getReport().getWarnings().get(0);
        assertTrue(warning.contains("3 term spelling(s)"), warning);
        assertTrue(warning.contains("medrt 2026.07.06"), warning);
    }

    // ------------------------------------------------------------------
    // Manifest discipline
    // ------------------------------------------------------------------


    @Test
    void theFirstInstallOfATypeBindsIt(@TempDir Path dir) throws IOException
    {
        install(dir, "medrt", "2026.07.06", false);

        assertEquals("2026.07.06", manifest(dir).get("medrt"));
    }


    /**
     * ⛔ Installing a second release must NOT re-point an existing selection. Otherwise adding a
     * newer MedDRA would silently change the findings for every study already validating against
     * the old one — the same hazard the store's no-fallback rule exists to prevent, arriving
     * through the installer instead.
     */
    @Test
    void asecondInstallLeavesTheExistingSelectionAlone(@TempDir Path dir) throws IOException
    {
        install(dir, "medrt", "2026.07.06", false);
        DictionaryInstaller second = install(dir, "medrt", "2026.08.03", false);

        assertEquals("2026.07.06", manifest(dir).get("medrt"), "the bound version is unchanged");
        assertTrue(
                Files.isRegularFile(
                        dir.resolve("medrt").resolve("2026.08.03").resolve("medrt.json")),
                "but the new release IS installed and selectable");
        assertTrue(
                second.getReport().getWarnings().stream()
                        .anyMatch(w -> w.contains("--set-default")),
                "and the operator is told how to bind it");
    }


    /**
     * Phase 7b / D11 — {@code --skip-installed} makes re-installs idempotent: an already-present
     * type/version is left byte-for-byte alone (a container entrypoint re-converting the same
     * mounted distribution on every boot must not rewrite the store, churn mtimes and thereby
     * invalidate the D8 cache for nothing).
     */
    @Test
    void skipInstalledLeavesAnExistingVersionUntouched(@TempDir Path dir) throws IOException
    {
        install(dir, "medrt", "2026.07.06", false);
        Path written = dir.resolve("medrt").resolve("2026.07.06").resolve("medrt.json");
        java.nio.file.attribute.FileTime before = Files.getLastModifiedTime(written);

        DictionaryInstaller again = new DictionaryInstaller(dir, false, true);
        String version = again.install(source(dir),
                converter("medrt", "2026.07.06", medrtJson("Changed", "N9")), "licence", false);

        assertNull(version, "a skipped type reports nothing installed");
        assertTrue(
                again.getReport().getSkipped().stream()
                        .anyMatch(m -> m.contains("already installed")),
                "the skip is reported, not silent: " + again.getReport().getSkipped());
        assertEquals(before, Files.getLastModifiedTime(written), "the file was not rewritten");
        assertTrue(Files.readString(written).contains("\"A\""),
                "the original content stands (the changed distribution was NOT converted)");
    }


    /**
     * UG-D3: {@code --skip-installed} over an installed MedDRA file below house format 3 still
     * skips it ({@code --skip-installed} keeps its meaning), but the report names why that file
     * runs no LLT check and how to change it — the remedy is never swallowed by the flag. A
     * format-3 MedDRA file is skipped with the plain line.
     */
    @Test
    void skipInstalledOverAMeddraFileBelowFormat3NamesTheRemedy(@TempDir Path dir)
        throws IOException
    {
        Path old = Files.createDirectories(dir.resolve("meddra").resolve("27.0"))
                .resolve("meddra.json");
        Files.writeString(old, "{\"type\":\"meddra\",\"version\":\"27.0\",\"house_format\":2,"
                + "\"levels\":{\"PT\":{\"A\":\"A\"}}}");
        Path current = Files.createDirectories(dir.resolve("meddra").resolve("28.0"))
                .resolve("meddra.json");
        Files.writeString(current, "{\"type\":\"meddra\",\"version\":\"28.0\","
                + "\"house_format\":3,\"levels\":{\"PT\":{\"A\":\"A\"}}}");
        String before = Files.readString(old);

        DictionaryInstaller again = new DictionaryInstaller(dir, false, true);
        assertNull(again.install(source(dir), converter("meddra", "27.0", "{}"), "licence", false));
        assertNull(again.install(source(dir), converter("meddra", "28.0", "{}"), "licence", false));

        assertEquals(java.util.List.of(
                "meddra 27.0: already installed (house format 2: no LLT checks; re-install without"
                        + " --skip-installed) \u2014 left as-is (--skip-installed)",
                "meddra 28.0: already installed \u2014 left as-is (--skip-installed)"),
                again.getReport().getSkipped());
        assertEquals(before, Files.readString(old), "the install itself stays skipped");
    }


    /** The other half: without the flag, the same re-install DOES refresh the version. */
    @Test
    void withoutSkipInstalledAReinstallRefreshes(@TempDir Path dir) throws IOException
    {
        install(dir, "medrt", "2026.07.06", false);
        Path written = dir.resolve("medrt").resolve("2026.07.06").resolve("medrt.json");

        DictionaryInstaller again = new DictionaryInstaller(dir, false, false);
        String version = again.install(source(dir),
                converter("medrt", "2026.07.06", medrtJson("Changed", "N9")), "licence", false);

        assertEquals("2026.07.06", version);
        assertTrue(Files.readString(written).contains("Changed"),
                "the refreshed content was written");
    }


    @Test
    void setDefaultRebindsDeliberately(@TempDir Path dir) throws IOException
    {
        install(dir, "medrt", "2026.07.06", false);
        install(dir, "medrt", "2026.08.03", true);

        assertEquals("2026.08.03", manifest(dir).get("medrt"));
    }


    /**
     * B-T review lane 2 MED-1 (DF19): under {@link DictionaryInstaller.Selection#NEW_VERSION} —
     * what the dictionary manager's "make each newly installed version the default" box asks for,
     * ticked by default — a RE-install of a version already in the store never moves the selection;
     * the house-format-1 note invites exactly that re-install, and with the old rule every run
     * binding through {@code selected-versions.json} silently changed release. The CLI's explicit
     * {@code --set-default} ({@code ALWAYS}) still rebinds to an installed version deliberately —
     * its only way to bind one installed earlier without the flag.
     */
    @Test
    void aReinstallNeverChangesTheSelectedVersion_underNewVersion(@TempDir Path dir)
        throws IOException
    {
        install(dir, "medrt", "2026.07.06", false);
        DictionaryInstaller newer = new DictionaryInstaller(dir);
        newer.install(source(dir), converter("medrt", "2026.08.03", medrtJson("A", "N1")),
                "licence", Map.of(), DictionaryInstaller.Selection.NEW_VERSION);
        assertEquals("2026.08.03", manifest(dir).get("medrt"), "a NEW version rebinds");

        DictionaryInstaller reinstall = new DictionaryInstaller(dir);
        reinstall.install(source(dir), converter("medrt", "2026.07.06", medrtJson("A", "N1")),
                "licence", Map.of(), DictionaryInstaller.Selection.NEW_VERSION);

        assertEquals("2026.08.03", manifest(dir).get("medrt"),
                "the re-installed older version did not take the selection");
        assertTrue(
                reinstall.getReport().getWarnings().stream()
                        .anyMatch(w -> w.contains("re-install") && w.contains("2026.08.03")),
                "the operator is told the selection stayed: "
                        + reinstall.getReport().getWarnings());
        assertEquals(Map.of("medrt", "2026.07.06"), reinstall.getReport().getInstalled(),
                "the re-install itself happened");

        DictionaryInstaller selectedAgain = install(dir, "medrt", "2026.08.03", false);
        assertEquals("2026.08.03", manifest(dir).get("medrt"));
        assertTrue(
                selectedAgain.getReport().getWarnings().stream()
                        .noneMatch(w -> w.contains("kept the existing selection")),
                "re-installing the selected version is no 'not bound' case: "
                        + selectedAgain.getReport().getWarnings());

        install(dir, "medrt", "2026.07.06", true);
        assertEquals("2026.07.06", manifest(dir).get("medrt"),
                "ALWAYS (the CLI's --set-default) rebinds to an installed version deliberately");
    }


    /**
     * B-T review lane 2 MED-2 (option 4): the installer writes the header fields before the
     * sections, so a header read of a file it wrote stops after them instead of walking a multi-MB
     * file to the end.
     */
    @Test
    void theHeaderFieldsAreWrittenBeforeTheSections(@TempDir Path dir) throws IOException
    {
        install(dir, "medrt", "2026.07.06", false);
        Path written = dir.resolve("medrt").resolve("2026.07.06").resolve("medrt.json");
        java.util.List<String> fields = new java.util.ArrayList<>();
        MAPPER.readTree(written.toFile()).fieldNames().forEachRemaining(fields::add);
        assertEquals(java.util.List.of("type", "version", "source", "retrieved", "house_format"),
                fields.subList(0, 5), "header first: " + fields);
        assertTrue(fields.indexOf("levels") > 4, fields.toString());
    }


    /**
     * Owner ruling OQ4 (b): a local distribution directory now records the SHA-256 of every file
     * the converter read from it, in the artefact-line format downloads use, so a later migration
     * can verify the source by hash. Before, a local directory recorded no artefact at all.
     */
    @Test
    void aLocalInstallRecordsTheSha256OfEveryFileTheConverterRead(@TempDir Path dir)
        throws IOException
    {
        Path raw = Files.createDirectories(dir.resolve("MedAscii"));
        writeMedDra(raw);
        Files.writeString(raw.resolve("unrelated-notes.txt"), "not part of the distribution");
        Path store = dir.resolve("store");

        String version = new DictionaryInstaller(store).install(new LocalDictionarySource(raw),
                new MedDraConverter(), "licence", false);

        assertEquals("27.0", version);
        String sources = Files.readString(store.resolve(DictionaryInstaller.SOURCES_FILE));
        java.util.List<String> artefacts = sources.lines().filter(l -> l.startsWith("- Artefact: "))
                .toList();
        java.util.List<String> expected = new java.util.ArrayList<>();
        for (String name : java.util.List.of("hlgt.asc", "hlt.asc", "llt.asc", "mdhier.asc",
                "meddra_release.asc", "pt.asc", "soc.asc"))
        {
            Path file = raw.resolve(name);
            expected.add("- Artefact: " + name + " — SHA-256 " + sha256(file) + " — "
                    + file.toAbsolutePath().normalize().toUri());
        }
        assertEquals(expected, artefacts, sources);
    }


    /**
     * Confirmation look LOW-4: the recorded SHA-256 describes the bytes the converter READ — a file
     * replaced after it was read (here: after its first line, so the digest also covers the unread
     * rest) keeps the fingerprint of what was converted, not of what lies in the folder afterwards.
     * And the per-thread record is cleared when the install ends, so nothing of it lingers on a
     * long-lived thread.
     */
    @Test
    void aLocalInstallHashesTheBytesTheConverterRead_notTheFileAfterwards(@TempDir Path dir)
        throws IOException
    {
        Path raw = Files.createDirectories(dir.resolve("raw"));
        Path data = raw.resolve("data.txt");
        // over 64 KiB, so most of the file is still unread when the reader closes and the drain
        // into the digest really runs (several of its 64 KiB reads)
        Files.writeString(data, "first line\n" + "second line\n".repeat(12 * 1024));
        byte[] original = Files.readAllBytes(data);
        String json = medrtJson("A", "N1");
        DictionaryConverter converter = new DictionaryConverter()
        {

            @Override
            public String type()
            {
                return "medrt";
            }


            @Override
            public ObjectNode convert(Path aRawDir) throws IOException
            {
                try (var in = RawDictionaryFiles.reader(data))
                {
                    assertEquals("first line", in.readLine());
                }
                Files.writeString(data, "replaced after the read\n");
                return (ObjectNode) MAPPER.readTree(json);
            }


            @Override
            public String versionOf(Path aRawDir)
            {
                return "2026.07.06";
            }
        };
        Path store = dir.resolve("store");

        assertEquals("2026.07.06", new DictionaryInstaller(store)
                .install(new LocalDictionarySource(raw), converter, "licence", false));

        String sources = Files.readString(store.resolve(DictionaryInstaller.SOURCES_FILE));
        assertTrue(sources.contains("- Artefact: data.txt — SHA-256 " + sha256(original) + " — "),
                sources);
        try (LocalDictionarySource probe = new LocalDictionarySource(raw))
        {
            assertEquals(java.util.List.of(), probe.artefacts(),
                    "the read record is cleared when the install ends");
        }
    }


    /**
     * Owner ruling OQ4 (b): the record of read files starts with the install — a file read on the
     * same thread BEFORE it (here: under the very directory the install reads) is not one of this
     * install's artefacts.
     */
    @Test
    void aFileReadBeforeTheInstallIsNotItsArtefact(@TempDir Path dir) throws IOException
    {
        Path raw = Files.createDirectories(dir.resolve("raw"));
        Path data = Files.writeString(raw.resolve("data.txt"), "2026.07.06\n");
        Path earlier = Files.writeString(raw.resolve("earlier.txt"), "read before the install\n");
        try (var in = RawDictionaryFiles.reader(earlier))
        {
            assertEquals("read before the install", in.readLine());
        }
        String json = medrtJson("A", "N1");
        DictionaryConverter converter = new DictionaryConverter()
        {

            @Override
            public String type()
            {
                return "medrt";
            }


            @Override
            public ObjectNode convert(Path aRawDir) throws IOException
            {
                return (ObjectNode) MAPPER.readTree(json);
            }


            @Override
            public String versionOf(Path aRawDir) throws IOException
            {
                try (var in = RawDictionaryFiles.reader(data))
                {
                    return in.readLine();
                }
            }
        };
        Path store = dir.resolve("store");

        assertEquals("2026.07.06", new DictionaryInstaller(store)
                .install(new LocalDictionarySource(raw), converter, "licence", false));

        java.util.List<String> artefacts = Files
                .readAllLines(store.resolve(DictionaryInstaller.SOURCES_FILE)).stream()
                .filter(l -> l.startsWith("- Artefact: ")).toList();
        assertEquals(1, artefacts.size(), artefacts.toString());
        assertTrue(artefacts.get(0).startsWith("- Artefact: data.txt — SHA-256 " + sha256(data)),
                artefacts.toString());
        assertTrue(
                Files.readString(store.resolve(DictionaryInstaller.SOURCES_FILE))
                        .contains("- Source: " + raw.toAbsolutePath() + "\n"),
                "a local source's provenance is its absolute directory");
    }


    /**
     * Confirmation look LOW-4: a file whose content differs between two reads of the same install
     * makes the conversion inconsistent — the install fails and writes nothing rather than record a
     * fingerprint of either version.
     */
    @Test
    void aFileThatChangesBetweenTwoReadsFailsTheInstall(@TempDir Path dir) throws IOException
    {
        Path raw = Files.createDirectories(dir.resolve("raw"));
        Path data = raw.resolve("data.txt");
        Files.writeString(data, "2026.07.06\n");
        String json = medrtJson("A", "N1");
        DictionaryConverter converter = new DictionaryConverter()
        {

            @Override
            public String type()
            {
                return "medrt";
            }


            @Override
            public ObjectNode convert(Path aRawDir) throws IOException
            {
                Files.writeString(data, "2026.08.03\n");
                try (var in = RawDictionaryFiles.reader(data))
                {
                    assertEquals("2026.08.03", in.readLine());
                }
                return (ObjectNode) MAPPER.readTree(json);
            }


            @Override
            public String versionOf(Path aRawDir) throws IOException
            {
                try (var in = RawDictionaryFiles.reader(data))
                {
                    return in.readLine();
                }
            }
        };
        Path store = dir.resolve("store");

        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> new DictionaryInstaller(store).install(new LocalDictionarySource(raw),
                        converter, "licence", false));
        assertTrue(String.valueOf(thrown.getMessage()).contains("changed while"),
                String.valueOf(thrown.getMessage()));
        assertFalse(Files.exists(store.resolve("medrt")), "nothing written");
    }


    /**
     * Confirmation look LOW-3: the dictionary file is written to a sibling {@code .tmp} and moved
     * into place, so a write that fails leaves the previous file intact — a truncated file would
     * read as house format 2 since the header comes first.
     */
    @Test
    void aFailedWriteLeavesThePreviousFileIntact(@TempDir Path dir) throws IOException
    {
        install(dir, "medrt", "2026.07.06", false);
        Path versionDir = dir.resolve("medrt").resolve("2026.07.06");
        Path written = versionDir.resolve("medrt.json");
        byte[] before = Files.readAllBytes(written);
        // the temporary file's name is taken by a directory: the write fails before the move
        Files.createDirectory(versionDir.resolve("medrt.json.tmp"));

        DictionaryInstaller again = new DictionaryInstaller(dir);
        assertThrows(IOException.class, () -> again.install(source(dir),
                converter("medrt", "2026.07.06", medrtJson("Changed", "N1")), "licence", false));

        assertTrue(java.util.Arrays.equals(before, Files.readAllBytes(written)),
                "the previous file is untouched");
        assertFalse(Files.exists(versionDir.resolve("medrt.json.tmp")),
                "the failed temporary file is removed");
    }


    /**
     * When the failed temporary file cannot be removed either (here: its name is taken by a
     * directory that is not empty), the write failure stays the news and the cleanup failure
     * travels with it as a suppressed exception.
     */
    @Test
    void aFailedCleanupTravelsAsASuppressedException(@TempDir Path dir) throws IOException
    {
        install(dir, "medrt", "2026.07.06", false);
        Path versionDir = dir.resolve("medrt").resolve("2026.07.06");
        Path blocker = Files.createDirectory(versionDir.resolve("medrt.json.tmp"));
        Files.writeString(blocker.resolve("keep.txt"), "makes the directory undeletable");

        DictionaryInstaller again = new DictionaryInstaller(dir);
        IOException thrown = assertThrows(IOException.class, () -> again.install(source(dir),
                converter("medrt", "2026.07.06", medrtJson("Changed", "N1")), "licence", false));

        assertEquals(1, thrown.getSuppressed().length,
                java.util.Arrays.toString(thrown.getSuppressed()));
        assertTrue(thrown.getSuppressed()[0] instanceof java.nio.file.DirectoryNotEmptyException,
                thrown.getSuppressed()[0].toString());
    }


    /**
     * Confirmation look LOW-1: an expected version is checked against the installer's own version
     * read — a mismatch (or no version at all) is refused before conversion and writes nothing; the
     * declared expected version installs as usual.
     */
    @Test
    void anExpectedVersionIsCheckedAgainstTheInstallersOwnRead(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller other = new DictionaryInstaller(dir);
        assertNull(other.install(source(dir),
                converter("medrt", "2026.08.03", medrtJson("A", "N1")), "licence", Map.of(),
                DictionaryInstaller.Selection.NEW_VERSION, "2026.07.06"));
        String why = String.join(" | ", other.getReport().getSkipped());
        assertTrue(
                why.contains("NOT re-installed")
                        && why.contains("now declares version " + "2026.08.03, not 2026.07.06"),
                why);
        assertFalse(Files.exists(dir.resolve("medrt")), "nothing written");
        assertFalse(Files.exists(dir.resolve(DictionaryStore.MANIFEST)), "no manifest touched");

        DictionaryInstaller none = new DictionaryInstaller(dir);
        assertNull(none.install(source(dir), converter("medrt", "", medrtJson("A", "N1")),
                "licence", Map.of(), DictionaryInstaller.Selection.NEW_VERSION, "2026.07.06"));
        assertTrue(
                String.join(" | ", none.getReport().getSkipped())
                        .contains("now declares no readable version, not 2026.07.06"),
                none.getReport().getSkipped().toString());

        DictionaryInstaller same = new DictionaryInstaller(dir);
        assertEquals("2026.07.06",
                same.install(source(dir), converter("medrt", "2026.07.06", medrtJson("A", "N1")),
                        "licence", Map.of(), DictionaryInstaller.Selection.NEW_VERSION,
                        "2026.07.06"));
        assertEquals(java.util.List.of(), same.getReport().getSkipped());
    }


    /**
     * A document of up to 1 000 000 bytes (the gzip threshold) is written plain; one byte more and
     * it is written gzipped — replacing the plain file of a smaller earlier install of the same
     * version — and the store binds the gzipped file. The size is steered through the provenance
     * header, measured once, so the boundary is hit exactly.
     */
    @Test
    void aDocumentOverTheThresholdIsWrittenGzipped_oneAtTheThresholdPlain(@TempDir Path dir)
        throws IOException
    {
        int probe = 500_000;
        long probeSize = Files.size(installPadded(dir.resolve("probe"), probe).resolve("medrt")
                .resolve("2026.07.06").resolve("medrt.json"));
        int atThreshold = probe + (int) (1_000_000L - probeSize);

        Path exact = installPadded(dir.resolve("exact"), atThreshold).resolve("medrt")
                .resolve("2026.07.06");
        assertEquals(1_000_000L, Files.size(exact.resolve("medrt.json")),
                "the boundary is hit exactly");
        assertFalse(Files.exists(exact.resolve("medrt.json.gz")), "at the threshold: plain");

        Path store = dir.resolve("over");
        installPadded(store, probe);
        Path over = installPadded(store, atThreshold + 1).resolve("medrt").resolve("2026.07.06");
        assertTrue(Files.isRegularFile(over.resolve("medrt.json.gz")), "one byte over: gzipped");
        assertFalse(Files.exists(over.resolve("medrt.json")),
                "the earlier plain file is gone, so the store cannot bind a stale one");
        byte[] unzipped;
        try (var in = new java.util.zip.GZIPInputStream(
                Files.newInputStream(over.resolve("medrt.json.gz"))))
        {
            unzipped = in.readAllBytes();
        }
        assertEquals(1_000_001, unzipped.length);
        var provider = DictionaryStore.load(store, Map.of());
        assertEquals("2026.07.06", provider.versionOf("medrt"));
        assertTrue(provider.isValidTerm("medrt", "MEDRT", "A"), "and it reads back");
    }


    /** Installs the stub medrt document with an {@code aPadding}-character provenance. */
    private static Path installPadded(Path aStore, int aPadding) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(aStore);
        assertEquals("2026.07.06",
                installer.install(sourceWithArtefacts(aStore, "p".repeat(aPadding)),
                        converter("medrt", "2026.07.06", medrtJson("A", "N1")), "licence", false));
        return aStore;
    }


    /** Confirmation look LOW-3: a successful write leaves no temporary file behind. */
    @Test
    void aSuccessfulWriteLeavesNoTemporaryFile(@TempDir Path dir) throws IOException
    {
        install(dir, "medrt", "2026.07.06", false);
        install(dir, "medrt", "2026.07.06", false);
        try (var listing = Files.list(dir.resolve("medrt").resolve("2026.07.06")))
        {
            assertEquals(java.util.List.of("LICENSES", "medrt.json"),
                    listing.map(p -> p.getFileName().toString()).sorted().toList());
        }
    }


    private static String sha256(Path aFile) throws IOException
    {
        return sha256(Files.readAllBytes(aFile));
    }


    private static String sha256(byte[] aBytes)
    {
        try
        {
            return java.util.HexFormat.of()
                    .formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(aBytes));
        }
        catch (java.security.NoSuchAlgorithmException e)
        {
            throw new IllegalStateException(e);
        }
    }


    /** {@code MedDraConverterTest}'s miniature {@code MedAscii} distribution. */
    static void writeMedDra(Path aRaw) throws IOException
    {
        writeLines(aRaw, "llt.asc", "10019210$Cephalgia$10019211$");
        writeLines(aRaw, "pt.asc", "10019211$Headache$$10029205$");
        writeLines(aRaw, "hlt.asc", "10019231$Headaches NEC$");
        writeLines(aRaw, "hlgt.asc", "10019233$Headaches$");
        writeLines(aRaw, "soc.asc", "10029205$Nervous system disorders$N$");
        writeLines(aRaw, "mdhier.asc", "10019211$10019231$10019233$10029205$Headache$Headaches NEC"
                + "$Headaches$Nervous system disorders$Nerv$$10029205$Y$");
        writeLines(aRaw, "meddra_release.asc", "27.0$English$$");
    }


    private static void writeLines(Path aDir, String aName, String... aLines) throws IOException
    {
        Files.writeString(aDir.resolve(aName), String.join("\n", aLines) + "\n",
                StandardCharsets.UTF_8);
    }


    /** End to end: what the installer writes is what the store binds. */
    @Test
    void whatIsInstalledIsWhatTheStoreLoads(@TempDir Path dir) throws IOException
    {
        install(dir, "medrt", "2026.07.06", false);

        assertEquals("2026.07.06", DictionaryStore.load(dir, Map.of()).versionOf("medrt"));
    }

    // ------------------------------------------------------------------
    // Dry run (Phase 6b): the full pipeline minus every write
    // ------------------------------------------------------------------


    /**
     * A dry run converts and validates exactly like a real install — so its report is trustworthy —
     * but writes <b>nothing</b>: no document, no licence, no manifest entry.
     */
    @Test
    void aDryRunReportsTheInstallButWritesNothing(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(dir, true);

        String version = installer.install(source(dir),
                converter("medrt", "2026.07.06", medrtJson("A", "N1")), "licence", false);

        assertEquals("2026.07.06", version, "the report says what a real run would do");
        assertEquals(Map.of("medrt", "2026.07.06"), installer.getReport().getInstalled());
        assertFalse(Files.exists(dir.resolve("medrt")), "no document directory");
        assertFalse(Files.exists(dir.resolve(DictionaryStore.MANIFEST)), "no manifest");
    }


    /** A dry run still validates, so a broken conversion is reported as skipped, not installed. */
    @Test
    void aDryRunStillValidates(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(dir, true);

        assertNull(installer.install(source(dir),
                converter("unii", "4Aug2026", "{\"levels\":{\"UNII\":{\"X\":\"X\"}}}"), null,
                false));
        assertEquals(1, installer.getReport().getSkipped().size());
    }

    // ------------------------------------------------------------------
    // SOURCES.md and extra licence documents (Phase 7a)
    // ------------------------------------------------------------------


    /** Extra licence documents — LOINC's verbatim notice — travel into {@code LICENSES/} too. */
    @Test
    void extraLicenceFilesTravelWithTheData(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(dir);

        installer.install(source(dir), converter("medrt", "2026.07.06", medrtJson("A", "N1")),
                "main notice", Map.of("EXTRA_notice.txt", "verbatim extra text"), false);

        Path licences = dir.resolve("medrt").resolve("2026.07.06").resolve("LICENSES");
        assertEquals("verbatim extra text", Files.readString(licences.resolve("EXTRA_notice.txt")));
        assertEquals("main notice", Files.readString(licences.resolve("MEDRT.txt")),
                "the main notice is still written beside it");
    }


    /**
     * {@code SOURCES.md} records the raw artefact's SHA-256 per type, and an install of one type
     * never rewrites another type's section.
     */
    @Test
    void sourcesFileRecordsTheShaAndDoesNotClobberASibling(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(dir);
        installer.install(
                sourceWithArtefacts(dir, "https://example.test/medrt",
                        new DictionarySource.Artefact("MEDRT.txt", "https://example.test/m.txt",
                                "aa11")),
                converter("medrt", "2026.07.06", medrtJson("A", "N1")), null, false);
        installer.install(
                sourceWithArtefacts(dir, "https://example.test/whodrug",
                        new DictionarySource.Artefact("WHODrug_B3.zip",
                                "https://example.test/w.zip", "bb22")),
                converter("whodrug", "SEP_2020",
                        "{\"levels\":{\"PT\":{\"ASPIRIN\":\"ASPIRIN\"},"
                                + "\"ATC\":{\"ANALGESICS\":\"Analgesics\"},"
                                + "\"ATCCD\":{\"N02\":\"N02\"}},"
                                + "\"pairs\":{\"whodrug\":{\"ASPIRIN\":\"ASPIRIN\"}}}"),
                null, false);

        String sources = Files.readString(dir.resolve(DictionaryInstaller.SOURCES_FILE));
        assertTrue(sources.contains("## medrt"), sources);
        assertTrue(sources.contains("SHA-256 aa11"), sources);
        assertTrue(sources.contains("## whodrug"), sources);
        assertTrue(sources.contains("SHA-256 bb22"), sources);
        assertTrue(sources.contains("- Version: 2026.07.06"), sources);
        assertTrue(sources.contains("- Entries: "), "A5b: the written entry counts are recorded");
        assertTrue(sources.contains("levels.MEDRTCD: 1101"),
                "per-section counts, so a truncation is visible at a glance: " + sources);
        assertTrue(
                sources.contains(
                        "- Entries: levels.MEDRT: 1101; levels.MEDRTCD: 1101; pairs.medrt: 1101\n"),
                "every section the document carries, and none it does not: " + sources);
        assertTrue(
                installer.getReport().getWarnings().stream()
                        .anyMatch(w -> w.startsWith("medrt: the authority publishes no licence")),
                "an install without a licence says so: " + installer.getReport().getWarnings());

        // Reinstalling one type rewrites only its own section.
        installer.install(
                sourceWithArtefacts(dir, "https://example.test/medrt",
                        new DictionarySource.Artefact("MEDRT.txt", "https://example.test/m.txt",
                                "cc33")),
                converter("medrt", "2026.08.03", medrtJson("A", "N1")), null, false);
        String updated = Files.readString(dir.resolve(DictionaryInstaller.SOURCES_FILE));
        assertTrue(updated.contains("SHA-256 cc33"), updated);
        assertFalse(updated.contains("SHA-256 aa11"),
                "the type's old section is replaced, not accumulated: " + updated);
        assertTrue(updated.contains("SHA-256 bb22"),
                "the sibling type's section survives untouched: " + updated);
        assertEquals(1, updated.split("## medrt", -1).length - 1,
                "exactly one section per type: " + updated);
    }


    /**
     * A hand-edited {@code SOURCES.md} whose very first line opens this type's section still has
     * that section replaced in place — never a second one appended.
     */
    @Test
    void aSectionOnTheFirstLineIsReplacedNotDuplicated(@TempDir Path dir) throws IOException
    {
        Files.writeString(dir.resolve(DictionaryInstaller.SOURCES_FILE),
                "## medrt\n\n- Source: hand-written\n\n## whodrug\n\n- Source: kept\n");

        new DictionaryInstaller(dir).install(sourceWithArtefacts(dir, "https://example.test/m"),
                converter("medrt", "2026.07.06", medrtJson("A", "N1")), "licence", false);

        String sources = Files.readString(dir.resolve(DictionaryInstaller.SOURCES_FILE));
        assertEquals(1, sources.split("## medrt", -1).length - 1, sources);
        assertTrue(sources.startsWith("## medrt\n\n- Source: https://example.test/m\n"), sources);
        assertFalse(sources.contains("hand-written"), sources);
        assertTrue(sources.contains("## whodrug\n\n- Source: kept"), sources);
    }


    /** A dry run writes no {@code SOURCES.md} either. */
    @Test
    void aDryRunWritesNoSourcesFile(@TempDir Path dir) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(dir, true);
        installer.install(source(dir), converter("medrt", "2026.07.06", medrtJson("A", "N1")),
                "licence", false);

        assertFalse(Files.exists(dir.resolve(DictionaryInstaller.SOURCES_FILE)));
    }


    /**
     * Phase 8 — a conversion that replaced undecodable bytes must <b>say so</b>. The decoder
     * substitutes U+FFFD rather than aborting (one bad byte costs one term, not the whole
     * dictionary), and the installer surfaces the tally as a warning, because a substituted
     * character yields a term that passes the case contract and matches no real data.
     */
    @Test
    void replacedBytesDuringConversionAreSurfacedAsAWarning(@TempDir Path dir) throws IOException
    {
        Path rawFile = dir.resolve("raw.txt");
        // 'A' 0xFF 'B' LF 0xC3 LF — two undecodable sequences.
        Files.write(rawFile, new byte[]
        {
                0x41, (byte) 0xFF, 0x42, 0x0A, (byte) 0xC3, 0x0A
        });
        String json = medrtJson("A", "N1");
        DictionaryConverter converter = new DictionaryConverter()
        {

            @Override
            public String type()
            {
                return "medrt";
            }


            @Override
            public ObjectNode convert(Path aRawDir) throws IOException
            {
                try (var in = RawDictionaryFiles.reader(rawFile))
                {
                    assertEquals(2, in.lines().count(),
                            "exhaust the file the way a vendor converter would");
                }
                return (ObjectNode) MAPPER.readTree(json);
            }


            @Override
            public String versionOf(Path aRawDir)
            {
                return "2026.07.06";
            }
        };

        DictionaryInstaller installer = new DictionaryInstaller(dir);
        assertEquals("2026.07.06", installer.install(source(dir), converter, "licence", false));
        assertEquals(1, installer.getReport().getWarnings().size(),
                "the replacements are surfaced, exactly once");
        String warning = installer.getReport().getWarnings().get(0);
        assertTrue(warning.contains("medrt 2026.07.06"), warning);
        assertTrue(warning.contains("2 undecodable byte sequence(s)"), warning);
        assertTrue(warning.contains("U+FFFD"), warning);

        // the tally is per install: the next, clean install on this thread warns of nothing
        DictionaryInstaller clean = new DictionaryInstaller(dir);
        assertEquals("2026.07.06", clean.install(source(dir),
                converter("medrt", "2026.07.06", json), "licence", false));
        assertEquals(java.util.List.of(), clean.getReport().getWarnings());
    }


    private static DictionarySource sourceWithArtefacts(Path aDir, String aProvenance,
            DictionarySource.Artefact... aArtefacts)
    {
        return new DictionarySource()
        {

            @Override
            public Path resolve()
            {
                return aDir;
            }


            @Override
            public String provenance()
            {
                return aProvenance;
            }


            @Override
            public java.util.List<DictionarySource.Artefact> artefacts()
            {
                return java.util.List.of(aArtefacts);
            }


            @Override
            public void close()
            {
                // Nothing created, nothing to release.
            }
        };
    }

    // ------------------------------------------------------------------


    private static DictionaryInstaller install(Path aDir, String aType, String aVersion,
            boolean aSetDefault)
        throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(aDir);
        installer.install(source(aDir), converter(aType, aVersion, medrtJson("A", "N1")), "licence",
                aSetDefault);
        return installer;
    }


    private static Map<String, String> manifest(Path aDir) throws IOException
    {
        return MAPPER.readValue(Files.readAllBytes(aDir.resolve(DictionaryStore.MANIFEST)),
                MAPPER.getTypeFactory().constructMapType(java.util.LinkedHashMap.class,
                        String.class, String.class));
    }


    private static DictionarySource source(Path aDir)
    {
        return new LocalDictionarySource(aDir);
    }


    /**
     * A valid, floor-clearing medrt document (A5b: medrt requires ≥ 1 000 MEDRTCD entries) whose
     * distinguishing entry is {@code upper(aName) -> aName} decoded from {@code aNui} — so the
     * tests keep asserting on {@code "A"} / {@code "Changed"} exactly as before.
     */
    private static String medrtJson(String aName, String aNui)
    {
        StringBuilder names = new StringBuilder();
        StringBuilder codes = new StringBuilder();
        StringBuilder pairs = new StringBuilder();
        names.append('"').append(aName.toUpperCase(java.util.Locale.ROOT)).append("\":\"")
                .append(aName).append('"');
        codes.append('"').append(aNui).append("\":\"").append(aNui).append('"');
        pairs.append('"').append(aNui).append("\":\"").append(aName).append('"');
        for (int i = 0; i < 1_100; i++)
        {
            String name = "Filler " + i + " [EPC]";
            String nui = "N" + String.format(java.util.Locale.ROOT, "%09d", i);
            names.append(",\"").append(name.toUpperCase(java.util.Locale.ROOT)).append("\":\"")
                    .append(name).append('"');
            codes.append(",\"").append(nui).append("\":\"").append(nui).append('"');
            pairs.append(",\"").append(nui).append("\":\"").append(name).append('"');
        }
        return "{\"levels\":{\"MEDRT\":{" + names + "},\"MEDRTCD\":{" + codes + "}},"
                + "\"pairs\":{\"medrt\":{" + pairs + "}}}";
    }


    /**
     * A converter that returns a fixed document — the installer's behaviour is what is under test.
     */
    private static DictionaryConverter converter(String aType, String aVersion, String aJson)
    {
        return new DictionaryConverter()
        {

            @Override
            public String type()
            {
                return aType;
            }


            @Override
            public ObjectNode convert(Path aRawDir) throws IOException
            {
                return (ObjectNode) MAPPER.readTree(aJson);
            }


            @Override
            public String versionOf(Path aRawDir)
            {
                return aVersion;
            }
        };
    }

}
