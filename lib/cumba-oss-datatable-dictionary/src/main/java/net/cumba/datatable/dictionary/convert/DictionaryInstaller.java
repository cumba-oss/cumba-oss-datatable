package net.cumba.datatable.dictionary.convert;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import net.cumba.datatable.dictionary.house.DictionaryStore;
import net.cumba.datatable.dictionary.house.DictionaryStoreReader;
import net.cumba.datatable.dictionary.house.HouseDictionaryReader;
import net.cumba.datatable.dictionary.house.HouseFormatValidator;
import net.cumba.datatable.dictionary.house.ValueMapDictionary;
import org.jspecify.annotations.Nullable;

/**
 * Installs one dictionary into the store: acquire &rarr; convert &rarr; <b>validate</b> &rarr;
 * write, plus its licence documents, its entry in the selection manifest, and its provenance
 * section in {@value #SOURCES_FILE}.
 *
 * <p>
 * <b>Validation is not optional and happens before the write.</b> A converted document that fails
 * either half of {@link HouseFormatValidator} is never written, because both failure modes are
 * silent at run time: a case-contract breach makes rules fire on conformant data, and an
 * incompleteness makes them answer nothing while still reporting the dictionary as available. An
 * installer that wrote first and checked later would be handing the operator exactly the artefact
 * this design exists to prevent.
 * </p>
 *
 * <p>
 * <b>Manifest discipline.</b> The installer writes a {@code selected-versions.json} entry only when
 * the type has none, unless {@code setDefault} is given. Adding a newer MedDRA therefore never
 * silently re-points a study that already validates — changing the bound version stays a deliberate
 * act, which is the same property the store's no-fallback rule protects.
 * </p>
 */
public final class DictionaryInstaller
{

    /**
     * The store-root provenance record: per installed dictionary type, where the raw distribution
     * came from, its release version, the retrieval date, and the SHA-256 of each raw artefact.
     * Updated per install — one section per type, so installing one dictionary never rewrites
     * another's entry.
     */
    public static final String SOURCES_FILE = "SOURCES.md";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * The selection manifest's printer: Jackson's default with a {@code \n} object indenter. LF on
     * every platform, like the sources file ({@code recordSource}): the default indenter ends lines
     * with the JVM's line separator, CRLF on Windows.
     */
    private static final DefaultPrettyPrinter LF_PRINTER = new DefaultPrettyPrinter()
            .withObjectIndenter(new DefaultIndenter("  ", "\n"));

    /** Above this many bytes the document is written gzipped rather than plain. */
    private static final long GZIP_THRESHOLD_BYTES = 1_000_000L;

    private final Path storeDir;

    private final boolean dryRun;

    private final boolean skipInstalled;

    private final InstallReport report = new InstallReport();

    /**
     * An installer that writes into {@code aStoreDir} (no dry run, installed versions are
     * re-installed).
     *
     * @param aStoreDir
     *            the dictionary store root; created on the first write when it does not exist
     */
    public DictionaryInstaller(Path aStoreDir)
    {
        this(aStoreDir, false);
    }


    /**
     * @param aDryRun
     *            when {@code true}, acquire, convert and <b>validate</b> exactly as a real install
     *            would — so a dry run's report is trustworthy — but write nothing: no document, no
     *            licence, no manifest entry, not even the store directory itself
     */
    public DictionaryInstaller(Path aStoreDir, boolean aDryRun)
    {
        this(aStoreDir, aDryRun, false);
    }


