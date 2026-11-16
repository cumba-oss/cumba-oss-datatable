package net.cumba.datatable.dictionary.convert;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.cumba.datatable.dictionary.house.HouseFormatValidator;
import net.cumba.datatable.dictionary.house.ValueMapDictionary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The HGNC converter (G-355, ENG-D29) over a CC0 excerpt of the real complete set
 * ({@code src/test/resources/hgnc/}, source and download date in its README): approved symbols
 * only, the HGNC ID the code, aliases and previous symbols never values, the version the newest
 * {@code date_modified}.
 */
class HgncConverterTest
{

    /**
     * The newest {@code date_modified} of the excerpt (FRRS1), also the real file's on 2026-11-03.
     */
    private static final String EXCERPT_VERSION = "2026-10-23";

    /** The excerpt's approved rows. */
    private static final int EXCERPT_APPROVED = 18;

    private static final String HEADER = "hgnc_id\tsymbol\tname\tstatus\talias_symbol\tprev_symbol"
            + "\tdate_modified\n";

    private final HgncConverter converter = new HgncConverter();

    @TempDir
    private Path raw;

    private static Path excerptDir() throws URISyntaxException
    {
        URL url = HgncConverterTest.class.getResource("/hgnc/hgnc_complete_set.txt");
        assertNotNull(url, "the CC0 excerpt is on the test class path");
        Path dir = Path.of(url.toURI()).getParent();
        assertNotNull(dir);
        return dir;
    }


    private static JsonNode level(ObjectNode aDoc, String aLevel)
    {
        return aDoc.path("levels").path(aLevel);
    }


