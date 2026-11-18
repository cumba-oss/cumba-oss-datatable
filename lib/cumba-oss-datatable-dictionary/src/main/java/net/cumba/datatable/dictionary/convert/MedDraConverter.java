package net.cumba.datatable.dictionary.convert;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static net.cumba.datatable.dictionary.convert.RawDictionaryFiles.putAll;
import static net.cumba.datatable.dictionary.convert.RawDictionaryFiles.reader;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import net.cumba.datatable.dictionary.house.ValueMapDictionary;
import org.jspecify.annotations.Nullable;

/**
 * Converts a MedDRA {@code MedAscii} distribution into the house format.
 *
 * <h2>Input</h2>
 *
 * <p>
 * The {@code $}-delimited ASCII files: {@code llt.asc}, {@code pt.asc}, {@code hlt.asc},
 * {@code hlgt.asc}, {@code soc.asc} (field 0 the code, field 1 the name), {@code mdhier.asc} (the
 * PT&rarr;HLT&rarr;HLGT&rarr;SOC paths), and {@code meddra_release.asc} (field 0 the release, e.g.
 * {@code 27.0}). Each line is stripped of its leading and trailing {@code $} delimiters and then
 * split on {@code $}.
 * </p>
 *
 * <p>
 * <b>Every line is checked</b> (PLAN-whodrug-format-guard-and-c3 WD6 (a)); a blank or
 * delimiter-only line is no row, and any other line that fails a check aborts the conversion naming
 * the file and the line. A term file's line has at least two fields, field 0 an 8-digit code and a
 * non-blank field 1; an {@code mdhier.asc} row has at least 12 fields, 8-digit codes in fields 0-3
 * and {@code Y} or {@code N} in field 11.
 * </p>
 *
 * <p>
 * <b>Every code is checked against its level file</b> (P9, owner ruling 2026-11-02): an
 * {@code llt.asc} line's PT code (field 2) must be a code of {@code pt.asc}, and a <i>primary</i>
 * {@code mdhier.asc} row's PT, HLT, HLGT and SOC codes (fields 0-3) must be codes of
 * {@code pt.asc}, {@code hlt.asc}, {@code hlgt.asc} and {@code soc.asc}. The first miss aborts the
 * conversion naming the file, the line, the field, the missing code and the level file it should be
 * in. The check reads the code maps the level files already filled, never a file twice. A
 * non-primary row is checked for its shape only: nothing is published from it, and the obligation
 * for secondary paths is not confirmed against the (licensed) MedAscii format description.
 * </p>
 *
 * <h2>One preferred form per term <em>within a level</em>, enforced loudly</h2>
 *
 * <p>
 * Every name is published verbatim — 51 MedDRA rules read these levels and most compare
 * case-sensitively — and registered in a preferred-form table <b>per level file</b>. Two spellings
 * of one term <em>within one file</em> (a {@code pt.asc} carrying both {@code Headache} and
 * {@code HEADACHE}) cannot be represented — the house format admits one preferred form per term
 * within a level, and silently picking either spelling would make the rules reading that level fire
 * on conformant data — so such a conflict aborts the conversion with an exception naming both
 * spellings. A divergence <em>across</em> files (an LLT {@code HEADACHE} against a PT
 * {@code Headache}) is legitimate and preserved: the engine consults only the level a rule's
 * {@code dictionary_term_type} names, so each level answers with its own vendor spelling (owner
 * ruling — the cross-level clause had no engine backing).
 * </p>
 *
 * <h2>⛔ The hierarchy is primary-path only, keyed at HLT and HLGT</h2>
 *
 * <p>
 * {@code hierarchy} is built exclusively from {@code mdhier.asc} rows whose {@code primary_soc_fg}
 * (field 11) is {@code Y}, keyed at the <b>HLT name</b> and the <b>HLGT name</b>, each mapping to
 * the distinct SOC names reached on those primary rows. The two rules that read it —
 * {@code CDISC-CG0460} and {@code CDISC-CG0461} — check {@code --SOC}, which SDTM defines as the
 * <i>primary</i> system organ class: a full closure would additionally admit every secondary SOC,
 * so a row coded against a secondary SOC would resolve and the rules could never fire — silently,
 * which is the defect this construction exists to prevent. This bare-name map is the <b>legacy</b>
 * shape and stays exactly as it was (HLT and HLGT names only, the levels merged under one key), so
 * every reader of a file written before DI1 answers as before.
 * </p>
 *
 * <h2>The level-scoped hierarchy — {@code hierarchy_by_level} (runbook W2 DI1)</h2>
 *
 * <p>
 * Beside it, from the same primary rows, the converter writes the primary path keyed <b>per
 * level</b> ({@code PLAN-engine-gap-dict-unsupported} §4.1, §5.1 Q1/Q2): a PT name &rarr; its
 * primary HLT, HLGT and SOC names, a PT code ({@code PTCD}, field 0 of {@code mdhier.asc}) &rarr;
 * their codes; an HLT &rarr; the HLGTs and SOCs, an HLGT &rarr; the SOCs it reaches on primary rows
 * (a set — an HLT can sit under several HLGTs). A PT has exactly one primary row, so its lists hold
 * one term each. A name may recur at several levels — a PT can also be an HLT and an LLT (owner
 * fact, 2026-10-08) — and each level keeps its own entry; the engine reads the level of the
 * variable ({@code ValueMapDictionary.onHierarchyPath} with levels). Codes are code-like
 * identifiers, never words, and sit at their own {@code *CD} levels.
 * </p>
 *
 * <p>
 * <b>The LLT levels — house format 3</b> (PLAN-engine-corpus-unowned-gaps UG-5, UG-D3 / UG-D4; the
 * owner reversed the R5 PB-M1 non-build on 2026-11-03): {@code LLT[name] = {PT: [pt name]}} and
 * {@code LLTCD[code] = {PTCD: [pt code]}}, from {@code llt.asc} field 2 — each LLT under its ONE
 * PT, never the full path; an LLT read reaches HLT, HLGT and SOC through the PT's own entry
 * ({@code LevelScopedHierarchy}'s chain). Keyed per level because a PT name can also be an LLT name
 * (owner fact): the LLT {@code Gamma} under the PT {@code Alpha} is not the PT {@code Gamma}. Cost,
 * measured by {@code MeddraLltLevelHeapProbeTest} on a synthetic release at MedDRA 28.1's published
 * counts (27 163 PTs, 90 471 LLTs; no licensed release on the build machine, OM-2): the LLT level
 * makes the engine's load retain about 11 MB more, and about 26 MB more once the case-folded twin a
 * {@code case_sensitive=false} read builds exists; the file grows by about 10 MB. (Only the delta
 * is stated: the absolute heap of a load moves with what else it keeps, e.g. the {@code LLTCD}
 * decode pairs {@code ValueMapDictionary} holds since PLAN-corej-engine-cdash-metadata, +3.3 MB.) A
 * file installed before house format 3 has no LLT level: a hierarchy rule reading {@code --LLT} /
 * {@code --LLTCD} reports SKIPPED with the re-install reason
 * ({@code RuntimeDictionaryProvider.hierarchyGapDetail}; there is no bare-name fallback for MedDRA,
 * {@code ValueMapDictionary.onHierarchyPath}).
 * </p>
 *
 * <p>
 * The names in the hierarchy come from the level files' own code&rarr;name maps (and therefore
 * carry each level's preferred form), never from {@code mdhier.asc}'s denormalised name columns, so
 * a case divergence between the files cannot produce an unresolvable ancestor.
 * </p>
 *
 * <h2>House format 2: {@code decodes} — code &rarr; name per code level (DF23)</h2>
 *
 * <p>
 * The five level files already pair every code with its name (field 0 &rarr; field 1); house format
 * 1 wrote them as two unrelated level maps and dropped the pairing. The converter now also writes
 * {@code decodes.LLTCD}, {@code PTCD}, {@code HLTCD}, {@code HLGTCD} and {@code SOCCD}: code (the
 * {@code *CD} level's preferred form, i.e. the code itself) &rarr; name (exactly as the name level
 * publishes it — the within-level case contract above guarantees one spelling), so a code column
 * shows its term (PLAN-dictionary-backed-formats B2). ⛔ The maps go into {@code decodes}, never
 * into {@code pairs}: the engine's scanning pair lookups ({@code ValueMapDictionary.codeDecodePair}
 * / {@code hasDecode}) fall through every {@code pairs} registry of the type, so a MedDRA code
 * registry there would answer a pair <b>across levels</b> — an LLT code with that LLT's name in
 * {@code AEPTCD} / {@code AEDECOD} (a mis-coded PT) would pass as a PT pair; {@code decodes} is out
 * of their reach by construction.
 * </p>
 *
 * <p>
 * The engine reads MedDRA's code&harr;term pairs <b>level-scoped</b> from these maps instead
 * ({@code PLAN-meddra-code-term-pairs}, owner rulings MP-Q1 (a′) / MP-Q2 (b) / MP-Q3 (a),
 * 2026-10-24): {@code ValueMapDictionary.codeDecodePairAt} reads {@code decodes.<codeLevel>} only,
 * the level bound from the code column's name, and the engine's load holds the {@code decodes} of
 * the five code levels ({@code ValueMapDictionary.enginePairLevels};
 * {@code PLAN-corej-engine-cdash-metadata} E-11 — {@code PTCD} alone before it). A file without
 * {@code decodes} (house format 1) answers no MedDRA pair until it is re-installed.
 * </p>
 *
 * <h2>Version</h2>
 *
 * <p>
 * Field 0 of the first non-blank line of {@code meddra_release.asc}, or the empty string when the
 * file is absent — which the installer treats as "not installable", never as a guess.
 * </p>
 */
