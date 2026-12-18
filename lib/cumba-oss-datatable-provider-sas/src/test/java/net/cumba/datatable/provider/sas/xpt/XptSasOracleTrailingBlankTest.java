package net.cumba.datatable.provider.sas.xpt;

// OSS-IDENTITY provider-sas: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.help.URIHelper;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryMember;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Multi-record XPORT members whose last rows are blank, through the XPT providers, against SAS's
 * {@code %XPT2LOC} ({@code sas-oracle-trailing-blank/}: byte copies of the master fixtures in
 * {@code cumba-sas-utils}, whose README is their provenance record).
 *
 * <p>
 * The header's record count, the rows a load reads and {@code %XPT2LOC}'s count agree on every
 * member (TS-140's padding rule). SAS's {@code LIBNAME XPORT} engine reads some of these members
 * differently because it drops records or reads past the member - a known SAS defect, not followed
 * (owner ruling TB-Q1 (a), 2026-12-18). Pins: the reader was right; the plan's planted controls
 * carry their strength.
 * </p>
 */
class XptSasOracleTrailingBlankTest
{

    private static final String DIR = "sas-oracle-trailing-blank/";

    @TempDir
    Path dir;

    /**
     * TB-T3: for every member of the 13 grid files, through the file and the library provider, the
     * header's record count = the rows loaded = {@code %XPT2LOC}'s count.
     */
    @Test
    void everyGridMemberStatesAndLoadsXpt2locsRowCount() throws IOException
    {
        Map<String, Map<String, Long>> files = new LinkedHashMap<>();
        for (String[] cells : csv("grid-counts.csv"))
        {
            files.computeIfAbsent("tb_l" + cells[1] + ".xpt", k -> new LinkedHashMap<>())
                    .put(cells[0], Long.valueOf(cells[6]));
        }
        assertEquals(13, files.size());
        Map<String, Long> expected = new LinkedHashMap<>();
        Map<String, Long> header = new LinkedHashMap<>();
        Map<String, Long> loaded = new LinkedHashMap<>();
        Map<String, Long> throughLibrary = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Long>> file : files.entrySet())
        {
            expected.putAll(file.getValue());
            for (String name : file.getValue().keySet())
            {
                URI uri = member(file.getKey(), name);
                header.put(name, new XptTableProvider()
                        .provideMetaData(uri, XptProviderSupplier.FI_XPT).getRowCount());
                loaded.put(name, new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT)
                        .getRowCount());
            }
            throughLibrary.putAll(libraryCounts(file.getKey()));
        }
        assertEquals(273, expected.size());
        assertEquals(expected, header, "the header's count");
        assertEquals(expected, loaded, "the rows loaded");
        assertEquals(expected, throughLibrary, "through the library");
    }


    /**
     * TB-T4: {@code tb_demo.xpt} through both providers - every value as {@code %XPT2LOC} reads it
     * ({@code tb3_rows.csv}, decoded and right-trimmed): {@code y} in {@code LOSS} row 4, {@code z}
     * in row 10, {@code x} in {@code PAST} row 7, where SAS wrote them.
     */
    @Test
    void theDemoMembersReadAsXpt2locReadsThem() throws IOException
    {
        Map<String, List<List<String>>> xpt2loc = new LinkedHashMap<>();
        for (String[] cells : csv("tb3_rows.csv"))
        {
            if ("xpt2loc".equals(cells[0]))
            {
                List<String> row = new ArrayList<>();
                for (String hex : cells[3].split("/", -1))
                {
                    row.add(new String(HexFormat.of().parseHex(hex), StandardCharsets.UTF_8)
                            .stripTrailing());
                }
                xpt2loc.computeIfAbsent(cells[1], k -> new ArrayList<>()).add(row);
            }
        }
        assertEquals("y", xpt2loc.get("LOSS").get(3).get(1));
        assertEquals("z", xpt2loc.get("LOSS").get(9).get(0));
        assertEquals("x", xpt2loc.get("PAST").get(6).get(1));

        try (IDataTableLibrary library = new XptLibraryProvider()
                .provide(materialise("tb_demo.xpt").toUri(), XptProviderSupplier.FI_XPT, Map.of()))
        {
            for (Map.Entry<String, List<List<String>>> m : xpt2loc.entrySet())
            {
                assertEquals(m.getValue(), rows(new XptTableProvider()
                        .provide(member("tb_demo.xpt", m.getKey()), XptProviderSupplier.FI_XPT)),
                        m.getKey());
                XptLibraryMember libraryMember = ((XptLibrary) library).getMembers()
                        .filter(x -> x.getName().equals(m.getKey())).findFirst().orElseThrow();
                assertEquals(m.getValue(), rows(new XptTableProvider().provide(libraryMember,
                        XptProviderSupplier.FI_XPT, Map.of())), m.getKey() + " (library)");
            }
        }
    }

    // ------------------------------------------------------------------ helpers


    private static List<List<String>> rows(IDataTable aTable)
    {
        List<List<String>> rows = new ArrayList<>();
        for (int r = 0; r < aTable.getRowCount(); r++)
        {
            List<String> row = new ArrayList<>();
            for (int c = 0; c < aTable.getColumnCount(); c++)
            {
                row.add(String.valueOf(aTable.getValue(r, c)));
            }
            rows.add(row);
        }
        return rows;
    }


    private Map<String, Long> libraryCounts(String aFile) throws IOException
    {
        Map<String, Long> counts = new LinkedHashMap<>();
        try (IDataTableLibrary library = new XptLibraryProvider()
                .provide(materialise(aFile).toUri(), XptProviderSupplier.FI_XPT, Map.of()))
        {
            for (XptLibraryMember m : ((XptLibrary) library).getMembers().toList())
            {
                counts.put(m.getName(), new XptTableProvider()
                        .provide(m, XptProviderSupplier.FI_XPT, Map.of()).getRowCount());
            }
        }
        return counts;
    }


    private URI member(String aFile, String aMember) throws IOException
    {
        return URIHelper.replaceFragment(materialise(aFile).toUri(), aMember);
    }


    private Path materialise(String aFile) throws IOException
    {
        Path file = dir.resolve(aFile);
        if (!Files.exists(file))
        {
            try (InputStream in = open(aFile))
            {
                Files.write(file, in.readAllBytes());
            }
        }
        return file;
    }


    /** A CSV of SAS's output, header row dropped; the files hold no quoted field. */
    private static List<String[]> csv(String aName) throws IOException
    {
        try (InputStream in = open(aName))
        {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1)
                    .filter(l -> !l.isBlank()).map(l -> l.split(",", -1)).toList();
        }
    }


    private static InputStream open(String aName)
    {
        InputStream in = XptSasOracleTrailingBlankTest.class.getResourceAsStream(DIR + aName);
        assertNotNull(in, "fixture missing: " + DIR + aName);
        return in;
    }
}
