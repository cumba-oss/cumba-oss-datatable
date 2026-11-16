package net.cumba.datatable.dictionary.house;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * T1 — unit coverage for the house value-map dictionary loader and provider over the checked-in
 * dummy dictionaries.
 */
class ValueMapDictionaryTest
{

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static RuntimeDictionaryProvider dicts() throws Exception
    {
        // the engine's dummy dictionaries, copied as test resources (README beside them)
        return RuntimeDictionaryProvider
                .loadDirectory(Paths.get(System.getProperty("projectBasedir", "."),
                        "src/test/resources/engine-dictionaries"));
    }


    @Test
    void loadsShippedDictionaries() throws Exception
    {
        RuntimeDictionaryProvider p = dicts();
        assertTrue(p.isAvailable("meddra"));
        assertTrue(p.isAvailable("MEDDRA"), "type lookup is case-insensitive");
        assertTrue(p.isAvailable("whodrug"));
        assertTrue(p.isAvailable("unii"));
        assertTrue(p.isAvailable("neoplasm"));
        assertFalse(p.isAvailable("nonexistent"));
        assertFalse(p.isAvailable(null));
    }


    @Test
    void membershipIsCaseFolded() throws Exception
    {
        RuntimeDictionaryProvider p = dicts();
        assertTrue(p.isValidTerm("meddra", "PT", "HEADACHE"));
        assertTrue(p.isValidTerm("meddra", "PT", "headache"), "membership is case-folded");
        assertFalse(p.isValidTerm("meddra", "PT", "FOOBAR"));
        assertFalse(p.isValidTerm("nosuch", "PT", "HEADACHE"), "absent type ⇒ not valid");
    }


    @Test
    void caseCheckComparesPreferredCase() throws Exception
    {
        RuntimeDictionaryProvider p = dicts();
        assertTrue(p.caseMatches("meddra", "PT", "Headache"), "preferred case matches");
        assertFalse(p.caseMatches("meddra", "PT", "HEADACHE"), "wrong case fails");
        assertFalse(p.caseMatches("meddra", "PT", "FOOBAR"));
    }


    @Test
    void hierarchyPathAndPairAndAttribute() throws Exception
    {
        RuntimeDictionaryProvider p = dicts();
        // The sensitive probes carry the levels' preferred case: since the C1 data repair the
        // hierarchy and attributes maps are authored in exactly that form.
        // Runbook W4 DI2: the hierarchy is read by level only (the dummy carries hierarchy_by_level
        // since the W3 FX re-key, mirrored here).
        assertTrue(p.onHierarchyPath("meddra", "PT", "Headache", "SOC", "Nervous system disorders",
                true));
        assertFalse(p.onHierarchyPath("meddra", "PT", "Headache", "SOC",
                "Gastrointestinal disorders", true));
        // Every intermediate level (HLT/HLGT) as well as the SOC is reachable from the PT, and the
        // intermediate terms carry their own entries.
        assertTrue(p.onHierarchyPath("meddra", "PT", "Headache", "HLT", "Headaches NEC", true),
                "PT->HLT ancestor");
        assertTrue(p.onHierarchyPath("meddra", "PT", "Headache", "HLGT", "Headaches", true),
                "PT->HLGT ancestor");
        assertTrue(p.onHierarchyPath("meddra", "HLT", "Headaches NEC", "SOC",
                "Nervous system disorders", true), "HLT->SOC ancestor");
        assertTrue(p.onHierarchyPath("meddra", "PT", "Nausea", "SOC", "Gastrointestinal disorders",
                true), "PT->SOC");
        assertFalse(p.onHierarchyPath("meddra", "PT", "Nausea", "SOC", "Nervous system disorders",
                true), "wrong SOC ⇒ off-path");
        assertTrue(p.answersHierarchyAt("meddra", "HLT") && p.answersHierarchyAt("MEDDRA", "PT"));
        assertFalse(p.answersHierarchyAt("meddra", "LLT"), "the dummy carries no LLT level");
        // W4 fold (R5 P3-L3): the level scoping is MedDRA's — another type answers from its
        // bare-name map at any level, as before W4 (unii's is empty: on no row's path)
        assertTrue(p.answersHierarchyAt("unii", "PT"), "another type reads its bare map");
        assertFalse(p.onHierarchyPath("unii", "PT", "ASPIRIN", "SOC", "X", true),
                "unii's bare map is empty");
        assertTrue(p.codeDecodePair("unii", "unii", "R16CO5Y76E", "ASPIRIN", true));
        assertFalse(p.codeDecodePair("unii", "unii", "R16CO5Y76E", "IBUPROFEN", true));
        // NEOPLASM attribute alignment resolves through codeDecodePair over the attributes map.
        assertTrue(p.codeDecodePair("neoplasm", "neoplasm", "Adenoma", "BENIGN", true));
        assertFalse(p.codeDecodePair("neoplasm", "neoplasm", "Carcinoma", "BENIGN", true));
    }


