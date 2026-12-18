package net.cumba.datatable.provider.sas.xpt;

// OSS-IDENTITY provider-sas: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.help.URIHelper;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryMember;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryProvider;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The XPT provider on files SAS 9.4 M7 wrote, against SAS's own reading of the same files
 * ({@code sas-oracle-p0/}: byte copies of the master fixtures in {@code cumba-sas-utils}, whose
 * {@code README.md} is their provenance record).
 *
 * <p>
 * {@code t1_v5.xpt#NUM} holds SAS's numbers at 8, 3 and 5 bytes, among them the value SAS writes
 * for {@code 1e76} and {@code 1e300} (clamped to the IBM maximum {@code 7FFFFFFFFFFFFFFF}), which
 * SAS reads as {@code 4FAFFFFFFFFFFFFF}: the conversion truncates the 56-bit mantissa to 53 bits,
 * as SAS does, and does not round it. {@code blank.xpt} and the character members of
 * {@code t1_v5.xpt} hold blank rows; an all-blank member of one record reads 1 row, as in SAS.
 * </p>
 */
class XptSasOracleP0Test
{

    private static final String DIR = "sas-oracle-p0/";

    @TempDir
    Path dir;

    /** Every cell of {@code NUM} through the file provider: SAS's bits or SAS's missing kind. */
    @Test
    void theNumericMemberReadsSasValuesThroughTheTableProvider() throws IOException
    {
        IDataTable table = new XptTableProvider().provide(member("t1_v5.xpt", "NUM"),
                XptProviderSupplier.FI_XPT);
        assertNumAsSas(table, "table provider");
    }


    /** The same through a library member. */
    @Test
    void theNumericMemberReadsSasValuesThroughTheLibraryProvider() throws IOException
    {
        try (IDataTableLibrary library = new XptLibraryProvider()
                .provide(materialise("t1_v5.xpt").toUri(), XptProviderSupplier.FI_XPT, Map.of()))
        {
            XptLibraryMember num = ((XptLibrary) library).getMembers()
                    .filter(m -> m.getName().equals("NUM")).findFirst().orElseThrow();
            IDataTable table = new XptTableProvider().provide(num, XptProviderSupplier.FI_XPT,
                    Map.of());
            assertNumAsSas(table, "library member");
        }
    }


    /**
     * The row counts SAS reads, through both providers: every member of {@code blank.xpt}
     * ({@code m14_blank_sas.csv}) and the character members of {@code t1_v5.xpt}
     * ({@code m13_back_chr.csv}, one line per row).
     */
    @Test
    void theRowCountsAreSasCounts() throws IOException
    {
        Map<String, Long> blank = new LinkedHashMap<>();
        for (String[] cells : csv("m14_blank_sas.csv"))
        {
            blank.put(cells[0].toUpperCase(Locale.ROOT), Long.valueOf(cells[1]));
        }
        Map<String, Long> chr = new LinkedHashMap<>();
        for (String[] cells : csv("m13_back_chr.csv"))
        {
            chr.merge(cells[0].toUpperCase(Locale.ROOT), 1L, Long::sum);
        }
        assertEquals(5, blank.size());
        assertEquals(6, chr.size());

        assertEquals(blank, tableCounts("blank.xpt", blank));
        assertEquals(blank, libraryCounts("blank.xpt", blank));
        assertEquals(chr, tableCounts("t1_v5.xpt", chr));
        assertEquals(chr, libraryCounts("t1_v5.xpt", chr));
    }


    /**
     * Members without variables: SAS writes them with an empty data section and reads 0 rows
     * ({@code zv_counts_direct.csv}). The metadata read states SAS's 0 records; a load, through the
     * file and the library provider, fails naming the member - a table needs a column - instead of
     * returning rows without end (the reader's old reading of a member before another) or an
     * unrelated parser error. The member after one reads its row. Bounded, so it fails rather than
     * hangs.
     */
    @Test
    void membersWithoutVariablesReadAsSasReadsThem()
    {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () ->
        {
            List<String[]> sas = csv("zv_counts_direct.csv");
            assertEquals(12, sas.size());
            // a plain file URI opens the file's first member: zv_z0_mid.xpt's Z0, named as such
            IOException plain = assertThrows(IOException.class, () -> new XptTableProvider()
                    .provide(materialise("zv_z0_mid.xpt").toUri(), XptProviderSupplier.FI_XPT));
            assertTrue(String.valueOf(plain.getMessage()).contains("zv_z0_mid.xpt#Z0"),
                    plain.getMessage());
            for (String[] cells : sas)
            {
                String name = cells[1].toUpperCase(Locale.ROOT);
                long rows = Long.parseLong(cells[2]);
                URI uri = member(cells[0] + ".xpt", name);
                String where = cells[0] + "#" + name;
                assertEquals(
                        rows, new XptTableProvider()
                                .provideMetaData(uri, XptProviderSupplier.FI_XPT).getRowCount(),
                        where);
                if (name.startsWith("Z"))
                {
                    assertEquals(0, rows, where);
                    IOException e = assertThrows(IOException.class,
                            () -> new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT),
                            where);
                    String named = cells[0] + ".xpt#" + name;
                    assertTrue(String.valueOf(e.getMessage()).contains(named)
                            && e.getMessage().contains("no variables"), e.getMessage());
                    try (IDataTableLibrary library = new XptLibraryProvider().provide(
                            materialise(cells[0] + ".xpt").toUri(), XptProviderSupplier.FI_XPT,
                            Map.of()))
                    {
                        XptLibraryMember m = ((XptLibrary) library).getMembers()
                                .filter(x -> x.getName().equals(name)).findFirst().orElseThrow();
                        IOException fromLibrary = assertThrows(IOException.class,
                                () -> new XptTableProvider().provide(m, XptProviderSupplier.FI_XPT,
                                        Map.of()),
                                where);
                        assertTrue(
                                String.valueOf(fromLibrary.getMessage()).contains(named)
                                        && fromLibrary.getMessage().contains("no variables"),
                                fromLibrary.getMessage());
                    }
                }
                else
                {
                    assertEquals(Map.of(name, rows),
                            tableCounts(cells[0] + ".xpt", Map.of(name, rows)), where);
                }
            }
        });
    }

    // ------------------------------------------------------------------ helpers


    private static void assertNumAsSas(IDataTable aTable, String aRoute)
    {
        List<String[]> sas = csv("m13_back_num.csv");
        assertEquals(sas.size(), aTable.getRowCount(), aRoute + ": rows");
        for (int r = 0; r < sas.size(); r++)
        {
            for (int c = 1; c <= 3; c++)
            {
                String expected = sas.get(r)[c];
                Object value = aTable.getValue(r, c);
                String where = aRoute + ": ID " + sas.get(r)[0] + " column " + c;
                if (expected.length() == 16)
                {
                    assertInstanceOf(Double.class, value, where);
                    assertEquals(expected, hex(Double.doubleToRawLongBits((Double) value)), where);
                }
                else
                {
                    assertEquals(missing(expected), value, where);
                }
            }
        }
    }


    /** SAS's {@code put(x, 1.)} of a missing value: {@code .}, {@code _} or the letter. */
    private static MissingValue missing(String aSas)
    {
        return switch (aSas)
        {
        case "." -> MissingValue.MIS;
        case "_" -> MissingValue.MIS__;
        default -> MissingValue.forValue(MissingValue.MIS_A.getValue() + aSas.charAt(0) - 'A');
        };
    }


    private Map<String, Long> tableCounts(String aFile, Map<String, Long> aMembers)
        throws IOException
    {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String name : aMembers.keySet())
        {
            counts.put(name, new XptTableProvider()
                    .provide(member(aFile, name), XptProviderSupplier.FI_XPT).getRowCount());
        }
        return counts;
    }


    private Map<String, Long> libraryCounts(String aFile, Map<String, Long> aMembers)
        throws IOException
    {
        Map<String, Long> counts = new LinkedHashMap<>();
        try (IDataTableLibrary library = new XptLibraryProvider()
                .provide(materialise(aFile).toUri(), XptProviderSupplier.FI_XPT, Map.of()))
        {
            for (XptLibraryMember m : ((XptLibrary) library).getMembers().toList())
            {
                if (aMembers.containsKey(m.getName()))
                {
                    counts.put(m.getName(), new XptTableProvider()
                            .provide(m, XptProviderSupplier.FI_XPT, Map.of()).getRowCount());
                }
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
    private static List<String[]> csv(String aName)
    {
        try (InputStream in = open(aName))
        {
            List<String[]> rows = new ArrayList<>();
            new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1)
                    .filter(l -> !l.isBlank()).forEach(l -> rows.add(l.split(",", -1)));
            return rows;
        }
        catch (IOException e)
        {
            throw new AssertionError(e);
        }
    }


    private static InputStream open(String aName)
    {
        InputStream in = XptSasOracleP0Test.class.getResourceAsStream(DIR + aName);
        assertNotNull(in, "fixture missing: " + DIR + aName);
        return in;
    }


    private static String hex(long aBits)
    {
        byte[] bytes = new byte[Long.BYTES];
        for (int i = 0; i < bytes.length; i++)
        {
            bytes[i] = (byte) (aBits >>> (Long.SIZE - Byte.SIZE * (i + 1)));
        }
        return HexFormat.of().withUpperCase().formatHex(bytes);
    }
}