public final class MedDraConverter implements DictionaryConverter
{

    private static final String RELEASE_FILE = "meddra_release.asc";

    private static final String HIERARCHY_FILE = "mdhier.asc";

    private static final String PRIMARY_FLAG = "Y";

    private static final int PT_CODE_AT = 0;

    private static final int HLT_CODE_AT = 1;

    private static final int HLGT_CODE_AT = 2;

    private static final int SOC_CODE_AT = 3;

    private static final int PRIMARY_FLAG_AT = 11;

    /** {@code llt.asc}'s field naming the LLT's PT. */
    private static final int LLT_PT_CODE_AT = 2;

    /** A MedDRA code: eight digits. */
    private static final Pattern CODE_SHAPE = Pattern.compile("\\d{8}");

    /**
     * The level names, as the {@code levels} and {@code hierarchy_by_level} sections spell them.
     */
    private static final String LLT = "LLT";

    private static final String PT = "PT";

    private static final String HLT = "HLT";

    private static final String HLGT = "HLGT";

    private static final String SOC = "SOC";

    private static final String CODE = "CD";

    @Override
    public String type()
    {
        return "meddra";
    }


    @Override
    public ObjectNode convert(Path aRawDir) throws IOException
    {
        // pt.asc first: llt.asc's PT codes are checked against it while llt.asc is read (P9)
        Map<String, String> ptByCode = readTerms(aRawDir, PT, null, null);
        Map<String, String> ptCodeByLltCode = new LinkedHashMap<>();
        Map<String, String> lltByCode = readTerms(aRawDir, LLT, ptByCode, ptCodeByLltCode);
        Map<String, String> hltByCode = readTerms(aRawDir, HLT, null, null);
        Map<String, String> hlgtByCode = readTerms(aRawDir, HLGT, null, null);
        Map<String, String> socByCode = readTerms(aRawDir, SOC, null, null);

        ObjectNode root = JsonNodeFactory.instance.objectNode();
        ObjectNode levels = root.putObject("levels");
        putLevel(levels, LLT, lltByCode);
        putLevel(levels, PT, ptByCode);
        putLevel(levels, HLT, hltByCode);
        putLevel(levels, HLGT, hlgtByCode);
        putLevel(levels, SOC, socByCode);
        ObjectNode decodes = root.putObject(ValueMapDictionary.DECODES);
        putAll(decodes.putObject(LLT + CODE), lltByCode);
        putAll(decodes.putObject(PT + CODE), ptByCode);
        putAll(decodes.putObject(HLT + CODE), hltByCode);
        putAll(decodes.putObject(HLGT + CODE), hlgtByCode);
        putAll(decodes.putObject(SOC + CODE), socByCode);

        PrimaryPaths paths = primaryPaths(aRawDir, ptByCode, hltByCode, hlgtByCode, socByCode);
        ObjectNode hierarchy = root.putObject("hierarchy");
        for (Map.Entry<String, Set<String>> e : paths.socsByName().entrySet())
        {
            ArrayNode ancestors = hierarchy.putArray(e.getKey());
            e.getValue().forEach(ancestors::add);
        }
        Map<String, Map<String, Map<String, Set<String>>>> byLevel = paths.byLevel();
        addLltLinks(byLevel, lltByCode, ptCodeByLltCode, ptByCode);
        ObjectNode scoped = root.putObject(ValueMapDictionary.HIERARCHY_BY_LEVEL);
        for (Map.Entry<String, Map<String, Map<String, Set<String>>>> level : byLevel.entrySet())
        {
            if (level.getValue().isEmpty())
            {
                continue;
            }
            ObjectNode levelNode = scoped.putObject(level.getKey());
            for (Map.Entry<String, Map<String, Set<String>>> entry : level.getValue().entrySet())
            {
                ObjectNode entryNode = levelNode.putObject(entry.getKey());
                entry.getValue().forEach((parentLevel, terms) ->
                {
                    ArrayNode list = entryNode.putArray(parentLevel);
                    terms.forEach(list::add);
                });
            }
        }
        return root;
    }