    @Test
    void hierarchyPathAndPairAndDecodeAreFlagAware() throws Exception
    {
        // D-TA-3 / Fix #266: the sensitive path (the default) compares the as-authored dictionary
        // entries verbatim; caseSensitive=false serves the authored `case_sensitive: false` rules
        // by folding BOTH operands — including the decode, which pre-#266 compared verbatim while
        // the code folded (an asymmetry no rule authored).
        RuntimeDictionaryProvider p = dicts();
        // Hierarchy: since the C1 repair dummy meddra stores the levels' preferred case, so an
        // upper-case probe misses sensitively but matches folded.
        assertFalse(p.onHierarchyPath("meddra", "PT", "HEADACHE", "SOC", "NERVOUS SYSTEM DISORDERS",
                true), "sensitive: case-mismatched child is off-path");
        assertTrue(p.onHierarchyPath("meddra", "PT", "HEADACHE", "SOC", "NERVOUS SYSTEM DISORDERS",
                false), "insensitive: both operands folded");
        // Pair: code and decode both fold under false, both compare verbatim under true.
        assertFalse(p.codeDecodePair("unii", "unii", "r16co5y76e", "ASPIRIN", true),
                "sensitive: case-mismatched code is not paired");
        assertFalse(p.codeDecodePair("unii", "unii", "R16CO5Y76E", "Aspirin", true),
                "sensitive: case-mismatched decode is not paired");
        assertTrue(p.codeDecodePair("unii", "unii", "r16co5y76e", "aspirin", false),
                "insensitive: code AND decode fold");
        // Decode-presence: the code lookup follows the same flag.
        assertTrue(p.hasDecode("medrt", "medrt", "N0000000181", true));
        assertFalse(p.hasDecode("medrt", "medrt", "n0000000181", true),
                "sensitive: case-mismatched code has no decode");
        assertTrue(p.hasDecode("medrt", "medrt", "n0000000181", false), "insensitive: code folds");
        assertFalse(p.hasDecode("medrt", "medrt", "NOSUCH", false));
    }


    @Test
    void codeDecodePairFallsThroughToAttributesWhenRegistryMisses() throws Exception
    {
        // M1: a named registry (`reg`) is a preference, not a short-circuit. Here the code/decode
        // pair lives in the `attributes` map while `reg` names a `pairs` registry that does not
        // carry it — codeDecodePair must still find it by scanning all pairs + attributes.
        ValueMapDictionary d = ValueMapDictionary.parse(
                MAPPER.readTree("{\"type\":\"x\",\"pairs\":{\"unii\":{\"R16CO5Y76E\":\"ASPIRIN\"}},"
                        + "\"attributes\":{\"neoplasm\":{\"ADENOMA\":\"BENIGN\"}}}"));
        for (boolean cs : new boolean[]
        {
                true, false
        })
        {
            assertTrue(d.codeDecodePair("unii", "ADENOMA", "BENIGN", cs),
                    "reg='unii' misses but the attributes scan finds ADENOMA->BENIGN (cs=" + cs
                            + ")");
            assertTrue(d.codeDecodePair("unii", "R16CO5Y76E", "ASPIRIN", cs),
                    "preferred registry hit (cs=" + cs + ")");
            assertFalse(d.codeDecodePair("unii", "ADENOMA", "MALIGNANT", cs),
                    "no map carries this pair (cs=" + cs + ")");
            assertFalse(d.codeDecodePair("unii", null, "BENIGN", cs), "null code ⇒ not paired");
        }
        // The attributes fallback is flag-aware too.
        assertFalse(d.codeDecodePair("unii", "adenoma", "BENIGN", true),
                "sensitive: folded code misses the attributes map");
        assertTrue(d.codeDecodePair("unii", "adenoma", "benign", false),
                "insensitive: attributes fallback folds code and decode");
    }


