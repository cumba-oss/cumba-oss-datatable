package net.cumba.cdisc.metadata.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableFolderReader;
import org.junit.jupiter.api.Test;

/**
 * The codetables model below the reader: what a pairing and the seeded value answer, the order the
 * store writes pairings in, the allowlist the part's decoder holds every level of the JSON to, and
 * the two {@link MetadataStore} defaults an implementation that does not override them gets.
 */
class CodetablesModelTest
{

    private static CodetablePairing pairing(List<String> aKeys, String aCodelist,
            String aTermConceptId, String aTermValue)
    {
        return new CodetablePairing(aKeys, aCodelist, "AGEU", aTermConceptId, aTermValue,
                CodetableRole.UNIT);
    }


    private static CodetableEdition edition(String aId, String aDate)
    {
        return new CodetableEdition(aId, aDate,
                List.of(new CodetableSheet(aId + "_Codetable_Mapping " + aDate, aId,
                        List.of(aId + "TESTCD"), aDate,
                        List.of(pairing(List.of("XXTEST1"), "C66781", "C25301", "DAYS")))));
    }


    private static StoredCodetables.Seeded seeded(List<CodetableEdition> aEditions)
    {
        return new StoredCodetables.Seeded(CodetableFolderReader.REVISION, aEditions, List
                .of(new CodetableSource("DD_Codetable_Mapping_2023-06-30.xlsx", "a".repeat(64))));
    }

    // ---------------------------------------------------------------- CodetablePairing


    @Test
    void aPairingNamesTheWholeCodelistOnlyWithoutAnyTerm()
    {
        assertTrue(pairing(List.of("T"), "C1", null, null).wholeCodelist());
        assertFalse(pairing(List.of("T"), "C1", "C2", null).wholeCodelist());
        assertFalse(pairing(List.of("T"), "C1", null, "DAYS").wholeCodelist());
    }


    /** Keys first, element by element; a key that is a prefix of the other comes first. */
    @Test
    void pairingsOrderByTheirKeysBeforeTheirCodelist()
    {
        CodetablePairing shorter = pairing(List.of("A"), "C2", null, null);
        CodetablePairing longer = pairing(List.of("A", "B"), "C1", null, null);
        List<CodetablePairing> sorted = new ArrayList<>(List.of(longer, shorter));
        sorted.sort(CodetablePairing.ORDER);
        assertEquals(List.of(shorter, longer), sorted);
    }

    // ---------------------------------------------------------------- StoredCodetables.Seeded


    @Test
    void editionsOfAnswersTheEditionsOfOneId()
    {
        StoredCodetables.Seeded s = seeded(List.of(edition("VS", "2024-01-01"),
                edition("DD", "2023-06-30"), edition("DD", "2024-03-29")));

        assertEquals(List.of("2023-06-30", "2024-03-29"),
                s.editionsOf("DD").stream().map(CodetableEdition::edition).toList());
        assertEquals(List.of(), s.editionsOf("TU"));
    }


    @Test
    void thePartDigestIsTheSha256OfTheWrittenPart()
    {
        StoredCodetables.Seeded s = seeded(List.of(edition("DD", "2023-06-30")));

        assertEquals(StoreFormat.sha256(CodetablesPart.encode(s)), s.partSha256());
        assertTrue(s.partSha256().matches("[0-9a-f]{64}"), s.partSha256());
    }

    // ---------------------------------------------------------------- CodetablesPart.decode


    private static IOException decodeEdited(Consumer<ObjectNode> aEdit) throws IOException
    {
        ObjectNode root = (ObjectNode) StoreFormat.mapper()
                .readTree(CodetablesPart.encode(seeded(List.of(edition("DD", "2023-06-30")))));
        aEdit.accept(root);
        byte[] bytes = StoreFormat.mapper().writeValueAsBytes(root);
        return assertThrows(IOException.class, () -> CodetablesPart.decode(bytes));
    }


    private static ObjectNode first(ObjectNode aNode, String aArray)
    {
        return (ObjectNode) ((ArrayNode) aNode.get(aArray)).get(0);
    }


    /** A member off the allowlist is refused at every level: part, edition, sheet, source. */
    @Test
    void aMemberOffTheAllowlistIsRefusedAtEveryLevel() throws IOException
    {
        Map<String, Consumer<ObjectNode>> edits = Map.of("the part", r -> r.put("extra", 1),
                "an edition", r -> first(r, "editions").put("extra", 1), "a sheet of DD@2023-06-30",
                r -> first(first(r, "editions"), "sheets").put("extra", 1), "a source",
                r -> first(r, "sources").put("extra", 1));
        for (Map.Entry<String, Consumer<ObjectNode>> edit : edits.entrySet())
        {
            IOException e = decodeEdited(edit.getValue());
            assertTrue(
                    e.getMessage().contains(edit.getKey()
                            + " holds the member extra, which is not on the part's allowlist"),
                    e.getMessage());
        }
    }


    /** Two editions of one (id, date) are a corrupt part, naming the duplicate and its cause. */
    @Test
    void aDuplicateEditionIsACorruptPart() throws IOException
    {
        IOException e = decodeEdited(
                r -> ((ArrayNode) r.get("editions")).add(first(r, "editions").deepCopy()));

        assertTrue(
                e.getMessage().contains("is malformed: duplicate codetable edition DD@2023-06-30"),
                e.getMessage());
        assertInstanceOf(IllegalArgumentException.class, e.getCause());
    }

    // ---------------------------------------------------------------- MetadataStore defaults

    /** A store that overrides neither default: four CT ids published, two of them held. */
    private static final class MinimalStore implements MetadataStore
    {

        @Override
        public Optional<StoredProduct> product(String aKey)
        {
            return Optional.empty();
        }


        @Override
        public Optional<StoredCtPackage> ctPackage(String aId)
        {
            return Optional.empty();
        }


        @Override
        public List<String> publishedCtPackages()
        {
            return List.of("sdtmct-2024-09-27", "adamct-2024-09-27", "sendct-2024-09-27",
                    "sdtmct-2024-09-27");
        }


        @Override
        public Presence presence(String aCtPackageId)
        {
            return aCtPackageId.startsWith("send") ? Presence.ABSENT : Presence.PRESENT;
        }


        @Override
        public List<String> productCatalogue()
        {
            return List.of();
        }


        @Override
        public StoreManifest manifest()
        {
            throw new UnsupportedOperationException("not read by these tests");
        }


        @Override
        public void close()
        {
            // nothing held
        }
    }

    @Test
    void theDefaultHeldIdsAreThePublishedPresentOnesDistinctAndSorted()
    {
        try (MetadataStore store = new MinimalStore())
        {
            assertEquals(List.of("adamct-2024-09-27", "sdtmct-2024-09-27"),
                    store.heldCtPackageIds());
        }
    }


    @Test
    void theDefaultCodetablesAreNotSeeded()
    {
        try (MetadataStore store = new MinimalStore())
        {
            assertSame(StoredCodetables.notSeeded(), store.codetables());
        }
    }
}