    @Override
    public String versionOf(Path aRawDir) throws IOException
    {
        Path file = aRawDir.resolve(RELEASE_FILE);
        if (!Files.isRegularFile(file))
        {
            return "";
        }
        try (BufferedReader in = reader(file))
        {
            for (String line = in.readLine(); line != null; line = in.readLine())
            {
                String[] fields = fieldsOf(line);
                if (fields.length > 0 && !fields[0].isBlank())
                {
                    return fields[0].trim();
                }
            }
        }
        return "";
    }

    /**
     * What the primary rows of {@code mdhier.asc} yield.
     *
     * @param socsByName
     *            the legacy map: the distinct primary SOC names of each HLT and HLGT name, the two
     *            levels merged under one key
     * @param byLevel
     *            the level-scoped map: level &rarr; key &rarr; ancestor level &rarr; ancestor terms
     *            (PT, HLT, HLGT and their codes; the LLT and LLTCD levels, first in the map, are
     *            filled by {@link #addLltLinks} from {@code llt.asc}, house format 3)
     */
    private record PrimaryPaths(Map<String, Set<String>> socsByName,
            Map<String, Map<String, Map<String, Set<String>>>> byLevel)
    {
    }

    /**
     * The primary-path ancestors, in file order — the legacy HLT/HLGT &rarr; SOC map and the
     * level-scoped one (PT, HLT and HLGT names and codes). Every code of a primary row resolves
     * against its level file, or the conversion aborts naming the first that does not (P9).
     */
    private static PrimaryPaths primaryPaths(Path aRawDir, Map<String, String> aPtByCode,
            Map<String, String> aHltByCode, Map<String, String> aHlgtByCode,
            Map<String, String> aSocByCode)
        throws IOException
    {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        Map<String, Map<String, Map<String, Set<String>>>> byLevel = new LinkedHashMap<>();
        for (String level : List.of(LLT, LLT + CODE, PT, PT + CODE, HLT, HLT + CODE, HLGT,
                HLGT + CODE))
        {
            byLevel.put(level, new LinkedHashMap<>());
        }
        try (BufferedReader in = reader(requiredFile(aRawDir, HIERARCHY_FILE)))
        {
            long n = 0;
            for (String line = in.readLine(); line != null; line = in.readLine())
            {
                n++;
                String[] fields = fieldsOf(line);
                if (isBlank(fields))
                {
                    continue;
                }
                checkHierarchyRow(fields, n, line);
                if (!PRIMARY_FLAG.equals(fields[PRIMARY_FLAG_AT].trim()))
                {
                    continue; // a non-primary path (N) is deliberately not published
                }
                String pt = resolve(fields, PT_CODE_AT, PT, aPtByCode, n, line);
                String hlt = resolve(fields, HLT_CODE_AT, HLT, aHltByCode, n, line);
                String hlgt = resolve(fields, HLGT_CODE_AT, HLGT, aHlgtByCode, n, line);
                String soc = resolve(fields, SOC_CODE_AT, SOC, aSocByCode, n, line);
                String ptCode = fields[PT_CODE_AT].trim();
                String hltCode = fields[HLT_CODE_AT].trim();
                String hlgtCode = fields[HLGT_CODE_AT].trim();
                String socCode = fields[SOC_CODE_AT].trim();
                out.computeIfAbsent(hlt, _ -> new LinkedHashSet<>()).add(soc);
                out.computeIfAbsent(hlgt, _ -> new LinkedHashSet<>()).add(soc);
                addPath(byLevel, PT, pt, ptCode, hlt, hltCode, hlgt, hlgtCode, soc, socCode);
                addPath(byLevel, HLT, hlt, hltCode, null, null, hlgt, hlgtCode, soc, socCode);
                addPath(byLevel, HLGT, hlgt, hlgtCode, null, null, null, null, soc, socCode);
            }
        }
        return new PrimaryPaths(out, byLevel);
    }