    /**
     * The registry named first is only a preference: a pair or a decode found in ANOTHER registry
     * or in an attributes map answers too; the verbatim and the folded lookups each read their own
     * maps; a {@code null} code has no decode.
     */
    @Test
    void pairsAndDecodesAreFoundInAnyRegistryOrAttributesMap_eachCaseModeReadingItsOwnMaps()
        throws Exception
    {
        ValueMapDictionary d = ValueMapDictionary
                .parse(MAPPER.readTree("{\"type\":\"x\",\"pairs\":{\"unii\":{\"abc\":\"Aspirin\"}},"
                        + "\"attributes\":{\"neoplasm\":{\"adenoma\":\"BENIGN\"}}}"));
        assertTrue(d.codeDecodePair(null, "abc", "Aspirin", true), "no registry named: scanned");
        assertTrue(d.codeDecodePair("other", "abc", "Aspirin", true),
                "a registry the file lacks: scanned");
        assertFalse(d.hasDecode("unii", null, true), "a null code has no decode");
        assertTrue(d.hasDecode(null, "abc", true), "verbatim: the pairs registry as authored");
        assertFalse(d.hasDecode(null, "ABC", true));
        assertTrue(d.hasDecode(null, "ABC", false), "folded: the folded pairs registry");
        assertTrue(d.hasDecode(null, "adenoma", true), "verbatim: the attributes map as authored");
        assertFalse(d.hasDecode(null, "ADENOMA", true));
        assertTrue(d.hasDecode("unii", "Adenoma", false), "folded: the folded attributes map");
        assertFalse(d.hasDecode("unii", "nothing", false));
    }


    /**
     * A non-MedDRA lookup ({@link ValueMapDictionary#onHierarchyPathAsBefore}) reads the
     * level-scoped section only when both levels are named AND the section carries the child's
     * level; otherwise the bare-name map answers — so the two sources, deliberately different here,
     * tell which one answered.
     */
    @Test
    void theAsBeforeLookupReadsTheLevelSectionOnlyForANamedPairWithTheChildLevel() throws Exception
    {
        ValueMapDictionary d = ValueMapDictionary
                .parse(MAPPER.readTree("{\"type\":\"snomed\"," + "\"hierarchy\":{\"X\":[\"Bare\"]},"
                        + "\"hierarchy_by_level\":{\"PT\":{\"X\":{\"SOC\":[\"Scoped\"]}}}}"));
        assertTrue(d.onHierarchyPathAsBefore("PT", "X", "SOC", "Scoped", true), "the section");
        assertFalse(d.onHierarchyPathAsBefore("PT", "X", "SOC", "Bare", true),
                "the section alone answers where it carries the child level");
        assertFalse(d.onHierarchyPathAsBefore("PT", "X", "SOC", "Other", true));
        assertTrue(d.onHierarchyPathAsBefore("PT", "X", null, "Bare", true),
                "no parent level: the bare map");
        assertTrue(d.onHierarchyPathAsBefore(null, "X", "SOC", "Bare", true),
                "no child level: the bare map");
        assertTrue(d.onHierarchyPathAsBefore("HLT", "X", "SOC", "Bare", true),
                "a child level the section lacks: the bare map");
        assertFalse(d.onHierarchyPathAsBefore("HLT", "X", "SOC", "Scoped", true));
    }


    /**
     * The chain bound of the level-scoped lookup: a chain of eight steps (nine levels) still
     * answers, one of nine steps does not — so a malformed file cannot walk without end, and a real
     * one (LLT → PT → HLT → HLGT → SOC, four steps) is far inside the bound.
     */
    @Test
    void aLevelChainOfEightStepsAnswers_nineStepsDoNot() throws Exception
    {
        assertTrue(chain(9).onHierarchyPath("L0", "k", "SOC", "S", true), "eight steps");
        assertFalse(chain(10).onHierarchyPath("L0", "k", "SOC", "S", true), "nine steps");
    }


    /** {@code aLevels} levels L0 → L1 → … each naming the next; the last names the SOC. */
    private static ValueMapDictionary chain(int aLevels) throws Exception
    {
        StringBuilder json = new StringBuilder("{\"type\":\"meddra\",\"hierarchy_by_level\":{");
        for (int level = 0; level < aLevels; level++)
        {
            String parent = level == aLevels - 1 ? "\"SOC\":[\"S\"]"
                    : "\"L" + (level + 1) + "\":[\"k\"]";
            json.append(level == 0 ? "" : ",").append("\"L").append(level).append("\":{\"k\":{")
                    .append(parent).append("}}");
        }
        return ValueMapDictionary.parse(MAPPER.readTree(json.append("}}").toString()));
    }


    @Test
    void parsesInlineDocumentAndEmptyProvider() throws Exception
    {
        ValueMapDictionary d = ValueMapDictionary
                .parse(MAPPER.readTree("{\"type\":\"x\",\"levels\":{\"L\":{\"a\":\"A\"}}}"));
        assertTrue(d.isValidTerm("L", "A"));
        assertTrue(d.isValidTerm(null, "A"), "no level ⇒ search any level");
        assertFalse(d.isValidTerm("L", null));
        // A missing directory yields an empty provider — every type unavailable ⇒ rules SKIP.
        RuntimeDictionaryProvider empty = RuntimeDictionaryProvider
                .loadDirectory(Paths.get("no-such-dictionaries-dir"));
        assertFalse(empty.isAvailable("meddra"));
        RuntimeDictionaryProvider explicit = new RuntimeDictionaryProvider(Map.of("t", d));
        assertTrue(explicit.isAvailable("T"));
    }


