package net.cumba.cdisc.metadata.store;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * The reference-lists value and its part codec (PLAN-feature-store-iso3166-countries ISO-T2): the
 * record's checks, the per-known-id code grammar, an unknown list kept but never served (MED-4),
 * free text refused even in an unknown list (CL-P56 LOW-6), the allowlist decoder, a newer revision
 * verified but not bound, and a byte-stable round trip.
 */
class StoredReferenceListsTest
{

    private static final String ISO = StoredReferenceLists.ISO3166_1_ALPHA3;

    @Test
    void aSeededValueServesItsKnownListAndNothingElse()
    {
        StoredReferenceLists lists = StoredReferenceLists
                .seeded(List.of(ReferenceListFixtures.entry(ISO, "CAN", "MEX", "USA"),
                        ReferenceListFixtures.entry("XX-NUMERIC", "004", "008")));
        assertEquals(ReferenceListState.SEEDED, lists.state());
        assertEquals(StoredReferenceLists.REVISION, lists.revision());
        assertEquals(List.of("CAN", "MEX", "USA"), lists.codes(ISO));
        assertEquals(List.of(), lists.codes("XX-NUMERIC"),
                "a list this build does not know is kept, never served (MED-4)");
        assertEquals(List.of("004", "008"), lists.entry("XX-NUMERIC").orElseThrow().codes(),
                "… but it is kept");
        assertEquals(List.of(), lists.codes("NO-SUCH-LIST"));
    }


    @Test
    void theNotSeededAndNewerValuesServeNothing()
    {
        assertEquals(List.of(), StoredReferenceLists.notSeeded().codes(ISO));
        assertEquals(ReferenceListState.NOT_SEEDED, StoredReferenceLists.notSeeded().state());
        StoredReferenceLists newer = StoredReferenceLists.fromNewerReader(2);
        assertEquals(ReferenceListState.FROM_NEWER_READER, newer.state());
        assertEquals(2, newer.revision());
        assertEquals(List.of(), newer.codes(ISO));
        assertThrows(IllegalArgumentException.class,
                () -> StoredReferenceLists.fromNewerReader(StoredReferenceLists.REVISION),
                "this build's own revision is not newer");
        assertThrows(IllegalStateException.class, newer::partSha256, "a newer part has no bytes");
    }


    @Test
    void theRecordRefusesEveryMalformedIsoList()
    {
        assertRefused("codes not strictly ascending at 'CAN'", ISO, "USA", "CAN");
        assertRefused("codes not strictly ascending at 'USA'", ISO, "USA", "USA");
        assertRefused("malformed code 'usa'", ISO, "usa");
        assertRefused("malformed code 'USAA'", ISO, "USAA");
        assertRefused("malformed code 'US'", ISO, "US");
        assertRefused("holds no code", ISO);
        assertRefused("malformed list id iso3166", "iso3166", "USA");
    }


    @Test
    void anUnknownListIsHeldToTheIdentifierGrammarSoFreeTextNeverEntersThePart()
    {
        assertEquals(List.of("004"), ReferenceListFixtures.entry("XX-NUMERIC", "004").codes());
        assertRefused("malformed code 'United States of America'", "XX-NAMES",
                "United States of America");
    }


