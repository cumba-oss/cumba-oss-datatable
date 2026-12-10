package net.cumba.cdisc.metadata.store.seed;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import net.cumba.cdisc.metadata.store.CodetableEdition;
import net.cumba.cdisc.metadata.store.CodetableFixtures;
import net.cumba.cdisc.metadata.store.CodetableState;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreFixtures;
import net.cumba.cdisc.metadata.store.MetadataStoreWriter;
import net.cumba.cdisc.metadata.store.StoreFormatException;
import net.cumba.cdisc.metadata.store.StoreManifest;
import net.cumba.cdisc.metadata.store.StoreProvenance;
import net.cumba.cdisc.metadata.store.StoredCodetables;
import net.cumba.cdisc.metadata.store.pickle.LocalPickleSource;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableFolderReader;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableWorkbooks;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The codetables-only update (PLAN-feature-settings-rework SRW-C10, P3): every entry but the
 * manifest and the codetables part copied byte for byte, the manifest's hashes verified by the
 * store's own reader, the provenance line replaced in place or inserted before the errata line, a
 * folder of zero editions never wiping stored codetables, the refusals before any write, and the
 * dry run.
 */
class StoreCodetablesUpdateTest
{

    private static final String MANIFEST = "manifest.json";

    private static final String CODETABLES = "ct/codetables.json";

    private static final String DD_2023 = "DD_Codetable_Mapping_2023-06-30.xlsx";

    @TempDir
    private Path temp;

    private Path pickleDir;

    private Path store;

    private Path out;

    private Path folder;

    private Path empty;

    @BeforeEach
    void writeSource() throws IOException
    {
        pickleDir = Files.createDirectories(temp.resolve("pickles"));
        SeedFixtures.writePickleDir(pickleDir);
        store = temp.resolve("store").resolve("metadata-cache.zip");
        out = temp.resolve("store").resolve("metadata-cache.zip.staged");
        folder = Files.createDirectories(temp.resolve("codetables"));
        CodetableWorkbooks.ddShaped().write(folder.resolve(DD_2023));
        empty = Files.createDirectories(temp.resolve("empty"));
    }


    private StoreSeedReport seed(Path aTarget, @Nullable Path aCodetablesDir) throws IOException
    {
        StoreSeedOptions options = StoreSeedOptions.of(aTarget);
        return new PickleStoreSeeder(new LocalPickleSource(pickleDir))
                .seed(aCodetablesDir == null ? options : options.withCodetablesDir(aCodetablesDir));
    }


    private StoreSeedReport seed(Path aTarget) throws IOException
    {
        return seed(aTarget, null);
    }


    /**
     * The owner's scenario: a store seeded without the folder gets the part, every other entry byte
     * for byte, and its line right before the errata line, which stays last.
     */
    @Test
    void aStoreSeededWithoutCodetablesGetsThePartAndTheLineBeforeTheErrataLine() throws IOException
    {
        seed(store);
        byte[] storeBefore = Files.readAllBytes(store);
        List<StoreProvenance> before = provenanceOf(store);

        StoreSeedReport report = StoreCodetablesUpdate.update(store, out, folder, false);

        assertArrayEquals(storeBefore, Files.readAllBytes(store), "the source store is only read");
        assertEveryOtherEntryByteIdentical(store, out);
        try (MetadataStore updated = MetadataStore.open(out))
        {
            StoredCodetables.Seeded seeded = (StoredCodetables.Seeded) updated.codetables();
            assertEquals(CodetableState.SEEDED, seeded.state());
            assertEquals(List.of("DD"),
                    seeded.editions().stream().map(CodetableEdition::id).toList());
            StoreManifest manifest = updated.manifest();
            assertEquals(seeded.partSha256(), manifest.partHashes().get(CODETABLES),
                    "the manifest declares the new part's hash");
            List<StoreProvenance> expected = new ArrayList<>(before);
            expected.add(before.size() - 1, new StoreProvenance(CodetablesProvenance.SOURCE,
                    "sha256:" + seeded.partSha256() + " editions:DD@2023-06-30 reader:1", ""));
            assertEquals(expected, manifest.provenance(),
                    "inserted immediately before the errata line; every other line kept in order");
            assertEquals(StoreErrata.PROVENANCE_SOURCE,
                    manifest.provenance().get(manifest.provenance().size() - 1).source(),
                    "the errata line stays last");
        }
        assertEquals(List.of("codetables: read 1 editions from " + folder + ": DD@2023-06-30",
                "codetables: 1 sheets, 5 pairings (3 result, 2 unit, 0 unclassified), reader"
                        + " revision 1"),
                report.codetableLines());
        assertEquals(0, report.productsSeeded());
        assertEquals(0, report.ctPackagesFetched());
        assertTrue(report.productsCarried() > 0, report.summary());
        assertTrue(report.ctPackagesCarried() > 0, report.summary());
        assertEquals(List.of(), report.warnings());
        assertEquals(folder.toString(), report.sourceRef());
        assertEquals(out, report.target());
        assertEquals(Files.size(out), report.storeBytes());
    }