    /**
     * @param aDryRun
     *            when {@code true}, acquire, convert and <b>validate</b> exactly as a real install
     *            would — so a dry run's report is trustworthy — but write nothing
     * @param aSkipInstalled
     *            when {@code true}, a type whose resolved version is already present in the store
     *            is reported as skipped and left byte-for-byte alone — no conversion, no
     *            re-validation, no manifest touch. This is what makes a container entrypoint's
     *            boot-time auto-convert idempotent (D11): converting the same mounted distribution
     *            on every start would rewrite identical content, churn file mtimes (invalidating
     *            the D8 cache for nothing) and delay start-up. The check runs after
     *            {@link DictionarySource#resolve()}, because the version is read from the resolved
     *            artefact — a download source is therefore still fetched before the skip decides.
     */
    public DictionaryInstaller(Path aStoreDir, boolean aDryRun, boolean aSkipInstalled)
    {
        this.storeDir = aStoreDir;
        this.dryRun = aDryRun;
        this.skipInstalled = aSkipInstalled;
    }


    public InstallReport getReport()
    {
        return report;
    }


    /**
     * Installs one dictionary.
     *
     * @param aSource
     *            where the raw distribution comes from; closed by this method
     * @param aConverter
     *            the vendor-format reader for this dictionary type
     * @param aLicence
     *            the licence or terms-of-use text to write beside the data, or {@code null} when
     *            the authority publishes none (recorded as such in the report)
     * @param aSetDefault
     *            overwrite an existing manifest entry for this type
     * @return the installed version, or {@code null} when nothing was written
     */
    public @Nullable String install(DictionarySource aSource, DictionaryConverter aConverter,
            @Nullable String aLicence, boolean aSetDefault)
        throws IOException
    {
        return install(aSource, aConverter, aLicence, Map.of(), aSetDefault);
    }


    /**
     * Installs one dictionary, with additional licence documents beside the main notice.
     *
     * @param aSource
     *            where the raw distribution comes from; closed by this method
     * @param aConverter
     *            the vendor-format reader for this dictionary type
     * @param aLicence
     *            the licence or terms-of-use text to write beside the data, or {@code null} when
     *            the authority publishes none (recorded as such in the report)
     * @param aExtraLicenceFiles
     *            further documents to write into the {@code LICENSES} directory, keyed by plain
     *            file name — e.g. LOINC's verbatim required notice, which must ship as its own file
     *            rather than folded into the main notice
     * @param aSetDefault
     *            overwrite an existing manifest entry for this type — {@link Selection#ALWAYS}, the
     *            CLI's deliberate {@code --set-default} (also for a version already installed);
     *            {@code false} is {@link Selection#KEEP}
     * @return the installed version, or {@code null} when nothing was written
     */
    public @Nullable String install(DictionarySource aSource, DictionaryConverter aConverter,
            @Nullable String aLicence, Map<String, String> aExtraLicenceFiles, boolean aSetDefault)
        throws IOException
    {
        return install(aSource, aConverter, aLicence, aExtraLicenceFiles,
                aSetDefault ? Selection.ALWAYS : Selection.KEEP);
    }

    /**
     * What an install does to an existing {@code selected-versions.json} entry of its type (a type
     * without one is always bound to the version installed).
     */
    public enum Selection
    {
        /** Leave an existing entry alone (the default). */
        KEEP,

        /**
         * Rebind to the version installed when the store did not hold it yet; a RE-install of a
         * version already in the store never moves the selection (B-T review lane 2 MED-1, DF19):
         * the dictionary manager's "make each newly installed version the default" box is ticked by
         * default, and its house-format-1 note invites exactly such a re-install.
         */
        NEW_VERSION,

        /** Rebind to the version installed, whether or not it was installed before. */
        ALWAYS
    }

    /**
     * Installs one dictionary, with additional licence documents beside the main notice and an
     * explicit {@link Selection}.
     *
     * @param aSource
     *            where the raw distribution comes from; closed by this method
     * @param aConverter
     *            the vendor-format reader for this dictionary type
     * @param aLicence
     *            the licence or terms-of-use text, or {@code null}
     * @param aExtraLicenceFiles
     *            further documents to write into the {@code LICENSES} directory
     * @param aSelection
     *            what happens to an existing manifest entry for this type
     * @return the installed version, or {@code null} when nothing was written
     * @throws IOException
     *             when the store cannot be written
     */
    public @Nullable String install(DictionarySource aSource, DictionaryConverter aConverter,
            @Nullable String aLicence, Map<String, String> aExtraLicenceFiles, Selection aSelection)
        throws IOException
    {
        return install(aSource, aConverter, aLicence, aExtraLicenceFiles, aSelection, null);
    }


