package net.cumba.cdisc.metadata.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The additive optional part {@code ct/codetables.json} (PLAN-corej-engine-sdtm-increment-gaps
 * ENG-Q2 (a), §2.3): the format stays 5, a store with the part and one without both open, an
 * UNDECLARED part is still refused, and — ⭐ permanently (review L3) — a declared part of an unknown
 * name opens and is ignored, so a later reader change cannot silently close the additive path that
 * lets a pre-codetables reader open a codetables store.
 */
class MetadataStoreCodetablesCompatibilityTest
{

    @TempDir
    Path temp;

    @Test
    void aStoreWithThePartReadsItBack() throws IOException
    {
        Path file = temp.resolve("with.zip");
        MetadataStoreFixtures.populatedWriter().codetables(CodetableFixtures.seeded()).write(file);
        try (MetadataStore store = MetadataStore.open(file))
        {
            assertEquals(CodetableFixtures.seeded(), store.codetables());
            assertEquals(CodetableState.SEEDED, store.codetables().state());
            assertEquals(5, store.manifest().formatVersion(), "the format stays 5 (literal)");
            assertTrue(store.manifest().partHashes().containsKey("ct/codetables.json"));
        }
    }


    @Test
    void aStoreWithoutThePartIsNotSeeded() throws IOException
    {
        Path file = temp.resolve("without.zip");
        MetadataStoreFixtures.populatedWriter().write(file);
        try (MetadataStore store = MetadataStore.open(file))
        {
            assertEquals(StoredCodetables.notSeeded(), store.codetables());
            assertEquals(CodetableState.NOT_SEEDED, store.codetables().state());
        }
    }


    @Test
    void anOutdatedPartReadsOutdated() throws IOException
    {
        Path file = temp.resolve("outdated.zip");
        MetadataStoreFixtures.populatedWriter().codetables(CodetableFixtures.seeded(0)).write(file);
        try (MetadataStore store = MetadataStore.open(file))
        {
            assertEquals(CodetableState.OUTDATED, store.codetables().state());
        }
    }


    @Test
    void anUndeclaredPartIsStillRefused() throws IOException
    {
        Path file = temp.resolve("undeclared.zip");
        MetadataStoreFixtures.populatedWriter().write(file);
        rewrite(file, entries -> entries.put(StoreFormat.ENTRY_CT_CODETABLES,
                CodetablesPart.encode(CodetableFixtures.seeded())), manifest ->
                {
                });
        IOException refused = assertThrows(IOException.class, () -> MetadataStore.open(file));
        assertTrue(refused.getMessage().contains("undeclared entry ct/codetables.json"),
                refused.getMessage());
    }


    /** ⭐ Permanent (review L3): keeps the additive path of §2.3 open for every later part. */
    @Test
    void aDeclaredPartOfUnknownNameOpensAndIsIgnored() throws IOException
    {
        Path file = temp.resolve("future.zip");
        MetadataStoreFixtures.populatedWriter().write(file);
        byte[] future = "{\"anything\":[1,2,3]}".getBytes(StandardCharsets.UTF_8);
        rewrite(file, entries -> entries.put("ct/a-future-part.json", future),
                manifest -> ((ObjectNode) manifest.get("partHashes")).put("ct/a-future-part.json",
                        StoreFormat.sha256(future)));
        try (MetadataStore store = MetadataStore.open(file))
        {
            assertEquals(StoredCodetables.notSeeded(), store.codetables());
            assertEquals(MetadataStoreFixtures.publishedCtPackages(), store.publishedCtPackages());
            assertTrue(store.ctPackage(MetadataStoreFixtures.PKG_SDTM_1).isPresent());
        }
    }


    @Test
    void aPartWithAMemberOffTheAllowlistRefusesTheStore() throws IOException
    {
        Path file = temp.resolve("member.zip");
        MetadataStoreFixtures.populatedWriter().codetables(CodetableFixtures.seeded()).write(file);
        String part = new String(CodetablesPart.encode(CodetableFixtures.seeded()),
                StandardCharsets.UTF_8);
        String planted = part.replaceFirst("\"role\":\"UNIT\"",
                "\"role\":\"UNIT\",\"definition\":\"free text\"");
        assertTrue(!planted.equals(part), "the plant must change the part");
        replacePart(file, planted.getBytes(StandardCharsets.UTF_8));
        IOException refused = assertThrows(IOException.class, () -> MetadataStore.open(file));
        assertTrue(
                refused.getMessage().contains("definition, which is not on the part's allowlist"),
                refused.getMessage());
    }


