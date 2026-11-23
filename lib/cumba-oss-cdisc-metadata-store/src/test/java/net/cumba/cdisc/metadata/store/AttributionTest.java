package net.cumba.cdisc.metadata.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Guards this module's third-party attribution (PLAN-feature-store-iso3166-countries ISO-D16,
 * ISO-T6; owner ruling Q1 2026-11-22: the notice in the store jar, a CLDR row in the About dialog):
 * the shipped ISO 3166-1 alpha-3 list is data compiled from Unicode CLDR release 49 under the
 * Unicode License v3, whose notice must appear "with all copies of the Data Files".
 *
 * <p>
 * Read ON DISK (the module directory from {@code projectBasedir}), never from the class path alone:
 * a class-path read resolves {@code target/}, which a build copies into but never prunes, so a
 * deleted source file would keep "passing" (the {@code cumba-formats} AttributionTest's measured
 * trap). A missing input FAILS; it never skips.
 * </p>
 */
class AttributionTest
{

    private static final String LICENCE = "LICENSE-Unicode-3.0-cldr.txt";

    /** The one tuple; byte-identical to check_release_licenses.py's B2 row. */
    private static final List<String> TUPLE = List.of("unicode-org", "cldr", "49",
            "Unicode License v3", "https://www.unicode.org/license.txt");

    private static Path moduleDir()
    {
        String base = System.getProperty("projectBasedir");
        Path dir = Path.of(base == null ? "." : base).toAbsolutePath().normalize();
        assertTrue(Files.isDirectory(dir.resolve("src/main/java")), "No src/main/java under " + dir
                + " -- this guard cannot run, and that is a FAILURE, not a reason to skip.");
        return dir;
    }


    @Test
    void licensesXmlDeclaresExactlyTheCldrUpstream() throws Exception
    {
        Path xml = moduleDir().resolve("src/main/resources/licenses.xml");
        assertTrue(Files.isRegularFile(xml), xml + " is missing: it is the only channel that puts"
                + " the CLDR attribution into the application's About dialog");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Document doc = factory.newDocumentBuilder().parse(xml.toFile());
        NodeList deps = doc.getElementsByTagName("dependency");
        assertEquals(1, deps.getLength(), "one upstream: Unicode CLDR");
        Element d = (Element) deps.item(0);
        Element licence = (Element) d.getElementsByTagName("license").item(0);
        assertNotNull(licence, "the entry carries no <license> element");
        List<String> actual = new ArrayList<>(List.of(text(d, "groupId"), text(d, "artifactId"),
                text(d, "version"), text(licence, "name"), text(licence, "url")));
        assertNotEquals("net.cumba", actual.get(0),
                "AboutPanel drops every net.cumba entry: the row would be invisible");
        assertEquals(TUPLE, actual);
    }


    @Test
    void theNoticeShipsAtTheModuleRootAndInsideTheJarVerbatim() throws IOException
    {
        Path dir = moduleDir();
        Path root = dir.resolve(LICENCE);
        Path inJar = dir.resolve("src/main/resources/metadata/store").resolve(LICENCE);
        Path upstream = dir.resolve("src/test/resources/cldr-49/LICENSE");
        for (Path f : List.of(root, inJar, upstream))
        {
            assertTrue(Files.isRegularFile(f) && Files.size(f) > 0, "missing or empty: " + f);
        }
        assertEquals(-1, Files.mismatch(root, inJar),
                "the notice in the jar must be the module's notice");
        assertEquals(-1, Files.mismatch(root, upstream),
                "the notice must be CLDR release-49's LICENSE, verbatim");
        String text = Files.readString(root, StandardCharsets.UTF_8);
        assertTrue(text.contains("UNICODE LICENSE V3"), "not the Unicode License v3");
        assertTrue(text.contains("SPDX-License-Identifier: Unicode-3.0"), "no SPDX id");
        assertTrue(
                text.replaceAll("\\s+", " ")
                        .contains("this copyright and permission notice"
                                + " appear with all copies of the Data Files"),
                "the notice condition is gone");
        try (InputStream in = AttributionTest.class
                .getResourceAsStream("/metadata/store/" + LICENCE))
        {
            assertNotNull(in, "the notice does not travel on the class path (in the jar)");
            assertEquals(text, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }


    private static String text(Element aParent, String aTag)
    {
        NodeList n = aParent.getElementsByTagName(aTag);
        return n.getLength() == 0 ? "" : n.item(0).getTextContent();
    }
}