    /**
     * Installs one dictionary that must declare an expected version — a re-install offered for an
     * installed version from its recorded source (owner ruling OQ4 (a)). The check is this
     * install's own version read, so nothing can change between the check and the conversion
     * (confirmation look LOW-1).
     *
     * @param aSource
     *            where the raw distribution comes from; closed by this method
     * @param aConverter
     *            the vendor-format reader for this dictionary type
     * @param aLicence
     *            the licence or terms-of-use text, or {@code null}
     * @param aExtraLicenceFiles
     *            further documents to write into the {@code LICENSES} directory
     * @param aSelection
     *            what happens to an existing manifest entry for this type
     * @param aExpectedVersion
     *            the version the distribution must declare, else nothing is read further or written
     *            and the refusal is reported as skipped; {@code null} expects none
     * @return the installed version, or {@code null} when nothing was written
     * @throws IOException
     *             when the store cannot be written
     */
    public @Nullable String install(DictionarySource aSource, DictionaryConverter aConverter,
            @Nullable String aLicence, Map<String, String> aExtraLicenceFiles, Selection aSelection,
            @Nullable String aExpectedVersion)
        throws IOException
    {
        try
        {
            return installChecked(aSource, aConverter, aLicence, aExtraLicenceFiles, aSelection,
                    aExpectedVersion);
        }
        finally
        {
            // confirmation look LOW-4: the read record serves this install only — never left on a
            // long-lived thread
            RawDictionaryFiles.resetReadFiles();
        }
    }


