package net.cumba.cdisc.metadata.store.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import net.cumba.cdisc.metadata.store.ReferenceListState;
import net.cumba.cdisc.metadata.store.StoredReferenceLists;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The shipped ISO 3166-1 alpha-3 list against its three oracles
 * (PLAN-feature-store-iso3166-countries ISO-D17, ISO-T1, ISO-T5): (1) the derivation re-run over
 * VERBATIM copies of the two pinned Unicode CLDR release-49 files in
 * {@code src/test/resources/cldr-49/}, exact; (2) the JDK's own list, exact; (3) — in the corpus,
 * {@code ReferenceListsRealStoreTest} — CDISC CT C66786 of the real store. Plus the resource's
 * shape (codes only: no member beyond the declared ones, so no names) and the loader's build-defect
 * refusals.
 */
class ShippedReferenceListsTest
{

    /**
     * The eight CLDR {@code regular} region ids ISO 3166-1 does not officially assign:
     * exceptionally reserved ({@code AC CP CQ DG EA IC TA}) and user-assigned ({@code XK}).
     */
    private static final Set<String> NOT_OFFICIALLY_ASSIGNED = Set.of("AC", "CP", "CQ", "DG", "EA",
            "IC", "TA", "XK");

    private static final String ISO = StoredReferenceLists.ISO3166_1_ALPHA3;

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Pattern PINNED_SHA = Pattern
            .compile("common/([a-z]+)/([A-Za-z]+\\.xml) sha256:([0-9a-f]{64})");

    @Test
    void theShippedListIsTheDerivationOverThePinnedCldrFiles() throws Exception
    {
        assertEquals(derivedFromCldr(), shippedCodes(),
                "the shipped list is CLDR 49's alpha-3 of every regular region ISO assigns");
    }


    @Test
    void theShippedListIsTheJdksList()
    {
        List<String> jdk = new ArrayList<>(
                new TreeSet<>(Locale.getISOCountries(Locale.IsoCountryCode.PART1_ALPHA3)));
        assertEquals(jdk, shippedCodes(), "ISO 3166-1 moved: refresh the CLDR pin (the JDK "
                + System.getProperty("java.version") + " list differs from the shipped cldr-49)");
    }


    @Test
    void theShippedListHolds249SortedAlpha3Codes()
    {
        List<String> codes = shippedCodes();
        assertEquals(249, codes.size());
        assertEquals(new ArrayList<>(new TreeSet<>(codes)), codes, "sorted, no duplicate");
        assertTrue(codes.stream().allMatch(c -> c.matches("[A-Z]{3}")), codes.toString());
        assertTrue(codes.containsAll(List.of("USA", "CAN", "MEX", "DEU", "JPN")));
        assertTrue(!codes.contains("XKX") && !codes.contains("ANT") && !codes.contains("SCG"),
                "neither the user-assigned XKX nor a withdrawn code");
        StoredReferenceLists.Entry entry = StoreReferenceLists.load().lists().entry(ISO)
                .orElseThrow();
        assertEquals(List.of("ISO 3166-1", "alpha-3", "cldr-49", "Unicode-3.0"),
                List.of(entry.standard(), entry.codeElement(), entry.edition(), entry.licence()));
    }


    @Test
    void theResourceHoldsOnlyTheDeclaredMembersSoNoNames() throws IOException
    {
        JsonNode root = MAPPER.readTree(resource());
        assertEquals(Set.of("revision", "lists"), names(root));
        assertEquals(1, root.get("revision").intValue());
        assertEquals(1, root.get("lists").size(), "one list in this increment (ISO-D2)");
        assertEquals(
                Set.of("id", "standard", "codeElement", "edition", "source", "licence", "codes"),
                names(root.get("lists").get(0)));
    }


    @Test
    void thePinnedShasAreTheTestResourcesShas() throws Exception
    {
        String source = StoreReferenceLists.load().lists().entry(ISO).orElseThrow().source();
        Matcher m = PINNED_SHA.matcher(source);
        TreeMap<String, String> pinned = new TreeMap<>();
        while (m.find())
        {
            pinned.put(m.group(2), m.group(3));
        }
        assertEquals(List.of("region.xml", "supplementalData.xml"), List.copyOf(pinned.keySet()),
                source);
        for (var pin : pinned.entrySet())
        {
            assertEquals(pin.getValue(), sha256(cldr(pin.getKey())), pin.getKey()
                    + ": the copy in src/test/resources/cldr-49 is not the pinned file");
        }
        assertTrue(source.startsWith("unicode-org/cldr release-49 "), source);
        assertTrue(source.endsWith(", regular minus AC CP CQ DG EA IC TA XK"), source);
    }


    @Test
    void theDigestIsTheSha256OfTheResource() throws Exception
    {
        assertEquals(sha256(resource()), StoreReferenceLists.load().digest());
        assertEquals("sha256:" + sha256(resource()), StoreReferenceLists.shippedDigest());
        assertEquals(ReferenceListState.SEEDED, StoreReferenceLists.load().lists().state());
    }


