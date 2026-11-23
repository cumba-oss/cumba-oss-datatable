package net.cumba.cdisc.metadata.store.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreFixtures;
import net.cumba.cdisc.metadata.store.ReferenceListFixtures;
import net.cumba.cdisc.metadata.store.ReferenceListState;
import net.cumba.cdisc.metadata.store.StoreProvenance;
import net.cumba.cdisc.metadata.store.StoredReferenceLists;
import net.cumba.cdisc.metadata.store.pickle.LocalPickleSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The reference lists through a whole seed run (PLAN-feature-store-iso3166-countries ISO-D4,
 * ISO-T4): every seed writes the shipped lists and exactly one {@code store-reference-lists}
 * provenance line before the errata line; a baseline part of this build's revision is replaced for
 * the known ids while its unknown lists are carried; a NEWER build's part is replaced and the
 * downgrade reported (CL-P56 MED-A); a provenance override cannot drop the line; and the
 * {@code isCurrent} trio answers per the line AND the part (LOW-3).
 */
class SeedRunReferenceListsTest
{

    private static final String ISO = StoredReferenceLists.ISO3166_1_ALPHA3;

    private static final String REPLACED = "reference lists: the existing store's part, written"
            + " by a newer build (revision 2), was replaced by this build's";

    @TempDir
    private Path temp;

    private Path pickleDir;

    private Path target;

    @BeforeEach
    void writeSource() throws IOException
    {
        pickleDir = Files.createDirectories(temp.resolve("pickles"));
        target = temp.resolve("store").resolve("metadata-cache.zip");
        SeedFixtures.writePickleDir(pickleDir);
    }


    private StoreSeedReport seed(StoreSeedOptions aOptions) throws IOException
    {
        return new PickleStoreSeeder(new LocalPickleSource(pickleDir)).seed(aOptions);
    }


    @Test
    void aSeedWritesTheShippedListsAndOneLineBeforeTheErrataLine() throws IOException
    {
        StoreSeedReport report = seed(StoreSeedOptions.of(target));
        StoreReferenceLists shipped = StoreReferenceLists.load();
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(shipped.lists(), store.referenceLists());
            assertEquals(249, store.referenceLists().codes(ISO).size());
            List<StoreProvenance> provenance = store.manifest().provenance();
            List<StoreProvenance> lines = lines(provenance);
            assertEquals(1, lines.size());
            assertEquals("sha256:" + shipped.digest() + " lists:ISO3166-1-ALPHA3@cldr-49",
                    lines.get(0).ref());
            assertEquals(provenance.size() - 2, provenance.indexOf(lines.get(0)),
                    "without codetables the line sits right before the errata line");
            assertEquals(StoreErrata.PROVENANCE_SOURCE,
                    provenance.get(provenance.size() - 1).source(), "the errata line stays last");
            assertEquals(StoreReferenceLists.shippedDigest(),
                    StoreReferenceLists.recordedDigest(store));
            assertTrue(StoreReferenceLists.isCurrent(store));
            assertFalse(StoreReferenceLists.writtenByNewerBuild(store));
        }
        assertEquals(List.of(), report.referenceListLines());
        assertTrue(report.details().stream().noneMatch(d -> d.startsWith("reference lists")),
                "a plain seed reports nothing about the lists: " + report.details());
        assertTrue(report.warnings().stream().noneMatch(w -> w.contains("reference")),
                report.warnings().toString());