    /**
     * P9: the name of the code in field {@code aAt} of a primary {@code mdhier.asc} row, from its
     * level file's code map; a code the level file lacks aborts the conversion naming the line, the
     * field, the code and the level file.
     */
    private static String resolve(String[] aFields, int aAt, String aLevel,
            Map<String, String> aByCode, long aLine, String aText)
        throws IOException
    {
        String code = aFields[aAt].trim();
        String name = aByCode.get(code);
        if (name == null)
        {
            throw RawDictionaryFiles.malformed(HIERARCHY_FILE, aLine, aText,
                    absent(aAt, aLevel, code));
        }
        return name;
    }


    /** The refusal text of a code absent from its level file. */
    private static String absent(int aAt, String aLevel, String aCode)
    {
        return "field " + aAt + " (the " + aLevel + " code) " + aCode + " is not in "
                + levelFile(aLevel);
    }


    /** A level's file: {@code pt.asc} for {@code PT}. */
    private static String levelFile(String aLevel)
    {
        return aLevel.toLowerCase(Locale.ROOT) + ".asc";
    }


    /**
     * Files one primary row's ancestors under {@code aLevel}'s name and code; a {@code null}
     * ancestor is not on the row.
     */
    private static void addPath(Map<String, Map<String, Map<String, Set<String>>>> aByLevel,
            String aLevel, String aName, String aCode, @Nullable String aHlt,
            @Nullable String aHltCode, @Nullable String aHlgt, @Nullable String aHlgtCode,
            String aSoc, String aSocCode)
    {
        if (aHlt != null)
        {
            add(aByLevel, aLevel, aName, HLT, aHlt);
            add(aByLevel, aLevel + CODE, aCode, HLT + CODE, Objects.requireNonNull(aHltCode));
        }
        if (aHlgt != null)
        {
            add(aByLevel, aLevel, aName, HLGT, aHlgt);
            add(aByLevel, aLevel + CODE, aCode, HLGT + CODE, Objects.requireNonNull(aHlgtCode));
        }
        add(aByLevel, aLevel, aName, SOC, aSoc);
        add(aByLevel, aLevel + CODE, aCode, SOC + CODE, aSocCode);
    }