    @Test
    void duplicateListIdsAreRefused()
    {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> StoredReferenceLists.seeded(List.of(ReferenceListFixtures.entry(ISO, "USA"),
                        ReferenceListFixtures.entry(ISO, "CAN"))));
        assertEquals("duplicate reference list " + ISO, refused.getMessage());
    }


    /**
     * The revision-1 contract (RV-P56T2 LOW-4): a build binds every part up to its revision and
     * refuses the whole store on a part that breaks the shape, so changing any of these without
     * raising {@link StoredReferenceLists#REVISION} locks every older build out of a store a newer
     * one wrote. Red here means: bump the revision, then re-pin.
     */
    @Test
    void theRevisionOneContractIsPinned()
    {
        assertEquals(1, StoredReferenceLists.REVISION);
        assertEquals("[A-Z0-9]{1,16}", StoredReferenceLists.GENERIC_CODE.pattern(),
                "the grammar an unknown id's codes are held to");
        assertEquals(Map.of(ISO, "[A-Z]{3}"),
                StoredReferenceLists.KNOWN_GRAMMARS.entrySet().stream()
                        .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().pattern())),
                "the known ids and their grammars");
        assertEquals(Set.of("revision", "lists"), ReferenceListsPart.TOP,
                "the document's allowlisted members");
        assertEquals(
                Set.of("id", "standard", "codeElement", "edition", "source", "licence", "codes"),
                ReferenceListsPart.ENTRY_MEMBERS, "an entry's allowlisted members");
        assertRefused("malformed code 'US-CA'", "ISO3166-2", "US-CA");
    }


    @Test
    void theRoundTripIsByteStable() throws IOException
    {
        StoredReferenceLists lists = StoredReferenceLists
                .seeded(List.of(ReferenceListFixtures.entry(ISO, "CAN", "USA"),
                        ReferenceListFixtures.entry("XX-NUMERIC", "004")));
        byte[] bytes = ReferenceListsPart.encode(lists);
        StoredReferenceLists back = StoredReferenceLists.fromJson(bytes);
        assertEquals(lists, back);
        assertArrayEquals(bytes, ReferenceListsPart.encode(back));
        assertEquals("{\"revision\":1,\"lists\":[{\"id\":\"ISO3166-1-ALPHA3\",\"standard\":"
                + "\"ISO 3166-1\",\"codeElement\":\"alpha-3\",\"edition\":\"test-1\",\"source\":"
                + "\"a test fixture\",\"licence\":\"Unicode-3.0\",\"codes\":[\"CAN\",\"USA\"]},"
                + "{\"id\":\"XX-NUMERIC\",\"standard\":\"ISO 3166-1\",\"codeElement\":\"alpha-3\","
                + "\"edition\":\"test-1\",\"source\":\"a test fixture\",\"licence\":\"Unicode-3.0\","
                + "\"codes\":[\"004\"]}]}", new String(bytes, StandardCharsets.UTF_8),
                "members in a fixed order, the lists in the part's order");
        assertEquals(StoreFormat.sha256(bytes), lists.partSha256());
    }


    @Test
    void aMemberOffTheAllowlistRefusesThePart()
    {
        String part = new String(ReferenceListsPart.encode(ReferenceListFixtures.iso("USA")),
                StandardCharsets.UTF_8);
        String named = part.replace("\"codes\":", "\"name\":\"United States\",\"codes\":");
        assertTrue(!named.equals(part), "the plant must change the part");
        IOException refused = assertThrows(IOException.class,
                () -> StoredReferenceLists.fromJson(named.getBytes(StandardCharsets.UTF_8)));
        assertEquals(
                "metadata store part ref/reference-lists.json is malformed: a list holds the"
                        + " member name, which is not on the part's allowlist",
                refused.getMessage());
        String top = part.replace("{\"revision\":1,", "{\"revision\":1,\"names\":{},");
        IOException topRefused = assertThrows(IOException.class,
                () -> StoredReferenceLists.fromJson(top.getBytes(StandardCharsets.UTF_8)));
        assertTrue(
                topRefused.getMessage().endsWith(
                        "the part holds the member names, which is not on the part's allowlist"),
                topRefused.getMessage());
    }


    @Test
    void aMalformedCodeOrShapeRefusesThePart()
    {
        String part = new String(ReferenceListsPart.encode(ReferenceListFixtures.iso("USA")),
                StandardCharsets.UTF_8);
        assertDecodeRefused(part.replace("\"USA\"", "\"usa\""),
                "list ISO3166-1-ALPHA3: malformed code 'usa'");
        assertDecodeRefused(part.replace("\"USA\"", "840"),
                "list ISO3166-1-ALPHA3: malformed code 840");
        assertDecodeRefused(part.replace("\"revision\":1", "\"revision\":0"),
                "no positive integer revision");
        assertDecodeRefused(part.replace("\"revision\":1,", ""), "no positive integer revision");
        assertDecodeRefused("[]", "not a JSON object");
        assertDecodeRefused(part.replace("\"licence\":\"Unicode-3.0\",", ""),
                "list ISO3166-1-ALPHA3: no text member licence");
    }


    @Test
    void aNewerRevisionDecodesToFromNewerReaderWithoutReadingItsMembers() throws IOException
    {
        StoredReferenceLists newer = StoredReferenceLists
                .fromJson("{\"revision\":2,\"aNewMember\":true,\"lists\":[{\"name\":\"x\"}]}"
                        .getBytes(StandardCharsets.UTF_8));
        assertEquals(StoredReferenceLists.fromNewerReader(2), newer);
        assertEquals(List.of(), newer.codes(ISO));
    }


    private static void assertRefused(String aMessageTail, String aId, String... aCodes)
    {
        IllegalArgumentException refused = assertThrows(IllegalArgumentException.class,
                () -> ReferenceListFixtures.entry(aId, aCodes));
        assertTrue(refused.getMessage().endsWith(aMessageTail), refused.getMessage());
    }


    private static void assertDecodeRefused(String aPart, String aMessageTail)
    {
        IOException refused = assertThrows(IOException.class,
                () -> StoredReferenceLists.fromJson(aPart.getBytes(StandardCharsets.UTF_8)));
        assertEquals("metadata store part ref/reference-lists.json is malformed: " + aMessageTail,
                refused.getMessage());
    }
}