    /**
     * B-T review lane 1 LOW-7: the provider is the engine's, and the engine needs every section — a
     * FORMAT load (no hierarchy, attributes or other pairs) would answer membership and then throw
     * mid-run on the first pair or hierarchy rule. It is refused at bind time instead.
     */
    @Test
    void theProviderRefusesAFormatLoad(@TempDir Path dir) throws Exception
    {
        Path file = dir.resolve("meddra.json");
        Files.writeString(file, "{\"type\":\"meddra\",\"levels\":{\"PT\":{\"A\":\"A\"}}}",
                StandardCharsets.UTF_8);
        ValueMapDictionary format = HouseDictionaryReader.read(file);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> new RuntimeDictionaryProvider(Map.of("meddra", format)));
        assertTrue(ex.getMessage().contains("FORMAT"), ex.getMessage());
        assertTrue(new RuntimeDictionaryProvider(Map.of("meddra", ValueMapDictionary.load(file)))
                .isAvailable("meddra"), "positive control: the FULL load binds");
    }


    @Test
    void noLevelAndNullProbeEdgeBranches() throws Exception
    {
        // Two levels so anyLevel()/no-level scans have something to iterate over.
        ValueMapDictionary d = ValueMapDictionary.parse(
                MAPPER.readTree("{\"type\":\"x\",\"levels\":{\"PT\":{\"headache\":\"Headache\"},"
                        + "\"LLT\":{\"migraine\":\"Migraine\"}}}"));
        // isValidTerm with no level scans every level; a named level that is absent ⇒ false.
        assertTrue(d.isValidTerm(null, "MIGRAINE"), "no level ⇒ any-level membership");
        assertFalse(d.isValidTerm(null, "NOPE"), "no level, absent everywhere ⇒ false");
        assertFalse(d.isValidTerm("NOSUCHLEVEL", "HEADACHE"), "named level absent ⇒ false");
        // caseMatches with no level compares against the first (any) level's preferred case.
        assertTrue(d.caseMatches(null, "Headache"), "no level ⇒ preferred case of first level");
        assertFalse(d.caseMatches(null, "HEADACHE"), "no level, wrong case ⇒ false");
        assertFalse(d.caseMatches(null, "MIGRAINE"),
                "no level ⇒ only the first level is consulted, so an LLT-only term misses");
        assertFalse(d.caseMatches("PT", null), "null term ⇒ false");
    }


    /**
     * PS-D4-U (owner, 2026-10-15): an ancestor counts only as a JSON string. A {@code null}, a
     * number or a boolean in an ancestor list is no ancestor — it used to be read through
     * {@code asText()} as the terms {@code "null"} / {@code "5"} / {@code "true"} — and a list of
     * nothing else is no entry, in the level-scoped and the bare-name section and in both load
     * profiles (the streaming reader counts content the same way).
     */
    @Test
    void hierarchyAncestorsCountOnlyAsJsonStrings(@TempDir Path dir) throws Exception
    {
        ValueMapDictionary d = ValueMapDictionary.parse(MAPPER.readTree("{\"type\":\"meddra\","
                + "\"hierarchy_by_level\":{\"PT\":{\"X\":{\"SOC\":[null,5,true,\"S1\"]},"
                + "\"Y\":{\"SOC\":[null,7]}}}}"));
        assertTrue(d.onHierarchyPath("PT", "X", "SOC", "S1", true));
        assertFalse(d.onHierarchyPath("PT", "X", "SOC", "null", true), "a JSON null is no term");
        assertFalse(d.onHierarchyPath("PT", "X", "SOC", "5", true), "a JSON number is no term");
        assertFalse(d.onHierarchyPath("PT", "X", "SOC", "true", true), "a JSON boolean is no term");
        assertFalse(d.onHierarchyPath("PT", "Y", "SOC", "null", true), "Y names no ancestor");

        Path byLevel = dir.resolve("meddra.json");
        Files.writeString(byLevel, "{\"type\":\"meddra\",\"hierarchy_by_level\":"
                + "{\"PT\":{\"Y\":{\"SOC\":[null,7]}}}}");
        assertFalse(ValueMapDictionary.load(byLevel).hasContent(),
                "non-string ancestors only: no entry (full profile)");
        assertFalse(HouseDictionaryReader.read(byLevel).hasContent(),
                "non-string ancestors only: no entry (streaming profile)");
        Path bare = dir.resolve("snomed.json");
        Files.writeString(bare, "{\"type\":\"snomed\",\"hierarchy\":{\"A\":[null,7]}}");
        assertFalse(ValueMapDictionary.load(bare).hasContent(),
                "bare-name section, non-string ancestors only: no entry (full profile)");
        assertFalse(HouseDictionaryReader.read(bare).hasContent(),
                "bare-name section, non-string ancestors only: no entry (streaming profile)");
    }


    /**
     * Runbook W2 DI1 — the level-scoped section at the dictionary's own API: each lookup reads its
     * own level ({@code X} is a PT under {@code S1} and an HLT under {@code S2}), the parent level
     * is scoped, an LLT is read through its PT, and a section alone is content. Runbook W4 DI2: a
     * {@code null} level or a file without the section answers NO hierarchy (the bare-name map is
     * no lookup), and {@link ValueMapDictionary#answersHierarchyAt} is the per-child-level
     * capability.
     */
    @Test
    void theLevelScopedSectionAnswersPerLevelAndNothingElseDoes() throws Exception
    {
        ValueMapDictionary d = ValueMapDictionary.parse(MAPPER.readTree("{\"type\":\"meddra\","
                + "\"hierarchy\":{\"X\":[\"S1\",\"S2\"]},\"hierarchy_by_level\":{"
                + "\"PT\":{\"X\":{\"HLT\":[\"H\"],\"SOC\":[\"S1\"]}},"
                + "\"HLT\":{\"X\":{\"SOC\":[\"S2\"]},\"H\":{\"SOC\":[\"S1\"]}},"
                + "\"LLT\":{\"L\":{\"PT\":[\"X\"]}}}}"));
        assertTrue(d.onHierarchyPath("PT", "X", "SOC", "S1", true));
        assertFalse(d.onHierarchyPath("PT", "X", "SOC", "S2", true), "the HLT X's SOC");
        assertTrue(d.onHierarchyPath("HLT", "X", "SOC", "S2", true));
        assertFalse(d.onHierarchyPath("PT", "X", "SOC", "H", true), "an HLT name is no SOC");
        assertTrue(d.onHierarchyPath("LLT", "L", "SOC", "S1", true), "LLT -> PT -> SOC");
        assertTrue(d.onHierarchyPath("LLT", "L", "HLT", "H", true));
        assertFalse(d.onHierarchyPath("SOC", "S1", "SOC", "S1", true), "no SOC entries");
        assertTrue(d.onHierarchyPath("PT", "x", "SOC", "s1", false),
                "case_sensitive=false folds key and term");
        assertFalse(d.onHierarchyPath(null, "X", "SOC", "S2", true),
                "an unmapped column reads no bare-name map any more");
        assertFalse(d.onHierarchyPath("PT", null, "SOC", "S1", true));
        assertTrue(d.hasHierarchyByLevel() && d.answersHierarchyAt("PT")
                && d.answersHierarchyAt("LLT"));
        assertFalse(d.answersHierarchyAt("HLGT"), "a level the section lacks");
        ValueMapDictionary legacy = ValueMapDictionary
                .parse(MAPPER.readTree("{\"type\":\"meddra\",\"hierarchy\":{\"X\":[\"S2\"]}}"));
        assertFalse(legacy.onHierarchyPath("PT", "X", "SOC", "S2", true),
                "a file without the section answers no hierarchy");
        assertFalse(legacy.hasHierarchyByLevel() || legacy.answersHierarchyAt("PT"));
        assertTrue(legacy.hasContent(), "but it stays content: the other lookups answer");
        assertTrue(ValueMapDictionary.parse(MAPPER.readTree(
                "{\"type\":\"meddra\",\"hierarchy_by_level\":{\"HLT\":{\"H\":{\"SOC\":[\"S\"]}}}}"))
                .hasContent(), "the section alone is content");
        ValueMapDictionary cyclic = ValueMapDictionary.parse(MAPPER.readTree(
                "{\"type\":\"meddra\",\"hierarchy_by_level\":{\"PT\":{\"A\":{\"LLT\":[\"B\"]}},"
                        + "\"LLT\":{\"B\":{\"PT\":[\"A\"]}}}}"));
        assertFalse(cyclic.onHierarchyPath("PT", "A", "SOC", "S", true),
                "a cyclic file ends at the chain bound");
    }


    /**
     * Runbook W4 DI2 (was R5 PB-L1's fallback): a section that lacks the CHILD level cannot answer
     * at it — no bare-name fallback; the runner SKIPs such a rule before asking
     * ({@link ValueMapDictionary#answersHierarchyAt}). A level the section carries answers from it
     * alone.
     */
    @Test
    void aSectionWithoutTheChildLevelCannotAnswerAtIt() throws Exception
    {
        ValueMapDictionary d = ValueMapDictionary.parse(MAPPER.readTree("{\"type\":\"meddra\","
                + "\"hierarchy\":{\"X\":[\"S1\",\"S2\"]},\"hierarchy_by_level\":{"
                + "\"PT\":{\"X\":{\"SOC\":[\"S1\"]}}}}"));
        assertFalse(d.answersHierarchyAt("LLT"));
        assertFalse(d.onHierarchyPath("LLT", "X", "SOC", "S2", true),
                "no LLT level in the section: nothing answers");
        assertFalse(d.onHierarchyPath("PT", "X", "SOC", "S2", true),
                "a level the section carries answers from it alone");
        assertTrue(d.onHierarchyPath("PT", "X", "SOC", "S1", true));
    }


    /**
     * Runbook W2 fold (R5 PB-L4): a malformed file whose levels fan out into each other is read
     * with a visited set — each (level, key) followed once per lookup — so the chain cannot
     * multiply into an exponential walk below the depth bound: twenty keys per level, each naming
     * all twenty keys of the next level, ten levels in a cycle, and no level naming the requested
     * parent.
     */
    @Test
    void aFanningMalformedSectionIsWalkedOncePerKey() throws Exception
    {
        StringBuilder json = new StringBuilder("{\"type\":\"meddra\",\"hierarchy_by_level\":{");
        StringBuilder keys = new StringBuilder();
        for (int k = 0; k < 20; k++)
        {
            keys.append(k == 0 ? "" : ",").append("\"k").append(k).append('"');
        }
        for (int level = 0; level < 10; level++)
        {
            json.append(level == 0 ? "" : ",").append("\"L").append(level).append("\":{");
            for (int k = 0; k < 20; k++)
            {
                json.append(k == 0 ? "" : ",").append("\"k").append(k).append("\":{\"L")
                        .append((level + 1) % 10).append("\":[").append(keys).append("]}");
            }
            json.append('}');
        }
        ValueMapDictionary d = ValueMapDictionary
                .parse(MAPPER.readTree(json.append("}}").toString()));
        assertFalse(org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
                java.time.Duration.ofSeconds(10),
                () -> d.onHierarchyPath("L0", "k0", "SOC", "S", true)));
    }


    @Test
    void emptyLevelsAndNullArgumentGuards() throws Exception
    {
        ValueMapDictionary empty = ValueMapDictionary.parse(MAPPER.readTree("{\"type\":\"x\"}"));
        assertFalse(empty.caseMatches(null, "X"), "no levels ⇒ anyLevel() null ⇒ false");
        assertFalse(empty.isValidTerm(null, null), "null term ⇒ false");
        // Hierarchy null-argument and unknown-term guards (level-scoped, runbook W4 DI2).
        ValueMapDictionary h = ValueMapDictionary.parse(MAPPER.readTree(
                "{\"type\":\"x\",\"hierarchy_by_level\":{\"PT\":{\"child\":{\"SOC\":[\"parent\"]}}}}"));
        assertTrue(h.onHierarchyPath("PT", "CHILD", "SOC", "parent", false),
                "case-folded parent match");
        assertTrue(h.onHierarchyPath("PT", "child", "SOC", "parent", true),
                "as-authored sensitive match");
        assertFalse(h.onHierarchyPath("PT", "CHILD", "SOC", "parent", true),
                "sensitive: folded probe misses the as-authored key");
        assertFalse(h.onHierarchyPath("PT", null, "SOC", "parent", true), "null term ⇒ false");
        assertFalse(h.onHierarchyPath("PT", "child", "SOC", null, true), "null parent ⇒ false");
        assertFalse(h.onHierarchyPath("PT", "unknown", "SOC", "parent", true),
                "term with no parents ⇒ false");
        assertFalse(h.onHierarchyPath("PT", "unknown", "SOC", "parent", false),
                "term with no parents ⇒ false (folded)");
    }


    @Test
    void loadDirectoryDerivesTypeFromFileStemWhenTypeAbsent(@TempDir Path dir) throws Exception
    {
        // A house-format file with no "type" field: the provider key falls back to the file stem.
        Files.writeString(dir.resolve("myloinc.json"),
                "{\"levels\":{\"CODE\":{\"1234-5\":\"1234-5\"}}}", StandardCharsets.UTF_8);
        // A non-JSON file in the same directory is ignored.
        Files.writeString(dir.resolve("README.txt"), "ignore me", StandardCharsets.UTF_8);
        RuntimeDictionaryProvider p = RuntimeDictionaryProvider.loadDirectory(dir);
        assertTrue(p.isAvailable("myloinc"), "type defaults to the file stem 'myloinc'");
        assertTrue(p.isValidTerm("myloinc", "CODE", "1234-5"));
        assertFalse(p.isAvailable("readme"), "non-JSON files are not loaded");
    }


    /**
     * PS-D4: a numeric {@code type} and {@code version} read as absent — the stem keys the file.
     */
    @Test
    void aNumericTypeAndVersionReadAsAbsent(@TempDir Path dir) throws Exception
    {
        Files.writeString(dir.resolve("myloinc.json"),
                "{\"type\":2,\"version\":2.80,\"levels\":{\"CODE\":{\"1234-5\":\"1234-5\"}}}",
                StandardCharsets.UTF_8);
        ValueMapDictionary d = ValueMapDictionary.load(dir.resolve("myloinc.json"));
        assertEquals("", d.getType());
        assertNull(d.getVersion());
        RuntimeDictionaryProvider p = RuntimeDictionaryProvider.loadDirectory(dir);
        assertTrue(p.isAvailable("myloinc"), "a numeric type is no type: the stem keys the file");
    }

    // ===== PLAN-dictionary-case-fold C6: one fold for the key and the decode =====


    /**
     * DF-Q1: with {@code case_sensitive=false} the decode compares under the same upper fold the
     * key lookup uses, so {@code ß} ≡ {@code SS} on both sides (red before: the decode side used
     * {@code equalsIgnoreCase}, which does not fold {@code ß}).
     */
    @Test
    void aFoldedDecodeMatchesUnderTheUpperFold_sharpS() throws Exception
    {
        ValueMapDictionary pairs = ValueMapDictionary
                .parse(MAPPER.readTree("{\"type\":\"x\",\"pairs\":{\"reg\":{\"C1\":\"Straße\"}}}"));
        assertTrue(pairs.codeDecodePair("reg", "C1", "STRASSE", false));

        ValueMapDictionary keys = ValueMapDictionary
                .parse(MAPPER.readTree("{\"type\":\"x\",\"pairs\":{\"reg\":{\"Straße\":\"D\"}}}"));
        assertTrue(keys.hasDecode("reg", "STRASSE", false), "the key side already folds ß");
    }


    /** The Kelvin sign K (U+212A) upper-folds to itself: it is not the letter k (red before). */
    @Test
    void theKelvinSignIsNotTheLetterK() throws Exception
    {
        ValueMapDictionary d = ValueMapDictionary
                .parse(MAPPER.readTree("{\"type\":\"x\",\"pairs\":{\"reg\":{\"C1\":\"k\"}}}"));
        assertFalse(d.codeDecodePair("reg", "C1", "\u212A", false));
        assertTrue(d.codeDecodePair("reg", "C1", "K", false));
    }


    @Test
    void theLevelScopedPairFoldsAlike() throws Exception
    {
        ValueMapDictionary d = ValueMapDictionary.parse(MAPPER.readTree("""
                {"type":"meddra","house_format":2,
                 "levels":{"PT":{"STRASSE":"Straße"},"PTCD":{"AB1":"ab1"}},
                 "decodes":{"PTCD":{"ab1":"Straße"}}}
                """), ValueMapDictionary.Profile.ENGINE);
        assertTrue(d.codeDecodePairAt("PTCD", "AB1", "STRASSE", false));
        assertFalse(d.codeDecodePairAt("PTCD", "AB1", "STRASSE", true));
    }


    @Test
    void aCaseSensitivePairStillComparesAsWritten() throws Exception
    {
        ValueMapDictionary d = ValueMapDictionary
                .parse(MAPPER.readTree("{\"type\":\"x\",\"pairs\":{\"reg\":{\"C1\":\"Straße\"}}}"));
        assertFalse(d.codeDecodePair("reg", "C1", "STRASSE", true));
        assertTrue(d.codeDecodePair("reg", "C1", "Straße", true));
    }


    /**
     * DF-P1: below U+00B5 the allocation-free {@code equalsIgnoreCase} answers exactly what the
     * upper fold answers — every pair of characters below the limit, plus the limit character (µ,
     * U+00B5) against Greek capital mu (U+039C), where the two differ.
     */
    @Test
    void foldEqualsAgreesWithTheUpperFoldBelowTheFastLimit()
    {
        for (char x = 0; x < 'µ'; x++)
        {
            for (char y = 0; y < 'µ'; y++)
            {
                String a = String.valueOf(x);
                String b = String.valueOf(y);
                assertEquals(ValueMapDictionary.fold(a).equals(ValueMapDictionary.fold(b)),
                        ValueMapDictionary.foldEquals(a, b), (int) x + " / " + (int) y);
            }
        }
        assertEquals(ValueMapDictionary.fold("µ").equals(ValueMapDictionary.fold("\u039C")),
                ValueMapDictionary.foldEquals("µ", "\u039C"));
        assertTrue(ValueMapDictionary.foldEquals("µ", "\u039C"), "µ upper-folds to \u039C");
        assertTrue(ValueMapDictionary.foldEquals("ß", "SS"));
        assertFalse(ValueMapDictionary.foldEquals("\u212A", "k"));
        assertTrue(ValueMapDictionary.foldEquals("Headache", "HEADACHE"));
        assertFalse(ValueMapDictionary.foldEquals("Headache", "Nausea"));
    }

    // ------------------------------------------------------------------
    // The code<->decode lookups at their edges: a registry the dictionary does not hold, a named
    // registry that disagrees, the level-scoped decodes and their folded twin, a FORMAT load, and
    // the runtime provider's answer for a type that is not level-scoped or not loaded
    // ------------------------------------------------------------------

    /** Two pairs registries, no attributes; MedDRA-typed with PT decodes of lower-case codes. */
    private static final String PAIR_EDGE_MEDDRA = "{\"type\":\"meddra\",\"house_format\":2,"
            + "\"levels\":{\"PT\":{\"HEADACHE\":\"Headache\"}},"
            + "\"pairs\":{\"meddra\":{\"c1\":\"Headache\"},\"other\":{\"c2\":\"Nausea\"}},"
            + "\"decodes\":{\"PTCD\":{\"c1\":\"Headache\"}}}";

    private static final String PAIR_EDGE_UNII = "{\"type\":\"unii\",\"levels\":{\"NAME\":{\"X\":\"X\"}},"
            + "\"pairs\":{\"unii\":{\"U1\":\"Water\"}}}";

    private static ValueMapDictionary parseEdge(String aJson) throws Exception
    {
        return ValueMapDictionary.parse(MAPPER.readTree(aJson));
    }


    @Test
    void aNamedRegistryIsOnlyAPreference() throws Exception
    {
        ValueMapDictionary d = parseEdge(PAIR_EDGE_MEDDRA);
        assertTrue(d.codeDecodePair("meddra", "c1", "Headache", true));
        assertTrue(d.codeDecodePair("nosuch", "c2", "Nausea", true),
                "a registry the file does not hold falls through to every other");
        assertTrue(d.codeDecodePair("meddra", "c2", "Nausea", true),
                "a miss in the named registry falls through too");
        assertFalse(d.codeDecodePair("meddra", "c1", "Nausea", true),
                "the named registry's other decode is no pair");
        assertTrue(d.hasDecode("nosuch", "c2", true));
        assertTrue(d.hasDecode("meddra", "c1", true));
        assertFalse(d.hasDecode("nosuch", "c3", true));
    }


    @Test
    void theLevelDecodesAreReadVerbatimOrFolded() throws Exception
    {
        ValueMapDictionary d = parseEdge(PAIR_EDGE_MEDDRA);
        assertTrue(d.answersPairAt("PTCD"));
        assertEquals("Headache", d.codeDecodeAtLevel("PTCD", "c1", true));
        assertEquals("Headache", d.codeDecodeAtLevel("PTCD", "C1", false));
        assertNull(d.codeDecodeAtLevel("PTCD", "C1", true), "verbatim: another code");
        assertNull(d.codeDecodeAtLevel("PTCD", null, true), "no code, no decode");
        Map<String, String> verbatim = d.pairDecodes("PTCD", false);
        assertNotNull(verbatim);
        assertEquals(Map.of("c1", "Headache"), verbatim);
        Map<String, String> folded = d.pairDecodes("PTCD", true);
        assertNotNull(folded);
        assertEquals(Map.of("C1", "Headache"), folded);
        assertNull(d.pairDecodes("PT", false), "a name level holds no pair decodes");
    }


    @Test
    void aFormatLoadCannotAnswerAPairLevel(@TempDir Path dir) throws Exception
    {
        Path file = dir.resolve("meddra.json");
        Files.writeString(file, PAIR_EDGE_MEDDRA, StandardCharsets.UTF_8);
        ValueMapDictionary d = ValueMapDictionary.load(file, ValueMapDictionary.Profile.FORMAT);
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> d.answersPairAt("PTCD"));
        assertTrue(e.getMessage().startsWith("answersPairAt needs a FULL or ENGINE load"),
                e.getMessage());
    }


    @Test
    void theProviderAsksATypeThatIsNotLevelScopedForItsPairs() throws Exception
    {
        RuntimeDictionaryProvider p = new RuntimeDictionaryProvider(
                Map.of("unii", parseEdge(PAIR_EDGE_UNII)));
        assertFalse(RuntimeDictionaryProvider.levelScopedPair("unii"));
        assertTrue(p.codeDecodePairAt("unii", null, "U1", "Water", true));
        assertFalse(p.codeDecodePairAt("unii", null, "U1", "Ice", true));
        assertFalse(p.codeDecodePairAt("loinc", "X", "U1", "Water", true), "not loaded");
    }
}
