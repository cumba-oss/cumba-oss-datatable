package net.cumba.datatable.provider.sas.xpt;

import static java.nio.charset.StandardCharsets.US_ASCII;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