    /** The update and a seed with the same folder write the same store, manifest included. */
    @Test
    void theUpdateWritesWhatASeedWithTheFolderWrites() throws IOException
    {
        seed(store);
        StoreCodetablesUpdate.update(store, out, folder, false);
        Path seeded = temp.resolve("seeded").resolve("metadata-cache.zip");
        StoreSeedReport report = seed(seeded, folder);
        assertEntriesEqual(entries(seeded), entries(out));
        assertEquals(report.codetableLines(),
                StoreCodetablesUpdate.update(store, out, folder, true).codetableLines(),
                "the same report lines");
    }


    /**
     * Zero editions over a store without codetables: the zero-edition part and its line, as a seed
     * with that folder writes them.
     */
    @Test
    void zeroEditionsOverAStoreWithoutCodetablesWriteAZeroEditionPartAsASeedDoes()
        throws IOException
    {
        seed(store);
        StoreSeedReport report = StoreCodetablesUpdate.update(store, out, empty, false);
        assertEveryOtherEntryByteIdentical(store, out);
        try (MetadataStore updated = MetadataStore.open(out))
        {
            StoredCodetables.Seeded part = (StoredCodetables.Seeded) updated.codetables();
            assertEquals(List.of(), part.editions());
            assertEquals(1, codetableLines(updated.manifest().provenance()).size());
        }
        Path seeded = temp.resolve("seeded").resolve("metadata-cache.zip");
        StoreSeedReport seedReport = seed(seeded, empty);
        assertEntriesEqual(entries(seeded), entries(out));
        assertEquals(seedReport.codetableLines(), report.codetableLines());
        assertEquals(
                "codetables: the folder " + empty
                        + " holds no readable codetable mapping file - zero editions seeded",
                report.codetableLines().get(0));
    }


    @Test
    void anExistingLineIsReplacedInPlace() throws IOException
    {
        seed(store, folder);
        List<StoreProvenance> before = provenanceOf(store);
        int at = before.indexOf(codetableLines(before).get(0));
        Path newer = Files.createDirectories(temp.resolve("newer"));
        CodetableWorkbooks.ddShaped().write(newer.resolve("DD_Codetable_Mapping_2024-03-29.xlsx"));

        StoreCodetablesUpdate.update(store, out, newer, false);

        assertEveryOtherEntryByteIdentical(store, out);
        try (MetadataStore updated = MetadataStore.open(out))
        {
            StoredCodetables.Seeded seeded = (StoredCodetables.Seeded) updated.codetables();
            List<StoreProvenance> after = updated.manifest().provenance();
            assertEquals(before.size(), after.size(), "replaced, not added");
            List<StoreProvenance> expected = new ArrayList<>(before);
            expected.set(at, new StoreProvenance(CodetablesProvenance.SOURCE,
                    "sha256:" + seeded.partSha256() + " editions:DD@2024-03-29 reader:1", ""));
            assertEquals(expected, after);
            assertEquals(seeded.partSha256(), updated.manifest().partHashes().get(CODETABLES));
        }
    }


    /** An update in place replaces the store atomically and leaves no temp file. */
    @Test
    void anUpdateInPlaceReplacesTheStore() throws IOException
    {
        seed(store);
        Path copy = temp.resolve("copy.zip");
        Files.copy(store, copy);
        StoreCodetablesUpdate.update(store, store, folder, false);
        assertEveryOtherEntryByteIdentical(copy, store);
        try (Stream<Path> files = Files.list(store.getParent()))
        {
            assertEquals(List.of(store), files.toList(), "no temp file is left behind");
        }
    }


    /**
     * RV-W11-3 / SRW-P8: zero editions never replace stored codetables; the refusal names the
     * folder and what is kept, and the store stays byte for byte.
     */
    @Test
    void zeroEditionsOverStoredCodetablesAreRefusedAndTheCodetablesKept() throws IOException
    {
        seed(store, folder);
        byte[] before = Files.readAllBytes(store);
        IOException refused = assertThrows(IOException.class,
                () -> StoreCodetablesUpdate.update(store, store, empty, false));
        assertEquals("The folder " + empty + " holds no readable codetable mapping file; the"
                + " store's codetables (1 editions) are kept.", refused.getMessage());
        assertArrayEquals(before, Files.readAllBytes(store), "the store file is byte-identical");
        assertThrows(IOException.class,
                () -> StoreCodetablesUpdate.update(store, out, empty, false));
        assertFalse(Files.exists(out), "nothing is written");
        assertEquals(refused.getMessage(),
                assertThrows(IOException.class,
                        () -> StoreCodetablesUpdate.update(store, out, empty, true)).getMessage(),
                "a dry run meets the same refusal");
    }