    /**
     * House format 3 (PLAN-engine-corpus-unowned-gaps UG-5, UG-D4): files each LLT under its ONE PT
     * — {@code LLT[name] = {PT: [pt name]}}, {@code LLTCD[code] = {PTCD: [pt code]}} — and nothing
     * further: the rest of the path is read by {@code LevelScopedHierarchy}'s chain through the
     * PT's own entry, so the cost is one entry per LLT and level, never a full path. The PT comes
     * from {@code llt.asc} field 2, already checked against {@code pt.asc} while the file was read;
     * a repeated LLT name keeps every PT it names (a set per key).
     */
    private static void addLltLinks(Map<String, Map<String, Map<String, Set<String>>>> aByLevel,
            Map<String, String> aLltByCode, Map<String, String> aPtCodeByLltCode,
            Map<String, String> aPtByCode)
    {
        for (Map.Entry<String, String> llt : aLltByCode.entrySet())
        {
            String ptCode = Objects.requireNonNull(aPtCodeByLltCode.get(llt.getKey()));
            add(aByLevel, LLT, llt.getValue(), PT, Objects.requireNonNull(aPtByCode.get(ptCode)));
            add(aByLevel, LLT + CODE, llt.getKey(), PT + CODE, ptCode);
        }
    }


    private static void add(Map<String, Map<String, Map<String, Set<String>>>> aByLevel,
            String aLevel, String aKey, String aParentLevel, String aTerm)
    {
        // every level map exists: primaryPaths creates all eight before any add
        Objects.requireNonNull(aByLevel.get(aLevel), aLevel)
                .computeIfAbsent(aKey, _ -> new LinkedHashMap<>())
                .computeIfAbsent(aParentLevel, _ -> new LinkedHashSet<>()).add(aTerm);
    }


