package net.cumba.datatable.dictionary.convert;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import net.cumba.datatable.dictionary.house.HouseFormatValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The LOINC converter, and above all the property the upstream Python engine gets wrong: a quoted
 * field containing an embedded newline must not tear its row — or the row after it — apart.
 */
class LoincConverterTest
{

    private final LoincConverter converter = new LoincConverter();

    @TempDir
    private Path raw;

    // ------------------------------------------------------------------
    // Happy path
    // ------------------------------------------------------------------

    @Test
    void convertsCodesAndDisplayNames() throws IOException
    {
        writeDistribution(raw);

        ObjectNode doc = converter.convert(raw);

        assertEquals("1558-6", doc.path("levels").path("LOINC").path("1558-6").asText());
        assertEquals("Fasting glucose [Mass/volume] in Serum or Plasma",
                doc.path("pairs").path("loinc").path("1558-6").asText(),
                "the licence's incorporation clause requires every extracted code to carry "
                        + "its display name");
    }


    @Test
    void findsTheTableUnderTheLoincTableDirectory() throws IOException
    {
        writeDistribution(Files.createDirectories(raw.resolve("LoincTable")));

        assertEquals(3, converter.convert(raw).path("levels").path("LOINC").size());
    }

    // ------------------------------------------------------------------
    // ⛔ The hazard: line-by-line CSV reading
    // ------------------------------------------------------------------


    @Test
    void aQuotedFieldWithAnEmbeddedNewlineDoesNotCorruptItsRowOrTheNext() throws IOException
    {
        writeDistribution(raw);

        ObjectNode doc = converter.convert(raw);

        assertEquals(3, doc.path("levels").path("LOINC").size(),
                doc.path("levels").path("LOINC").toString());
        assertEquals("Glucose [Mass/volume] in Serum or Plasma",
                doc.path("pairs").path("loinc").path("2345-7").asText(),
                "the row carrying the embedded newline still parses whole");
        assertTrue(doc.path("levels").path("LOINC").has("718-7"),
                "and the row after it is not swallowed");
    }

    // ------------------------------------------------------------------
    // The document the installer will actually write
    // ------------------------------------------------------------------


    @Test
    void theConvertedDocumentPassesHouseFormatValidation() throws IOException
    {
        writeDistribution(raw);

        ObjectNode doc = converter.convert(raw);
        doc.put("type", "loinc"); // the installer stamps this; the converter must not

        assertEquals(List.of(), HouseFormatValidator.validate("loinc", doc));
    }


    @Test
    void refusesADirectoryWithoutTheTable()
    {
        assertThrows(NoSuchFileException.class, () -> converter.convert(raw));
    }