        seed(StoreSeedOptions.of(target));
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(1, lines(store.manifest().provenance()).size(),
                    "re-seeding never accumulates reference-lists lines");
            assertEquals(shipped.lists(), store.referenceLists());
        }
    }


    @Test
    void theWebApiSeederWritesThemToo(@TempDir Path aCache) throws IOException
    {
        SeedFixtures.writeWebCache(pickleDir, aCache);
        new WebApiStoreSeeder(SeedFixtures.offlineAccess(aCache)).seed(StoreSeedOptions.of(target));
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(StoreReferenceLists.load().lists(), store.referenceLists());
            assertTrue(StoreReferenceLists.isCurrent(store));
        }
    }


    @Test
    void aDifferentPartOfThisRevisionIsReplacedByTheShippedOne() throws IOException
    {
        Files.createDirectories(target.getParent());
        MetadataStoreFixtures.populatedWriter()
                .referenceLists(ReferenceListFixtures.iso("AAA", "BBB"))
                .addProvenance(new StoreProvenance(StoreReferenceLists.PROVENANCE_SOURCE,
                        "sha256:" + "0".repeat(64) + " lists:ISO3166-1-ALPHA3@test-1", ""))
                .write(target);
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertFalse(StoreReferenceLists.isCurrent(store), "premise: another build's lists");
            assertEquals("sha256:" + "0".repeat(64), StoreReferenceLists.recordedDigest(store));
        }
        StoreSeedReport report = seed(StoreSeedOptions.of(target));
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(StoreReferenceLists.load().lists(), store.referenceLists());
            assertEquals(1, lines(store.manifest().provenance()).size());
            assertTrue(StoreReferenceLists.isCurrent(store));
        }
        assertEquals(List.of(), report.referenceListLines());
    }


    @Test
    void anUnknownListOfThisRevisionIsCarriedAfterTheShippedOnes() throws IOException
    {
        Files.createDirectories(target.getParent());
        StoredReferenceLists.Entry unknown = new StoredReferenceLists.Entry("XX-NUMERIC",
                "ISO 3166-1", "numeric", "later-1", "a later build", "Unicode-3.0",
                List.of("004", "008"));
        MetadataStoreFixtures.populatedWriter()
                .referenceLists(StoredReferenceLists
                        .seeded(List.of(ReferenceListFixtures.entry(ISO, "AAA"), unknown)))
                .write(target);
        StoreSeedReport report = seed(StoreSeedOptions.of(target));
        StoredReferenceLists shipped = StoreReferenceLists.load().lists();
        try (MetadataStore store = MetadataStore.open(target))
        {
            StoredReferenceLists lists = store.referenceLists();
            assertEquals(List.of(ISO, "XX-NUMERIC"),
                    lists.lists().stream().map(StoredReferenceLists.Entry::id).toList());
            assertEquals(shipped.codes(ISO), lists.codes(ISO), "the known list is this build's");
            assertEquals(unknown, lists.entry("XX-NUMERIC").orElseThrow(), "carried as it was");
            assertEquals(List.of(), lists.codes("XX-NUMERIC"), "… and never served");
            assertTrue(lines(store.manifest().provenance()).get(0).ref()
                    .endsWith(" lists:ISO3166-1-ALPHA3@cldr-49,XX-NUMERIC@later-1"));
            assertTrue(StoreReferenceLists.isCurrent(store),
                    "the digest is the shipped resource's, so carrying never makes a store stale");
        }
        String carried = "reference lists: carried forward from the existing store, unknown to"
                + " this build: XX-NUMERIC@later-1";
        assertEquals(List.of(carried), report.referenceListLines());
        assertTrue(report.details().contains(carried), report.details().toString());
    }


    @Test
    void aNewerBuildsPartIsReplacedAndTheDowngradeReported() throws IOException
    {
        writeNewerBaseline();
        StoreSeedReport report = seed(StoreSeedOptions.of(target));
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(StoreReferenceLists.load().lists(), store.referenceLists());
            assertTrue(StoreReferenceLists.isCurrent(store));
        }
        assertEquals(List.of(REPLACED), report.referenceListLines());
        assertTrue(report.details().contains(REPLACED), report.details().toString());
        assertTrue(report.warnings().stream().noneMatch(w -> w.contains("reference")),
                "a report line, not a warning: " + report.warnings());
    }


    @Test
    void refreshOverANewerBuildsPartReportsTheDowngradeToo() throws IOException
    {
        writeNewerBaseline();
        assertEquals(OptionalInt.of(2), StoreReferenceLists.newerRevisionAt(target));
        StoreSeedReport report = seed(StoreSeedOptions.of(target).withRefresh(true));
        assertEquals(List.of(REPLACED), report.referenceListLines());
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertTrue(StoreReferenceLists.isCurrent(store));
        }
    }


    @Test
    void refreshOverAnUnknownListOfThisRevisionReportsTheDrop() throws IOException
    {
        Files.createDirectories(target.getParent());
        StoredReferenceLists.Entry unknown = new StoredReferenceLists.Entry("XTEST-LIST",
                "ISO 3166-1", "numeric", "later-1", "a later build", "Unicode-3.0",
                List.of("004", "008"));
        MetadataStoreFixtures.populatedWriter()
                .referenceLists(StoredReferenceLists
                        .seeded(List.of(ReferenceListFixtures.entry(ISO, "AAA"), unknown)))
                .write(target);
        StoreSeedReport report = seed(StoreSeedOptions.of(target).withRefresh(true));
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(StoreReferenceLists.load().lists(), store.referenceLists(),
                    "a refresh ignores the baseline, so the unknown list is gone");
        }
        String dropped = "reference lists: dropped by the refresh, unknown to this build:"
                + " XTEST-LIST@later-1";
        assertEquals(List.of(dropped), report.referenceListLines());
        assertTrue(report.details().contains(dropped), report.details().toString());
    }


    @Test
    void theUnknownListProbeFindsOnlyUnknownListsOfThisRevision() throws IOException
    {
        Set<String> shippedIds = Set.of(ISO);
        assertEquals(List.of(), StoreReferenceLists.unknownListsAt(target, shippedIds), "no file");
        Files.createDirectories(target.getParent());
        MetadataStoreFixtures.populatedWriter().referenceLists(ReferenceListFixtures.iso("USA"))
                .write(target);
        assertEquals(List.of(), StoreReferenceLists.unknownListsAt(target, shippedIds),
                "only shipped ids");
        MetadataStoreFixtures.populatedWriter().write(target);
        assertEquals(List.of(), StoreReferenceLists.unknownListsAt(target, shippedIds), "no part");
        writeNewerBaseline();
        assertEquals(List.of(), StoreReferenceLists.unknownListsAt(target, shippedIds),
                "a newer part is the revision probe's");
        Files.writeString(target, "not a zip");
        assertEquals(List.of(), StoreReferenceLists.unknownListsAt(target, shippedIds),
                "not a zip");
    }


    @Test
    void theNewerRevisionProbeFindsOnlyANewerPart() throws IOException
    {
        assertEquals(OptionalInt.empty(), StoreReferenceLists.newerRevisionAt(target), "no file");
        Files.createDirectories(target.getParent());
        MetadataStoreFixtures.populatedWriter().referenceLists(ReferenceListFixtures.iso("USA"))
                .write(target);
        assertEquals(OptionalInt.empty(), StoreReferenceLists.newerRevisionAt(target),
                "this build's revision");
        MetadataStoreFixtures.populatedWriter().write(target);
        assertEquals(OptionalInt.empty(), StoreReferenceLists.newerRevisionAt(target), "no part");
        Files.writeString(target, "not a zip");
        assertEquals(OptionalInt.empty(), StoreReferenceLists.newerRevisionAt(target), "not a zip");
    }


    @Test
    void aProvenanceOverrideCannotDropTheLine() throws IOException
    {
        seed(StoreSeedOptions.of(target).withProvenanceOverride(
                List.of(new StoreProvenance("pickle", "pinned-ref", "2026-11-22"))));
        try (MetadataStore store = MetadataStore.open(target))
        {
            List<StoreProvenance> provenance = store.manifest().provenance();
            assertEquals("pickle", provenance.get(0).source());
            assertEquals(1, lines(provenance).size());
            assertTrue(StoreReferenceLists.isCurrent(store));
        }
    }


    /**
     * An older build's re-seed carries the line but drops the part (review M4's codetables case):
     * such a store is not current — the part decides — and the next seed of this build repairs it.
     */
    @Test
    void theLineWithoutThePartIsNotCurrent() throws IOException
    {
        Files.createDirectories(target.getParent());
        MetadataStoreFixtures.populatedWriter()
                .addProvenance(new StoreProvenance(StoreReferenceLists.PROVENANCE_SOURCE,
                        StoreReferenceLists.shippedDigest() + " lists:ISO3166-1-ALPHA3@cldr-49",
                        ""))
                .write(target);
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals(StoreReferenceLists.shippedDigest(),
                    StoreReferenceLists.recordedDigest(store));
            assertEquals(ReferenceListState.NOT_SEEDED, store.referenceLists().state());
            assertFalse(StoreReferenceLists.isCurrent(store));
        }
        seed(StoreSeedOptions.of(target));
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertTrue(StoreReferenceLists.isCurrent(store));
            assertEquals(1, lines(store.manifest().provenance()).size());
        }
    }


    @Test
    void aStoreWithoutTheLineRecordsNoDigest() throws IOException
    {
        Files.createDirectories(target.getParent());
        MetadataStoreFixtures.populatedWriter().referenceLists(ReferenceListFixtures.iso("USA"))
                .write(target);
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertNull(StoreReferenceLists.recordedDigest(store));
            assertFalse(StoreReferenceLists.isCurrent(store));
        }
    }


    private void writeNewerBaseline() throws IOException
    {
        Files.createDirectories(target.getParent());
        MetadataStoreFixtures.populatedWriter().write(target);
        ReferenceListFixtures.replacePart(target,
                "{\"revision\":2,\"lists\":[{\"names\":true}]}".getBytes(StandardCharsets.UTF_8));
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertTrue(StoreReferenceLists.writtenByNewerBuild(store),
                    "premise: this build does not bind a newer build's part");
            assertFalse(StoreReferenceLists.isCurrent(store));
        }
    }


    private static List<StoreProvenance> lines(List<StoreProvenance> aProvenance)
    {
        return aProvenance.stream()
                .filter(l -> StoreReferenceLists.PROVENANCE_SOURCE.equals(l.source())).toList();
    }
}
