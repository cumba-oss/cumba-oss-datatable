package net.cumba.cdisc.metadata.store.seed;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.cumba.cdisc.metadata.store.LoggerCapture;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreWriter;
import net.cumba.cdisc.metadata.store.RealCorpusLocator;
import net.cumba.cdisc.metadata.store.StoreProvenance;
import net.cumba.cdisc.metadata.store.StoredCodelist;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredTerm;
import net.cumba.cdisc.metadata.store.pickle.LocalPickleSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PLAN-bugfix-ct-quoted-values (PACK N member N19, issue {@code #493}): the CT package
 * {@code sendct-2018-12-21} arrives with every comma-bearing value wrapped in CSV quotes
 * ({@code "1,3-Beta-D-Glucan"}, RFC 4180 doubled inner quotes included). The errata register's
 * {@code ct-unquote} entry {@code ct.1} corrects it at seed time, on EVERY run, for a fetched and a
 * carried copy alike, gated by the census of wrapped values it names (D1): an exact census is
 * applied, a package without any wrapped value is {@code clean} (no list, no warning), anything
 * else is {@code stale} (reported, not applied, no warning). A wrapped value in any OTHER package
 * is a seed warning, never silently normalised (D2).
 *
 * <p>
 * The fixture package is generated from the census: the first {@code n} values of each counted
 * field are CSV-wrapped, so a fixture matching the shipped entry is applied by the SHIPPED register
 * through the real seeders, and one value off makes it stale. A non-counted codelist holds the
 * values that only look like CSV wrapping and must stay unchanged.
 * </p>
 */
class CtUnquoteErrataTest
{

    private static final String QUOTED = "sendct-2018-12-21";

    private static final String ENTRY = "ct.1";

    /** The census plan §1 M1 measured on the seeded store (one per codelist/term occurrence). */
    private static final Map<String, Integer> M1_CENSUS = Map.of("term.submissionValue", 1042,
            "term.preferredTerm", 83, "term.definition", 3095, "term.synonyms", 317,
            "codelist.definition", 15);

    /** Values that are NOT CSV-wrapped comma values and must reach the store unchanged. */
    private static final List<String> LOOKALIKES = List.of("He said \"x\", y", "\"keep away\"",
            "\"", "\"\"", "\"a \"b\", c\"", "\",", "x, \"y\"", "\"a, b\"\"");

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    private Path temp;

    private Path pickleDir;

    private Path target;

    @BeforeEach
    void writeSource() throws IOException
    {
        pickleDir = Files.createDirectories(temp.resolve("pickles"));
        target = Files.createDirectories(temp.resolve("store")).resolve("metadata-cache.zip");
        SeedFixtures.writePickleDir(pickleDir);
    }

    // ------------------------------------------------------------------ fixture


    private static String wrap(String aValue)
    {
        return "\"" + aValue.replace("\"", "\"\"") + "\"";
    }


    private static String value(String aBare, int aIndex, int aWrapped, boolean aQuoted)
    {
        return aQuoted && aIndex < aWrapped ? wrap(aBare) : aBare;
    }


    /**
     * A package of {@code codelist.definition} codelists (at least one) holding the
     * {@code term.definition} terms (at least one) round-robin, the first {@code n} values of each
     * counted field CSV-wrapped when {@code aQuoted}, plus one codelist of lookalikes.
     */
    private static Map<String, Object> censusPackage(String aId, Map<String, Integer> aCensus,
            boolean aQuoted)
    {
        int submission = aCensus.getOrDefault("term.submissionValue", 0);
        int preferred = aCensus.getOrDefault("term.preferredTerm", 0);
        int definition = aCensus.getOrDefault("term.definition", 0);
        int synonyms = aCensus.getOrDefault("term.synonyms", 0);
        int codelistDefinition = aCensus.getOrDefault("codelist.definition", 0);
        int termCount = Math.max(1,
                Math.max(Math.max(submission, preferred), Math.max(definition, synonyms)));
        int codelistCount = Math.max(1, codelistDefinition);
        List<List<Map<String, Object>>> termsPerCodelist = new ArrayList<>();
        for (int c = 0; c < codelistCount; c++)
        {
            termsPerCodelist.add(new ArrayList<>());
        }
        for (int i = 0; i < termCount; i++)
        {
            Map<String, Object> term = new LinkedHashMap<>();
            term.put("submissionValue",
                    value("VALUE " + i + ", MALIGNANT", i, submission, aQuoted));
            term.put("conceptId", "C9" + i);
            term.put("preferredTerm", value("Preferred " + i + ", Term", i, preferred, aQuoted));
            // term 0 carries RFC 4180 doubled inner quotes once wrapped
            term.put("definition",
                    value(i == 0 ? "The \"shell\" of an egg, 0" : "Definition " + i + ", text", i,
                            definition, aQuoted));
            term.put("synonyms",
                    List.of(value("Synonym " + i + ", one", i, synonyms, aQuoted), "Plain " + i));
            termsPerCodelist.get(i % codelistCount).add(term);
        }
        List<Map<String, Object>> codelists = new ArrayList<>();
        for (int c = 0; c < codelistCount; c++)
        {
            Map<String, Object> codelist = new LinkedHashMap<>();
            codelist.put("submissionValue", "CL" + c);
            codelist.put("conceptId", "C8" + c);
            codelist.put("name", "Codelist " + c);
            codelist.put("preferredTerm", "Codelist " + c);
            codelist.put("definition",
                    value("Codelist definition " + c + ", text", c, codelistDefinition, aQuoted));
            codelist.put("extensible", true);
            codelist.put("terms", termsPerCodelist.get(c));
            codelists.add(codelist);
        }
        codelists.add(lookalikeCodelist());
        Map<String, Object> pkg = new LinkedHashMap<>();
        pkg.put("package", aId);
        pkg.put("codelists", codelists);
        return pkg;
    }


    private static Map<String, Object> lookalikeCodelist()
    {
        List<Map<String, Object>> terms = new ArrayList<>();
        for (int i = 0; i < LOOKALIKES.size(); i++)
        {
            Map<String, Object> term = new LinkedHashMap<>();
            term.put("submissionValue", LOOKALIKES.get(i));
            term.put("conceptId", "C7" + i);
            term.put("preferredTerm", LOOKALIKES.get(i));
            term.put("definition", LOOKALIKES.get(i));
            term.put("synonyms", List.of(LOOKALIKES.get(i)));
            terms.add(term);
        }
        Map<String, Object> codelist = new LinkedHashMap<>();
        codelist.put("submissionValue", "LOOKALIKE");
        codelist.put("conceptId", "C70000");
        codelist.put("name", "Lookalikes");
        codelist.put("definition", "\"keep away\"");
        codelist.put("synonyms", List.of("He said \"x\", y"));
        codelist.put("extensible", false);
        codelist.put("terms", terms);
        return codelist;
    }


    private static Map<String, Integer> shippedCensus()
    {
        StoreErrata.Entry entry = StoreErrata.load().entries().stream()
                .filter(e -> ENTRY.equals(e.id())).findFirst()
                .orElseThrow(() -> new AssertionError("the register holds no " + ENTRY));
        Map<String, Integer> census = new TreeMap<>();
        entry.expected().properties().forEach(e -> census.put(e.getKey(), e.getValue().asInt()));
        return census;
    }


    private void writeQuoted(Map<String, Integer> aCensus, boolean aQuoted) throws IOException
    {
        SeedFixtures.writePickle(pickleDir.resolve(QUOTED + ".pkl"),
                censusPackage(QUOTED, aCensus, aQuoted));
    }


    private StoreSeedReport pickleSeed(Path aTarget) throws IOException
    {
        return new PickleStoreSeeder(new LocalPickleSource(pickleDir))
                .seed(StoreSeedOptions.of(aTarget));
    }


    private StoreSeedReport webSeed(Path aTarget) throws IOException
    {
        Path cache = Files.createDirectories(temp.resolve("web-" + aTarget.getFileName()));
        SeedFixtures.writeWebCache(pickleDir, cache);
        return new WebApiStoreSeeder(SeedFixtures.offlineAccess(cache))
                .seed(StoreSeedOptions.of(aTarget));
    }


    private static StoredCtPackage ctPackage(Path aStore, String aId) throws IOException
    {
        try (MetadataStore store = MetadataStore.open(aStore))
        {
            return store.ctPackage(aId).orElseThrow();
        }
    }


    /** Every string of the package, codelist and term level, synonyms element-wise. */
    private static List<String> strings(StoredCtPackage aPackage)
    {
        List<String> out = new ArrayList<>();
        for (StoredCodelist c : aPackage.codelists())
        {
            add(out, c.submissionValue(), c.conceptId(), c.name(), c.preferredTerm(),
                    c.definition());
            if (c.synonyms() != null)
            {
                out.addAll(c.synonyms());
            }
            for (StoredTerm t : c.terms())
            {
                add(out, t.submissionValue(), t.conceptId(), t.preferredTerm(), t.definition());
                if (t.synonyms() != null)
                {
                    out.addAll(t.synonyms());
                }
            }
        }
        return out;
    }


    private static void add(List<String> aOut, String... aValues)
    {
        for (String v : aValues)
        {
            if (v != null)
            {
                aOut.add(v);
            }
        }
    }


    /** A value as the census counts it: CSV-wrapped and holding a comma. */
    private static boolean wrapped(String aValue)
    {
        return aValue.length() >= 2 && aValue.startsWith("\"") && aValue.endsWith("\"")
                && !aValue.substring(1, aValue.length() - 1).replace("\"\"", "").contains("\"")
                && aValue.contains(",");
    }


    private static long wrappedCount(StoredCtPackage aPackage)
    {
        return strings(aPackage).stream().filter(CtUnquoteErrataTest::wrapped).count();
    }


    private static StoredTerm term(StoredCtPackage aPackage, String aConceptId)
    {
        return aPackage.codelists().stream().flatMap(c -> c.terms().stream())
                .filter(t -> aConceptId.equals(t.conceptId())).findFirst().orElseThrow();
    }


    private static void assertBare(StoredCtPackage aPackage)
    {
        assertEquals(0, wrappedCount(aPackage), "no CSV-wrapped value is left");
        StoredTerm first = term(aPackage, "C90");
        assertEquals("VALUE 0, MALIGNANT", first.submissionValue());
        assertEquals("Preferred 0, Term", first.preferredTerm());
        assertEquals("The \"shell\" of an egg, 0", first.definition(),
                "RFC 4180: the doubled inner quotes are unescaped");
        assertEquals(List.of("Synonym 0, one", "Plain 0"), first.synonyms());
        assertEquals("Codelist definition 0, text", aPackage.codelists().get(0).definition());
        assertLookalikesUnchanged(aPackage);
    }


    private static void assertLookalikesUnchanged(StoredCtPackage aPackage)
    {
        StoredCodelist lookalikes = aPackage.codelists().stream()
                .filter(c -> "LOOKALIKE".equals(c.submissionValue())).findFirst().orElseThrow();
        assertEquals("\"keep away\"", lookalikes.definition());
        assertEquals(List.of("He said \"x\", y"), lookalikes.synonyms());
        List<String> kept = new ArrayList<>();
        for (StoredTerm t : lookalikes.terms())
        {
            assertEquals(t.submissionValue(), t.preferredTerm());
            assertEquals(t.submissionValue(), t.definition());
            assertEquals(List.of(t.submissionValue()), t.synonyms());
            kept.add(t.submissionValue());
        }
        assertEquals(new java.util.TreeSet<>(LOOKALIKES), new java.util.TreeSet<>(kept),
                "values that only look CSV-wrapped are never touched");
    }


    private static void assertAppliedOnly(StoreSeedReport aReport)
    {
        List<String> applied = aReport.errataApplied();
        assertTrue(applied.contains(ENTRY), applied + " / stale " + aReport.errataStale());
        assertEquals(ENTRY, applied.get(applied.size() - 1), "ct.1 is the register's last entry");
        assertEquals(1, applied.stream().filter(ENTRY::equals).count());
        assertTrue(aReport.errataStale().stream().noneMatch(s -> s.startsWith(ENTRY + ":")),
                aReport.errataStale().toString());
        assertTrue(aReport.errataUnreached().stream().noneMatch(s -> s.startsWith(ENTRY + ":")),
                aReport.errataUnreached().toString());
        assertTrue(aReport.errataNotApplicable().stream().noneMatch(s -> s.startsWith(ENTRY)),
                aReport.errataNotApplicable().toString());
        assertEquals(List.of(), aReport.warnings());
    }


    private static boolean mentions(List<String> aList, String aId)
    {
        return aList.stream().anyMatch(s -> s.equals(aId) || s.startsWith(aId + ":"));
    }


    /** The CT parts of a store file, by entry name. */
    private static Map<String, byte[]> ctParts(Path aStore) throws IOException
    {
        Map<String, byte[]> parts = new TreeMap<>();
        try (ZipFile zip = new ZipFile(aStore.toFile()))
        {
            for (ZipEntry entry : java.util.Collections.list(zip.entries()))
            {
                if (entry.getName().startsWith("ct/"))
                {
                    parts.put(entry.getName(), zip.getInputStream(entry).readAllBytes());
                }
            }
        }
        assertFalse(parts.isEmpty(), "the store has CT parts");
        return parts;
    }


    private static void assertSameCtParts(Path aExpected, Path aActual) throws IOException
    {
        Map<String, byte[]> expected = ctParts(aExpected);
        Map<String, byte[]> actual = ctParts(aActual);
        assertEquals(expected.keySet(), actual.keySet());
        expected.forEach((name, bytes) -> assertArrayEquals(bytes, actual.get(name), name));
    }


    /**
     * Rewrites a store with {@code aPackage} in place of the package of the same id — a store
     * seeded before {@code ct.1} existed, holding the package as the source served it.
     */
    private void replaceCtPackage(Path aStore, StoredCtPackage aPackage) throws IOException
    {
        MetadataStoreWriter writer = new MetadataStoreWriter();
        try (MetadataStore store = MetadataStore.open(aStore))
        {
            for (String entry : store.manifest().partHashes().keySet())
            {
                if (entry.startsWith("products/") && entry.endsWith(".json"))
                {
                    writer.addProduct(store.product(entry.substring("products/".length(),
                            entry.length() - ".json".length())).orElseThrow());
                }
            }
            for (String id : store.publishedCtPackages())
            {
                if (id.equals(aPackage.id()))
                {
                    writer.addCtPackage(aPackage);
                }
                else
                {
                    store.ctPackage(id).ifPresent(writer::addCtPackage);
                }
            }
            writer.publishedCtPackages(store.publishedCtPackages())
                    .productCatalogue(store.productCatalogue());
            for (StoreProvenance line : store.manifest().provenance())
            {
                writer.addProvenance(line);
            }
        }
        Path rewritten = temp.resolve("rewritten.zip");
        writer.write(rewritten);
        Files.move(rewritten, aStore, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }


    private static StoredCtPackage projectedAsServed(Map<String, Integer> aCensus)
    {
        return new StoreProjection().ctPackage(QUOTED,
                MAPPER.valueToTree(censusPackage(QUOTED, aCensus, true)));
    }

    // ------------------------------------------------------------------ the register entry


    @Test
    void theShippedEntryNamesThePackageAndTheMeasuredCensus()
    {
        List<StoreErrata.Entry> entries = StoreErrata.load().entries();
        StoreErrata.Entry last = entries.get(entries.size() - 1);
        assertEquals(ENTRY, last.id(), "ct.1 is the register's last entry");
        assertEquals("#493.1", last.issue());
        assertEquals(QUOTED, last.product());
        assertEquals("ct-unquote", last.kind());
        assertEquals(java.util.Set.of(), last.sources(), "no sources: every seed applies it (D1)");
        assertTrue(last.authority().length() > 10, last.authority());
        assertEquals(new TreeMap<>(M1_CENSUS), shippedCensus());
        assertEquals(1, entries.stream().filter(e -> "ct-unquote".equals(e.kind())).count());
    }


    @Test
    void aCtUnquoteEntryIsValidatedWhenTheRegisterIsParsed()
    {
        String valid = "{\"id\":\"c\",\"issue\":\"#493.1\",\"product\":\"sendct-2018-12-21\","
                + "\"kind\":\"ct-unquote\",\"authority\":\"the adjacent packages\","
                + "\"expected\":{\"term.submissionValue\":2}}";
        assertEquals(1, register(valid).entries().size());
        assertThrows(IllegalStateException.class,
                () -> register(valid.replace("sendct-2018-12-21", "standards/sendig/3-1")),
                "the product must be a CT package id");
        assertThrows(IllegalStateException.class,
                () -> register(valid.replace("}}", "},\"sources\":[\"pickle\"]}")),
                "a ct-unquote entry applies to every source");
        assertThrows(IllegalStateException.class,
                () -> register(valid.replace("term.submissionValue", "term.label")),
                "an unknown census field");
        assertThrows(IllegalStateException.class, () -> register(valid.replace(":2}", ":0}")),
                "a census count is positive");
        assertThrows(IllegalStateException.class, () -> register(valid.replace(":2}", ":\"2\"}")),
                "a census count is a number");
        assertThrows(IllegalStateException.class,
                () -> register(valid.replace(":2}", ":99999999999}")), "a census count is an int");
        assertThrows(IllegalStateException.class, () -> register(valid.replace(":2}", ":2.5}")),
                "a census count is integral");
        assertThrows(IllegalStateException.class,
                () -> register(valid.replace("{\"term.submissionValue\":2}", "{}")),
                "an empty census");
        assertThrows(IllegalStateException.class,
                () -> register(valid.replace("{\"term.submissionValue\":2}", "[2]")),
                "the census is an object");
        assertThrows(IllegalStateException.class,
                () -> register(valid.replace("the adjacent packages", "")), "no authority");
        assertThrows(IllegalStateException.class,
                () -> register(valid + ",{\"id\":\"p\",\"issue\":\"#282.1\",\"product\":\"p\","
                        + "\"kind\":\"set-attribute\"}"),
                "the ct-unquote entries close the register");
    }


    @Test
    void theProductPassLeavesACtUnquoteEntryToTheCtPass()
    {
        StoreErrata register = register("{\"id\":\"c\",\"issue\":\"#493.1\",\"product\":"
                + "\"sendct-2018-12-21\",\"kind\":\"ct-unquote\",\"authority\":\"the adjacent"
                + " packages\",\"expected\":{\"term.submissionValue\":2}}");
        StoreErrata.Outcome outcome = register.apply(Map.of(), List.of(),
                StoreErrata.SOURCE_WEBAPI);
        assertEquals(List.of(), outcome.applied());
        assertEquals(List.of(), outcome.stale());
        assertEquals(List.of(), outcome.unreached());
        assertEquals(List.of(), outcome.notApplicable(), "never errataNotApplicable (C M1)");
    }


    private static StoreErrata register(String aEntries)
    {
        try
        {
            return StoreErrata.parse(MAPPER.readTree("{\"entries\":[" + aEntries + "]}"));
        }
        catch (com.fasterxml.jackson.core.JsonProcessingException e)
        {
            throw new IllegalStateException(e);
        }
    }


    @Test
    void theCensusCountsEveryTextFieldAndTheUnquoteRestoresEach()
    {
        String w = "\"a, b\"";
        StoredTerm term = new StoredTerm(w, w, w, w, List.of(w, "plain", w));
        StoredTerm duplicate = new StoredTerm(w, w, w, w, List.of(w, "plain", w));
        StoredCodelist codelist = new StoredCodelist(w, w, w, w, w, List.of(w), true,
                List.of(term, duplicate));
        StoredCtPackage pkg = new StoredCtPackage(QUOTED, List.of(codelist, codelist));
        Map<String, Integer> census = StoreErrata.csvCensus(pkg);
        assertEquals(
                new TreeMap<>(Map.ofEntries(Map.entry("codelist.submissionValue", 2),
                        Map.entry("codelist.conceptId", 2), Map.entry("codelist.name", 2),
                        Map.entry("codelist.preferredTerm", 2), Map.entry("codelist.definition", 2),
                        Map.entry("codelist.synonyms", 2), Map.entry("term.submissionValue", 2),
                        Map.entry("term.conceptId", 2), Map.entry("term.preferredTerm", 2),
                        Map.entry("term.definition", 2), Map.entry("term.synonyms", 4))),
                census, "per codelist occurrence; an equal term twice in one codelist counts once");
        assertEquals(12, StoreErrata.csvWrappedValues(codelist));
        String entry = "{\"id\":\"c\",\"issue\":\"#493.1\",\"product\":\"" + QUOTED
                + "\",\"kind\":\"ct-unquote\",\"authority\":\"the adjacent packages\","
                + "\"expected\":" + MAPPER.valueToTree(census) + "}";
        StoreErrata.CtOutcome outcome = register(entry).applyCt(Map.of(QUOTED, pkg));
        assertEquals(List.of("c"), outcome.applied());
        StoredCtPackage corrected = outcome.corrected().get(QUOTED);
        assertEquals(0, wrappedCount(corrected));
        StoredCodelist c = corrected.codelists().get(0);
        assertEquals(
                new StoredCodelist("a, b", "a, b", "a, b", "a, b", "a, b", List.of("a, b"), true,
                        List.of(new StoredTerm("a, b", "a, b", "a, b", "a, b",
                                List.of("a, b", "plain", "a, b")),
                                new StoredTerm("a, b", "a, b", "a, b", "a, b",
                                        List.of("a, b", "plain", "a, b")))),
                c);
        assertEquals(Map.of(), StoreErrata.csvCensus(corrected));
    }


    @Test
    void theShortestCsvWrappedValueIsAQuotedComma()
    {
        assertTrue(StoreErrata.csvWrapped("\",\""), "the comma alone, quoted");
        assertEquals(List.of(), LOOKALIKES.stream().filter(StoreErrata::csvWrapped).toList());
        assertFalse(StoreErrata.csvWrapped(null));
        assertFalse(StoreErrata.csvWrapped(""));
    }

    // ------------------------------------------------------------------ fetched copies


    @Test
    void aQuotedPackageIsStoredBareThroughThePickleSeeder() throws IOException
    {
        writeQuoted(M1_CENSUS, true);
        StoreSeedReport report = pickleSeed(target);
        assertBare(ctPackage(target, QUOTED));
        assertAppliedOnly(report);
    }


    @Test
    void aQuotedPackageIsStoredBareThroughTheWebApiSeeder() throws IOException
    {
        writeQuoted(M1_CENSUS, true);
        StoreSeedReport report = webSeed(target);
        assertBare(ctPackage(target, QUOTED));
        assertAppliedOnly(report);
    }


    @Test
    void theCorrectedCtPartEqualsTheBareSourceByteForByte() throws IOException
    {
        writeQuoted(M1_CENSUS, true);
        pickleSeed(target);
        writeQuoted(M1_CENSUS, false);
        Path bare = temp.resolve("bare.zip");
        pickleSeed(bare);
        assertSameCtParts(bare, target);
    }

    // ------------------------------------------------------------------ carried copies


    @Test
    void aCarriedQuotedCopyIsCorrectedOnAPlainPickleReSeed() throws IOException
    {
        writeQuoted(M1_CENSUS, false);
        Path bare = temp.resolve("bare.zip");
        pickleSeed(bare);
        Files.copy(bare, target);
        replaceCtPackage(target, projectedAsServed(M1_CENSUS));
        assertEquals(wrappedCount(projectedAsServed(M1_CENSUS)),
                wrappedCount(ctPackage(target, QUOTED)),
                "the baseline holds the package as the source served it");

        // the source still serves the package: carried anyway (CT is immutable once published)
        StoreSeedReport report = pickleSeed(target);
        assertEquals(4, report.ctPackagesCarried());
        assertEquals(0, report.ctPackagesFetched());
        assertBare(ctPackage(target, QUOTED));
        assertAppliedOnly(report);
        assertSameCtParts(bare, target);
    }


    @Test
    void aCarriedQuotedCopyIsCorrectedByAWebApiSeedLackingThePackage() throws IOException
    {
        writeQuoted(M1_CENSUS, false);
        Path bare = temp.resolve("bare.zip");
        pickleSeed(bare);
        Files.copy(bare, target);
        replaceCtPackage(target, projectedAsServed(M1_CENSUS));
        Files.delete(pickleDir.resolve(QUOTED + ".pkl"));

        StoreSeedReport report = webSeed(target);
        assertEquals(4, report.ctPackagesCarried());
        assertBare(ctPackage(target, QUOTED));
        assertAppliedOnly(report);
        assertSameCtParts(bare, target);
    }


    @Test
    void aCarriedCorrectedCopyIsCleanOnTheNextSeed() throws IOException
    {
        writeQuoted(M1_CENSUS, true);
        Path first = temp.resolve("first.zip");
        pickleSeed(first);
        Files.copy(first, target);
        Files.delete(pickleDir.resolve(QUOTED + ".pkl"));
        StoreSeedReport report;
        try (LoggerCapture log = LoggerCapture.attach(SeedRun.class.getName()))
        {
            report = webSeed(target);
            assertTrue(log.containsMessageContaining("holds no CSV-wrapped value"),
                    log.messages().toString());
        }
        assertClean(report);
        assertSameCtParts(first, target);
    }

    // ------------------------------------------------------------------ the census gate


    @Test
    void aCensusMismatchIsStaleNotAppliedAndNoWarning() throws IOException
    {
        Map<String, Integer> offByOne = new TreeMap<>(M1_CENSUS);
        offByOne.put("term.submissionValue", 1041);
        writeQuoted(offByOne, true);
        StoreSeedReport report;
        List<Object> staleNotices = new ArrayList<>();
        try (LoggerCapture log = LoggerCapture.attach(SeedRun.class.getName()))
        {
            report = pickleSeed(target);
            for (int i = 0; i < log.records().size(); i++)
            {
                String message = log.records().get(i).getMessage();
                if (message != null && message.contains("errata entry stale"))
                {
                    staleNotices.addAll(List.of(log.parametersOf(i)));
                }
            }
        }
        List<String> stale = report.errataStale().stream().filter(s -> s.startsWith(ENTRY + ":"))
                .toList();
        assertEquals(1, stale.size(), report.errataStale().toString());
        assertTrue(staleNotices.contains(stale.get(0)),
                "the stale entry is an INFO notice like a product entry's: " + staleNotices);
        assertTrue(stale.get(0).contains("term.submissionValue=1041"), stale.get(0));
        assertTrue(stale.get(0).contains("term.submissionValue=1042"), stale.get(0));
        assertFalse(mentions(report.errataApplied(), ENTRY));
        assertFalse(mentions(report.errataUnreached(), ENTRY));
        assertEquals(List.of(), report.warnings(),
                "C L4: a stale ct.1 is no warning, and its package is not the guard's");
        assertTrue(report.details().stream().anyMatch(d -> d.contains(stale.get(0))),
                report.details().toString());
        StoredCtPackage stored = ctPackage(target, QUOTED);
        assertEquals(wrappedCount(projectedAsServed(offByOne)), wrappedCount(stored),
                "D4: reported, NOT applied - the source's values stay");
    }


    @Test
    void aBarePackageIsCleanInNoListAndNoWarning() throws IOException
    {
        writeQuoted(M1_CENSUS, false);
        StoreSeedReport report;
        try (LoggerCapture log = LoggerCapture.attach(SeedRun.class.getName()))
        {
            report = pickleSeed(target);
            assertTrue(log.containsMessageContaining("holds no CSV-wrapped value"),
                    log.messages().toString());
        }
        assertClean(report);
        assertBare(ctPackage(target, QUOTED));
    }


    private static void assertClean(StoreSeedReport aReport)
    {
        assertFalse(mentions(aReport.errataApplied(), ENTRY), aReport.errataApplied().toString());
        assertFalse(mentions(aReport.errataStale(), ENTRY), aReport.errataStale().toString());
        assertFalse(mentions(aReport.errataUnreached(), ENTRY),
                aReport.errataUnreached().toString());
        assertFalse(mentions(aReport.errataNotApplicable(), ENTRY));
        assertEquals(List.of(), aReport.warnings());
    }


    @Test
    void anAbsentPackageIsUnreachedNotClean() throws IOException
    {
        StoreSeedReport report;
        try (LoggerCapture log = LoggerCapture.attach(SeedRun.class.getName()))
        {
            report = pickleSeed(target);
            assertFalse(log.containsMessageContaining("holds no CSV-wrapped value"),
                    "an absent package is not clean");
        }
        List<String> unreached = report.errataUnreached();
        assertEquals(ENTRY + ": package " + QUOTED + " not in this source",
                unreached.get(unreached.size() - 1), "register order: the CT pass reports last");
        assertTrue(unreached.size() > 1 && unreached.get(0).contains(": product "),
                "the product pass's unreached entries come first: " + unreached);
        assertFalse(mentions(report.errataApplied(), ENTRY));
        assertFalse(mentions(report.errataStale(), ENTRY));
        assertFalse(mentions(report.errataNotApplicable(), ENTRY));
    }

    // ------------------------------------------------------------------ the guard (D2)


    @Test
    void aWrappedValueInAnotherPackageIsAWarningAndStaysAsServed() throws IOException
    {
        Map<String, Object> pkg = censusPackage(SeedFixtures.PKG_1,
                Map.of("term.submissionValue", 2, "term.definition", 1), true);
        SeedFixtures.writePickle(pickleDir.resolve(SeedFixtures.PKG_1 + ".pkl"), pkg);
        StoreSeedReport report = pickleSeed(target);
        assertEquals(1, report.warnings().size(), report.warnings().toString());
        String warning = report.warnings().get(0);
        assertTrue(warning.startsWith(SeedFixtures.PKG_1 + ": 3 CT values are wrapped in CSV"),
                warning);
        assertEquals(3, wrappedCount(ctPackage(target, SeedFixtures.PKG_1)),
                "D2: a guard, never a silent normalisation");
    }


    @Test
    void theGuardCountsALookalikeFreePackageAsClean() throws IOException
    {
        Map<String, Object> pkg = censusPackage(SeedFixtures.PKG_1, Map.of(), true);
        SeedFixtures.writePickle(pickleDir.resolve(SeedFixtures.PKG_1 + ".pkl"), pkg);
        assertEquals(List.of(), pickleSeed(target).warnings(),
                "lookalikes are no CSV-wrapped comma value");
    }

    // ------------------------------------------------------------------ the real artefact


    /**
     * The real {@code sendct-2018-12-21} and its two neighbours from the pickle corpus — a seed,
     * the one use of the pickle the owner rule admits: {@code ct.1} applies (the census is the real
     * one), {@code 1,3-Beta-D-Glucan} is stored bare, and the guard is silent on the neighbours.
     */
    @Test
    void theRealPackageIsCorrectedAndItsNeighboursAreClean() throws IOException
    {
        assumeTrue(RealCorpusLocator.locate().isPresent(), RealCorpusLocator.ABSENT_MESSAGE);
        Path corpus = RealCorpusLocator.locate().orElseThrow();
        Path source = Files.createDirectories(temp.resolve("real"));
        for (String id : List.of("sendct-2018-09-28", QUOTED, "sendct-2019-03-29"))
        {
            Files.copy(corpus.resolve(id + ".pkl"), source.resolve(id + ".pkl"));
        }
        StoreSeedReport report = new PickleStoreSeeder(new LocalPickleSource(source))
                .seed(StoreSeedOptions.of(target));
        assertTrue(report.errataApplied().contains(ENTRY),
                report.errataApplied() + " / stale " + report.errataStale());
        assertTrue(report.warnings().stream().noneMatch(w -> w.contains("CSV")),
                report.warnings().toString());
        try (MetadataStore store = MetadataStore.open(target))
        {
            StoredCtPackage pkg = store.ctPackage(QUOTED).orElseThrow();
            assertEquals(0, wrappedCount(pkg));
            StoredCodelist lbtest = pkg.codelists().stream()
                    .filter(c -> "C67154".equals(c.conceptId())).findFirst().orElseThrow();
            assertTrue(
                    lbtest.terms().stream()
                            .anyMatch(t -> "1,3-Beta-D-Glucan".equals(t.submissionValue())),
                    "the conformant LBTEST value is a term");
            for (String id : List.of("sendct-2018-09-28", "sendct-2019-03-29"))
            {
                assertEquals(0, wrappedCount(store.ctPackage(id).orElseThrow()), id);
            }
        }
    }
}