    /** ISO-T5: a malformed resource is a build defect, refused with the resource named. */
    @Test
    void theLoaderRefusesAMalformedResourceAsABuildDefect() throws IOException
    {
        ObjectNode named = (ObjectNode) MAPPER.readTree(resource());
        ((ObjectNode) named.get("lists").get(0)).put("name", "Aruba");
        assertRefused(MAPPER.writeValueAsBytes(named), "reference lists planted.json are"
                + " malformed (a build defect): metadata store part ref/reference-lists.json is"
                + " malformed: a list holds the member name, which is not on the part's allowlist");

        ObjectNode newer = (ObjectNode) MAPPER.readTree(resource());
        newer.put("revision", 2);
        assertRefused(MAPPER.writeValueAsBytes(newer), "reference lists planted.json are"
                + " revision 2; this build writes revision 1 (a build defect)");

        ObjectNode other = (ObjectNode) MAPPER.readTree(resource());
        ((ObjectNode) other.get("lists").get(0)).put("id", "XX-OTHER");
        assertRefused(MAPPER.writeValueAsBytes(other), "reference lists planted.json lack the list"
                + " ISO3166-1-ALPHA3 this build serves (a build defect)");

        assertRefused("{".getBytes(StandardCharsets.UTF_8), null);
    }


    private static void assertRefused(byte[] aDocument, String aMessage)
    {
        IllegalStateException refused = assertThrows(IllegalStateException.class,
                () -> StoreReferenceLists.parse(aDocument, "planted.json"));
        if (aMessage != null)
        {
            assertEquals(aMessage, refused.getMessage());
        }
        else
        {
            assertTrue(
                    refused.getMessage().startsWith(
                            "reference lists planted.json are malformed (a build defect)"),
                    refused.getMessage());
        }
    }


    private static List<String> shippedCodes()
    {
        return StoreReferenceLists.load().lists().codes(ISO);
    }


    /**
     * CLDR 49: the {@code alpha3} of every {@code territoryCodes} whose two-letter type is a
     * {@code regular} region in {@code validity/region.xml}, minus the eight ISO does not
     * officially assign.
     */
    private static List<String> derivedFromCldr() throws Exception
    {
        Set<String> regular = regularRegions(parse("region.xml"));
        assertEquals(257, regular.size(), "region.xml lists 257 regular ids (its own comment)");
        assertTrue(regular.containsAll(NOT_OFFICIALLY_ASSIGNED), "premise: the eight are regular");
        TreeMap<String, String> alpha3 = new TreeMap<>();
        NodeList codes = parse("supplementalData.xml").getElementsByTagName("territoryCodes");
        for (int i = 0; i < codes.getLength(); i++)
        {
            Element e = (Element) codes.item(i);
            if (!e.getAttribute("alpha3").isEmpty())
            {
                alpha3.put(e.getAttribute("type"), e.getAttribute("alpha3"));
            }
        }
        TreeSet<String> out = new TreeSet<>();
        for (String region : regular)
        {
            if (!NOT_OFFICIALLY_ASSIGNED.contains(region))
            {
                String code = alpha3.get(region);
                assertNotNull(code, "CLDR 49 maps no alpha-3 for regular region " + region);
                out.add(code);
            }
        }
        return List.copyOf(out);
    }


    /** The {@code regular} region ids, the compact {@code AC~G} ranges expanded. */
    private static Set<String> regularRegions(Document aRegion)
    {
        NodeList ids = aRegion.getElementsByTagName("id");
        for (int i = 0; i < ids.getLength(); i++)
        {
            Element id = (Element) ids.item(i);
            if ("region".equals(id.getAttribute("type"))
                    && "regular".equals(id.getAttribute("idStatus")))
            {
                TreeSet<String> out = new TreeSet<>();
                for (String token : id.getTextContent().trim().split("\\s+", -1))
                {
                    int tilde = token.indexOf('~');
                    if (tilde < 0)
                    {
                        out.add(token);
                        continue;
                    }
                    String prefix = token.substring(0, tilde - 1);
                    for (char c = token.charAt(tilde - 1); c <= token.charAt(tilde + 1); c++)
                    {
                        out.add(prefix + c);
                    }
                }
                return out;
            }
        }
        throw new AssertionError("region.xml has no regular region ids");
    }


    private static Document parse(String aName) throws Exception
    {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        // the files declare an external DTD; never fetch it (offline, no XXE)
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setExpandEntityReferences(false);
        try (InputStream in = new java.io.ByteArrayInputStream(cldr(aName)))
        {
            return factory.newDocumentBuilder().parse(in);
        }
    }


    private static byte[] cldr(String aName) throws IOException
    {
        try (InputStream in = ShippedReferenceListsTest.class
                .getResourceAsStream("/cldr-49/" + aName))
        {
            assertNotNull(in, "the verbatim CLDR copy cldr-49/" + aName + " is missing");
            return in.readAllBytes();
        }
    }


    private static byte[] resource() throws IOException
    {
        try (InputStream in = ShippedReferenceListsTest.class
                .getResourceAsStream(StoreReferenceLists.RESOURCE))
        {
            assertNotNull(in, "the shipped resource is missing");
            return in.readAllBytes();
        }
    }


    private static Set<String> names(JsonNode aNode)
    {
        Set<String> out = new TreeSet<>();
        Iterator<String> it = aNode.fieldNames();
        it.forEachRemaining(out::add);
        return out;
    }


    private static String sha256(byte[] aBytes) throws NoSuchAlgorithmException
    {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(aBytes));
    }
}
