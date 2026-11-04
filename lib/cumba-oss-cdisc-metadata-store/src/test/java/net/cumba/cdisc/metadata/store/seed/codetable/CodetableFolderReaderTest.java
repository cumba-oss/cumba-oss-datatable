package net.cumba.cdisc.metadata.store.seed.codetable;

import static net.cumba.cdisc.metadata.store.seed.codetable.CodetableWorkbooks.C_CODE;
import static net.cumba.cdisc.metadata.store.seed.codetable.CodetableWorkbooks.header;
import static net.cumba.cdisc.metadata.store.seed.codetable.CodetableWorkbooks.row;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.cumba.cdisc.metadata.store.CodetableEdition;
import net.cumba.cdisc.metadata.store.CodetablePairing;
import net.cumba.cdisc.metadata.store.CodetableRole;
import net.cumba.cdisc.metadata.store.CodetableSheet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link CodetableFolderReader} on synthetic workbooks (generated with POI in the test; nothing is
 * copied from a CDISC file): file and sheet recognition, key blocks wherever they sit, roles,
 * whole-codelist pairings, numeric cells, the refusals and the report lines.
 */
class CodetableFolderReaderTest
{

    @TempDir
    Path folder;

    @Test
    void aDdShapedFileProjectsTermAndWholeCodelistPairingsWithTheirRoles() throws IOException
    {
        CodetableWorkbooks.ddShaped().write(folder.resolve("DD_Codetable_Mapping_2023-06-30.xlsx"));
        CodetableFolderReader.Result result = CodetableFolderReader.read(folder);

        CodetableEdition dd = only(result.codetables().editions());
        assertEquals("DD", dd.id());
        assertEquals("2023-06-30", dd.edition());
        CodetableSheet sheet = only(dd.sheets());
        assertEquals("DD", sheet.domain());
        assertEquals(List.of("DDTESTCD"), sheet.keyVariables());
        assertEquals("2023-06-30", sheet.sheetDate());
        assertEquals(
                List.of(new CodetablePairing(List.of("XXTEST1"), "C66781", "AGEU", "C25301", "DAYS",
                        CodetableRole.UNIT),
                        new CodetablePairing(List.of("XXTEST1"), "C66781", "AGEU", "C29848",
                                "YEARS", CodetableRole.UNIT),
                        new CodetablePairing(List.of("XXTEST2"), "C66742", "NY", "C49487", "N",
                                CodetableRole.RESULT),
                        new CodetablePairing(List.of("XXTEST2"), "C66742", "NY", "C49488", "Y",
                                CodetableRole.RESULT),
                        new CodetablePairing(List.of("XXTEST3"), "C127262", "SETTING", null, null,
                                CodetableRole.RESULT)),
                sheet.pairings(), "the key's Test Name is not read; a trailing blank is stripped");
        assertEquals(1, result.codetables().sources().size());
        assertEquals(64, result.codetables().sources().get(0).sha256().length());
    }


    /**
     * The role direction (ENG-D15): a test paired only with UNITS answers no RESULT value. This is
     * the control the plan names — plant {@code AGEU} into {@link CodetableRoles#RESULT} (and out
     * of {@code UNIT}) and this test goes red, because {@code XXTEST1} would then be "answered"
     * with {@code DAYS, YEARS} and every numeric {@code DDSTRESC} would fire.
     */
    @Test
    void aTestPairedOnlyWithUnitsAnswersNoResult() throws IOException
    {
        CodetableWorkbooks.ddShaped().write(folder.resolve("DD_Codetable_Mapping_2023-06-30.xlsx"));
        CodetableSheet sheet = only(
                only(CodetableFolderReader.read(folder).codetables().editions()).sheets());
        List<String> answeredForAgedth = sheet.pairings().stream()
                .filter(p -> p.keyValues().equals(List.of("XXTEST1")))
                .filter(p -> p.role() == CodetableRole.RESULT)
                .map(CodetablePairing::termSubmissionValue).toList();
        assertEquals(List.of(), answeredForAgedth);
        assertEquals(CodetableRole.UNIT, CodetableRoles.roleOf("AGEU"));
    }