    private void write(String aBody) throws IOException
    {
        Files.writeString(raw.resolve("hgnc_complete_set.txt"), aBody, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------
    // The excerpt of the real file
    // ------------------------------------------------------------------


    @Test
    void publishesTheApprovedSymbolsTheirIdsAndThePairs() throws Exception
    {
        ObjectNode doc = converter.convert(excerptDir());

        assertEquals(EXCERPT_APPROVED, level(doc, "HGNC").size(), level(doc, "HGNC").toString());
        assertEquals(EXCERPT_APPROVED, level(doc, "HGNCID").size());
        assertEquals(EXCERPT_APPROVED, doc.path("pairs").path("hgnc").size());
        assertEquals("ERBB2", level(doc, "HGNC").path("ERBB2").asText());
        assertEquals("HGNC:3430",
                level(doc, "HGNCID").path(ValueMapDictionary.fold("HGNC:3430")).asText());
        assertEquals("ERBB2", doc.path("pairs").path("hgnc").path("HGNC:3430").asText(),
                "the HGNC ID is the code, the approved symbol its decode");
        assertEquals("ABCB4P1", level(doc, "HGNC").path("ABCB4P1").asText(),
                "an undated approved row is still a symbol");
    }


    /**
     * ⛔ ENG-D29: an alias or a previous symbol is what a gene-symbol rule must report (the held
     * COREJ-SDTM-2667 scenario pins {@code HER-2/NEU} against {@code ERBB2}), so neither column is
     * ever read as a value.
     */
    @Test
    void aliasesAndPreviousSymbolsAreNotValues() throws Exception
    {
        ObjectNode doc = converter.convert(excerptDir());

        for (String notASymbol : List.of("HER2", "HER-2", "NEU", "NGL", "PD-L1", "PDL1", "PDCD1LG1",
                "PIG13", "HER-2/NEU"))
        {
            assertFalse(level(doc, "HGNC").has(ValueMapDictionary.fold(notASymbol)),
                    notASymbol + " is an alias or a previous symbol, not an approved symbol");
            assertFalse(level(doc, "HGNCID").has(ValueMapDictionary.fold(notASymbol)));
        }
    }


    @Test
    void aWithdrawnEntryPublishesNothing() throws Exception
    {
        ObjectNode doc = converter.convert(excerptDir());

        for (String withdrawn : List.of("A12M1", "A1S9T"))
        {
            assertFalse(level(doc, "HGNC").has(ValueMapDictionary.fold(withdrawn)), withdrawn);
        }
        for (String id : List.of("HGNC:1", "HGNC:6"))
        {
            assertFalse(level(doc, "HGNCID").has(ValueMapDictionary.fold(id)), id);
            assertFalse(doc.path("pairs").path("hgnc").has(id), id);
        }
    }


    @Test
    void aMixedCaseSymbolIsKeptVerbatim() throws Exception
    {
        ObjectNode doc = converter.convert(excerptDir());

        assertEquals("C1orf21",
                level(doc, "HGNC").path(ValueMapDictionary.fold("C1orf21")).asText(),
                "HGNC's own spelling; the key is the case-fold");
    }


    /** A level-less lookup reads the first level, so the symbols come first. */
    @Test
    void theSymbolLevelIsWrittenFirst() throws Exception
    {
        Iterator<String> names = converter.convert(excerptDir()).path("levels").fieldNames();
        List<String> order = new ArrayList<>();
        names.forEachRemaining(order::add);

        assertEquals(List.of("HGNC", "HGNCID"), order);
    }


    @Test
    void theVersionIsTheNewestDateModified() throws Exception
    {
        assertEquals(EXCERPT_VERSION, converter.versionOf(excerptDir()));
        assertTrue(DictionaryInstaller.isValidVersionToken(EXCERPT_VERSION));
    }


    @Test
    void theConvertedDocumentPassesHouseFormatValidation() throws Exception
    {
        ObjectNode doc = converter.convert(excerptDir());
        doc.put("type", "hgnc"); // the installer stamps this; the converter must not

        assertEquals(List.of(), HouseFormatValidator.validate("hgnc", doc));
        List<String> floor = HouseFormatValidator.cardinalityViolations("hgnc", doc);
        assertEquals(1, floor.size(), floor.toString());
        assertTrue(floor.get(0).contains("levels.HGNC: " + EXCERPT_APPROVED + " entries"),
                "an excerpt is no whole release: " + floor);
    }


    /** The whole pipeline: a local copy of the excerpt installs with its CC0 notice beside it. */
    @Test
    void theExcerptInstallsFromALocalDirectoryWithItsCc0Notice(@TempDir Path aTemp) throws Exception
    {
        Path store = aTemp.resolve("store");
        DictionaryInstaller installer = new DictionaryInstaller(store);

        String version = installer.install(new LocalDictionarySource(excerptDir()), converter,
                DictionaryLicences.noticeFor("hgnc"), DictionaryLicences.extraFilesFor("hgnc"),
                false);

        assertEquals(EXCERPT_VERSION, version,
                installer.getReport().getSkipped() + " " + installer.getReport().getWarnings());
        Path dir = store.resolve("hgnc").resolve(EXCERPT_VERSION);
        assertTrue(Files.isDirectory(dir), dir.toString());
        String notice = Files.readString(dir.resolve("LICENSES").resolve("HGNC.txt"),
                StandardCharsets.UTF_8);
        assertTrue(notice.replaceAll("\\s+", " ")
                .contains("Creative Commons Public Domain (CC0) License"), notice);
    }

    // ------------------------------------------------------------------
    // The version rule on synthetic files
    // ------------------------------------------------------------------


    @Test
    void theNewestDateWinsWhereverItSits_andUndatedRowsDoNotCount() throws IOException
    {
        write(HEADER + "HGNC:1\tAAA\tn\tApproved\t\t\t2024-05-01\n"
                + "HGNC:2\tBBB\tn\tApproved\t\t\t2025-12-31\n" + "HGNC:3\tCCC\tn\tApproved\t\t\t\n"
                + "HGNC:4\tDDD\tn\tApproved\t\t\t2023-01-20\n");

        assertEquals("2025-12-31", converter.versionOf(raw));
    }


    @Test
    void aFileWithoutDateModifiedHasNoVersion() throws IOException
    {
        write("hgnc_id\tsymbol\tstatus\nHGNC:1\tAAA\tApproved\n");

        assertEquals("", converter.versionOf(raw));
    }


    @Test
    void aMalformedDateModifiedAbortsNamingTheLine() throws IOException
    {
        write(HEADER + "HGNC:1\tAAA\tn\tApproved\t\t\t2024-05-01\n"
                + "HGNC:2\tBBB\tn\tApproved\t\t\t31 Dec 2025\n");

        IOException e = assertThrows(IOException.class, () -> converter.versionOf(raw));
        assertTrue(e.getMessage().contains("line 3"), e.getMessage());
    }

    // ------------------------------------------------------------------
    // Refusals
    // ------------------------------------------------------------------


    @Test
    void aMissingFileIsRefused() throws IOException
    {
        assertThrows(NoSuchFileException.class, () -> converter.convert(raw));
        assertEquals("", converter.versionOf(raw));
    }


    @Test
    void twoCompleteSetsInOneDirectoryAreRefused() throws IOException
    {
        write(HEADER + "HGNC:1\tAAA\tn\tApproved\t\t\t2024-05-01\n");
        Files.writeString(raw.resolve("hgnc_complete_set_2025-01-01.txt"),
                HEADER + "HGNC:1\tAAA\tn\tApproved\t\t\t2024-04-01\n", StandardCharsets.UTF_8);

        assertThrows(IOException.class, () -> converter.convert(raw));
        assertThrows(IOException.class, () -> converter.versionOf(raw));
    }


    @Test
    void anEmptyFileIsRefused() throws IOException
    {
        write("");

        IOException e = assertThrows(IOException.class, () -> converter.convert(raw));
        assertTrue(e.getMessage().contains("empty"), e.getMessage());
    }


    /** No positional fallback: a misread column would publish names or aliases as symbols. */
    @Test
    void aHeaderWithoutTheSymbolColumnIsRefused() throws IOException
    {
        write("hgnc_id\tname\tstatus\talias_symbol\nHGNC:1\tgene\tApproved\tAAA\n");

        IOException e = assertThrows(IOException.class, () -> converter.convert(raw));
        assertTrue(e.getMessage().contains("'symbol'"), e.getMessage());
    }


    @Test
    void aShortRecordAbortsNamingTheLine() throws IOException
    {
        write(HEADER + "HGNC:1\tAAA\tn\tApproved\t\t\t2024-05-01\n" + "HGNC:2\tBBB\n");

        IOException e = assertThrows(IOException.class, () -> converter.convert(raw));
        assertTrue(e.getMessage().contains("line 3"), e.getMessage());
    }


    @Test
    void anIdThatIsNoHgncIdAbortsNamingTheLine() throws IOException
    {
        write(HEADER + "3430\tERBB2\tn\tApproved\t\t\t2024-05-01\n");

        IOException e = assertThrows(IOException.class, () -> converter.convert(raw));
        assertTrue(e.getMessage().contains("line 2") && e.getMessage().contains("HGNC ID"),
                e.getMessage());
    }


    /**
     * Two approved symbols whose case-folds collide cannot both be published: the first stands, the
     * second is dropped and tallied, never rewritten (the UNII rule); its ID is still a code.
     */
    @Test
    void aLaterCaseCollidingSymbolIsDroppedAndTallied() throws IOException
    {
        write(HEADER + "HGNC:1\tABC1\tn\tApproved\t\t\t2024-05-01\n"
                + "HGNC:2\tabc1\tn\tApproved\t\t\t2024-05-01\n");
        RawDictionaryFiles.resetDroppedTermCount();

        ObjectNode doc = converter.convert(raw);

        assertEquals("ABC1", level(doc, "HGNC").path(ValueMapDictionary.fold("ABC1")).asText());
        assertFalse(doc.path("pairs").path("hgnc").has("HGNC:2"));
        assertTrue(level(doc, "HGNCID").has(ValueMapDictionary.fold("HGNC:2")));
        assertEquals(1, RawDictionaryFiles.droppedTermCount());
    }

    // ------------------------------------------------------------------
    // The column edges: a record of exactly the needed width, the column a malformed cell is
    // named by, a date_modified in the first column or past a short record
    // ------------------------------------------------------------------


    @Test
    void aRecordOfExactlyTheNeededCellsIsRead() throws IOException
    {
        write("hgnc_id\tsymbol\tstatus\nHGNC:5\tA1BG\tApproved\n");
        ObjectNode doc = converter.convert(raw);
        assertEquals("A1BG", doc.path("pairs").path("hgnc").path("HGNC:5").asText());
    }


    @Test
    void aMalformedIdNamesItsOneBasedColumn() throws IOException
    {
        write("symbol\thgnc_id\tstatus\nA1BG\tX:5\tApproved\n");
        IOException e = assertThrows(IOException.class, () -> converter.convert(raw));
        assertTrue(e.getMessage().contains("(column 2) is not an HGNC ID"), e.getMessage());
    }


    @Test
    void theVersionIsReadFromAFirstDateColumn() throws IOException
    {
        write("date_modified\thgnc_id\n2026-01-02\tHGNC:1\n2026-03-04\tHGNC:2\n2026-02-03\tHGNC:3\n");
        assertEquals("2026-03-04", converter.versionOf(raw));
    }


    @Test
    void aRecordShortOfTheDateColumnIsUndated() throws IOException
    {
        write("hgnc_id\tsymbol\tdate_modified\nHGNC:1\tA\t2026-01-02\nHGNC:2\tB\n");
        assertEquals("2026-01-02", converter.versionOf(raw));
    }


    @Test
    void aMalformedDateNamesItsOneBasedColumn() throws IOException
    {
        write("hgnc_id\tsymbol\tdate_modified\nHGNC:1\tA\t02.01.2026\n");
        IOException e = assertThrows(IOException.class, () -> converter.versionOf(raw));
        assertTrue(e.getMessage().contains("(column 3) is not a yyyy-MM-dd"), e.getMessage());
    }
}