    @Test
    void refusesATableWithoutTheCodeColumn() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"), "\"FOO\",\"LONG_COMMON_NAME\"\n\"x\",\"y\"\n",
                StandardCharsets.UTF_8);

        IOException thrown = assertThrows(IOException.class, () -> converter.convert(raw));

        assertTrue(thrown.getMessage().contains("LOINC_NUM"), thrown.getMessage());
    }


    @Test
    void refusesAnEmptyTable() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"), "", StandardCharsets.UTF_8);

        IOException thrown = assertThrows(IOException.class, () -> converter.convert(raw));
        assertTrue(thrown.getMessage().contains("is empty"),
                "an empty file is refused as empty, not blamed on a missing column: "
                        + thrown.getMessage());
    }


    /**
     * A record too short to reach the name column is refused (WD6 (a)), never read past its end —
     * it used to be skipped silently.
     */
    @Test
    void aRowTooShortForTheNameColumnIsRefused() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"),
                "LOINC_NUM,LONG_COMMON_NAME\n1-8\n2-9,Glucose\n", StandardCharsets.UTF_8);

        IOException e = assertThrows(IOException.class, () -> converter.convert(raw));
        assertTrue(e.getMessage().startsWith("Loinc.csv record 2: fewer than 2 fields"),
                e.getMessage());
    }


    @Test
    void aBlankCodeIsRefused() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"),
                "LOINC_NUM,LONG_COMMON_NAME\n2-9,Glucose\n\"  \",Orphan name\n",
                StandardCharsets.UTF_8);

        IOException e = assertThrows(IOException.class, () -> converter.convert(raw));
        assertTrue(e.getMessage().startsWith("Loinc.csv record 3: a blank LOINC_NUM"),
                e.getMessage());
    }


    @Test
    void anEmptyLineIsNoRecordAndABlankNameStaysDeliberate() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"),
                "LOINC_NUM,LONG_COMMON_NAME\n\n2-9,Glucose\n3-0,\n\n", StandardCharsets.UTF_8);

        ObjectNode doc = converter.convert(raw);
        assertEquals("{\"2-9\":\"2-9\",\"3-0\":\"3-0\"}",
                doc.path("levels").path("LOINC").toString());
        assertEquals("{\"2-9\":\"Glucose\"}", doc.path("pairs").path("loinc").toString());
    }


    /** The version column may be the first one, and a row too short to reach it is skipped. */
    @Test
    void theVersionColumnMayComeFirst_andAShortRowIsSkipped() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"),
                "VersionLastChanged,LOINC_NUM,LONG_COMMON_NAME\n2.80,1-8,Glucose\n",
                StandardCharsets.UTF_8);
        assertEquals("2.80", converter.versionOf(raw));

        Files.writeString(raw.resolve("Loinc.csv"),
                "LOINC_NUM,LONG_COMMON_NAME,VersionLastChanged\n1-8,Glucose\n2-9,Hb,2.79\n",
                StandardCharsets.UTF_8);
        assertEquals("2.79", converter.versionOf(raw));
    }


    /**
     * Unquoted fields with a lone {@code \r} as the line ending (a classic Mac export): every
     * record ends at the {@code \r}, and the character after it starts the next record.
     */
    @Test
    void parsesUnquotedFieldsWithLoneCarriageReturnLineEndings() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"),
                "LOINC_NUM,LONG_COMMON_NAME,VersionLastChanged\r1-8,Glucose,2.80\r"
                        + "2-9,Hemoglobin,2.79\r",
                StandardCharsets.UTF_8);

        ObjectNode doc = converter.convert(raw);

        assertEquals("{\"1-8\":\"1-8\",\"2-9\":\"2-9\"}",
                doc.path("levels").path("LOINC").toString());
        assertEquals("{\"1-8\":\"Glucose\",\"2-9\":\"Hemoglobin\"}",
                doc.path("pairs").path("loinc").toString());
        assertEquals("2.80", converter.versionOf(raw));
    }


    /**
     * A NUL character is data like any other — at the start of a record, inside a field, right
     * after a closing quote and right after a lone {@code \r} — never an end of input or of a
     * record. (A quote that does not open its field is a literal character, so the NUL in front of
     * {@code "3-1"} keeps that field unquoted.)
     */
    @Test
    void aNulCharacterIsData_neverAnEndOfInputOrRecord() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"),
                "LOINC_NUM,LONG_COMMON_NAME\n" + "\u0000junk,x\n" + "1-8,Glu\u0000cose\n"
                        + "2-9,\"Hemo\"\u0000globin\r" + "\u0000\"3-1\",Albumin\n",
                StandardCharsets.UTF_8);

        ObjectNode doc = converter.convert(raw);

        assertEquals(
                "{\"JUNK\":\"junk\",\"1-8\":\"1-8\",\"2-9\":\"2-9\","
                        + "\"\\\"3-1\\\"\":\"\\\"3-1\\\"\"}",
                doc.path("levels").path("LOINC").toString());
        assertEquals("Glu\u0000cose", doc.path("pairs").path("loinc").path("1-8").asText());
        assertEquals("Hemo\u0000globin", doc.path("pairs").path("loinc").path("2-9").asText());
    }


    /**
     * A2 — a {@code Loinc.csv} re-saved with a UTF-8 BOM must still convert: without the reader's
     * BOM skip, the header lookup sees {@code U+FEFF LOINC_NUM}, matches nothing, and throws a
     * message blaming a column that is in fact present.
     */
    @Test
    void aLeadingBomDoesNotBreakTheHeaderColumnLookup() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"),
                "\uFEFF" + "\"LOINC_NUM\",\"LONG_COMMON_NAME\",\"VersionLastChanged\"\n"
                        + "\"1558-6\",\"Fasting glucose\",\"2.77\"\n",
                StandardCharsets.UTF_8);

        assertEquals("1558-6",
                converter.convert(raw).path("levels").path("LOINC").path("1558-6").asText());
    }


    @Test
    void parsesCrlfLineEndings() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"),
                "\"LOINC_NUM\",\"LONG_COMMON_NAME\",\"VersionLastChanged\"\r\n"
                        + "\"1558-6\",\"Fasting glucose\",\"2.77\"\r\n",
                StandardCharsets.UTF_8);

        assertEquals(1, converter.convert(raw).path("levels").path("LOINC").size());
        assertEquals("2.77", converter.versionOf(raw));
    }

    // ------------------------------------------------------------------
    // Version
    // ------------------------------------------------------------------


    @Test
    void versionIsTheNumericallyGreatestVersionLastChanged() throws IOException
    {
        writeDistribution(raw);

        assertEquals("2.77", converter.versionOf(raw),
                "2.77 outranks 2.9 numerically, though not lexicographically");
    }


    /** The major number decides first, the minor second — each compared as a number. */
    @Test
    void versionOrdersByMajorThenMinorNumerically() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"),
                "\"LOINC_NUM\",\"LONG_COMMON_NAME\",\"VersionLastChanged\"\n"
                        + "\"1-1\",\"A\",\"2.9\"\n" + "\"1-2\",\"B\",\"2.80\"\n"
                        + "\"1-3\",\"C\",\"2.10\"\n",
                StandardCharsets.UTF_8);
        assertEquals("2.80", converter.versionOf(raw), "80 > 10 > 9 within major 2");

        Files.writeString(raw.resolve("Loinc.csv"),
                "\"LOINC_NUM\",\"LONG_COMMON_NAME\",\"VersionLastChanged\"\n"
                        + "\"1-1\",\"A\",\"2.80\"\n" + "\"1-2\",\"B\",\"3.1\"\n",
                StandardCharsets.UTF_8);
        assertEquals("3.1", converter.versionOf(raw), "a higher major outranks any minor");
    }


    @Test
    void anUnparsableVersionValueDemotesTheComparisonInsteadOfCrashing() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"),
                "\"LOINC_NUM\",\"LONG_COMMON_NAME\",\"VersionLastChanged\"\n"
                        + "\"1558-6\",\"Fasting glucose\",\"2.77\"\n"
                        + "\"2345-7\",\"Glucose\",\"Beta-2.9\"\n",
                StandardCharsets.UTF_8);

        assertEquals("Beta-2.9", converter.versionOf(raw), "lexicographic fallback");
    }


    @Test
    void reportsNoVersionWhenNoTableIsPresent() throws IOException
    {
        assertEquals("", converter.versionOf(raw));
    }


    @Test
    void reportsNoVersionWhenTheTableHasNoVersionColumn() throws IOException
    {
        Files.writeString(raw.resolve("Loinc.csv"),
                "\"LOINC_NUM\",\"LONG_COMMON_NAME\"\n\"1558-6\",\"Fasting glucose\"\n",
                StandardCharsets.UTF_8);

        assertEquals("", converter.versionOf(raw));
    }


    /**
     * A miniature {@code Loinc.csv}: quoted header, an embedded newline plus doubled quotes and a
     * comma inside the second row's COMPONENT field, and a third row behind it.
     */
    private static void writeDistribution(Path aDir) throws IOException
    {
        Files.writeString(aDir.resolve("Loinc.csv"),
                "\"LOINC_NUM\",\"COMPONENT\",\"LONG_COMMON_NAME\",\"VersionLastChanged\"\n"
                        + "\"1558-6\",\"Glucose^post CFst\","
                        + "\"Fasting glucose [Mass/volume] in Serum or Plasma\",\"2.77\"\n"
                        + "\"2345-7\",\"Glucose\nsecond \"\"line\"\", with comma\","
                        + "\"Glucose [Mass/volume] in Serum or Plasma\",\"2.9\"\n"
                        + "\"718-7\",\"Hemoglobin\",\"Hemoglobin [Mass/volume] in Blood\","
                        + "\"2.50\"\n",
                StandardCharsets.UTF_8);
    }

}
