package net.cumba.cdisc.metadata.store;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Small reference-lists fixtures (PLAN-feature-store-iso3166-countries ISO-T2 … T4) and the one
 * store rewrite they need: a part the writer cannot produce (a newer revision, a planted member),
 * declared in the manifest with its real hash, so the reader — not the hash check — is what judges
 * it.
 */
public final class ReferenceListFixtures
{

    /** The part's entry name. */
    public static final String PART = StoreFormat.ENTRY_REF_LISTS;

    private ReferenceListFixtures()
    {
    }


    /**
     * A list with the given codes and a fixed description.
     *
     * @param aId
     *            the list id
     * @param aCodes
     *            the codes, ascending
     * @return the list
     */
    public static StoredReferenceLists.Entry entry(String aId, String... aCodes)
    {
        return new StoredReferenceLists.Entry(aId, "ISO 3166-1", "alpha-3", "test-1",
                "a test fixture", "Unicode-3.0", List.of(aCodes));
    }


    /**
     * A seeded value holding the ISO list with the given codes.
     *
     * @param aCodes
     *            the codes, ascending
     * @return the value
     */
    public static StoredReferenceLists iso(String... aCodes)
    {
        return StoredReferenceLists
                .seeded(List.of(entry(StoredReferenceLists.ISO3166_1_ALPHA3, aCodes)));
    }


    /**
     * The part's bytes as this build's writer writes them.
     *
     * @param aLists
     *            a seeded value
     * @return the bytes
     */
    public static byte[] encode(StoredReferenceLists aLists)
    {
        return ReferenceListsPart.encode(aLists);
    }


    /**
     * Puts {@code aPart} into the store at {@code aStore} as the reference-lists part, declared in
     * the manifest with its sha256.
     *
     * @param aStore
     *            a store file the writer wrote
     * @param aPart
     *            the part's bytes
     * @throws IOException
     *             on an I/O failure
     */
    public static void replacePart(Path aStore, byte[] aPart) throws IOException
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
        entries.put(PART, aPart);
        JsonNode manifest = StoreFormat.mapper().readTree(entries.get(StoreFormat.ENTRY_MANIFEST));
        ((ObjectNode) manifest.get("partHashes")).put(PART, StoreFormat.sha256(aPart));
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
