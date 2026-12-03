package net.cumba.datatable.provider.xlsx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import net.cumba.datatable.IDataTable;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PLAN-bugfix-define-xml-xxe red 12a — a PIN of library-hardened behaviour, not a fix: the
 * product's streaming {@code .xlsx} read ({@link ExcelTableProvider}, excel-streaming-reader over
 * POI's {@code XMLHelper}) never resolves an external entity of a workbook part. Two fixtures each
 * poison ONE part with a DOCTYPE declaring a {@code file:} entity (a local file holding a marker)
 * and an {@code http:} entity (an attacker server counting requests) and a reference to both:
 * poisoning both parts at once would hide the sheet path behind the shared strings.
 * <p>
 * Each test proves three things in one method: the SENSITIVITY ARM (the exact part bytes, taken
 * from the same fixture file and read by a deliberately unhardened StAX reader, do expand the
 * marker and do call the server), the PIN (the library read fails, calls nothing, leaks nothing),
 * and the READ-PROOF (the refusal of the parser that read that part is in the cause chain, so POI
 * read the part and refused it): the shared strings are read by POI's SAX parser, which refuses the
 * DOCTYPE; the sheet by POI's StAX factory ({@code supportDTD=false}), which skips the DTD and
 * fails on the undeclared entity. That factory is Woodstox wherever it is on the classpath (the
 * product's is: {@code jackson-dataformat-xml} brings it), the JDK's StAX otherwise, so the sheet's
 * read-proof accepts the undeclared-entity message of either.
 * </p>
 */
class XlsxXxeLibraryPinTest
{

    /**
     * The language-neutral part of the parser's refusal: Xerces names the feature URI in its
     * message in every locale ("DOCTYPE is disallowed when the feature ..." in English, "DOCTYPE
     * ist nicht zulässig, wenn das Feature ..." in German - the macOS runner, 2026-12-02).
     */
    private static final String DOCTYPE_REFUSED = "http://apache.org/xml/features/disallow-doctype-decl";

    private static final String SHARED_STRINGS = "xl/sharedStrings.xml";

    private static final String SHEET = "xl/worksheets/sheet1.xml";

    @TempDir
    Path dir;

    private HttpServer attacker;

    private final AtomicInteger requests = new AtomicInteger();

    private String marker;

    private Path secret;

    @BeforeEach
    void setUp() throws IOException
    {
        marker = "SECRET-" + UUID.randomUUID();
        secret = Files.writeString(dir.resolve("secret.txt"), marker, StandardCharsets.UTF_8);
        attacker = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        byte[] body = (marker + "-HTTP").getBytes(StandardCharsets.UTF_8);
        attacker.createContext("/", exchange ->
        {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody())
            {
                out.write(body);
            }
        });
        attacker.start();
    }


    @AfterEach
    void tearDown()
    {
        attacker.stop(0);
    }


    /** The DOCTYPE both fixtures carry, inserted after the part's XML declaration. */
    private String doctype(String aRoot)
    {
        return "<!DOCTYPE " + aRoot + " [<!ENTITY xxeFile SYSTEM \"" + secret.toUri()
                + "\"><!ENTITY xxeHttp SYSTEM \"http://" + attacker.getAddress().getHostString()
                + ":" + attacker.getAddress().getPort() + "/h.txt\">]>";
    }


    /**
     * A one-sheet workbook ({@code USUBJID} / {@code S-1}, both shared strings) whose part
     * {@code aPart} carries the DOCTYPE and a reference to both entities.
     */
    private Path fixture(String aPart) throws IOException
    {
        Path base = dir.resolve("base.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(base))
        {
            Sheet sheet = wb.createSheet("DM");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("USUBJID");
            Row row = sheet.createRow(1);
            row.createCell(0).setCellValue("S-1");
            wb.write(out);
        }
        Path poisoned = dir.resolve(aPart.replace('/', '_') + ".xlsx");
        boolean done = false;
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(base));
                ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(poisoned)))
        {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry())
            {
                byte[] bytes = in.readAllBytes();
                if (e.getName().equals(aPart))
                {
                    bytes = poison(aPart, new String(bytes, StandardCharsets.UTF_8))
                            .getBytes(StandardCharsets.UTF_8);
                    done = true;
                }
                out.putNextEntry(new ZipEntry(e.getName()));
                out.write(bytes);
                out.closeEntry();
            }
        }
        assertTrue(done, "the fixture has no part " + aPart);
        return poisoned;
    }


    private String poison(String aPart, String aXml)
    {
        int prolog = aXml.startsWith("<?xml") ? aXml.indexOf("?>") + 2 : 0;
        String root = SHARED_STRINGS.equals(aPart) ? "sst" : "worksheet";
        String body = aXml.substring(prolog);
        String referenced;
        if (SHARED_STRINGS.equals(aPart))
        {
            referenced = body.replace("<t>S-1</t>", "<t>&xxeFile;&xxeHttp;</t>");
        }
        else
        {
            // the S-1 cell becomes an inline string carrying the references
            referenced = body.replaceFirst("<c r=\"A2\"([^>]*) t=\"s\"([^>]*)><v>1</v></c>",
                    "<c r=\"A2\"$1 t=\"inlineStr\"$2><is><t>&xxeFile;&xxeHttp;</t></is></c>");
        }
        assertFalse(referenced.equals(body), "no reference planted in " + aPart + ": " + body);
        return aXml.substring(0, prolog) + doctype(root) + referenced;
    }


    /** The exact bytes of {@code aPart} in the fixture file. */
    private static byte[] part(Path aFixture, String aPart) throws IOException
    {
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(aFixture)))
        {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry())
            {
                if (e.getName().equals(aPart))
                {
                    return in.readAllBytes();
                }
            }
        }
        throw new AssertionError("no part " + aPart);
    }


    /** The sensitivity arm: an unhardened JDK StAX reader over the part's own bytes. */
    private void assertTheFixtureIsLive(Path aFixture, String aPart)
        throws IOException, XMLStreamException
    {
        int before = requests.get();
        StringBuilder text = new StringBuilder();
        try (InputStream in = new ByteArrayInputStream(part(aFixture, aPart)))
        {
            XMLStreamReader reader = XMLInputFactory.newDefaultFactory().createXMLStreamReader(in);
            while (reader.hasNext())
            {
                if (reader.next() == XMLStreamReader.CHARACTERS)
                {
                    text.append(reader.getText());
                }
            }
        }
        assertTrue(text.toString().contains(marker), "the file entity of " + aPart + " is inert");
        assertTrue(requests.get() > before, "the http entity of " + aPart + " is inert");
        requests.set(0);
    }


    /**
     * The pin and the read-proof: the library read fails with one of {@code aRefusals} in its
     * chain.
     */
    private void assertRefusedByTheLibrary(Path aFixture, String... aRefusals)
    {
        Throwable failure = null;
        try
        {
            IDataTable table = new ExcelTableProvider().provide(aFixture.toUri(),
                    ExcelProviderSupplier.FI_XLSX);
            for (int r = 0; r < table.getRowCount(); r++)
            {
                for (int c = 0; c < table.getColumnCount(); c++)
                {
                    assertFalse(String.valueOf(table.getValue(r, c)).contains(marker),
                            "the marker reached a value");
                }
            }
        }
        catch (IOException | RuntimeException e)
        {
            failure = e;
        }
        assertEquals(0, requests.get(), "the library read called the attacker server");
        assertNotNull(failure, "the library read did not fail");
        boolean refused = false;
        for (Throwable t = failure; t != null; t = t.getCause())
        {
            assertFalse(String.valueOf(t).contains(marker), "leaked: " + t);
            String message = String.valueOf(t.getMessage());
            for (String refusal : aRefusals)
            {
                refused |= message.contains(refusal);
            }
        }
        if (!refused)
        {
            fail("none of " + List.of(aRefusals) + " in the cause chain of " + failure, failure);
        }
    }


    @Test
    void red12a_aDoctypeInTheSharedStringsIsRefusedBySax() throws Exception
    {
        Path fixture = fixture(SHARED_STRINGS);
        assertTheFixtureIsLive(fixture, SHARED_STRINGS);
        assertRefusedByTheLibrary(fixture, DOCTYPE_REFUSED);
    }


    @Test
    void red12a_aDoctypeInTheSheetIsSkippedAndItsEntityUndeclared() throws Exception
    {
        Path fixture = fixture(SHEET);
        assertTheFixtureIsLive(fixture, SHEET);
        // the undeclared entity's quoted name: Woodstox ("Undeclared general entity
        // \"xxeFile\"") and the JDK's StAX in every locale ("The entity \"xxeFile\" was
        // referenced, but not declared", German "Entity \"xxeFile\" wurde referenziert, aber nicht
        // deklariert" - the macOS runner) name it; their wording differs
        assertRefusedByTheLibrary(fixture, "\"xxeFile\"");
    }
}
