package net.cumba.cdisc.metadata.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The additive optional part {@code ref/reference-lists.json} (PLAN-feature-store-iso3166-countries
 * ISO-D3, ISO-T3; the {@link MetadataStoreCodetablesCompatibilityTest} shape): the format stays 5,
 * a store with the part and one without both open, an UNDECLARED part is still refused, a part off
 * the allowlist refuses the store, a newer revision is verified but not bound, and the part does
 * not disturb the rest of the store. What a reader that predates the part sees is the permanent arm
 * {@code MetadataStoreCodetablesCompatibilityTest.aDeclaredPartOfUnknownNameOpensAndIsIgnored}.
 */
class MetadataStoreReferenceListsCompatibilityTest
{

    @TempDir
    Path temp;

    @Test
    void aStoreWithThePartReadsItBack() throws IOException
    {
        Path file = temp.resolve("with.zip");
        StoredReferenceLists lists = ReferenceListFixtures.iso("CAN", "MEX", "USA");
        MetadataStoreFixtures.populatedWriter().referenceLists(lists).write(file);
        try (MetadataStore store = MetadataStore.open(file))
        {
            assertEquals(lists, store.referenceLists());
            assertEquals(ReferenceListState.SEEDED, store.referenceLists().state());
            assertEquals(List.of("CAN", "MEX", "USA"),
                    store.referenceLists().codes(StoredReferenceLists.ISO3166_1_ALPHA3));
            assertEquals(5, store.manifest().formatVersion(), "the format stays 5 (literal)");
            assertEquals(lists.partSha256(),
                    store.manifest().partHashes().get("ref/reference-lists.json"),
                    "declared and hashed like every part");
            assertEquals(MetadataStoreFixtures.publishedCtPackages(), store.publishedCtPackages());
            assertEquals(StoredCodetables.notSeeded(), store.codetables(),
                    "the part leaves the codetables alone");
        }
    }


    @Test
    void aStoreWithoutThePartIsNotSeededAndWritesNoEntry() throws IOException
    {
        Path file = temp.resolve("without.zip");
        MetadataStoreFixtures.populatedWriter().write(file);
        try (MetadataStore store = MetadataStore.open(file))
        {
            assertEquals(StoredReferenceLists.notSeeded(), store.referenceLists());
            assertFalse(store.manifest().partHashes().containsKey("ref/reference-lists.json"));
        }
        assertFalse(entryNames(file).contains("ref/reference-lists.json"));
    }


    @Test
    void aNewerBuildsValueIsNeverWritten() throws IOException
    {
        Path file = temp.resolve("newer-value.zip");
        MetadataStoreFixtures.populatedWriter()
                .referenceLists(StoredReferenceLists.fromNewerReader(2)).write(file);
        assertFalse(entryNames(file).contains("ref/reference-lists.json"),
                "a part this build did not bind has no bytes to write");
    }


    @Test
    void anUndeclaredPartIsStillRefused() throws IOException
    {
        Path file = temp.resolve("undeclared.zip");
        MetadataStoreFixtures.populatedWriter().write(file);
        addUndeclared(file, ReferenceListFixtures.encode(ReferenceListFixtures.iso("USA")));
        IOException refused = assertThrows(IOException.class, () -> MetadataStore.open(file));
        assertTrue(refused.getMessage().contains("undeclared entry ref/reference-lists.json"),
                refused.getMessage());
    }


    @Test
    void aPartOffTheAllowlistRefusesTheStore() throws IOException
    {
        Path file = temp.resolve("named.zip");
        MetadataStoreFixtures.populatedWriter().write(file);
        String part = new String(ReferenceListFixtures.encode(ReferenceListFixtures.iso("USA")),
                StandardCharsets.UTF_8);
        ReferenceListFixtures.replacePart(file,
                part.replace("\"codes\":", "\"name\":\"United States\",\"codes\":")
                        .getBytes(StandardCharsets.UTF_8));
        IOException refused = assertThrows(IOException.class, () -> MetadataStore.open(file));
        assertTrue(refused.getMessage().contains("name, which is not on the part's allowlist"),
                refused.getMessage());
    }


    @Test
    void aCorruptPartFailsTheHashCheck() throws IOException
    {
        Path file = temp.resolve("corrupt.zip");
        MetadataStoreFixtures.populatedWriter().referenceLists(ReferenceListFixtures.iso("USA"))
                .write(file);
        Map<String, byte[]> entries = entries(file);
        entries.put("ref/reference-lists.json",
                ReferenceListFixtures.encode(ReferenceListFixtures.iso("CAN")));
        write(file, entries);
        IOException refused = assertThrows(IOException.class, () -> MetadataStore.open(file));
        assertTrue(refused.getMessage().contains("ref/reference-lists.json is corrupt"),
                refused.getMessage());
    }


    @Test
    void aPartOfANewerRevisionIsVerifiedButNotBound() throws IOException
    {
        Path file = temp.resolve("newer.zip");
        MetadataStoreFixtures.populatedWriter().write(file);
        ReferenceListFixtures.replacePart(file,
                "{\"revision\":2,\"aNewMember\":[]}".getBytes(StandardCharsets.UTF_8));
        try (MetadataStore store = MetadataStore.open(file))
        {
            assertEquals(StoredReferenceLists.fromNewerReader(2), store.referenceLists());
            assertEquals(List.of(),
                    store.referenceLists().codes(StoredReferenceLists.ISO3166_1_ALPHA3));
            assertTrue(store.ctPackage(MetadataStoreFixtures.PKG_SDTM_1).isPresent(),
                    "the rest of the store is served");
        }
    }


    private static List<String> entryNames(Path aFile) throws IOException
    {
        return List.copyOf(entries(aFile).keySet());
    }


    private static Map<String, byte[]> entries(Path aFile) throws IOException
    {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(aFile.toFile()))
        {
            Enumeration<? extends ZipEntry> names = zip.entries();
            while (names.hasMoreElements())
            {
                ZipEntry entry = names.nextElement();
                entries.put(entry.getName(), zip.getInputStream(entry).readAllBytes());
            }
        }
        return entries;
    }


    private static void addUndeclared(Path aFile, byte[] aPart) throws IOException
    {
        Map<String, byte[]> entries = entries(aFile);
        entries.put("ref/reference-lists.json", aPart);
        write(aFile, entries);
    }


    private static void write(Path aFile, Map<String, byte[]> aEntries) throws IOException
    {
        try (OutputStream out = Files.newOutputStream(aFile);
                ZipOutputStream zip = new ZipOutputStream(out))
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
