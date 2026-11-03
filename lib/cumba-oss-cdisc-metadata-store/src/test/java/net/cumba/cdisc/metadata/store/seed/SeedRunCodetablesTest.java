package net.cumba.cdisc.metadata.store.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import net.cumba.cdisc.metadata.store.CodetableEdition;
import net.cumba.cdisc.metadata.store.CodetableFixtures;
import net.cumba.cdisc.metadata.store.CodetableState;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreFixtures;
import net.cumba.cdisc.metadata.store.StoreProvenance;
import net.cumba.cdisc.metadata.store.StoredCodetables;
import net.cumba.cdisc.metadata.store.pickle.LocalPickleSource;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableFolderReader;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableWorkbooks;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetablesFromNewerReaderException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The codetables through a whole seed run (PLAN-corej-engine-sdtm-increment-gaps ENG-D21, review
 * M4): the folder governs when given; without one the baseline's part is carried forward; refresh
 * drops it; the {@code store-codetables} provenance line is written exactly once, before the errata
 * line, and a stale line without the part never reads as seeded.
 */
class SeedRunCodetablesTest
{

    /** A reader revision this build does not know. */
    private static final int NEWER = CodetableFolderReader.REVISION + 1;

    @TempDir
    private Path temp;

    private Path pickleDir;

    private Path target;

    private Path folder;

    @BeforeEach
    void writeSource() throws IOException
    {
        pickleDir = Files.createDirectories(temp.resolve("pickles"));
        target = temp.resolve("store").resolve("metadata-cache.zip");
        folder = Files.createDirectories(temp.resolve("codetables"));
        SeedFixtures.writePickleDir(pickleDir);
        CodetableWorkbooks.ddShaped().write(folder.resolve("DD_Codetable_Mapping_2023-06-30.xlsx"));
    }


    private StoreSeedReport seed(StoreSeedOptions aOptions) throws IOException
    {
        return new PickleStoreSeeder(new LocalPickleSource(pickleDir)).seed(aOptions);
    }


    @Test
    void withAFolderThePartIsWrittenAndOneProvenanceLinePrecedesTheErrataLine() throws IOException
    {
        StoreSeedReport report = seed(StoreSeedOptions.of(target).withCodetablesDir(folder));
        try (MetadataStore store = MetadataStore.open(target))
        {
            StoredCodetables.Seeded seeded = (StoredCodetables.Seeded) store.codetables();
            assertEquals(CodetableState.SEEDED, seeded.state());
            assertEquals("DD", seeded.editions().get(0).id());
            List<StoreProvenance> provenance = store.manifest().provenance();
            List<StoreProvenance> lines = codetableLines(provenance);
            assertEquals(1, lines.size());
            assertEquals("sha256:" + seeded.partSha256() + " editions:DD@2023-06-30 reader:1",
                    lines.get(0).ref());
            assertEquals(provenance.size() - 2, provenance.indexOf(lines.get(0)),
                    "the codetables line sits right before the errata line, which stays last");
            assertEquals(StoreErrata.PROVENANCE_SOURCE,
                    provenance.get(provenance.size() - 1).source());
        }
        assertEquals(List.of("codetables: read 1 editions from " + folder + ": DD@2023-06-30",
                "codetables: 1 sheets, 5 pairings (3 result, 2 unit, 0 unclassified), reader"
                        + " revision 1"),
                report.codetableLines());
        assertEquals(List.of(), report.warnings(), "codetables never warn");
    }


