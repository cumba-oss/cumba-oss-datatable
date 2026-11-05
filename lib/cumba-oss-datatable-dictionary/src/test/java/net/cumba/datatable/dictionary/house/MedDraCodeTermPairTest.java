package net.cumba.datatable.dictionary.house;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.cumba.datatable.dictionary.convert.DictionaryInstaller;
import net.cumba.datatable.dictionary.convert.LocalDictionarySource;
import net.cumba.datatable.dictionary.convert.MedDraConverter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code PLAN-meddra-code-term-pairs} (engine gap G-28), the dictionary half: the engine's load
 * ({@link ValueMapDictionary.Profile#ENGINE}) holds the {@code decodes} of the five MedDRA code
 * levels ({@code PLAN-corej-engine-cdash-metadata} E-11, CE-Q5 (a); PT only before it, MP-Q2 (b))
 * and answers a MedDRA code&harr;term pair <b>at the code level the code column reads</b>
 * ({@link RuntimeDictionaryProvider#codeDecodePairAt}), never by a scan across levels.
 *
 * <p>
 * ⚠ The house file is built <b>through {@link MedDraConverter}</b> from a mini {@code MedAscii} set
 * and installed by {@link DictionaryInstaller} (the G-24 lesson: a hand-written {@code decodes}
 * section passes tests the converter's output fails). The one hand-written document here
 * ({@link #theFoldedTwinFoldsACodeThatChangesUnderFolding}) tests the case folding of a code with
 * letters, which no MedDRA code has.
 * </p>
 */
class MedDraCodeTermPairTest
{

    private static final String MEDDRA = "meddra";

    private static final String PTCD = "PTCD";

    /** The PT Headache. */
    private static final String HEADACHE_CODE = "10019211";

    /** The PT Nausea. */
    private static final String NAUSEA_CODE = "10028813";

    /** The LLT Cephalgia (of the PT Headache), its own code. */
    private static final String CEPHALGIA_CODE = "10019210";

    /** The HLT Headaches NEC. */
    private static final String HLT_CODE = "10019231";

    /** The SOC Nervous system disorders. */
    private static final String SOC_CODE = "10029205";

    @TempDir
    Path tmp;

    private Path raw;

    private Path store;

    @BeforeEach
    void install() throws IOException
    {
        raw = Files.createDirectories(tmp.resolve("raw"));
        write("llt.asc", CEPHALGIA_CODE + "$Cephalgia$" + HEADACHE_CODE + "$",
                // the self-referencing LLT: the PT's own code and name
                HEADACHE_CODE + "$Headache$" + HEADACHE_CODE + "$",
                "10000099$Head pain$" + HEADACHE_CODE + "$",
                NAUSEA_CODE + "$Nausea$" + NAUSEA_CODE + "$");
        write("pt.asc", HEADACHE_CODE + "$Headache$$" + SOC_CODE + "$",
                NAUSEA_CODE + "$Nausea$$10017947$");
        write("hlt.asc", HLT_CODE + "$Headaches NEC$", "10028817$Nausea and vomiting symptoms$");
        write("hlgt.asc", "10019233$Headaches$", "10018012$Gastrointestinal signs and symptoms$");
        write("soc.asc", SOC_CODE + "$Nervous system disorders$Nerv$",
                "10017947$Gastrointestinal disorders$Gastr$");
        write("mdhier.asc",
                HEADACHE_CODE + "$" + HLT_CODE + "$10019233$" + SOC_CODE
                        + "$Headache$Headaches NEC$Headaches$Nervous system disorders$Nerv$$"
                        + SOC_CODE + "$Y$",
                NAUSEA_CODE + "$10028817$10018012$10017947$Nausea$Nausea and vomiting symptoms"
                        + "$Gastrointestinal signs and symptoms$Gastrointestinal disorders$Gastr$$"
                        + "10017947$Y$");
        write("meddra_release.asc", "27.0$English$$");
        store = tmp.resolve("store");
        assertEquals("27.0", new DictionaryInstaller(store).install(new LocalDictionarySource(raw),
                new MedDraConverter(), null, true));
    }


    private void write(String aFileName, String... aLines) throws IOException
    {
        Files.writeString(raw.resolve(aFileName), String.join("\n", aLines) + "\n",
                StandardCharsets.UTF_8);
    }


    /** The installed house file (plain or gzipped — the installer picks by size). */
    private Path installedFile() throws IOException
    {
        try (Stream<Path> files = Files.walk(store))
        {
            return files.filter(p -> p.getFileName().toString().startsWith("meddra.json"))
                    .findFirst().orElseThrow();
        }
    }


    private RuntimeDictionaryProvider engineProvider() throws IOException
    {
        return DictionaryStore.load(store, Map.of());
    }


    @Test
    void theEngineLoadAnswersAPtPairFromTheConvertersDecodes() throws IOException
    {
        RuntimeDictionaryProvider provider = engineProvider();
        ValueMapDictionary dict = provider.dictionaryOf(MEDDRA);
        assertNotNull(dict);
        assertEquals(ValueMapDictionary.Profile.ENGINE, dict.getProfile());
        assertEquals(ValueMapDictionary.HOUSE_FORMAT_3, dict.houseFormat());

        assertTrue(provider.answersPairAt(MEDDRA, PTCD));
        assertTrue(provider.codeDecodePairAt(MEDDRA, PTCD, HEADACHE_CODE, "Headache", true));
        assertTrue(provider.codeDecodePairAt(MEDDRA, PTCD, NAUSEA_CODE, "Nausea", true));
        assertFalse(provider.codeDecodePairAt(MEDDRA, PTCD, HEADACHE_CODE, "Nausea", true),
                "a PT code with another PT's name is a mis-coded pair");
        assertFalse(provider.codeDecodePairAt(MEDDRA, PTCD, "10099999", "Headache", true),
                "a code the PT level does not hold");
        assertFalse(provider.codeDecodePairAt(MEDDRA, PTCD, HEADACHE_CODE, "HEADACHE", true),
                "case-sensitive by default (D-TA-3)");
        assertTrue(provider.codeDecodePairAt(MEDDRA, PTCD, HEADACHE_CODE, "HEADACHE", false),
                "case_sensitive: false folds the term");
        assertFalse(provider.codeDecodePairAt(MEDDRA, PTCD, null, "Headache", true));
        assertFalse(provider.codeDecodePairAt(MEDDRA, PTCD, HEADACHE_CODE, null, true));
        assertEquals("Headache", dict.codeDecodeAtLevel(PTCD, HEADACHE_CODE, true));
        assertNull(dict.codeDecodeAtLevel(PTCD, CEPHALGIA_CODE, true));
        // the pair never entered the fall-through scan's sections (MP-Q1 (a′): nothing in pairs)
        assertFalse(provider.codeDecodePair(MEDDRA, MEDDRA, HEADACHE_CODE, "Headache", true));
        assertFalse(provider.hasDecode(MEDDRA, MEDDRA, HEADACHE_CODE, true),
                "dictionary_has_decode stays blind to MedDRA (MP-Q4 (b))");
    }


    /**
     * ⛔ The cross-level control (review HIGH-4): the file pairs the LLT code 10019210 with its LLT
     * name Cephalgia, the HLT and SOC codes with theirs — a scan over every {@code decodes} level
     * would pass each as a PT pair (a mis-coded {@code AEPTCD}). The PT level answers none of them,
     * in the engine's load and in the full one.
     */
    @Test
    void anLltOrHltOrSocCodeWithItsOwnNameIsNoPtPair() throws IOException
    {
        ValueMapDictionary full = ValueMapDictionary.load(installedFile());
        assertEquals("Cephalgia", full.decode("LLTCD", CEPHALGIA_CODE),
                "the LLT pair is in the file — the control is live");
        assertEquals("Headaches NEC", full.decode("HLTCD", HLT_CODE));
        assertEquals("Nervous system disorders", full.decode("SOCCD", SOC_CODE));
        ValueMapDictionary engine = engineProvider().dictionaryOf(MEDDRA);
        assertNotNull(engine);
        for (ValueMapDictionary d : List.of(engine, full))
        {
            for (boolean cs : new boolean[]
            {
                    true, false
            })
            {
                String p = d.getProfile() + " cs=" + cs;
                assertFalse(d.codeDecodePairAt(PTCD, CEPHALGIA_CODE, "Cephalgia", cs), p);
                assertFalse(d.codeDecodePairAt(PTCD, "10000099", "Head pain", cs), p);
                assertFalse(d.codeDecodePairAt(PTCD, HLT_CODE, "Headaches NEC", cs), p);
                assertFalse(d.codeDecodePairAt(PTCD, SOC_CODE, "Nervous system disorders", cs), p);
                // the self-referencing LLT shares the PT's code and name: the PT's own pair
                assertTrue(d.codeDecodePairAt(PTCD, HEADACHE_CODE, "Headache", cs), p);
            }
        }
    }


    /**
     * E-11 / CE-Q5 (a): the five MedDRA code levels are the pair levels; the engine's load holds
     * their {@code decodes} and nothing else, and each numeric level's folded twin is the verbatim
     * map (no second copy). A name level or an unknown level is no pair level. (MP-Q2 (b) held
     * {@code PTCD} alone.)
     */
    @Test
    void theEngineLoadHoldsTheDecodesOfTheFiveCodeLevels() throws IOException
    {
        Set<String> five = Set.of("LLTCD", PTCD, "HLTCD", "HLGTCD", "SOCCD");
        assertEquals(five, ValueMapDictionary.enginePairLevels(MEDDRA));
        assertEquals(five, RuntimeDictionaryProvider.pairLevelsOf("MedDRA"));
        assertEquals(List.of("LLTCD", PTCD, "HLTCD", "HLGTCD", "SOCCD"),
                List.copyOf(ValueMapDictionary.enginePairLevels(MEDDRA)),
                "child to parent: the order a report and a warning name them in");
        assertEquals(Set.of(), ValueMapDictionary.enginePairLevels("unii"));
        assertTrue(RuntimeDictionaryProvider.levelScopedPair("MEDDRA"));
        assertFalse(RuntimeDictionaryProvider.levelScopedPair("unii"));
        assertFalse(RuntimeDictionaryProvider.levelScopedPair(null));

        ValueMapDictionary engine = engineProvider().dictionaryOf(MEDDRA);
        assertNotNull(engine);
        assertEquals(five, engine.heldDecodeLevels());
        assertEquals(five, ValueMapDictionary.load(installedFile()).heldDecodeLevels());
        for (String level : five)
        {
            assertTrue(engine.answersPairAt(level), level);
            Map<String, String> verbatim = engine.pairDecodes(level, false);
            assertNotNull(verbatim, level);
            assertSame(verbatim, engine.pairDecodes(level, true), level
                    + ": a numeric code folds to itself, the folded twin is the verbatim map");
        }
        for (String level : List.of("LLT", "PT", "HLT", "SOC", "NOPE"))
        {
            assertFalse(engine.answersPairAt(level), level);
            assertThrows(IllegalStateException.class,
                    () -> engine.codeDecodeAtLevel(level, CEPHALGIA_CODE, true), level);
        }
    }


    /**
     * E-11: each code level answers its own pairs and no other level's — an LLT code with its LLT
     * name pairs at {@code LLTCD} (and a PT's self-referencing LLT too), a mis-coded LLT (another
     * LLT's name, or a PT name the LLT does not carry) does not, and an HLT or SOC code is no LLT
     * code; the HLT, HLGT and SOC levels likewise. The engine's load and the full one agree.
     */
    @Test
    void eachCodeLevelAnswersItsOwnPairsAndNoOtherLevels() throws IOException
    {
        ValueMapDictionary full = ValueMapDictionary.load(installedFile());
        ValueMapDictionary engine = engineProvider().dictionaryOf(MEDDRA);
        assertNotNull(engine);
        for (ValueMapDictionary d : List.of(engine, full))
        {
            String p = d.getProfile().toString();
            assertTrue(d.codeDecodePairAt("LLTCD", CEPHALGIA_CODE, "Cephalgia", true), p);
            assertTrue(d.codeDecodePairAt("LLTCD", HEADACHE_CODE, "Headache", true),
                    p + ": the PT's self-referencing LLT");
            assertTrue(d.codeDecodePairAt("LLTCD", CEPHALGIA_CODE, "CEPHALGIA", false), p);
            assertFalse(d.codeDecodePairAt("LLTCD", CEPHALGIA_CODE, "Head pain", true),
                    p + ": a mis-coded LLT (another LLT's name)");
            assertFalse(d.codeDecodePairAt("LLTCD", CEPHALGIA_CODE, "Headache", true),
                    p + ": a mis-coded LLT (its PT's name)");
            assertFalse(d.codeDecodePairAt("LLTCD", HLT_CODE, "Headaches NEC", true),
                    p + ": an HLT code with its own name is no LLT pair");
            assertFalse(d.codeDecodePairAt("LLTCD", SOC_CODE, "Nervous system disorders", true),
                    p + ": a SOC code with its own name is no LLT pair");
            assertTrue(d.codeDecodePairAt("HLTCD", HLT_CODE, "Headaches NEC", true), p);
            assertFalse(d.codeDecodePairAt("HLTCD", HEADACHE_CODE, "Headache", true),
                    p + ": a PT code is no HLT code");
            assertTrue(d.codeDecodePairAt("HLGTCD", "10019233", "Headaches", true), p);
            assertFalse(d.codeDecodePairAt("HLGTCD", HLT_CODE, "Headaches NEC", true), p);
            assertTrue(d.codeDecodePairAt("SOCCD", SOC_CODE, "Nervous system disorders", true), p);
            assertFalse(d.codeDecodePairAt("SOCCD", SOC_CODE, "Nerv", true),
                    p + ": the SOC abbreviation is not its name");
        }
    }


    /**
     * MED-7: a house-format-1 install (no {@code decodes}) is loaded — its membership and hierarchy
     * rules answer — but cannot answer a pair: the capability says so with the operator's remedy,
     * and the lookup refuses loudly instead of answering "no pair" on every row.
     */
    @Test
    void aHouseFormat1InstallAnswersNoPairAndSaysWhy() throws IOException
    {
        ObjectMapper mapper = new ObjectMapper();
        ObjectNode doc = (ObjectNode) mapper.readTree(Files.readAllBytes(installedFile()));
        doc.remove(ValueMapDictionary.DECODES);
        doc.remove(ValueMapDictionary.HOUSE_FORMAT);
        Path flat = Files.createDirectories(tmp.resolve("flat"));
        mapper.writeValue(flat.resolve("meddra.json").toFile(), doc);

        RuntimeDictionaryProvider provider = RuntimeDictionaryProvider.loadDirectory(flat);
        assertTrue(provider.isAvailable(MEDDRA));
        assertTrue(provider.isValidTerm(MEDDRA, "PT", "Headache"));
        assertFalse(provider.answersPairAt(MEDDRA, PTCD));
        String detail = provider.pairGapDetail(MEDDRA, PTCD);
        assertTrue(detail.contains("decodes.PTCD") && detail.contains("re-install"), detail);
        ValueMapDictionary dict = provider.dictionaryOf(MEDDRA);
        assertNotNull(dict);
        assertThrows(IllegalStateException.class,
                () -> dict.codeDecodeAtLevel(PTCD, HEADACHE_CODE, true));
        assertThrows(IllegalStateException.class,
                () -> provider.codeDecodePairAt(MEDDRA, PTCD, HEADACHE_CODE, "Headache", true));
    }


    /**
     * The provider's capability for the other two cases: a level outside the pair table says which
     * levels are built, a type that is not loaded answers {@code false}, and a type whose pairs are
     * not level-scoped answers whenever it is loaded (its scan path is unchanged).
     */
    @Test
    void theCapabilityNamesTheBuiltLevelAndLeavesOtherTypesAsBefore() throws IOException
    {
        RuntimeDictionaryProvider provider = engineProvider();
        assertTrue(provider.answersPairAt(MEDDRA, "LLTCD"), "E-11: LLTCD is a pair level");
        assertFalse(provider.answersPairAt(MEDDRA, "PT"), "a name level is no code level");
        String detail = provider.pairGapDetail(MEDDRA, "PT");
        assertEquals("its code↔term pairs are built at [HLGTCD, HLTCD, LLTCD, PTCD, SOCCD]"
                + " only, not at PT", detail);
        assertFalse(provider.answersPairAt(MEDDRA, null));
        assertFalse(provider.answersPairAt("unii", null), "not loaded");

        RuntimeDictionaryProvider unii = RuntimeDictionaryProvider
                .loadDirectory(ProfileEquivalenceTest.resources("engine-dictionaries"));
        assertTrue(unii.isAvailable("unii"));
        assertTrue(unii.answersPairAt("unii", null), "UNII pairs read the registry scan");
    }


    /** The folded twin of a code that changes under folding is a real twin (a letter code). */
    @Test
    void theFoldedTwinFoldsACodeThatChangesUnderFolding() throws IOException
    {
        ValueMapDictionary d = ValueMapDictionary.parse(new ObjectMapper().readTree("""
                {"type":"meddra","house_format":2,
                 "levels":{"PT":{"HEADACHE":"Headache"},"PTCD":{"AB1":"ab1"}},
                 "decodes":{"PTCD":{"ab1":"Headache"},"LLTCD":{"x9":"Cephalgia"}}}
                """), ValueMapDictionary.Profile.ENGINE);
        assertEquals(Set.of(PTCD, "LLTCD"), d.heldDecodeLevels());
        assertTrue(d.codeDecodePairAt("LLTCD", "X9", "cephalgia", false),
                "every pair level gets its folded twin");
        assertFalse(d.codeDecodePairAt("LLTCD", "X9", "Cephalgia", true));
        assertTrue(d.codeDecodePairAt(PTCD, "ab1", "Headache", true));
        assertFalse(d.codeDecodePairAt(PTCD, "AB1", "Headache", true));
        assertTrue(d.codeDecodePairAt(PTCD, "AB1", "headache", false));
        assertEquals("Headache", d.codeDecodeAtLevel(PTCD, "AB1", false));
        assertNull(d.codeDecodeAtLevel(PTCD, "AB1", true));
    }
}