    @Test
    void aTwoKeySheetWithTheCategoryFirstAndANotesColumnKeysByBoth() throws IOException
    {
        String ncat = header("Category of Oncology Response Assessment", "ONCRSCAT", "C124298");
        String testcd = header("Oncology Response Assessment Test Code", "ONCRTSCD", "C96782");
        String test = header("Oncology Response Assessment Test Name", "ONCRTS", "C96781");
        String result = header("Oncology Response Assessment Result", "ONCRSR", "C96785");
        new CodetableWorkbooks().sheet("ReadMe", List.of(List.of("This file contains tabs")))
                .sheet("TU_Codetable_Mapping 2026-09-25",
                        List.of(List.of(C_CODE,
                                header("Tumor Identification Test Code", "TUTESTCD", "C96784"),
                                header("Tumor Identification Test Name", "TUTEST", "C96783"),
                                C_CODE, header("No Yes Response", "NY", "C66742"), "Notes"),
                                row("C2001", "XXTEST7", "Synthetic Test 7", "C49487", "N",
                                        "a free-text note that is never read")))
                .sheet("RS_CRIT Mapping 2026-03-27", List.of(
                        List.of(C_CODE, ncat, C_CODE, testcd, test, C_CODE, result, "Notes"),
                        row("C3001", "CRIT 1.0", "C3002", "XXTEST4", "Synthetic Test 4", "C4870",
                                "CR", "note"),
                        row("", "", "C3002", "XXTEST4", "Synthetic Test 4", "C18058", "PR", "")))
                .write(folder.resolve("Oncology_Codetable_Mapping_2026-09-25.xlsx"));
        CodetableFolderReader.Result read = CodetableFolderReader.read(folder);

        CodetableEdition onc = only(read.codetables().editions());
        assertEquals("ONCOLOGY", onc.id(), "the id is upper-cased");
        assertEquals(List.of("RS_CRIT Mapping 2026-03-27", "TU_Codetable_Mapping 2026-09-25"),
                onc.sheets().stream().map(CodetableSheet::name).toList(), "ReadMe is not read");
        CodetableSheet rs = onc.sheets().get(0);
        assertEquals("RS", rs.domain());
        assertEquals(List.of("RSCAT", "RSTESTCD"), rs.keyVariables());
        assertEquals(
                List.of(new CodetablePairing(List.of("CRIT 1.0", "XXTEST4"), "C96785", "ONCRSR",
                        "C4870", "CR", CodetableRole.RESULT)),
                rs.pairings(), "a row without its category pairs nothing; Notes is never read");
        CodetableSheet tu = onc.sheets().get(1);
        assertEquals(List.of("TUTESTCD"), tu.keyVariables());
        assertEquals(1, tu.pairings().size());
        assertEquals(1, read.ignoredSheets().size());
    }


    @Test
    void anUnclassifiedAndAnOffRosterColumnReadUnclassifiedAndTheOffRosterOneIsReported()
        throws IOException
    {
        new CodetableWorkbooks()
                .sheet("GF_Codetable_Mapping_2026-09-25", List.of(
                        List.of(C_CODE, header("Genomic Findings Test Code", "GFTESTCD", "C181178"),
                                header("Genomic Findings Test Name", "GFTEST", "C181179"), C_CODE,
                                header("Genomic Findings Test Detail", "GFTSDTL", "C181180"),
                                C_CODE, header("Something New", "NEWCL", "C999001"), C_CODE,
                                header("Unit of Measure", "UNIT", "C71620")),
                        row("C4001", "XXTEST8", "Synthetic Test 8", "C4002", "COPY NUMBER", "C4003",
                                "NEWTERM", "C44256", "RATIO")))
                .write(folder.resolve("GF_Codetable_Mapping_2026-09-25.xlsx"));
        CodetableFolderReader.Result read = CodetableFolderReader.read(folder);

        List<CodetableRole> roles = only(only(read.codetables().editions()).sheets()).pairings()
                .stream().map(CodetablePairing::role).toList();
        assertEquals(
                List.of(CodetableRole.UNCLASSIFIED, CodetableRole.UNIT, CodetableRole.UNCLASSIFIED),
                roles, "GFTSDTL C181180, UNIT C71620, NEWCL C999001");
        assertEquals(
                List.of(new CodetableFolderReader.SheetNote("GF", "2026-09-25",
                        "GF_Codetable_Mapping_2026-09-25", "NEWCL")),
                read.offRoster(),
                "only the codelist off the roster is reported; GFTSDTL is on it (UNCLASSIFIED)");
    }