    private @Nullable String installChecked(DictionarySource aSource,
            DictionaryConverter aConverter, @Nullable String aLicence,
            Map<String, String> aExtraLicenceFiles, Selection aSelection,
            @Nullable String aExpectedVersion)
        throws IOException
    {
        String type = aConverter.type().toLowerCase(Locale.ROOT);
        try (DictionarySource source = aSource)
        {
            Path raw = source.resolve();
            // Phase 8: the raw files are decoded with undecodable bytes REPLACED rather than
            // aborting the conversion — but never silently. Tally from here so version reading
            // and conversion are both covered. The dropped-term tally follows the same shape.
            RawDictionaryFiles.resetReplacementCount();
            RawDictionaryFiles.resetDroppedTermCount();
            // owner ruling OQ4 (b): the files read from here on are what a local source
            // fingerprints into SOURCES.md
            RawDictionaryFiles.resetReadFiles();
            String version = aConverter.versionOf(raw);
            if (aExpectedVersion != null && !aExpectedVersion.equals(version))
            {
                report.skipped(type + ": NOT re-installed: the folder " + source.provenance()
                        + " now declares "
                        + (version.isBlank() ? "no readable version" : "version " + version)
                        + ", not " + aExpectedVersion
                        + ", the installed version this re-install was offered for — nothing was"
                        + " written. Choose the folder again to install what it holds.");
                return null;
            }
            if (version.isBlank())
            {
                report.skipped(type + ": the distribution declares no version, so it cannot be "
                        + "installed into a versioned store");
                return null;
            }
            if (!isValidVersionToken(version))
            {
                report.skipped(type + ": the distribution declares the version '" + version
                        + "', which is not a usable store version token (allowed: "
                        + DictionaryStoreReader.VERSION_TOKEN_SHAPE
                        + ", and neither '.' nor '..'); it would become "
                        + "a directory name and manifest key that cannot be typed back or, worse, "
                        + "escapes the store — NOT installed. Fix the raw distribution's version "
                        + "declaration.");
                return null;
            }
            if (skipInstalled && alreadyInstalled(type, version))
            {
                report.skipped(type + " " + version + ": already installed"
                        + predatesLltNote(type, version) + " — left as-is (--skip-installed)");
                return null;
            }
            ObjectNode doc = aConverter.convert(raw);
            long replaced = RawDictionaryFiles.replacementCount();
            if (replaced > 0)
            {
                // A replaced byte costs one term instead of the whole dictionary — but a
                // substituted character yields a term that passes the case contract and matches
                // no real data, so the operator must be told it happened.
                report.warning(type + " " + version + ": " + replaced + " undecodable byte "
                        + "sequence(s) in the raw distribution were replaced with U+FFFD during "
                        + "conversion; every affected term differs from the vendor's spelling and "
                        + "will match no real data. Check the raw files' encoding and re-install.");
            }
            long dropped = RawDictionaryFiles.droppedTermCount();
            if (dropped > 0)
            {
                // Refusing a case-colliding spelling is correct (rewriting it would assert a form
                // the vendor never wrote) — but a concept whose only spelling was refused is now
                // code-only, so data reporting it will be flagged although the vendor publishes
                // it. The operator must be able to see that it happened.
                report.warning(type + " " + version + ": " + dropped + " term spelling(s) were "
                        + "not published because their case collides with an already-published "
                        + "term; each refused spelling is absent from its name level and pairs "
                        + "registry, so submitted data carrying it will be flagged as invalid.");
            }
            doc = withHeaderFirst(doc, type, version, source.provenance());

            List<String> violations = HouseFormatValidator.validate(type, doc);
            if (!violations.isEmpty())
            {
                report.skipped(type + " " + version + ": NOT written — the converted dictionary "
                        + "failed validation (" + violations.size() + " violation(s)); first: "
                        + violations.get(0));
                violations.forEach(report::warning);
                return null;
            }
            // A5b — the cardinality floors are ADVISORY: a heuristic bound over hand-calibrated
            // release sizes must warn loudly, not hard-refuse a lawful release it was not
            // calibrated on. The entry counts also land in SOURCES.md via recordSource.
            for (String suspicion : HouseFormatValidator.cardinalityViolations(type, doc))
            {
                report.warning(suspicion + " — installed anyway; verify the raw files before "
                        + "trusting a validation run against this dictionary");
            }
            // runbook W4 DI2, advisory since the W4 fold (R5 P3-D2, Q3: "is reported"): a file
            // without a level of hierarchy_by_level installs — its membership and pair rules
            // answer — and the hierarchy rules reading that level SKIP at run time
            for (String gap : HouseFormatValidator.levelScopedHierarchyGaps(type, doc))
            {
                report.warning(gap + " \u2014 installed anyway; its membership and pair rules"
                        + " answer");
            }
            // house format 2: a decodes level the converter should emit but did not (the W4
            // stale-file shape) installs — membership answers — and the code column shows no label
            for (String gap : HouseFormatValidator.decodesGaps(type, doc))
            {
                report.warning(gap + " \u2014 installed anyway; membership answers");
            }
            if (!dryRun)
            {
                // B-T review lane 2 MED-1 (DF19): under NEW_VERSION a RE-install of a version the
                // store already holds never moves the selection
                boolean rebind = aSelection == Selection.ALWAYS
                        || (aSelection == Selection.NEW_VERSION
                                && !alreadyInstalled(type, version));
                // fingerprinted BEFORE anything is written: a local source hashes the files the
                // converter read, and a failure there must leave the store untouched
                List<DictionarySource.Artefact> artefacts = source.artefacts();
                write(type, version, doc, aLicence, aExtraLicenceFiles);
                recordSelection(type, version, rebind, aSelection == Selection.NEW_VERSION);
                recordSource(type, version, source, artefacts, doc);
            }
            report.installed(type, version);
            return version;
        }
    }