    /**
     * Reads one level file into a code&rarr;name map, registering every name in that level's own
     * preferred-form table.
     *
     * @param aPtByCode
     *            {@code pt.asc}'s code map when reading {@code llt.asc}: each line's PT code (field
     *            2) must be one of its codes (P9); {@code null} for the other level files
     * @param aPtCodeByLltCode
     *            receives, when reading {@code llt.asc}, each LLT code's checked PT code (the first
     *            line of a code wins, as for its name); {@code null} for the other level files
     * @throws IOException
     *             when a line fails a check, or two names in this file fold to the same term but
     *             disagree on case
     */
    private static Map<String, String> readTerms(Path aRawDir, String aLevel,
            @Nullable Map<String, String> aPtByCode, @Nullable Map<String, String> aPtCodeByLltCode)
        throws IOException
    {
        String fileName = levelFile(aLevel);
        Map<String, String> preferred = new LinkedHashMap<>();
        Map<String, String> byCode = new LinkedHashMap<>();
        try (BufferedReader in = reader(requiredFile(aRawDir, fileName)))
        {
            long n = 0;
            for (String line = in.readLine(); line != null; line = in.readLine())
            {
                n++;
                String[] fields = fieldsOf(line);
                if (isBlank(fields))
                {
                    continue; // a blank or delimiter-only line is no row
                }
                if (fields.length < 2)
                {
                    throw RawDictionaryFiles.malformed(fileName, n, line,
                            "fewer than 2 $-separated fields (code, name)");
                }
                String code = fields[0].trim();
                String name = fields[1].trim();
                if (!CODE_SHAPE.matcher(code).matches())
                {
                    throw RawDictionaryFiles.malformed(fileName, n, line,
                            "field 0 is not an 8-digit MedDRA code");
                }
                if (name.isEmpty())
                {
                    throw RawDictionaryFiles.malformed(fileName, n, line,
                            "field 1 (the name) is blank");
                }
                if (aPtByCode != null)
                {
                    checkPtLink(fields, aPtByCode, n, line);
                }
                register(preferred, name, fileName);
                if (byCode.putIfAbsent(code, name) == null && aPtCodeByLltCode != null)
                {
                    aPtCodeByLltCode.put(code, fields[LLT_PT_CODE_AT].trim());
                }
            }
        }
        return byCode;
    }


    /**
     * P9: an {@code llt.asc} line names its PT in field 2, and that PT is a code of {@code pt.asc};
     * otherwise the conversion aborts naming the line (a missing link would leave the check nothing
     * to check).
     */
    private static void checkPtLink(String[] aFields, Map<String, String> aPtByCode, long aLine,
            String aText)
        throws IOException
    {
        String ptCode = aFields.length > LLT_PT_CODE_AT ? aFields[LLT_PT_CODE_AT].trim() : "";
        if (ptCode.isEmpty())
        {
            throw RawDictionaryFiles.malformed(levelFile(LLT), aLine, aText,
                    "field " + LLT_PT_CODE_AT + " (the PT code) is blank");
        }
        if (!aPtByCode.containsKey(ptCode))
        {
            throw RawDictionaryFiles.malformed(levelFile(LLT), aLine, aText,
                    absent(LLT_PT_CODE_AT, PT, ptCode));
        }
    }