    @Test
    void misfitSheetsAndForeignFilesAreReportedNotRead() throws IOException
    {
        new CodetableWorkbooks()
                .sheet("XX_Codetable_Mapping 2026-09-25",
                        List.of(List.of(C_CODE, header("X Test Code", "XTESTCD", "C1"), C_CODE,
                                header("No Yes Response", "NY", "C66742"))))
                .sheet("DD_Category_Only",
                        List.of(List.of(C_CODE, header("Category of Something", "SOMECAT", "C2"),
                                C_CODE, header("Something Else", "ELSE", "C3"))))
                .sheet("DD_No_C-code",
                        List.of(List.of(header("DD Test Code", "DTHDXCD", "C4"),
                                header("No Yes Response", "NY", "C66742"))))
                .write(folder.resolve("DD_Codetable_Mapping_2023-06-30.xlsx"));
        Files.writeString(folder.resolve("notes.txt"), "not a workbook");
        new CodetableWorkbooks().sheet("DS_x", List.of(List.of("x")))
                .write(folder.resolve("DS_Codetable_Mapping_2026-09-25.xlsx"));
        Files.createDirectories(folder.resolve("SC_Codetable_Mapping_2026-09-25.xlsx.d"));
        CodetableFolderReader.Result read = CodetableFolderReader.read(folder);

        assertEquals(List.of(), only(read.codetables().editions()).sheets());
        assertEquals(
                List.of("DD_Category_Only: no test-code key block",
                        "DD_No_C-code: codelist column without a C-code column",
                        "XX_Codetable_Mapping 2026-09-25: unknown sheet prefix"),
                read.misfits().stream().map(n -> n.sheet() + ": " + n.detail()).sorted().toList());
        assertEquals(List.of("notes.txt"), read.ignoredFiles(),
                "a directory is not a folder entry the reader names");
        assertEquals(List.of("DS_Codetable_Mapping_2026-09-25.xlsx"), read.unknownIdFiles(),
                "DS is not a codetable this build reads, so it is not even opened");
        assertEquals(List.of("codetables: read 1 editions from " + folder + ": DD@2023-06-30",
                "codetables: 0 sheets, 0 pairings (0 result, 0 unit, 0 unclassified),"
                        + " reader revision 1",
                "codetables: not a codetable mapping file, ignored: notes.txt",
                "codetables: not a codetable this build reads, ignored:"
                        + " DS_Codetable_Mapping_2026-09-25.xlsx",
                "codetables: misfit sheet, not read: DD@2023-06-30"
                        + " \"XX_Codetable_Mapping 2026-09-25\": unknown sheet prefix",
                "codetables: misfit sheet, not read: DD@2023-06-30 \"DD_Category_Only\":"
                        + " no test-code key block",
                "codetables: misfit sheet, not read: DD@2023-06-30 \"DD_No_C-code\": codelist"
                        + " column without a C-code column"),
                read.lines(folder));
    }


    /**
     * A file copied into a WSL / Linux checkout from a Windows download leaves a
     * {@code <name>:Zone.Identifier} sibling; the reader names it as ignored, never reads it.
     * Disabled on Windows: there {@code :} is not a file-name character ({@code name:stream} is an
     * NTFS alternate data stream, invisible to a directory listing), so the residue cannot exist as
     * a folder entry and the JVM refuses the path.
     */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void zoneIdentifierDownloadResidueIsIgnoredNotRead() throws IOException
    {
        CodetableWorkbooks.ddShaped().write(folder.resolve("DD_Codetable_Mapping_2023-06-30.xlsx"));
        Files.writeString(folder.resolve("DD_Codetable_Mapping_2023-06-30.xlsx:Zone.Identifier"),
                "[ZoneTransfer]");
        CodetableFolderReader.Result read = CodetableFolderReader.read(folder);

        assertEquals("DD", only(read.codetables().editions()).id());
        assertEquals(1, read.codetables().sources().size(), "the residue is not a source");
        assertEquals(List.of("DD_Codetable_Mapping_2023-06-30.xlsx:Zone.Identifier"),
                read.ignoredFiles());
        assertTrue(
                read.lines(folder)
                        .contains("codetables: not a codetable mapping file, ignored:"
                                + " DD_Codetable_Mapping_2023-06-30.xlsx:Zone.Identifier"),
                "the report names it");
    }


    @Test
    void anXlsFileReadsLikeAnXlsxFile() throws IOException
    {
        new CodetableWorkbooks()
                .sheet("SS_Codetable_Mapping_2024-09-27", List.of(
                        List.of(C_CODE, header("Subject Status Test Code", "SSTESTCD", "C124305"),
                                header("Subject Status Test Name", "SSTEST", "C124306"), C_CODE,
                                header("Subject Status Response", "SSTATRS", "C124304")),
                        row("C9001", "XXTEST9", "Synthetic Test 9", "C37987", "ALIVE")))
                .write(folder.resolve("SS_Codetable_Mapping_2024-09-27.xls"));
        CodetableSheet sheet = only(
                only(CodetableFolderReader.read(folder).codetables().editions()).sheets());
        assertEquals(List.of(new CodetablePairing(List.of("XXTEST9"), "C124304", "SSTATRS",
                "C37987", "ALIVE", CodetableRole.RESULT)), sheet.pairings());
    }