    /**
     * Whether {@code aVersion} may become a store path segment and manifest key. Conservative by
     * design: the six vendor version vocabularies ({@code 27.0}, {@code SEP_2020},
     * {@code 2026.07.06}, {@code 4Aug2026}, {@code 2.80}, {@code 20240901}) all fit, while
     * everything a converter can be fooled into returning by a malformed vendor file — a whole
     * prose line, a BOM, spaces, parentheses, path separators, {@code ..} — is rejected with a
     * message instead of becoming an untypeable (or traversing) directory name. The one definition
     * is {@link DictionaryStoreReader#isValidVersionToken}, which the <em>select</em> side applies
     * to a requested version (it may come from a define.xml, i.e. from study data); this delegates
     * (B-T review lane 1 LOW-3: the {@code house} package no longer imports {@code convert}).
     */
    public static boolean isValidVersionToken(String aVersion)
    {
        return DictionaryStoreReader.isValidVersionToken(aVersion);
    }


    /**
     * The converted document with the header fields in front of the sections: {@code type},
     * {@code version}, {@code source}, {@code retrieved} (UTC, not the machine's zone: a provenance
     * record must mean the same thing wherever it is read back) and {@code house_format} 3
     * (PLAN-dictionary-backed-formats B2: every file this installer writes may carry the decodes
     * section; a reader of format 1 ignores the field and the section.
     * PLAN-engine-corpus-unowned-gaps UG-D3: format 3 adds MedDRA's LLT levels; one format is
     * stamped for every type, F5-10, so an older reader notes a newer installer on a file whose
     * sections it all knows — harmless). Header first since the B-T fold (review lane 2 MED-2): a
     * header read then stops after the five fields instead of walking a multi-MB file to its end.
     */
    private static ObjectNode withHeaderFirst(ObjectNode aDoc, String aType, String aVersion,
            String aSource)
    {
        ObjectNode out = MAPPER.createObjectNode();
        out.put("type", aType);
        out.put("version", aVersion);
        out.put("source", aSource);
        out.put("retrieved", LocalDate.now(ZoneOffset.UTC).toString());
        out.put(ValueMapDictionary.HOUSE_FORMAT, ValueMapDictionary.HOUSE_FORMAT_3);
        for (Map.Entry<String, JsonNode> e : aDoc.properties())
        {
            if (!out.has(e.getKey()))
            {
                out.set(e.getKey(), e.getValue());
            }
        }
        return out;
    }


    /**
     * Whether {@code <store>/<type>/<version>/} already holds a dictionary file — the presence test
     * the CLI's post-install verification uses, so "installed" means the same thing on both sides
     * of the skip.
     */
    private boolean alreadyInstalled(String aType, String aVersion)
    {
        Path dir = storeDir.resolve(aType).resolve(aVersion);
        return Files.isRegularFile(dir.resolve(aType + ".json"))
                || Files.isRegularFile(dir.resolve(aType + ".json.gz"));
    }


    /**
     * UG-D3: the note a {@code --skip-installed} skip of an installed MedDRA file below house
     * format 3 carries — that file runs no LLT check, and the remedy is a re-install without the
     * flag (the skip itself stands: the flag keeps its meaning). Empty for any other file, and for
     * a file whose header cannot be read (the skip line then reads as it always did).
     */
    private String predatesLltNote(String aType, String aVersion)
    {
        if (!"meddra".equals(aType))
        {
            return "";
        }
        Path dir = storeDir.resolve(aType).resolve(aVersion);
        Path file = Files.isRegularFile(dir.resolve(aType + ".json")) ? dir.resolve(aType + ".json")
                : dir.resolve(aType + ".json.gz");
        int houseFormat;
        try
        {
            houseFormat = HouseDictionaryReader.readHeader(file).houseFormat();
        }
        catch (IOException e)
        {
            return "";
        }
        return houseFormat < ValueMapDictionary.HOUSE_FORMAT_3
                ? " (house format " + houseFormat
                        + ": no LLT checks; re-install without --skip-installed)"
                : "";
    }