    /** A newer build's part is codetables too: zero editions never replace it. */
    @Test
    void zeroEditionsOverANewerBuildsPartAreRefused() throws IOException
    {
        int newer = CodetableFolderReader.REVISION + 1;
        Files.createDirectories(store.getParent());
        MetadataStoreFixtures.populatedWriter().codetables(CodetableFixtures.seeded(newer))
                .write(store);
        byte[] before = Files.readAllBytes(store);
        IOException refused = assertThrows(IOException.class,
                () -> StoreCodetablesUpdate.update(store, store, empty, false));
        assertEquals("The folder " + empty + " holds no readable codetable mapping file; the"
                + " store's codetables (written by a newer build, reader revision " + newer
                + ") are kept.", refused.getMessage());
        assertArrayEquals(before, Files.readAllBytes(store));
    }


    /** A part of zero editions loses nothing: zero editions may replace it. */
    @Test
    void zeroEditionsOverAZeroEditionPartAreWritten() throws IOException
    {
        seed(store, empty);
        StoreCodetablesUpdate.update(store, out, empty, false);
        assertEntriesEqual(entries(store), entries(out));
    }


    @Test
    void aFolderTheReaderRefusesFailsBeforeTheStoreIsOpenedOrAnythingWritten() throws IOException
    {
        CodetableWorkbooks.ddShaped().write(folder.resolve("DD_Codetable_Mapping_2023-06-30.xls"));
        Path noStore = temp.resolve("no-such-store.zip");
        IOException refused = assertThrows(IOException.class,
                () -> StoreCodetablesUpdate.update(noStore, out, folder, false));
        assertTrue(
                refused.getMessage().startsWith(
                        "the codetables folder " + folder + " holds two files of DD@2023-06-30"),
                refused.getMessage());
        assertFalse(Files.exists(out));
        assertFalse(Files.exists(out.getParent()), "not even the target's folder is created");
    }


    @Test
    void aStoreOfAnotherFormatIsRefused() throws IOException
    {
        seed(store);
        Map<String, byte[]> entries = entries(store);
        String manifest = new String(entries.get(MANIFEST), StandardCharsets.UTF_8);
        String older = manifest.replaceFirst("\"formatVersion\"\\s*:\\s*5",
                "\"formatVersion\" : 4");
        assertFalse(manifest.equals(older), "premise: the version is rewritten");
        entries.put(MANIFEST, older.getBytes(StandardCharsets.UTF_8));
        writeZip(store, entries);
        StoreFormatException refused = assertThrows(StoreFormatException.class,
                () -> StoreCodetablesUpdate.update(store, out, folder, false));
        assertEquals(4, refused.foundVersion());
        assertFalse(Files.exists(out));
    }


    @Test
    void aDryRunReadsAndReportsAndWritesNothing() throws IOException
    {
        seed(store);
        byte[] before = Files.readAllBytes(store);
        StoreSeedReport report = StoreCodetablesUpdate.update(store, out, folder, true);
        assertFalse(Files.exists(out), "nothing is written");
        assertEquals(0, report.storeBytes());
        assertEquals("codetables: read 1 editions from " + folder + ": DD@2023-06-30",
                report.codetableLines().get(0));
        StoreCodetablesUpdate.update(store, store, folder, true);
        assertArrayEquals(before, Files.readAllBytes(store), "nor in place");
    }


    /** The writer refuses a store whose manifest is not the one the update decided on. */
    @Test
    void aStoreChangedSinceItWasOpenedIsNotCopied() throws IOException
    {
        seed(store);
        StoreManifest seen;
        try (MetadataStore opened = MetadataStore.open(store))
        {
            seen = opened.manifest();
        }
        seed(store, folder);
        StoredCodetables.Seeded codetables = CodetableFolderReader.read(folder).codetables();
        IOException refused = assertThrows(IOException.class, () -> MetadataStoreWriter
                .replaceCodetables(store, seen, out, codetables, seen.provenance()));
        assertEquals(
                "the metadata store " + store
                        + " changed while its codetables were being updated; nothing was written",
                refused.getMessage());
        assertFalse(Files.exists(out));
    }


