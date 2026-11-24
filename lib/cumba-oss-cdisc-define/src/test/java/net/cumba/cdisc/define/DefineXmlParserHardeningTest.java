package net.cumba.cdisc.define;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * XXE hardening of {@link DefineXmlParser} (PLAN-bugfix-define-xml-xxe, reds 1-9): a Define-XML
 * document with a {@code DOCTYPE} is refused, no external entity or DTD is ever resolved or
 * fetched, on both StAX implementations the product can meet (Woodstox, found by
 * {@link XMLInputFactory#newInstance()} on this classpath, and the JDK's own), through every entry
 * point; ordinary defines parse to the same model as before the fix.
 *
 * <p>
 * Every refusal asserts that the secret marker of a local file and the marker an attacker server
 * serves are in no part of the outcome (message, cause chain), and that the attacker server saw no
 * request. The sensitivity arm proves both markers and the server are live: an unhardened reader
 * over the same documents does read the file and does call the server.
 */
class DefineXmlParserHardeningTest
{

    /**
     * Model digests of the module's define fixtures, measured with the parser before the fix (the
     * parent commit of the XXE fix) over {@link #canonicalJson()}.
     */
    private static final Map<String, String> FIXTURE_DIGESTS = Map.of(//
            "define-v10-sdtm.xml",
            "d38c2859cddef92e99a85c8cae632a83a3ca8238857022feb176dd7e8b6fe997", //
            "define-v20-sdtm.xml",
            "4792850c5d455c77ddde706611a14cf83a7fa08e69acb0a29d6a088293f77923", //
            "define-v21-sdtm.xml",
            "1ab565c9740f362cf6044599875bf2b8e20e3ad523950340578c2c40460b9fef");

    private static final String BODY_HEAD = "<ODM FileOID=\"F1\"><Study OID=\"S1\">"
            + "<GlobalVariables><StudyName>";

    private static final String BODY_TAIL = "</StudyName><StudyDescription>d</StudyDescription>"
            + "<ProtocolName>p</ProtocolName></GlobalVariables></Study></ODM>";

    @TempDir
    Path tempDir;

    private HttpServer attacker;

    private final Map<String, AtomicInteger> requests = new ConcurrentHashMap<>();

    private String secretMarker;

    private String httpMarker;

    private URI secretFile;

    private URI secretDtdFile;

    private String base;

    @BeforeEach
    void setUp() throws IOException
    {
        secretMarker = "SECRET-" + UUID.randomUUID();
        httpMarker = "HTTPMARK-" + UUID.randomUUID();
        Path secret = tempDir.resolve("secret.txt");
        Files.writeString(secret, secretMarker, StandardCharsets.UTF_8);
        secretFile = secret.toUri();
        Path secretDtd = tempDir.resolve("secret.dtd");
        Files.writeString(secretDtd, "<!ENTITY y \"" + secretMarker + "\">",
                StandardCharsets.UTF_8);
        secretDtdFile = secretDtd.toUri();

        attacker = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        attacker.createContext("/", exchange ->
        {
            requests.computeIfAbsent(exchange.getRequestURI().getPath(), k -> new AtomicInteger())
                    .incrementAndGet();
            String path = exchange.getRequestURI().getPath();
            String content = path.endsWith(".txt") ? httpMarker
                    : "<!ENTITY y \"" + httpMarker + "\">";
            byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody())
            {
                out.write(bytes);
            }
        });
        attacker.start();
        base = "http://" + attacker.getAddress().getHostString() + ":"
                + attacker.getAddress().getPort();
    }


    @AfterEach
    void tearDown()
    {
        attacker.stop(0);
    }

    // ==================== the documents ====================


    private static String body(String aStudyName)
    {
        return BODY_HEAD + aStudyName + BODY_TAIL;
    }


    /** Red 1: an external general entity on a local file. */
    private String fileEntity()
    {
        return "<!DOCTYPE ODM [<!ENTITY x SYSTEM \"" + secretFile + "\">]>" + body("&x;");
    }


    /** Red 2: an external parameter entity on a local file. */
    private String fileParameterEntity()
    {
        return "<!DOCTYPE ODM [<!ENTITY % p SYSTEM \"" + secretDtdFile + "\"> %p;]>" + body("&y;");
    }


    /** Red 2: an external parameter entity over http. */
    private String httpParameterEntity()
    {
        return "<!DOCTYPE ODM [<!ENTITY % p SYSTEM \"" + base + "/pe.dtd\"> %p;]>" + body("&y;");
    }


    /** Red 4: an external DTD over http, its entity referenced. */
    private String externalDtdReferenced()
    {
        return "<!DOCTYPE ODM SYSTEM \"" + base + "/ext.dtd\">" + body("&y;");
    }


    /** Red 4: an external DTD over http, nothing referenced. */
    private String externalDtdUnreferenced()
    {
        return "<!DOCTYPE ODM SYSTEM \"" + base + "/ext-noref.dtd\">" + body("n");
    }


    /** Red 4: an external general entity over http. */
    private String httpEntity()
    {
        return "<!DOCTYPE ODM [<!ENTITY x SYSTEM \"" + base + "/ent.txt\">]>" + body("&x;");
    }


    /** Red 5: an innocent DOCTYPE. */
    private static String innocentDoctype()
    {
        return "<!DOCTYPE ODM>" + body("n");
    }


    /** Red 7: red 1's entity, the DOCTYPE after a comment and a processing instruction. */
    private String afterCommentAndPi()
    {
        return "<?xml version=\"1.0\"?><!-- a comment --><?some-pi data?>" + fileEntity();
    }

    // ==================== the two StAX implementations ====================


    private static Stream<Arguments> implementations()
    {
        Supplier<XMLInputFactory> woodstox = XMLInputFactory::newInstance;
        Supplier<XMLInputFactory> jdk = XMLInputFactory::newDefaultFactory;
        return Stream.of(Arguments.of("woodstox", woodstox), Arguments.of("jdk", jdk));
    }


    private static XMLInputFactory checked(String aName, Supplier<XMLInputFactory> aFactory)
    {
        XMLInputFactory factory = aFactory.get();
        String cls = factory.getClass().getName();
        // Guard the population: each arm really runs the implementation it is named after.
        assertEquals("woodstox".equals(aName), cls.startsWith("com.ctc.wstx."), aName + ": " + cls);
        return factory;
    }

    // ==================== helpers ====================


    private int requestCount()
    {
        return requests.values().stream().mapToInt(AtomicInteger::get).sum();
    }


    private void assertNoMarker(Throwable aFailure)
    {
        for (Throwable t = aFailure; t != null; t = t.getCause())
        {
            String text = t + " " + t.getMessage();
            assertFalse(text.contains(secretMarker), "secret marker leaked: " + text);
            assertFalse(text.contains(httpMarker), "http marker leaked: " + text);
        }
    }


    private static boolean chainContains(Throwable aFailure, String aText)
    {
        for (Throwable t = aFailure; t != null; t = t.getCause())
        {
            if (String.valueOf(t.getMessage()).contains(aText))
            {
                return true;
            }
        }
        return false;
    }


    /** Asserts the document is refused by the XXE hardening, leaking nothing, fetching nothing. */
    private IOException assertRefused(String aLabel, ThrowingParse aParse)
    {
        IOException failure = assertThrows(IOException.class, aParse::parse, aLabel);
        assertNoMarker(failure);
        assertTrue(chainContains(failure, DefineXmlParser.REFUSED_PREFIX),
                aLabel + ": not the hardening's refusal: " + failure);
        assertEquals(0, requestCount(), aLabel + ": the attacker server was called: " + requests);
        return failure;
    }

    @FunctionalInterface
    private interface ThrowingParse
    {

        Object parse() throws IOException;
    }

    // ==================== the sensitivity arm ====================

    /** Reads every event of the document with an unhardened JDK reader, returning the text. */
    private static String readUnhardened(String aXml) throws XMLStreamException
    {
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        XMLStreamReader reader = factory.createXMLStreamReader(new StringReader(aXml));
        StringBuilder text = new StringBuilder();
        while (reader.hasNext())
        {
            if (reader.next() == XMLStreamReader.CHARACTERS)
            {
                text.append(reader.getText());
            }
        }
        return text.toString();
    }


    @Test
    void theSensitivityArmIsLive_anUnhardenedReaderReadsTheFileAndCallsTheServer()
        throws XMLStreamException
    {
        assertTrue(readUnhardened(fileEntity()).contains(secretMarker), "file entity inert");
        assertTrue(readUnhardened(fileParameterEntity()).contains(secretMarker), "file PE inert");
        assertTrue(readUnhardened(httpParameterEntity()).contains(httpMarker), "http PE inert");
        assertTrue(readUnhardened(externalDtdReferenced()).contains(httpMarker), "ext DTD inert");
        assertTrue(readUnhardened(httpEntity()).contains(httpMarker), "http entity inert");
        assertEquals(3, requestCount(), "the attacker server is not reachable: " + requests);
    }

    // ==================== reds 1, 2, 4, 5, 7: refused on both implementations ====================


    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void red1_anExternalFileEntityIsRefused(String aName, Supplier<XMLInputFactory> aFactory)
    {
        DefineXmlParser parser = new DefineXmlParser(checked(aName, aFactory));
        assertRefused(aName, () -> parser.parse(fileEntity()));
    }


    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void red2_externalParameterEntitiesAreRefused(String aName, Supplier<XMLInputFactory> aFactory)
    {
        DefineXmlParser parser = new DefineXmlParser(checked(aName, aFactory));
        assertRefused(aName + " file PE", () -> parser.parse(fileParameterEntity()));
        assertRefused(aName + " http PE", () -> parser.parse(httpParameterEntity()));
    }


    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void red4_externalDtdsAndHttpEntitiesAreRefusedWithoutARequest(String aName,
            Supplier<XMLInputFactory> aFactory)
    {
        DefineXmlParser parser = new DefineXmlParser(checked(aName, aFactory));
        assertRefused(aName + " ext DTD, referenced", () -> parser.parse(externalDtdReferenced()));
        assertRefused(aName + " ext DTD, unreferenced",
                () -> parser.parse(externalDtdUnreferenced()));
        assertRefused(aName + " http entity", () -> parser.parse(httpEntity()));
    }


    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void red5_anInnocentDoctypeIsRefusedWithTheDoctypeMessage(String aName,
            Supplier<XMLInputFactory> aFactory)
    {
        DefineXmlParser parser = new DefineXmlParser(checked(aName, aFactory));
        IOException failure = assertRefused(aName, () -> parser.parse(innocentDoctype()));
        assertTrue(chainContains(failure, NamespaceAgnosticAttrFactory.DOCTYPE_REFUSED),
                aName + ": " + failure);
        assertTrue(NamespaceAgnosticAttrFactory.DOCTYPE_REFUSED
                .startsWith(DefineXmlParser.REFUSED_PREFIX));
    }


    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void red7_utf16AndADoctypeAfterACommentAndPiAreRefused(String aName,
            Supplier<XMLInputFactory> aFactory)
    {
        DefineXmlParser parser = new DefineXmlParser(checked(aName, aFactory));
        byte[] utf16 = ("<?xml version=\"1.0\" encoding=\"UTF-16\"?>" + fileEntity())
                .getBytes(StandardCharsets.UTF_16);
        assertRefused(aName + " UTF-16", () -> parser.parse(new ByteArrayInputStream(utf16)));
        assertRefused(aName + " comment + PI", () -> parser.parse(afterCommentAndPi()));
        byte[] utf16Innocent = ("<?xml version=\"1.0\" encoding=\"UTF-16\"?>" + innocentDoctype())
                .getBytes(StandardCharsets.UTF_16);
        IOException failure = assertRefused(aName + " UTF-16 innocent",
                () -> parser.parse(new ByteArrayInputStream(utf16Innocent)));
        assertTrue(chainContains(failure, NamespaceAgnosticAttrFactory.DOCTYPE_REFUSED),
                aName + ": " + failure);
    }

    // ==================== red 3: billion laughs (a control, refused before the fix too) ========


    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void red3_billionLaughsIsRefusedWithinABound(String aName, Supplier<XMLInputFactory> aFactory)
    {
        StringBuilder dtd = new StringBuilder("<!DOCTYPE ODM [<!ENTITY l0 \"lol\">");
        for (int level = 1; level <= 10; level++)
        {
            dtd.append("<!ENTITY l").append(level).append(" \"");
            for (int i = 0; i < 10; i++)
            {
                dtd.append("&l").append(level - 1).append(';');
            }
            dtd.append("\">");
        }
        String xml = dtd.append("]>").append(body("&l10;")).toString();
        DefineXmlParser parser = new DefineXmlParser(checked(aName, aFactory));
        assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> assertRefused(aName, () -> parser.parse(xml)));
    }

    // ==================== red 6: every entry point ====================


    @Test
    void red6_everyEntryPointRefusesTheFileEntity() throws IOException
    {
        Path define = tempDir.resolve("define.xml");
        Files.writeString(define, fileEntity(), StandardCharsets.UTF_8);
        DefineXmlParser parser = new DefineXmlParser();
        assertRefused("parse(File)", () -> parser.parse(define.toFile()));
        assertRefused("parse(URI)", () -> parser.parse(define.toUri()));
        assertRefused("parse(InputStream)", () ->
        {
            try (InputStream in = Files.newInputStream(define))
            {
                return parser.parse(in);
            }
        });
        assertRefused("parse(String)", () -> parser.parse(fileEntity()));
        assertRefused("new DefineSupport(URI)", () -> new DefineSupport(define.toUri()));
    }

    // ==================== red 8: the control — ordinary defines are unchanged ================


    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void red8_predefinedEntitiesAndCharacterReferencesStillResolve(String aName,
            Supplier<XMLInputFactory> aFactory)
        throws IOException
    {
        DefineXmlParser parser = new DefineXmlParser(checked(aName, aFactory));
        ODM odm = parser.parse(body("a &amp; b &lt; c &gt; d &quot;&apos; &#x00E9;&#233;"));
        assertEquals("a & b < c > d \"' éé",
                odm.getStudies().get(0).getGlobalVariables().getStudyName());
    }


    @Test
    void red8_everyDefineFixtureParsesToItsPreFixModelDigest()
        throws IOException, URISyntaxException, NoSuchAlgorithmException
    {
        URL root = DefineXmlParserHardeningTest.class.getResource("/convert");
        assertNotNull(root, "fixture folder /convert not on the test classpath");
        List<Path> fixtures = new ArrayList<>();
        try (Stream<Path> files = Files.list(Path.of(root.toURI())))
        {
            files.filter(p -> p.getFileName().toString().endsWith(".xml")).forEach(fixtures::add);
        }
        Map<String, String> measured = new TreeMap<>();
        ObjectMapper json = canonicalJson();
        for (Path fixture : fixtures)
        {
            byte[] model = json.writeValueAsBytes(new DefineXmlParser().parse(fixture.toFile()));
            measured.put(fixture.getFileName().toString(),
                    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(model)));
        }
        // The population is pinned by name: a glob that matches nothing, or a new fixture, is red.
        assertEquals(new TreeMap<>(FIXTURE_DIGESTS), measured);
    }


    /**
     * The serialization the model digests are taken over: every property and map key in name order.
     * Without the sort, Jackson places a property that has no backing field (here
     * {@link ItemGroupDef#getEffectiveClassName()} and {@link ItemGroupDef#getSubClassNames()}) in
     * the order of {@link Class#getDeclaredMethods()}, which the JVM leaves unspecified (HotSpot
     * orders by the address of the method name's symbol, so by what the JVM loaded before): the
     * same model then had two digests, and this test failed in the full build and passed alone.
     */
    private static ObjectMapper canonicalJson()
    {
        return JsonMapper.builder().enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS).build();
    }

    // ==================== red 9: white box (post-fix only; plants (b) and (c)) ===============


    @ParameterizedTest(name = "{0}")
    @MethodSource("implementations")
    void red9_theFactoryIsHardened(String aName, Supplier<XMLInputFactory> aFactory)
    {
        XMLInputFactory factory = checked(aName, aFactory);
        new DefineXmlParser(factory);
        // Exactly Boolean false, not merely "not true": a missing property is not a hardening.
        assertEquals("false", String.valueOf(factory.getProperty(XMLInputFactory.SUPPORT_DTD)),
                aName);
        assertEquals("false",
                String.valueOf(
                        factory.getProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES)),
                aName);
        assertNotNull(factory.getXMLResolver(), aName + ": no resolver installed");
        XMLStreamException refused = assertThrows(XMLStreamException.class, () -> factory
                .getXMLResolver().resolveEntity(null, secretFile.toString(), null, null));
        assertEquals(DefineXmlParser.RESOLUTION_REFUSED, refused.getMessage());
        assertFalse(refused.getMessage().contains(secretFile.toString()));
    }


    @Test
    void red9_theDefaultConstructorStillParsesAPlainDefine() throws IOException
    {
        ODM odm = new DefineXmlParser().parse(body("plain"));
        assertEquals("plain", odm.getStudies().get(0).getGlobalVariables().getStudyName());
        assertEquals(0, requestCount(), "a plain define called the server: " + requests);
    }
}