    /** Writes the document, and the licence beside it, under {@code <store>/<type>/<version>/}. */
    private void write(String aType, String aVersion, ObjectNode aDoc, @Nullable String aLicence,
            Map<String, String> aExtraLicenceFiles)
        throws IOException
    {
        Path dir = Files.createDirectories(storeDir.resolve(aType).resolve(aVersion));
        byte[] json = MAPPER.writeValueAsBytes(aDoc);
        if (json.length > GZIP_THRESHOLD_BYTES)
        {
            ByteArrayOutputStream gz = new ByteArrayOutputStream(json.length / 8);
            try (OutputStream out = new GZIPOutputStream(gz))
            {
                out.write(json);
            }
            writeAtomically(dir, aType + ".json.gz", gz.toByteArray());
            Files.deleteIfExists(dir.resolve(aType + ".json"));
        }
        else
        {
            writeAtomically(dir, aType + ".json", json);
            Files.deleteIfExists(dir.resolve(aType + ".json.gz"));
        }
        Path licences = Files.createDirectories(dir.resolve("LICENSES"));
        if (aLicence != null && !aLicence.isBlank())
        {
            Files.writeString(licences.resolve(aType.toUpperCase(Locale.ROOT) + ".txt"), aLicence,
                    StandardCharsets.UTF_8);
        }
        else
        {
            report.warning(aType + ": the authority publishes no licence or terms-of-use document; "
                    + "none was written. Record the basis for your own use of this data.");
        }
        for (Map.Entry<String, String> extra : aExtraLicenceFiles.entrySet())
        {
            String fileName = extra.getKey();
            if (fileName.contains("/") || fileName.contains("\\"))
            {
                throw new IllegalArgumentException(
                        "an extra licence file must be a plain file name: " + fileName);
            }
            Files.writeString(licences.resolve(fileName), extra.getValue(), StandardCharsets.UTF_8);
        }
    }