    @Test
    void aFileThatIsNotAStoreIsRefusedByTheWriter() throws IOException
    {
        Files.createDirectories(store.getParent());
        Map<String, byte[]> notAStore = new LinkedHashMap<>();
        notAStore.put(MANIFEST,
                "{\"formatVersion\":5,\"provenance\":{}}".getBytes(StandardCharsets.UTF_8));
        writeZip(store, notAStore);
        StoreManifest any = new StoreManifest(5, List.of(), Map.of(), List.of(), List.of());
        assertThrows(IOException.class, () -> MetadataStoreWriter.replaceCodetables(store, any, out,
                CodetableFixtures.seeded(), List.of()));
        assertFalse(Files.exists(out));
    }


    @Test
    void theLineIsReplacedOnceInsertedBeforeTheErrataLineOrAppended()
    {
        StoreProvenance line = new StoreProvenance(CodetablesProvenance.SOURCE, "new", "");
        StoreProvenance source = new StoreProvenance("pickle", "dir", "");
        StoreProvenance errata = new StoreProvenance(StoreErrata.PROVENANCE_SOURCE, "e", "");
        StoreProvenance old = new StoreProvenance(CodetablesProvenance.SOURCE, "old", "");
        assertEquals(List.of(source, line, errata),
                StoreCodetablesUpdate.provenance(List.of(source, old, errata, old), line),
                "replaced in place; a second line, which no seed writes, dropped");
        assertEquals(List.of(source, line, errata),
                StoreCodetablesUpdate.provenance(List.of(source, errata), line));
        assertEquals(List.of(source, line), StoreCodetablesUpdate.provenance(List.of(source), line),
                "appended without an errata line");
    }


    /** ⭐ SRW-P6's instrument: every entry but the manifest and the part, byte for byte. */
    private static void assertEveryOtherEntryByteIdentical(Path aBefore, Path aAfter)
        throws IOException
    {
        Map<String, byte[]> before = entries(aBefore);
        Map<String, byte[]> after = entries(aAfter);
        Set<String> expectedNames = new TreeSet<>(before.keySet());
        expectedNames.add(CODETABLES);
        assertEquals(expectedNames, new TreeSet<>(after.keySet()),
                "the same entries, plus the codetables part");
        for (Map.Entry<String, byte[]> entry : before.entrySet())
        {
            String name = entry.getKey();
            if (MANIFEST.equals(name) || CODETABLES.equals(name))
            {
                continue;
            }
            assertArrayEquals(entry.getValue(), after.get(name),
                    "entry " + name + " is copied byte for byte");
        }
        assertInstanceOf(StoredCodetables.Seeded.class, codetablesOf(aAfter));
    }


    private static void assertEntriesEqual(Map<String, byte[]> aExpected,
            Map<String, byte[]> aActual)
    {
        assertEquals(new ArrayList<>(aExpected.keySet()), new ArrayList<>(aActual.keySet()),
                "the same entries in the same order");
        aExpected.forEach((name, bytes) -> assertArrayEquals(bytes, aActual.get(name),
                "entry " + name + " is the same"));
    }


    private static StoredCodetables codetablesOf(Path aStore) throws IOException
    {
        try (MetadataStore opened = MetadataStore.open(aStore))
        {
            return opened.codetables();
        }
    }


    private static List<StoreProvenance> provenanceOf(Path aStore) throws IOException
    {
        try (MetadataStore opened = MetadataStore.open(aStore))
        {
            return opened.manifest().provenance();
        }
    }


    private static List<StoreProvenance> codetableLines(List<StoreProvenance> aProvenance)
    {
        return aProvenance.stream().filter(l -> CodetablesProvenance.SOURCE.equals(l.source()))
                .toList();
    }


    /** Every entry's uncompressed bytes, in zip order. */
    private static Map<String, byte[]> entries(Path aZip) throws IOException
    {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(aZip.toFile()))
        {
            Enumeration<? extends ZipEntry> all = zip.entries();
            while (all.hasMoreElements())
            {
                ZipEntry entry = all.nextElement();
                try (InputStream in = zip.getInputStream(entry))
                {
                    entries.put(entry.getName(), in.readAllBytes());
                }
            }
        }
        return entries;
    }


    private static void writeZip(Path aZip, Map<String, byte[]> aEntries) throws IOException
    {
        try (OutputStream file = Files.newOutputStream(aZip);
                ZipOutputStream zip = new ZipOutputStream(file))
        {
            for (Map.Entry<String, byte[]> entry : aEntries.entrySet())
            {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
    }
}