    @Test
    void twoFilesOfOneEditionAreASeedError() throws IOException
    {
        CodetableWorkbooks.ddShaped().write(folder.resolve("DD_Codetable_Mapping_2023-06-30.xlsx"));
        CodetableWorkbooks.ddShaped().write(folder.resolve("dd_Codetable_Mapping_2023-06-30.xls"));
        IOException refused = assertThrows(IOException.class,
                () -> CodetableFolderReader.read(folder));
        assertTrue(refused.getMessage().contains("two files of DD@2023-06-30"),
                refused.getMessage());
    }


    @Test
    void aMissingFolderAndAnUnreadableWorkbookAreSeedErrors() throws IOException
    {
        assertThrows(IOException.class, () -> CodetableFolderReader.read(folder.resolve("absent")));
        Files.writeString(folder.resolve("SC_Codetable_Mapping_2026-09-25.xlsx"), "not a zip");
        IOException refused = assertThrows(IOException.class,
                () -> CodetableFolderReader.read(folder));
        assertTrue(refused.getMessage().contains("cannot be read as a workbook"),
                refused.getMessage());
    }


    @Test
    void numericCellsReadAsTheirDisplayedText() throws IOException
    {
        new CodetableWorkbooks()
                .sheet("TS_Codetable_Mapping 2026-09-25",
                        List.of(List.of(C_CODE,
                                header("Trial Summary Parameter Test Code", "TSPARMCD", "C66738"),
                                header("Trial Summary Parameter Test Name", "TSPARM", "C67152"),
                                C_CODE, header("SDTM Version Response", "SDTMVRS", "C160923")),
                                row("C5001", "XXTST10", "Synthetic Test 10", "C5002", 1.2),
                                row("C5001", "XXTST10", "Synthetic Test 10", "C5003", 2),
                                row("C5001", "XXTST10", "Synthetic Test 10", "C5004",
                                        new CodetableWorkbooks.Fixed(1, "0.0"))))
                .write(folder.resolve("TS_Codetable_Mapping_2026-09-25.xlsx"));
        CodetableSheet sheet = only(
                only(CodetableFolderReader.read(folder).codetables().editions()).sheets());
        assertEquals(List.of("TSPARMCD"), sheet.keyVariables(), "TS keys by TSPARMCD");
        assertEquals(List.of("1.2", "2", "1.0"),
                sheet.pairings().stream().map(CodetablePairing::termSubmissionValue).toList());
    }


    @Test
    void aMalformedTermCellIsKeptUnclassifiedAndReported() throws IOException
    {
        new CodetableWorkbooks()
                .sheet("SC_Codetable_Mapping 2026-09-25",
                        List.of(List.of(C_CODE,
                                header("Subject Characteristic Test Code", "SCTESTCD", "C74559"),
                                header("Subject Characteristic Test Name", "SCTEST", "C103330"),
                                C_CODE, header("Sex", "SEX", "C66731")),
                                row("C6001", "XXTST11", "Synthetic Test 11", "C20197", "M"),
                                row("C6001", "XXTST11", "Synthetic Test 11", "CNEW",
                                        "PENDING VALUE"),
                                row("C6001", "XXTST11", "Synthetic Test 11", "CNEW", "")))
                .write(folder.resolve("SC_Codetable_Mapping_2026-09-25.xlsx"));
        CodetableFolderReader.Result read = CodetableFolderReader.read(folder);
        assertEquals(
                List.of(new CodetablePairing(List.of("XXTST11"), "C66731", "SEX", null,
                        "PENDING VALUE", CodetableRole.UNCLASSIFIED),
                        new CodetablePairing(List.of("XXTST11"), "C66731", "SEX", "C20197", "M",
                                CodetableRole.RESULT)),
                only(only(read.codetables().editions()).sheets()).pairings(),
                "SEX is a RESULT though its header says neither Response nor Result; a pending"
                        + " term keeps its tuple silent (UNCLASSIFIED), a code-only cell pairs"
                        + " nothing");
        assertEquals(List.of("3", "4"),
                read.malformed().stream().map(CodetableFolderReader.SheetNote::detail).toList());
    }


    @Test
    void anEmptyFolderSeedsZeroEditions() throws IOException
    {
        CodetableFolderReader.Result read = CodetableFolderReader.read(folder);
        assertEquals(List.of(), read.codetables().editions());
        assertEquals(CodetableFolderReader.REVISION, read.codetables().readerRevision());
        assertEquals(
                "codetables: the folder " + folder
                        + " holds no readable codetable mapping file - zero editions seeded",
                read.lines(folder).get(0));
    }


    private static <T> T only(List<T> aList)
    {
        assertEquals(1, aList.size(), aList.toString());
        return aList.get(0);
    }
}