    /**
     * A name level ({@code ValueMapDictionary.fold(name) -> name}) and its {@code *CD} twin, from
     * one code map.
     */
    private static void putLevel(ObjectNode aLevels, String aName, Map<String, String> aByCode)
    {
        Map<String, String> names = new LinkedHashMap<>();
        Map<String, String> codes = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : aByCode.entrySet())
        {
            codes.put(ValueMapDictionary.fold(e.getKey()), e.getKey());
            names.putIfAbsent(ValueMapDictionary.fold(e.getValue()), e.getValue());
        }
        putAll(aLevels.putObject(aName), names);
        putAll(aLevels.putObject(aName + "CD"), codes);
    }


    /**
     * Registers a term's preferred form in one level's table. Unlike the free dictionaries'
     * first-spelling-wins acceptance, a genuine within-level case conflict here aborts the
     * conversion: both spellings are the vendor's, both are read by case-sensitive rules, and
     * silently dropping either would make those rules fire on conformant data. A cross-level
     * divergence is deliberately not checked (see the class comment).
     */
    private static void register(Map<String, String> aPreferred, String aName, String aFileName)
        throws IOException
    {
        String prior = aPreferred.putIfAbsent(ValueMapDictionary.fold(aName), aName);
        if (prior != null && !prior.equals(aName))
        {
            throw new IOException("case conflict in the MedDRA distribution: '" + prior + "' and '"
                    + aName + "' (" + aFileName + ") fold to the same term but disagree on case; "
                    + "the house format admits one preferred form per term within a level");
        }
    }


    private static Path requiredFile(Path aRawDir, String aFileName) throws IOException
    {
        Path file = aRawDir.resolve(aFileName);
        if (!Files.isRegularFile(file))
        {
            throw new NoSuchFileException(file.toString(), null,
                    "a MedDRA MedAscii distribution must contain " + aFileName);
        }
        return file;
    }


    /** Whether every field of a line is blank: a blank or delimiter-only line is no row. */
    private static boolean isBlank(String[] aFields)
    {
        for (String f : aFields)
        {
            if (!f.isBlank())
            {
                return false;
            }
        }
        return true;
    }


    /**
     * WD6 (a): an {@code mdhier.asc} row carries at least 12 fields, its PT / HLT / HLGT / SOC
     * codes (fields 0-3) are 8-digit codes and its primary flag (field 11) is {@code Y} or
     * {@code N}; otherwise the conversion aborts naming the line.
     */
    private static void checkHierarchyRow(String[] aFields, long aLine, String aText)
        throws IOException
    {
        if (aFields.length <= PRIMARY_FLAG_AT)
        {
            throw RawDictionaryFiles.malformed(HIERARCHY_FILE, aLine, aText,
                    "fewer than " + (PRIMARY_FLAG_AT + 1) + " $-separated fields");
        }
        for (int i = 0; i <= SOC_CODE_AT; i++)
        {
            if (!CODE_SHAPE.matcher(aFields[i].trim()).matches())
            {
                throw RawDictionaryFiles.malformed(HIERARCHY_FILE, aLine, aText,
                        "field " + i + " is not an 8-digit MedDRA code");
            }
        }
        String flag = aFields[PRIMARY_FLAG_AT].trim();
        if (!PRIMARY_FLAG.equals(flag) && !"N".equals(flag))
        {
            throw RawDictionaryFiles.malformed(HIERARCHY_FILE, aLine, aText,
                    "field 11 (the primary SOC flag) is neither Y nor N");
        }
    }


    /**
     * The fields of one {@code $}-delimited line: leading and trailing {@code $} delimiters (and a
     * stray {@code \r}) are stripped, then the remainder is split on {@code $}, keeping interior
     * empty fields.
     */
    private static String[] fieldsOf(String aLine)
    {
        int start = 0;
        int end = aLine.length();
        while (end > start && (aLine.charAt(end - 1) == '$' || aLine.charAt(end - 1) == '\r'))
        {
            end--;
        }
        while (start < end && aLine.charAt(start) == '$')
        {
            start++;
        }
        return aLine.substring(start, end).split("\\$", -1);
    }

}
