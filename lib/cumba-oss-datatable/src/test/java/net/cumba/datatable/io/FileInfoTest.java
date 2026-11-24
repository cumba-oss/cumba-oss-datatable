package net.cumba.datatable.io;

// OSS-IDENTITY datatable-fileinfo: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class FileInfoTest
{

    @Test
    void testCreateFor()
    {
        FileInfo info = FileInfo.createFor("csv", "CSV Files");

        assertEquals("csv", info.getFileExtension());
        assertEquals("(?i).*\\.csv", info.getFileNamePattern());
        assertEquals("CSV Files (*.csv)", info.getDescription());
        assertNotNull(info.getUuid());
    }


    @Test
    void testCreateForWithUUID()
    {
        FileInfo info = FileInfo.createFor("json", "JSON", "abc-123");

        assertEquals("abc-123", info.getUuid());
    }


    @Test
    void testCreateForWithoutUUID()
    {
        // expect a UUID to be created
        FileInfo info = FileInfo.createFor("csv", "CSV");

        assertNotNull(info.getUuid());
    }


    @Test
    void testFileExtension()
    {
        FileInfo info = FileInfo.createFor("csv", "CSV Files");

        assertEquals("csv", info.getFileExtension());
    }


    @Test
    void testFileNamePattern()
    {
        FileInfo info = FileInfo.createFor("csv", "CSV");

        assertEquals("(?i).*\\.csv", info.getFileNamePattern());
    }


    @Test
    void testFileNamePatternMatches()
    {
        FileInfo info = FileInfo.createFor("csv", "CSV");
        Pattern pattern = Pattern.compile(info.getFileNamePattern());

        assertTrue(pattern.matcher("file.csv").matches());
        assertTrue(pattern.matcher("FILE.CSV").matches());
    }


    @Test
    void testFileNamePatternNoMatch()
    {
        FileInfo info = FileInfo.createFor("csv", "CSV");
        Pattern pattern = Pattern.compile(info.getFileNamePattern());

        assertFalse(pattern.matcher("file.txt").matches());
    }


    @Test
    void testDescription()
    {
        FileInfo info = FileInfo.createFor("csv", "CSV Files");

        assertEquals("CSV Files (*.csv)", info.getDescription());
    }


    @Test
    void testToString()
    {
        FileInfo info = FileInfo.createFor("csv", "CSV Files");

        assertEquals(info.getDescription(), info.toString());
    }


    @Test
    void testBuilder()
    {
        FileInfo info = FileInfo.builder().fileExtension("x").fileNamePattern("p").description("d")
                .uuid("u").build();

        assertEquals("x", info.getFileExtension());
        assertEquals("p", info.getFileNamePattern());
        assertEquals("d", info.getDescription());
        assertEquals("u", info.getUuid());
    }


    @Test
    void testToBuilder()
    {
        FileInfo original = FileInfo.createFor("csv", "CSV Files");
        FileInfo modified = original.toBuilder().fileExtension("tsv").build();

        assertEquals("csv", original.getFileExtension());
        assertEquals("tsv", modified.getFileExtension());
    }


    @Test
    void testEquality()
    {
        FileInfo a = FileInfo.createFor("csv", "CSV Files");
        FileInfo b = FileInfo.createFor("csv", "CSV Files");

        assertNotEquals(a, b);
        assertNotEquals(a.hashCode(), b.hashCode());
    }

    // ==================== createCombined ====================


    @Test
    void testCreateCombinedSingleFileInfo()
    {
        FileInfo csv = FileInfo.createFor("csv", "CSV Files");
        FileInfo combined = FileInfo.createCombined(java.util.List.of(csv));
        assertNotNull(combined);
        assertEquals("", combined.getFileExtension());
        assertTrue(combined.getFileNamePattern().contains("csv"));
        assertTrue(combined.getDescription().startsWith("All Supported types"));
        assertTrue(combined.getDescription().contains("csv"));
    }


    @Test
    void testCreateCombinedMultipleFileInfos()
    {
        FileInfo csv = FileInfo.createFor("csv", "CSV Files");
        FileInfo json = FileInfo.createFor("json", "JSON");
        FileInfo xml = FileInfo.createFor("xml", "XML");
        FileInfo combined = FileInfo.createCombined(java.util.List.of(csv, json, xml));
        assertNotNull(combined);
        // pattern is sorted alphabetically and contains all extensions
        String pattern = combined.getFileNamePattern();
        assertTrue(pattern.contains("csv"));
        assertTrue(pattern.contains("json"));
        assertTrue(pattern.contains("xml"));
    }


    @Test
    void testCreateCombinedWithDescriptionPrefix()
    {
        FileInfo csv = FileInfo.createFor("csv", "CSV Files");
        FileInfo combined = FileInfo.createCombined(java.util.List.of(csv), "Custom prefix");
        assertNotNull(combined);
        assertTrue(combined.getDescription().startsWith("Custom prefix"));
    }


    @Test
    void testCreateCombinedWithBlankDescriptionPrefix()
    {
        FileInfo csv = FileInfo.createFor("csv", "CSV Files");
        FileInfo combined = FileInfo.createCombined(java.util.List.of(csv), "");
        assertNotNull(combined);
        assertTrue(combined.getDescription().startsWith("All Supported types"));
    }


    @Test
    void testCreateCombinedTruncatesPastFive()
    {
        java.util.List<FileInfo> many = new java.util.ArrayList<>();
        for (int i = 0; i < 7; i++)
        {
            many.add(FileInfo.createFor("ext" + i, "Files " + i));
        }
        FileInfo combined = FileInfo.createCombined(many);
        assertNotNull(combined);
        // description contains ";..." marker because more than 5 extensions
        assertTrue(combined.getDescription().contains(";..."));
    }


    /**
     * UT-C8-7b (PLAN-databrowser-ui-test-campaign): a filter over two report formats that share the
     * xlsx extension read {@code (.*json;.*xlsx;.*xlsx)}, the browser's Open filter listed the
     * folder types' blank extensions as {@code .*}, and each combination got a random UUID. Red
     * before the fix.
     */
    @Test
    void createCombinedNamesEachExtensionOnce_dropsBlanks_hasAStableUuid()
    {
        java.util.List<FileInfo> infos = java.util.List.of(
                FileInfo.createFor("json", "Dataset-JSON", "u-json"),
                FileInfo.createFor("xlsx", "Report A", "u-a"),
                FileInfo.createFor("XLSX", "Report B", "u-b"),
                FileInfo.create("", "", "Folder", "u-folder"));
        FileInfo combined = FileInfo.createCombined(infos, "Validation Reports");

        assertEquals("(?i).*\\.(json|xlsx)", combined.getFileNamePattern());
        assertEquals("Validation Reports (*.json;*.xlsx)", combined.getDescription());
        assertTrue(combined.matchesName("report.XLSX"));
        assertTrue(combined.matchesName("dm.json"));
        assertFalse(combined.matchesName("folder."), "a blank extension adds no alternative");

        assertEquals(combined.getUuid(),
                FileInfo.createCombined(infos, "Validation Reports").getUuid(),
                "the same combination has the same UUID");
        assertNotEquals(combined.getUuid(),
                FileInfo.createCombined(infos.subList(0, 1), "Validation Reports").getUuid(),
                "another combination has another UUID");
    }

    // ==================== PLAN-bugfix-file-chooser-type-list ====================

    /** The Define-XML type as its supplier builds it ({@code DefineXmlLibrarySupplier}). */
    private static final FileInfo DEFINE = FileInfo.create("xml", "(?i)define.*\\.xml",
            "Define XML (define*.xml)", "u-define");

    /**
     * Case 1 (R3): the combined label names globs - {@code *.cdt}, never the regular expression
     * fragment {@code .*cdt}. Red before the fix: {@code (.*cdt;.*csv)}.
     */
    @Test
    void combinedLabelUsesGlobs()
    {
        FileInfo combined = FileInfo.createCombined(
                java.util.List.of(FileInfo.createFor("cdt", "Cumba Data Table", "u-cdt"),
                        FileInfo.createFor("csv", "Comma Separated Values", "u-csv")));

        assertEquals("All Supported types (*.cdt;*.csv)", combined.getDescription());
        assertFalse(combined.getDescription().contains(".*"));
    }


    /**
     * Case 2 (R4): Define-XML's own pattern joins the combination, so {@code pom.xml} is not
     * offered and {@code Define_v2.XML} is; the label spells its glob. Red before the fix: the
     * combination knew only the extension {@code xml}, so every {@code *.xml} matched.
     */
    @Test
    void combinedDoesNotWidenDefineToEveryXml()
    {
        FileInfo combined = FileInfo.createCombined(java.util.List.of(DEFINE,
                FileInfo.createFor("dblib", "Data Browser Library", "u-dblib")));

        assertEquals("(?i).*\\.(dblib)|(?:(?i)define.*\\.xml)", combined.getFileNamePattern());
        assertEquals("All Supported types (*.dblib;define*.xml)", combined.getDescription());
        assertTrue(combined.matchesName("define.xml"));
        assertTrue(combined.matchesName("Define_v2.XML"));
        assertTrue(combined.matchesName("s.dblib"));
        assertFalse(combined.matchesName("pom.xml"));
        assertFalse(combined.matchesName("mydefine.xml"));
    }


    /**
     * Only non-standard patterns: the extension group is left out and the alternatives stand alone;
     * a pattern without its own {@code (?i)} keeps its case.
     */
    @Test
    void combinedOfOnlyNonStandardPatterns()
    {
        FileInfo exact = FileInfo.create("txt", "README\\.txt", "Read me", "u-readme");
        FileInfo combined = FileInfo.createCombined(java.util.List.of(DEFINE, exact, DEFINE));

        assertEquals("(?:(?i)define.*\\.xml)|(?-i:README\\.txt)", combined.getFileNamePattern());
        assertEquals("All Supported types (define*.xml;README.txt)", combined.getDescription());
        assertTrue(combined.matchesName("README.txt"));
        assertFalse(combined.matchesName("readme.txt"), "its case is kept");
        assertTrue(combined.matchesName("DEFINE.xml"));
        assertFalse(combined.matchesName("a.txt"));
    }


    /**
     * A pattern outside the glob grammar contributes {@code *.<ext>} to the label, its pattern to
     * the combination; one that is no regular expression contributes its extension (it decides
     * alone, as in {@link FileInfo#matchesName}) so it cannot break the combined pattern.
     */
    @Test
    void combinedLabelFallsBackToTheExtension()
    {
        FileInfo odd = FileInfo.create("dat", "(?i)[a-z]+\\.dat", "Odd", "u-odd");
        FileInfo broken = FileInfo.create("bad", "(broken", "Broken", "u-broken");
        FileInfo combined = FileInfo.createCombined(java.util.List.of(odd, broken));

        assertEquals("(?i).*\\.(bad)|(?:(?i)[a-z]+\\.dat)", combined.getFileNamePattern());
        assertEquals("All Supported types (*.bad;*.dat)", combined.getDescription());
        assertTrue(combined.matchesName("x.bad"));
        assertTrue(combined.matchesName("abc.dat"));
        assertFalse(combined.matchesName("a1.dat"));
    }


    /**
     * Case 3 (guard, F4): over standard types only the pattern is byte-identical to the one before
     * the fix - the folder library's member filter and the OS-open member test are built from it.
     * Green before and after.
     */
    @Test
    void combinedPatternOfStandardTypesIsUnchanged()
    {
        FileInfo combined = FileInfo.createCombined(
                java.util.List.of(FileInfo.createFor("xpt", "SAS v5 Xport Format", "u-xpt"),
                        FileInfo.createFor("cdt", "Cumba Data Table", "u-cdt"),
                        FileInfo.createFor("CSV", "Comma Separated Values", "u-csv"),
                        FileInfo.createFor("csv", "Other CSV", "u-csv2"),
                        FileInfo.create("", "(?i)[^.]+", "Local Folder", "u-folder")));

        assertEquals("(?i).*\\.(cdt|CSV|xpt)", combined.getFileNamePattern());
        assertEquals("(?i).*\\.()",
                FileInfo.createCombined(java.util.List.of()).getFileNamePattern(),
                "no type at all: the empty group, as before");
    }


    /**
     * Case 7 (guard, R4): a glob shared by several types - also in another case - is named once.
     */
    @Test
    void combinedNamesEachGlobOnce()
    {
        FileInfo combined = FileInfo.createCombined(
                java.util.List.of(FileInfo.createFor("sas7bdat", "Sas7bDat Files", "u-1"),
                        FileInfo.createFor("sas7bdat", "SAS DataSet v7", "u-2"),
                        FileInfo.createFor("SAS7BDAT", "Upper", "u-3"), DEFINE,
                        FileInfo.create("xml", "(?i)DEFINE.*\\.XML", "Define upper", "u-4")));

        assertEquals("All Supported types (*.sas7bdat;define*.xml)", combined.getDescription());
    }


    /**
     * RV-P08 LOW-1: a pattern that compiles alone but not as the wrapped alternative - an
     * unterminated {@code \Q} quotes the closing parenthesis, comments mode swallows it - joins the
     * extension group, so the combined pattern still compiles. Red before: "Unclosed group".
     */
    @Test
    void aPatternBrokenOnlyWhenWrappedJoinsTheExtensionGroup()
    {
        FileInfo csv = FileInfo.createFor("csv", "Comma Separated Values", "u-csv");
        FileInfo quoted = FileInfo.create("xml", "(?i)\\Qdefine.xml", "Quoted", "u-quoted");
        FileInfo comments = FileInfo.create("dat", "(?x)define\\.dat # c", "Comments", "u-x");

        FileInfo combined = FileInfo.createCombined(java.util.List.of(csv, quoted, comments));

        assertEquals("(?i).*\\.(csv|dat|xml)", combined.getFileNamePattern());
        assertEquals("All Supported types (*.csv;*.dat;*.xml)", combined.getDescription());
        Pattern p = Pattern.compile(combined.getFileNamePattern());
        assertTrue(p.matcher("A.CSV").matches());
        assertTrue(p.matcher("pom.xml").matches(), "its extension alone decides");
        assertFalse(p.matcher("readme.txt").matches());
    }


    /**
     * RV-UNCb LOW: two patterns that declare the same named group compile one by one, wrapped, but
     * not together, so every non-standard type joins the extension group and the combination
     * compiles; one of them alone keeps its alternative. Red before: "Named capturing group <n> is
     * already defined" where the combination is compiled (the folder library's constructor, the
     * file chooser's combined filter).
     */
    @Test
    void alternativesThatCompileOnlyApartJoinTheExtensionGroup()
    {
        FileInfo csv = FileInfo.createFor("csv", "Comma Separated Values", "u-csv");
        FileInfo first = FileInfo.create("p", "(?<n>a).*\\.p", "First", "u-first");
        FileInfo second = FileInfo.create("q", "(?<n>b).*\\.q", "Second", "u-second");

        FileInfo combined = FileInfo.createCombined(java.util.List.of(csv, first, second));

        assertEquals("(?i).*\\.(csv|p|q)", combined.getFileNamePattern());
        assertEquals("All Supported types (*.csv;*.p;*.q)", combined.getDescription());
        Pattern p = Pattern.compile(combined.getFileNamePattern());
        assertTrue(p.matcher("a1.p").matches());
        assertTrue(p.matcher("x.Q").matches(), "its extension alone decides");
        assertFalse(p.matcher("readme.txt").matches());

        assertEquals("(?i).*\\.(csv)|(?-i:(?<n>a).*\\.p)",
                FileInfo.createCombined(java.util.List.of(csv, first)).getFileNamePattern());
    }


    /**
     * RV-P08 LOW-2: a numbered backreference would refer to the extension group (group 1) once
     * combined, so such a pattern joins the extension group; an escaped backslash before a digit is
     * no backreference and keeps its pattern. Red before: {@code aa.xml} did not match.
     */
    @Test
    void aPatternWithABackreferenceJoinsTheExtensionGroup()
    {
        FileInfo csv = FileInfo.createFor("csv", "Comma Separated Values", "u-csv");
        FileInfo backref = FileInfo.create("xml", "(?i)(a)\\1\\.xml", "Backref", "u-backref");

        FileInfo combined = FileInfo.createCombined(java.util.List.of(csv, backref));

        assertEquals("(?i).*\\.(csv|xml)", combined.getFileNamePattern());
        assertTrue(combined.matchesName("aa.xml"));

        FileInfo escaped = FileInfo.create("txt", "(?i)a\\\\1\\.txt", "Escaped", "u-escaped");
        assertEquals("(?i).*\\.(csv)|(?:(?i)a\\\\1\\.txt)",
                FileInfo.createCombined(java.util.List.of(csv, escaped)).getFileNamePattern());
    }


    /**
     * RV-P08 LOW-3: the label spells the glob of a pattern with {@code _} or {@code -} literals and
     * with any leading inline-flag group, not the widened {@code *.xml}. Red before: the label fell
     * back to {@code *.xml}.
     */
    @Test
    void theLabelSpellsUnderscoresHyphensAndAnyLeadingFlags()
    {
        FileInfo unicode = FileInfo.create("xml", "(?iu)define.*\\.xml", "Unicode", "u-1");
        FileInfo underscore = FileInfo.create("xml", "(?i)define_.*\\.xml", "Underscore", "u-2");
        FileInfo hyphen = FileInfo.create("xml", "(?i)define-v.*\\.xml", "Hyphen", "u-3");

        assertEquals("All Supported types (define*.xml)",
                FileInfo.createCombined(java.util.List.of(unicode)).getDescription());
        assertEquals("All Supported types (define-v*.xml;define_*.xml)",
                FileInfo.createCombined(java.util.List.of(underscore, hyphen)).getDescription());
    }


    /**
     * RV-P08 minor gap (guard): a case-sensitive alternative beside the standard group keeps its
     * case - the leading {@code (?i)} of the extension group does not reach into {@code (?-i:}.
     */
    @Test
    void aCaseSensitiveAlternativeBesideTheStandardGroupKeepsItsCase()
    {
        FileInfo exact = FileInfo.create("txt", "README\\.txt", "Read me", "u-readme");
        FileInfo combined = FileInfo.createCombined(java.util.List
                .of(FileInfo.createFor("csv", "Comma Separated Values", "u-csv"), exact));

        assertEquals("(?i).*\\.(csv)|(?-i:README\\.txt)", combined.getFileNamePattern());
        assertTrue(combined.matchesName("A.CSV"));
        assertTrue(combined.matchesName("README.txt"));
        assertFalse(combined.matchesName("readme.txt"));
        assertFalse(combined.matchesName("README.TXT"));
    }

    /**
     * Types that are not files, by name and UUID, in the shape their suppliers declare them
     * ({@code createFor("", name, uuid)} before the mark). Each real constant is pinned by its own
     * repository's supplier test (PLAN-bugfix-file-chooser-type-list case 5b).
     */
    private static final String[][] NON_FILE_TYPES =
    {
            {
                    "Some Web API", "5db64680-7871-4bdc-afe6-0622dab359d3"
            },
            {
                    "Some catalog schema", "acfa3c46-0a19-4acd-a55d-b615b1aa0bed"
            },
            {
                    "Some environment", "583deab9-fd2d-4aa3-9dc1-344f90c4793c"
            }
    };

    /**
     * Case 4 (R1): a type that is not a file leaves the combination - pattern and label - even with
     * a real extension. Red before the fix: no mark.
     */
    @Test
    void combinedLeavesOutTypesThatAreNotFiles()
    {
        FileInfo store = FileInfo.createFor("zip", "Store", "u-store").toBuilder().fileBased(false)
                .build();
        FileInfo combined = FileInfo.createCombined(java.util.List.of(store,
                FileInfo.createFor("csv", "Comma Separated Values", "u-csv"),
                FileInfo.createNonFile("Some Web API", "u-osb")));

        assertEquals("(?i).*\\.(csv)", combined.getFileNamePattern());
        assertEquals("All Supported types (*.csv)", combined.getDescription());
        assertFalse(combined.matchesName("store.zip"));
    }


    /**
     * Case 5 (RV-CC-9, F8): the wire shape. A default {@code ObjectMapper} writes exactly five
     * properties - the static {@code offeredForFiles} adds none - and reads them back; JSON without
     * {@code fileBased} (an older peer's) reads as file based; the mark takes no part in equality.
     */
    @Test
    void theMarkCrossesTheWireAndStaysOutOfEquality() throws Exception
    {
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        FileInfo osb = FileInfo.createNonFile("Some Web API", "u-osb");
        String json = mapper.writeValueAsString(osb);

        com.fasterxml.jackson.databind.JsonNode tree = mapper.readTree(json);
        java.util.List<String> names = new java.util.ArrayList<>();
        tree.fieldNames().forEachRemaining(names::add);
        java.util.Collections.sort(names);
        assertEquals(java.util.List.of("description", "fileBased", "fileExtension",
                "fileNamePattern", "uuid"), names, json);
        assertFalse(tree.get("fileBased").asBoolean(true), json);

        FileInfo back = mapper.readValue(json, FileInfo.class);
        assertFalse(back.isFileBased());
        assertEquals(osb, back);

        String old = "{\"fileExtension\":\"csv\",\"fileNamePattern\":\"(?i).*\\\\.csv\","
                + "\"description\":\"CSV (*.csv)\",\"uuid\":\"u-csv\"}";
        FileInfo fromOldPeer = mapper.readValue(old, FileInfo.class);
        assertTrue(fromOldPeer.isFileBased(), "an absent mark reads as file based");
        assertEquals(FileInfo.createFor("csv", "CSV", "u-csv"), fromOldPeer);

        FileInfo marked = osb.toBuilder().fileBased(true).build();
        assertEquals(osb, marked);
        assertEquals(osb.hashCode(), marked.hashCode());
        assertTrue(FileInfo.createFor("csv", "CSV", "u-csv").isFileBased(), "the default");
    }


    /**
     * Case 5b (RV-CC-4, F7): for a type that is not a file, the marked info is {@code equals} to
     * the one before the mark ({@code createFor("", name, uuid)}) - four fields byte-identical -
     * and so is its JSON as an older backend reads it (the unknown {@code fileBased} ignored, the
     * lenient JSON-RPC mapper): an older supplier's {@code Objects.equals} still accepts what a
     * newer client sends.
     */
    @Test
    void aMarkedTypeEqualsTheUnmarkedOne() throws Exception
    {
        com.fasterxml.jackson.databind.ObjectMapper lenient = new com.fasterxml.jackson.databind.ObjectMapper()
                .configure(
                        com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                        false);
        for (String[] type : NON_FILE_TYPES)
        {
            FileInfo before = FileInfo.createFor("", type[0], type[1]);
            FileInfo marked = FileInfo.createNonFile(type[0], type[1]);

            assertEquals("", marked.getFileExtension(), type[0]);
            assertEquals("(?i).*\\.", marked.getFileNamePattern(), type[0]);
            assertEquals(type[0] + " (*.)", marked.getDescription(), type[0]);
            assertEquals(type[1], marked.getUuid(), type[0]);
            assertEquals(before, marked, type[0]);
            assertFalse(marked.isFileBased(), type[0]);

            com.fasterxml.jackson.databind.node.ObjectNode tree = lenient.valueToTree(marked);
            tree.remove("fileBased");
            assertEquals(marked, lenient.treeToValue(tree, FileInfo.class),
                    type[0] + ": as an older backend reads it");
        }
    }


    /**
     * Case 6 (C4): the one predicate the choosers ask. The marked type and the legacy non-file
     * shape of an older peer are not offered; the folder and a file type are.
     */
    @Test
    void offeredForFilesHonoursTheMarkAndTheLegacyShape()
    {
        assertFalse(FileInfo.offeredForFiles(FileInfo.createNonFile("Some Web API", "u")));
        assertFalse(FileInfo.offeredForFiles(FileInfo.createFor("", "Some Web API", "u-legacy")),
                "an older peer's unmarked non-file type");
        assertFalse(FileInfo.offeredForFiles(
                FileInfo.createFor("zip", "Store", "u-z").toBuilder().fileBased(false).build()));
        assertTrue(FileInfo
                .offeredForFiles(FileInfo.create("", "(?i)[^.]+", "Local Folder", "u-folder")));
        assertTrue(FileInfo.offeredForFiles(FileInfo.createFor("csv", "CSV", "u-csv")));
        assertTrue(FileInfo.offeredForFiles(FileInfo.create(" ", "(?i).*", "blank", "u-b")),
                "only the exact legacy pattern counts");
    }

    // ==================== findByFileName ====================


    @Test
    void testFindByFileNameMatch()
    {
        FileInfo csv = FileInfo.createFor("csv", "CSV");
        FileInfo json = FileInfo.createFor("json", "JSON");

        FileInfo found = FileInfo.findByFileName("data.csv", java.util.List.of(csv, json));
        assertNotNull(found);
        assertEquals("csv", found.getFileExtension());
    }


    @Test
    void testFindByFileNameCaseInsensitive()
    {
        FileInfo csv = FileInfo.createFor("csv", "CSV");

        FileInfo found = FileInfo.findByFileName("data.CSV", java.util.List.of(csv));
        assertNotNull(found);
        assertEquals("csv", found.getFileExtension());
    }


    /**
     * Cases where the registered csv {@link FileInfo} must not match the supplied file name — a
     * wrong extension, a null name, no extension at all, and a name ending in a bare dot.
     */
    @ParameterizedTest(name = "fileName={0}")
    @NullSource
    @ValueSource(strings =
    {
            "data.xml", "noextension", "data."
    })
    void testFindByFileNameNoMatchAgainstCsvList(String fileName)
    {
        FileInfo csv = FileInfo.createFor("csv", "CSV");
        assertNull(FileInfo.findByFileName(fileName, java.util.List.of(csv)));
    }


    @Test
    void testFindByFileNameNullList()
    {
        // Separate from the parameterized cases: empty/missing FileInfo registry, not a
        // mismatch against an existing entry.
        assertNull(FileInfo.findByFileName("data.csv", null));
    }


    @Test
    void testFindByFileNameFirstMatchWins()
    {
        FileInfo first = FileInfo.createFor("csv", "First CSV");
        FileInfo second = FileInfo.createFor("csv", "Second CSV");
        FileInfo found = FileInfo.findByFileName("data.csv", java.util.List.of(first, second));
        assertNotNull(found);
        assertEquals("First CSV (*.csv)", found.getDescription());
    }


    /**
     * The name pattern is honoured, not only the extension (PLAN-explorer-view T2 M-H1): a
     * Define-XML info ({@code xml}, {@code (?i)define\.xml}) does not claim every XML file.
     */
    @Test
    void testFindByFileNameHonoursTheNamePattern()
    {
        FileInfo define = FileInfo.create("xml", "(?i)define\\.xml", "Define XML (define.xml)",
                "3c901eb0-f7c4-489d-94b4-0136ee99b97a");
        assertNull(FileInfo.findByFileName("pom.xml", java.util.List.of(define)));
        assertNull(FileInfo.findByFileName("my-define.xml", java.util.List.of(define)),
                "the pattern matches the whole name");
        assertSame(define, FileInfo.findByFileName("define.xml", java.util.List.of(define)));
        assertSame(define, FileInfo.findByFileName("Define.XML", java.util.List.of(define)));
        assertTrue(define.matchesName("DEFINE.xml"));
        assertFalse(define.matchesName("pom.xml"));
    }


    /** A narrower info first does not hide a wider one of the same extension behind it. */
    @Test
    void testFindByFileNameSkipsANarrowerPatternForTheNextInfo()
    {
        FileInfo define = FileInfo.create("xml", "(?i)define\\.xml", "Define XML (define.xml)",
                "3c901eb0-f7c4-489d-94b4-0136ee99b97a");
        FileInfo xml = FileInfo.createFor("xml", "XML", "0b0e3f5e-6f43-4c39-9a51-6c0b6f6d1a11");
        assertSame(xml, FileInfo.findByFileName("pom.xml", java.util.List.of(define, xml)));
        assertSame(define, FileInfo.findByFileName("define.xml", java.util.List.of(define, xml)));
    }


    /** A blank or broken pattern leaves the extension alone to decide (the former rule). */
    @Test
    void testFindByFileNameWithoutAUsablePatternMatchesTheExtension()
    {
        FileInfo blank = FileInfo.create("csv", " ", "CSV", "5a7a5f3e-2b71-4bb3-8c39-4d1f0e1b8a21");
        FileInfo broken = FileInfo.create("tsv", "(?i)[", "TSV",
                "6b8b6a4f-3c82-4cc4-9d4a-5e2a1f2c9b32");
        assertSame(blank, FileInfo.findByFileName("data.csv", java.util.List.of(blank)));
        assertSame(broken, FileInfo.findByFileName("data.TSV", java.util.List.of(broken)));
        assertTrue(broken.matchesName("anything"));
    }

    // ==================== UUID required ====================


    @Test
    void testBuilderRequiresUuid()
    {
        // build() throws when uuid is null/blank — setters just store values, so the
        // throwing call in the lambda is build() only.
        FileInfo.FileInfoBuilder b = FileInfo.builder().fileExtension("x").fileNamePattern("p")
                .description("d").uuid("   ");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, b::build);
    }
}
