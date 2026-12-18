package net.cumba.datatable.provider.sas.xpt;

// OSS-IDENTITY provider-sas: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.help.URIHelper;
import net.cumba.sasutils.xpt.DatasetXpt;
import net.cumba.sasutils.xpt.ParserXpt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The record count of an XPT member's metadata-only read (UT-C6-1, PLAN-databrowser-ui-test-
 * campaign.md): XPT v5 states none, but its records are fixed-size, so
 * {@link XptTableProvider#provideMetaData} computes it from the layout without reading the rows. It
 * must be the count a load delivers - the manager compares it with a validation report's stated
 * records before the table is ever loaded - including the blank padding of the last record and
 * multi-member files; where it cannot be exact it is not stated (0, as before).
 */
class XptHeaderRowCountTest
{

    private static final String[] FIXTURE_DIRS =
    {
            "testdata/xpt/01_plain", "testdata/xpt/05_multiple"
    };

    @TempDir
    Path tmp;

    @Test
    void everyMemberOfEveryFixture_statesTheRecordsALoadReads() throws IOException
    {
        int members = 0;
        for (File file : fixtures())
        {
            for (DatasetXpt ds : new ParserXpt().parseLibrary(file, true).getDatasets())
            {
                URI uri = URIHelper.replaceFragment(file.toURI(), ds.getName());
                long loaded = new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT)
                        .getRowCount();
                DataTableMeta meta = new XptTableProvider().provideMetaData(uri,
                        XptProviderSupplier.FI_XPT);
                assertTrue(loaded > 0, uri + " holds rows");
                assertEquals(loaded, meta.getRowCount(), uri + ": the header's record count");
                assertEquals(loaded, meta.getTotalRowCount(), uri + ": the total record count");
                members++;
            }
        }
        assertTrue(members > 10,
                "the fixtures hold members, the multi-member sdtm.xpt too: " + members);
    }


    /**
     * Crafted members, one file: observations shorter than a record with a blank row in the first
     * record (data) and blank rows in the last record (padding to the load, so not counted either);
     * an observation that straddles records; one longer than a record; one that fills its record
     * exactly with a blank last row.
     */
    @Test
    void aMultiMemberFile_eachMemberStatesTheRecordsALoadReads() throws IOException
    {
        List<byte[]> narrow = new ArrayList<>();
        narrow.add(rowOf(' ', 8)); // blank, in the first record: an observation
        for (char c = 'A'; c <= 'J'; c++)
        {
            narrow.add(rowOf(c, 8)); // 88 bytes so far: row 11 ends in the second record
        }
        narrow.add(rowOf(' ', 8)); // blank, in the last record, blanks after it: padding
        narrow.add(rowOf(' ', 8));
        byte[] file = XptTestFiles.xptLibrary(//
                XptTestFiles.xptMember("NARROW", 8, new byte[0], narrow),
                XptTestFiles.xptMember("STRADDLE", 30, new byte[0],
                        List.of(rowOf('a', 30), rowOf('b', 30), rowOf('c', 30))),
                XptTestFiles.xptMember("WIDE", 100, new byte[0],
                        List.of(rowOf('x', 100), rowOf('y', 100))),
                XptTestFiles.xptMember("EXACT", 40, new byte[0],
                        List.of(rowOf('e', 40), rowOf(' ', 40))));
        Path xpt = tmp.resolve("crafted.xpt");
        Files.write(xpt, file);

        assertMember(xpt, "NARROW", 11);
        assertMember(xpt, "STRADDLE", 3);
        assertMember(xpt, "WIDE", 2);
        assertMember(xpt, "EXACT", 1);
    }


    /**
     * Files SAS 9.4 M7 wrote ({@code sas-oracle-p0/}, provenance in the master fixture's README):
     * every member's header count is SAS's count ({@code m14_blank_sas.csv};
     * {@code m13_back_chr.csv} and {@code m13_back_num.csv}, one line per row) and the count a load
     * reads. The all-blank members of one record ({@code B3}, {@code B2X40}, {@code B1},
     * {@code CHR5}) read 1 row, as in SAS: their first frame is a row, not padding.
     */
    @Test
    void sasWrittenFiles_stateSasCountsAndTheRecordsALoadReads() throws IOException
    {
        Map<String, Long> sas = new LinkedHashMap<>();
        for (String line : oracleLines("m14_blank_sas.csv"))
        {
            String[] cells = line.split(",", -1);
            sas.put("blank.xpt#" + cells[0].toUpperCase(Locale.ROOT), Long.valueOf(cells[1]));
        }
        for (String line : oracleLines("m13_back_chr.csv"))
        {
            sas.merge("t1_v5.xpt#" + line.split(",", -1)[0].toUpperCase(Locale.ROOT), 1L,
                    Long::sum);
        }
        sas.put("t1_v5.xpt#NUM", (long) oracleLines("m13_back_num.csv").size());
        assertEquals(12, sas.size(), "B3 B10 B2X40 B1 B2N, CHR1-CHR5 UTF, NUM");

        Map<String, Long> stated = new LinkedHashMap<>();
        for (String key : sas.keySet())
        {
            String[] fileAndMember = key.split("#", 2);
            Path file = tmp.resolve(fileAndMember[0]);
            if (!Files.exists(file))
            {
                try (InputStream in = oracle(fileAndMember[0]))
                {
                    Files.write(file, in.readAllBytes());
                }
            }
            URI uri = URIHelper.replaceFragment(file.toUri(), fileAndMember[1]);
            long loaded = new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT)
                    .getRowCount();
            long header = new XptTableProvider().provideMetaData(uri, XptProviderSupplier.FI_XPT)
                    .getRowCount();
            assertEquals(loaded, header, key + ": the header's count is the load's");
            stated.put(key, header);
        }
        assertEquals(sas, stated);
    }


    private static List<String> oracleLines(String aName) throws IOException
    {
        try (InputStream in = oracle(aName))
        {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1)
                    .filter(l -> !l.isBlank()).toList();
        }
    }


    private static InputStream oracle(String aName)
    {
        InputStream in = XptHeaderRowCountTest.class.getResourceAsStream("sas-oracle-p0/" + aName);
        assertNotNull(in, "fixture missing: sas-oracle-p0/" + aName);
        return in;
    }


    /**
     * The control of "never a guess": a file whose last member is not padded to a record (TS-140
     * pads every record; the load reads it leniently) states no count.
     */
    @Test
    void aDataSectionThatIsNoWholeRecord_statesNoCount() throws IOException
    {
        byte[] padded = XptTestFiles.xptLibrary(XptTestFiles.xptMember("CUT", 8, new byte[0],
                List.of(rowOf('a', 8), rowOf('b', 8), rowOf('c', 8))));
        byte[] cut = Arrays.copyOf(padded, padded.length - 80 + 3 * 8);
        Path xpt = tmp.resolve("cut.xpt");
        Files.write(xpt, cut);
        URI uri = xpt.toUri();

        assertEquals(3,
                new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT).getRowCount(),
                "the load reads the unpadded member");
        assertEquals(0, new XptTableProvider().provideMetaData(uri, XptProviderSupplier.FI_XPT)
                .getRowCount(), "no count is stated where it could not be exact");
    }


    /**
     * The two framing boundaries of the padding rule: an observation of exactly one record is never
     * padding (a blank last row is an observation the load reads), and a blank frame that starts
     * exactly at the last record's first byte, with only blanks after it, is padding. The first
     * member is not the file's last, so its end is the next member's header, not the file's end.
     */
    @Test
    void theFramingBoundaries_countAsTheLoadReads() throws IOException
    {
        byte[] file = XptTestFiles.xptLibrary(//
                XptTestFiles.xptMember("RECORD", 80, new byte[0],
                        List.of(rowOf('r', 80), rowOf(' ', 80))),
                XptTestFiles.xptMember("STARTS", 40, new byte[0],
                        List.of(rowOf('s', 40), rowOf('t', 40), rowOf(' ', 40))));
        Path xpt = tmp.resolve("boundaries.xpt");
        Files.write(xpt, file);

        assertMember(xpt, "RECORD", 2);
        assertMember(xpt, "STARTS", 2);
    }


    /**
     * A member whose data section holds bytes that are no whole frame and not blank (five 30-byte
     * observations and ten stray bytes fill two records exactly) is malformed: no count is stated.
     */
    @Test
    void nonBlankBytesAfterTheLastWholeFrame_stateNoCount() throws IOException
    {
        List<byte[]> rows = new ArrayList<>();
        for (char c = 'a'; c <= 'e'; c++)
        {
            rows.add(rowOf(c, 30));
        }
        rows.add(rowOf('z', 10));
        Path xpt = tmp.resolve("stray.xpt");
        Files.write(xpt,
                XptTestFiles.xptLibrary(XptTestFiles.xptMember("STRAY", 30, new byte[0], rows)));

        assertEquals(-1, headerRowCount(xpt, "STRAY"));
        assertEquals(0, new XptTableProvider()
                .provideMetaData(xpt.toUri(), XptProviderSupplier.FI_XPT).getRowCount());
    }


    /**
     * {@code headerRowCount}'s own contract: {@code -1} (unknown) for every layout it cannot count
     * exactly, {@code 0} for a member that holds no observations.
     */
    @Test
    void headerRowCount_answersMinusOneWhereItCannotCount() throws IOException
    {
        Path xpt = tmp.resolve("two.xpt");
        Files.write(xpt, XptTestFiles.xptLibrary(//
                XptTestFiles.xptMember("EMPTY", 8, new byte[0], List.of()), XptTestFiles
                        .xptMember("FULL", 8, new byte[0], List.of(rowOf('a', 8), rowOf('b', 8)))));
        File file = xpt.toFile();
        List<DatasetXpt> members = new ParserXpt().parseLibrary(file, true).getDatasets();
        DatasetXpt empty = members.get(0);
        DatasetXpt full = members.get(1);

        assertEquals(0, XptTableProvider.headerRowCount(file, members, empty),
                "a member without observations holds none");
        assertEquals(2, XptTableProvider.headerRowCount(file, members, full));

        DatasetXpt foreign = new ParserXpt().parseLibrary(file, true).getDatasets().get(1);
        assertEquals(-1, XptTableProvider.headerRowCount(file, members, foreign),
                "a member that is not one of the file's members");

        full.setVariables(List.of());
        assertEquals(-1, XptTableProvider.headerRowCount(file, members, full),
                "a member without variables has no observation size");

        List<DatasetXpt> moved = new ParserXpt().parseLibrary(file, true).getDatasets();
        moved.get(1).setObservationStartByte(moved.get(1).getObservationStartByte() + 80);
        assertEquals(-1, XptTableProvider.headerRowCount(file, moved, moved.get(0)),
                "the next member's header is not where its layout puts it");

        byte[] padded = Files.readAllBytes(xpt);
        Path cut = tmp.resolve("cut.xpt");
        Files.write(cut, Arrays.copyOf(padded, padded.length - 80 + 2 * 8));
        assertEquals(-1, headerRowCount(cut, "FULL"), "a data section that is no whole record");
    }


    private static long headerRowCount(Path aFile, String aMember) throws IOException
    {
        File file = aFile.toFile();
        List<DatasetXpt> members = new ParserXpt().parseLibrary(file, true).getDatasets();
        DatasetXpt member = members.stream().filter(m -> m.getName().equals(aMember)).findAny()
                .orElseThrow();
        return XptTableProvider.headerRowCount(file, members, member);
    }


    private static void assertMember(Path aFile, String aMember, long aRows) throws IOException
    {
        URI uri = URIHelper.replaceFragment(aFile.toUri(), aMember);
        assertEquals(aRows,
                new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT).getRowCount(),
                aMember + ": the rows a load reads");
        assertEquals(aRows, new XptTableProvider().provideMetaData(uri, XptProviderSupplier.FI_XPT)
                .getRowCount(), aMember + ": the header's record count");
    }


    private static byte[] rowOf(char aChar, int aWidth)
    {
        return String.valueOf(aChar).repeat(aWidth).getBytes(US_ASCII);
    }


    private static List<File> fixtures() throws IOException
    {
        List<File> res = new ArrayList<>();
        for (String dir : FIXTURE_DIRS)
        {
            try (Stream<Path> files = Files.list(Path.of(System.getProperty("repoRoot"), dir)))
            {
                files.filter(p -> p.getFileName().toString().endsWith(".xpt")).sorted()
                        .forEach(p -> res.add(p.toFile()));
            }
        }
        return res;
    }
}