    /**
     * Writes {@code aBytes} to {@code <aName>.tmp} beside the target and moves it into place
     * atomically (confirmation look LOW-3): a write that fails or is killed leaves the previous
     * file intact — a truncated file would otherwise read as house format 2, its header coming
     * first — and a failed temporary file is removed.
     */
    private static void writeAtomically(Path aDir, String aName, byte[] aBytes) throws IOException
    {
        Path tmp = aDir.resolve(aName + ".tmp");
        try
        {
            Files.write(tmp, aBytes);
            Files.move(tmp, aDir.resolve(aName), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        }
        catch (IOException | RuntimeException e)
        {
            try
            {
                Files.deleteIfExists(tmp);
            }
            catch (IOException suppressed)
            {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
    }


    /**
     * Rewrites this type's section of {@value #SOURCES_FILE}, leaving every other type's section
     * byte-for-byte alone. The provenance and artefact fingerprints must be captured while the
     * source is still open, which is why this runs inside {@code install}'s try-with-resources.
     */
    private void recordSource(String aType, String aVersion, DictionarySource aSource,
            List<DictionarySource.Artefact> aArtefacts, ObjectNode aDoc)
        throws IOException
    {
        Path file = storeDir.resolve(SOURCES_FILE);
        List<String> section = new ArrayList<>();
        section.add("## " + aType);
        section.add("");
        section.add("- Source: " + aSource.provenance());
        section.add("- Version: " + aVersion);
        // The written entry counts, so an operator can see at a glance whether an install is
        // release-sized (levels.PT: 25391) or suspiciously small (levels.PT: 200).
        section.add("- Entries: " + entryCountsOf(aDoc));
        // UTC, not the machine's zone: a provenance record must mean the same thing wherever it
        // is read back.
        section.add("- Retrieved: " + LocalDate.now(ZoneOffset.UTC) + " (UTC)");
        for (DictionarySource.Artefact artefact : aArtefacts)
        {
            section.add("- Artefact: " + artefact.name() + " — SHA-256 " + artefact.sha256() + " — "
                    + artefact.url());
        }
        section.add("");
        List<String> lines;
        if (Files.isRegularFile(file))
        {
            lines = new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
        }
        else
        {
            lines = new ArrayList<>(List.of("# Dictionary sources", "",
                    "Written by the dictionary installer: one section per installed",
                    "dictionary type, rewritten on that type's next install and otherwise",
                    "left untouched.", ""));
        }
        // LF on every platform: Files.write(lines) would end lines with CRLF on Windows and so
        // rewrite every sibling section too
        Files.writeString(file,
                String.join("\n", withSectionReplaced(lines, "## " + aType, section)) + "\n",
                StandardCharsets.UTF_8);
    }


    /**
     * The document's entry counts, one clause per inner section, e.g.
     * {@code levels.PT: 25391; levels.PTCD: 25391; hierarchy_by_level.PT: 25391; hierarchy: 1737}.
     */
    private static String entryCountsOf(ObjectNode aDoc)
    {
        List<String> parts = new ArrayList<>();
        for (String sectionName : List.of("levels", "pairs", "attributes",
                ValueMapDictionary.HIERARCHY_BY_LEVEL))
        {
            JsonNode section = aDoc.path(sectionName);
            if (section.isObject())
            {
                for (Map.Entry<String, JsonNode> inner : section.properties())
                {
                    parts.add(sectionName + "." + inner.getKey() + ": " + inner.getValue().size());
                }
            }
        }
        JsonNode hierarchy = aDoc.path("hierarchy");
        if (hierarchy.isObject())
        {
            parts.add("hierarchy: " + hierarchy.size());
        }
        return parts.isEmpty() ? "none" : String.join("; ", parts);
    }


    /**
     * The lines with the section opened by {@code aHeading} replaced by {@code aSection} — a
     * section runs to the next {@code "## "} heading — or with {@code aSection} appended when no
     * such section exists yet.
     */
    private static List<String> withSectionReplaced(List<String> aLines, String aHeading,
            List<String> aSection)
    {
        int start = aLines.indexOf(aHeading);
        if (start < 0)
        {
            List<String> out = new ArrayList<>(aLines);
            out.addAll(aSection);
            return out;
        }
        int end = start + 1;
        while (end < aLines.size() && !aLines.get(end).startsWith("## "))
        {
            end++;
        }
        List<String> out = new ArrayList<>(aLines.subList(0, start));
        out.addAll(aSection);
        out.addAll(aLines.subList(end, aLines.size()));
        return out;
    }


    /**
     * Adds this type to the selection manifest, leaving an existing entry alone unless
     * {@code aRebind}; {@code aNewVersionOnly} words the kept selection for a re-install under
     * {@link Selection#NEW_VERSION} (DF19: re-installing an older release from its distribution
     * folder — the house-format-1 migration the dictionary manager invites, with "make each newly
     * installed version the default" ticked — must not silently change the release every run
     * binds).
     */
    private void recordSelection(String aType, String aVersion, boolean aRebind,
            boolean aNewVersionOnly)
        throws IOException
    {
        Path file = storeDir.resolve(DictionaryStore.MANIFEST);
        Map<String, String> selections = new LinkedHashMap<>();
        if (Files.isRegularFile(file))
        {
            JsonNode root = MAPPER.readTree(Files.readAllBytes(file));
            if (root.isObject())
            {
                for (Map.Entry<String, JsonNode> e : root.properties())
                {
                    selections.put(e.getKey(), e.getValue().asText());
                }
            }
        }
        String existing = selections.get(aType);
        if (existing != null && existing.equals(aVersion))
        {
            return;
        }
        if (existing != null && !aRebind && aNewVersionOnly)
        {
            report.warning(aType + ": re-installed " + aVersion + "; the selection stays "
                    + existing + " (a re-install never changes the selected version).");
            return;
        }
        if (existing != null && !aRebind)
        {
            report.warning(aType + ": kept the existing selection " + existing + "; " + aVersion
                    + " is installed but not bound. Pass --set-default to change it.");
            return;
        }
        selections.put(aType, aVersion);
        Files.write(file, MAPPER.writer(LF_PRINTER).writeValueAsBytes(selections));
    }

}