    @Test
    void aPartWithAMalformedCodeRefusesTheStore() throws IOException
    {
        Path file = temp.resolve("code.zip");
        MetadataStoreFixtures.populatedWriter().codetables(CodetableFixtures.seeded()).write(file);
        String part = new String(CodetablesPart.encode(CodetableFixtures.seeded()),
                StandardCharsets.UTF_8);
        replacePart(file,
                part.replaceFirst("\"C66781\"", "\"AGEU\"").getBytes(StandardCharsets.UTF_8));
        IOException refused = assertThrows(IOException.class, () -> MetadataStore.open(file));
        assertTrue(refused.getMessage().contains("malformed codelistConceptId"),
                refused.getMessage());
    }


    @Test
    void aPartOfANewerReaderIsVerifiedButNotBound() throws IOException
    {
        Path file = temp.resolve("newer.zip");
        MetadataStoreFixtures.populatedWriter().codetables(CodetableFixtures.seeded()).write(file);
        replacePart(file,
                "{\"readerRevision\":999,\"aNewMember\":true}".getBytes(StandardCharsets.UTF_8));
        try (MetadataStore store = MetadataStore.open(file))
        {
            // UG-4 (UG-D2): still NOT_SEEDED (never bound), but naming the newer reader's revision
            assertEquals(CodetableState.NOT_SEEDED, store.codetables().state());
            assertEquals(java.util.OptionalInt.of(999), store.codetables().newerReaderRevision());
            assertEquals(StoredCodetables.fromNewerReader(999), store.codetables());
        }
    }


    @Test
    void aNotSeededValueNamesOnlyANewerReaderRevision()
    {
        assertEquals(java.util.OptionalInt.empty(),
                StoredCodetables.notSeeded().newerReaderRevision());
        assertEquals(StoredCodetables.notSeeded(), new StoredCodetables.NotSeeded(0));
        for (int known : new int[]
        {
                -1, 1, net.cumba.cdisc.metadata.store.seed.codetable.CodetableFolderReader.REVISION
        })
        {
            assertThrows(IllegalArgumentException.class,
                    () -> new StoredCodetables.NotSeeded(known), "revision " + known);
        }
        assertThrows(IllegalArgumentException.class, () -> StoredCodetables.fromNewerReader(0));
        int newer = net.cumba.cdisc.metadata.store.seed.codetable.CodetableFolderReader.REVISION
                + 1;
        assertEquals(java.util.OptionalInt.of(newer),
                StoredCodetables.fromNewerReader(newer).newerReaderRevision());
        assertEquals(java.util.OptionalInt.empty(),
                CodetableFixtures.seeded().newerReaderRevision());
    }


    @Test
    void theWriterIsDeterministicWhateverTheInputOrder() throws IOException
    {
        StoredCodetables.Seeded seeded = CodetableFixtures.seeded();
        StoredCodetables.Seeded reversed = new StoredCodetables.Seeded(seeded.readerRevision(),
                seeded.editions().reversed(), seeded.sources().reversed());
        assertEquals(seeded.partSha256(), reversed.partSha256());
        assertEquals("DD", seeded.editions().get(0).id(), "editions sorted by id");
    }


    /** Replaces the codetables part and its declared hash. */
    private static void replacePart(Path aStore, byte[] aPart) throws IOException
    {
        rewrite(aStore, entries -> entries.put(StoreFormat.ENTRY_CT_CODETABLES, aPart),
                manifest -> ((ObjectNode) manifest.get("partHashes"))
                        .put(StoreFormat.ENTRY_CT_CODETABLES, StoreFormat.sha256(aPart)));
    }


    private static void rewrite(Path aStore, Consumer<Map<String, byte[]>> aEntries,
            Consumer<com.fasterxml.jackson.databind.JsonNode> aManifest)
        throws IOException
    {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(aStore.toFile()))
        {
            Enumeration<? extends ZipEntry> names = zip.entries();
            while (names.hasMoreElements())
            {
                ZipEntry entry = names.nextElement();
                entries.put(entry.getName(), zip.getInputStream(entry).readAllBytes());
            }
        }
        aEntries.accept(entries);
        com.fasterxml.jackson.databind.JsonNode manifest = StoreFormat.mapper()
                .readTree(entries.get(StoreFormat.ENTRY_MANIFEST));
        aManifest.accept(manifest);
        entries.put(StoreFormat.ENTRY_MANIFEST, StoreFormat.mapper().writeValueAsBytes(manifest));
        try (OutputStream out = Files.newOutputStream(aStore);
                ZipOutputStream zip = new ZipOutputStream(out))
        {
            for (Map.Entry<String, byte[]> entry : entries.entrySet())
            {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
    }
}