    @Test
    void withoutAFolderTheBaselinePartIsCarriedForwardByteForByte() throws IOException
    {
        seed(StoreSeedOptions.of(target).withCodetablesDir(folder));
        String before = partSha(target);
        StoreSeedReport report = seed(StoreSeedOptions.of(target));
        assertEquals(before, partSha(target));
        assertEquals(
                List.of("codetables: no codetables folder given - carried forward from the"
                        + " existing store (1 editions, reader revision 1)"),
                report.codetableLines());
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(1, codetableLines(store.manifest().provenance()).size(),
                    "re-seeding never accumulates codetables lines");
        }
    }


    @Test
    void refreshWithoutAFolderDropsThePartAndItsLine() throws IOException
    {
        seed(StoreSeedOptions.of(target).withCodetablesDir(folder));
        StoreSeedReport report = seed(StoreSeedOptions.of(target).withRefresh(true));
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(CodetableState.NOT_SEEDED, store.codetables().state());
            assertEquals(List.of(), codetableLines(store.manifest().provenance()));
        }
        assertEquals(List.of("codetables: refresh without a codetables folder - not seeded (any"
                + " codetables of the existing store are dropped): re-seed with the codetables"
                + " folder"), report.codetableLines());
    }


    /**
     * Review REV-A M1 / REV-B L5: a part a NEWER reader wrote opens as not seeded in this build. A
     * seed without a folder and without refresh must not silently drop it - it is refused, by the
     * precedent of a newer-format store (the store stays byte for byte).
     */
    @Test
    void aNewerReadersPartRefusesASeedWithoutAFolderOrRefresh() throws IOException
    {
        writeNewerReaderBaseline();
        byte[] before = Files.readAllBytes(target);
        IOException refused = assertThrows(IOException.class,
                () -> seed(StoreSeedOptions.of(target)));
        // REV-C L-2: NEUTRAL like openBaseline's refusal (no surface's remedy), and typed, so
        // every surface recognises the cause and appends its own switch.
        assertEquals("metadata store " + target + " holds codetables of reader revision " + NEWER
                + "; this build reads revision " + CodetableFolderReader.REVISION
                + "; they were written by a newer build. Refusing to drop them without an explicit"
                + " refresh.", refused.getMessage());
        CodetablesFromNewerReaderException cause = assertInstanceOf(
                CodetablesFromNewerReaderException.class, refused.getCause());
        assertEquals(NEWER, cause.foundRevision());
        assertEquals(CodetableFolderReader.REVISION, cause.knownRevision());
        assertEquals(cause.getMessage(), cause.describe());
        assertEquals(-1, java.util.Arrays.mismatch(before, Files.readAllBytes(target)),
                "the refused seed leaves the store untouched");
    }


    @Test
    void aNewerReadersPartIsReplacedWhenTheFolderGoverns() throws IOException
    {
        writeNewerReaderBaseline();
        StoreSeedReport report = seed(StoreSeedOptions.of(target).withCodetablesDir(folder));
        try (MetadataStore store = MetadataStore.open(target))
        {
            StoredCodetables.Seeded seeded = (StoredCodetables.Seeded) store.codetables();
            assertEquals(CodetableFolderReader.REVISION, seeded.readerRevision());
            assertEquals(List.of("DD"),
                    seeded.editions().stream().map(CodetableEdition::id).toList(),
                    "the folder governs: the newer part's ONCOLOGY edition is gone");
        }
        assertEquals("codetables: read 1 editions from " + folder + ": DD@2023-06-30",
                report.codetableLines().get(0));
    }


    @Test
    void refreshDropsANewerReadersPartAndTheLineSaysSo() throws IOException
    {
        writeNewerReaderBaseline();
        StoreSeedReport report = seed(StoreSeedOptions.of(target).withRefresh(true));
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(CodetableState.NOT_SEEDED, store.codetables().state());
            assertNull(store.manifest().partHashes().get("ct/codetables.json"),
                    "no part is written");
        }
        assertEquals(
                List.of("codetables: refresh without a codetables folder - not seeded (the"
                        + " existing store's codetables, written by a newer build (reader revision "
                        + NEWER + " > " + CodetableFolderReader.REVISION
                        + "), are dropped): re-seed with" + " the codetables folder"),
                report.codetableLines());
    }


    @Test
    void theAccessorFindsOnlyANewerReadersPart() throws IOException
    {
        assertEquals(OptionalInt.empty(), CodetableFolderReader.newerReaderRevision(target),
                "no file");
        writeNewerReaderBaseline();
        assertEquals(OptionalInt.of(NEWER), CodetableFolderReader.newerReaderRevision(target),
                "a newer reader's part");
        MetadataStoreFixtures.populatedWriter()
                .codetables(CodetableFixtures.seeded(CodetableFolderReader.REVISION)).write(target);
        assertEquals(OptionalInt.empty(), CodetableFolderReader.newerReaderRevision(target),
                "this build's revision");
        MetadataStoreFixtures.populatedWriter().codetables(CodetableFixtures.seeded(0))
                .write(target);
        assertEquals(OptionalInt.empty(), CodetableFolderReader.newerReaderRevision(target),
                "an older revision");
        MetadataStoreFixtures.populatedWriter().write(target);
        assertEquals(OptionalInt.empty(), CodetableFolderReader.newerReaderRevision(target),
                "no codetables part");
        Files.writeString(target, "not a zip");
        assertEquals(OptionalInt.empty(), CodetableFolderReader.newerReaderRevision(target),
                "not a zip");
    }


    private void writeNewerReaderBaseline() throws IOException
    {
        Files.createDirectories(target.getParent());
        MetadataStoreFixtures.populatedWriter().codetables(CodetableFixtures.seeded(NEWER))
                .write(target);
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(CodetableState.NOT_SEEDED, store.codetables().state(),
                    "premise: this build does not bind a newer reader's part");
        }
    }


    @Test
    void theFolderGovernsAndAnEmptyFolderSeedsZeroEditions() throws IOException
    {
        seed(StoreSeedOptions.of(target).withCodetablesDir(folder));
        Path empty = Files.createDirectories(temp.resolve("empty"));
        seed(StoreSeedOptions.of(target).withCodetablesDir(empty));
        try (MetadataStore store = MetadataStore.open(target))
        {
            StoredCodetables.Seeded seeded = (StoredCodetables.Seeded) store.codetables();
            assertEquals(List.of(), seeded.editions(), "the folder governs: DD is gone");
            assertEquals(CodetableState.SEEDED, seeded.state());
        }
    }


    /**
     * Review M4: an older build's re-seed carries the baseline's provenance — the codetables line
     * included — while it drops the part. Such a store reads NOT_SEEDED (the part decides, never
     * the line), and the next seed with a folder writes the part and exactly one line.
     */
    @Test
    void aStaleLineWithoutThePartReadsNotSeededAndTheNextSeedWritesOneLine() throws IOException
    {
        Files.createDirectories(target.getParent());
        MetadataStoreFixtures.populatedWriter()
                .addProvenance(new StoreProvenance(SeedRun.CODETABLES_PROVENANCE_SOURCE,
                        "sha256:" + "0".repeat(64) + " editions:DD@2023-06-30 reader:1", ""))
                .write(target);
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(CodetableState.NOT_SEEDED, store.codetables().state());
        }
        StoreSeedReport carried = seed(StoreSeedOptions.of(target));
        assertEquals(
                List.of("codetables: no codetables folder given and none in the existing"
                        + " store - not seeded: seed with the codetables folder"),
                carried.codetableLines());
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(List.of(), codetableLines(store.manifest().provenance()),
                    "the stale line is dropped even without a folder");
        }
        seed(StoreSeedOptions.of(target).withCodetablesDir(folder));
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(CodetableState.SEEDED, store.codetables().state());
            assertEquals(1, codetableLines(store.manifest().provenance()).size());
        }
    }


    @Test
    void anOutdatedPartCarriedStaysOutdatedAndTheReportAsksForTheFolder() throws IOException
    {
        Files.createDirectories(target.getParent());
        MetadataStoreFixtures.populatedWriter().codetables(CodetableFixtures.seeded(0))
                .write(target);
        StoreSeedReport report = seed(StoreSeedOptions.of(target));
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(CodetableState.OUTDATED, store.codetables().state());
        }
        assertEquals(List.of("codetables: no codetables folder given - carried forward from the"
                + " existing store (2 editions, reader revision 0); read by an older build:"
                + " re-seed with the codetables folder"), report.codetableLines());
    }


    @Test
    void aFolderTheReaderRefusesFailsTheSeedAndLeavesTheStoreUntouched() throws IOException
    {
        seed(StoreSeedOptions.of(target));
        byte[] before = Files.readAllBytes(target);
        CodetableWorkbooks.ddShaped().write(folder.resolve("DD_Codetable_Mapping_2023-06-30.xls"));
        assertThrows(IOException.class,
                () -> seed(StoreSeedOptions.of(target).withCodetablesDir(folder)));
        assertEquals(-1, java.util.Arrays.mismatch(before, Files.readAllBytes(target)));
    }


    private static List<StoreProvenance> codetableLines(List<StoreProvenance> aProvenance)
    {
        return aProvenance.stream()
                .filter(l -> SeedRun.CODETABLES_PROVENANCE_SOURCE.equals(l.source())).toList();
    }


    private static String partSha(Path aStore) throws IOException
    {
        try (MetadataStore store = MetadataStore.open(aStore))
        {
            return store.manifest().partHashes().get("ct/codetables.json");
        }
    }
}
