package net.cumba.datatable.provider.sas.sas7bdat;

// OSS-IDENTITY provider-sas: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * SAS-written files whose metadata {@code PROC DATASETS MODIFY} moved to an AMD page after the data
 * pages (FR-D14, PLAN-bdat-amd-page-labels): the provider reads the source a second time for that
 * text, on the metadata-only path and on every load path, and shows the column names, labels,
 * display formats and table label SAS reports ({@code sas-oracle-amd/*.csv}, SAS's own output of
 * the run that wrote the files; provenance in the directory's README).
 */
class BdatTrailingAmdPageTest
{

    private static final String DIR = "sas-oracle-amd/";

    /** The three load paths, as {@code {bdat.parallel, bdat.mmap}}. */
    private static final String[][] PATHS =
    {
            {
                    "false", "false"
            },
            {
                    "true", "false"
            },
            {
                    "true", "true"
            }
    };

    @TempDir
    Path dir;

    @ParameterizedTest
    @ValueSource(strings =
    {
            "amd_all_p8k", "amd_labels_pdef", "amd_formats_p8k", "amd_base_p8k"
    })
    void metadataOnlyPath_showsWhatSasReports(String aMember) throws IOException
    {
        DataTableMeta meta = new BdatTableProvider().provideMetaData(materialise(aMember).toUri(),
                null);
        assertMetaAsSas(aMember, meta, aMember + " (metadata only)");
    }


    @ParameterizedTest
    @ValueSource(strings =
    {
            "amd_all_p8k", "amd_labels_pdef", "amd_formats_p8k", "amd_base_p8k"
    })
    void everyLoadPath_showsWhatSasReports_andSasRows(String aMember) throws IOException
    {
        List<String[]> sample = csv("fr-d14-amd-rows-sample.csv");
        Path file = materialise(aMember);
        for (String[] mode : PATHS)
        {
            String where = aMember + " (parallel=" + mode[0] + ", mmap=" + mode[1] + ")";
            IDataTable table = load(file, mode[0], mode[1]);
            assertMetaAsSas(aMember, table.getMetaData(), where);
            assertEquals(5000, table.getRowCount(), where + ": rows");
            for (String[] row : sample)
            {
                long r = Long.parseLong(row[0]) - 1;
                List<String> got = new ArrayList<>();
                for (int c = 0; c < 12; c++)
                {
                    got.add(cell(table.getValue(r, c)));
                }
                assertEquals(List.of(row).subList(1, row.length), got, where + ": row " + row[0]);
            }
        }
    }


    private static void assertMetaAsSas(String aMember, DataTableMeta aMeta, String aWhere)
    {
        List<String[]> columns = new ArrayList<>();
        for (String[] c : csv("fr-d14-amd-columns.csv"))
        {
            if (c[0].equalsIgnoreCase(aMember))
            {
                columns.add(c);
            }
        }
        assertEquals(columns.size(), aMeta.getColumnCount(), aWhere + ": columns");
        for (int i = 0; i < columns.size(); i++)
        {
            String[] sas = columns.get(i);
            DataTableColumnMeta col = aMeta.getColumn(i);
            String at = aWhere + " column " + (i + 1);
            assertEquals(sas[2], col.getName(), at + ": name");
            assertEquals(sas[6].isEmpty() ? null : sas[6], col.getDisplayFormat(), at + ": format");
            assertEquals(sas.length <= 8 || sas[8].isEmpty() ? null : sas[8], col.getLabel(),
                    at + ": label");
        }
        String label = csv("fr-d14-amd-tables.csv").stream()
                .filter(t -> t[0].equalsIgnoreCase(aMember)).findFirst().orElseThrow()[14];
        if (label.isEmpty())
        {
            assertNull(aMeta.getLabel(), aWhere + ": table label");
        }
        else
        {
            assertEquals(label, aMeta.getLabel(), aWhere + ": table label");
        }
    }


    /** A cell as SAS's sample lists it: a numeric's IEEE bits ({@code HEX16.}), text trimmed. */
    private static String cell(Object aValue)
    {
        if (aValue instanceof Number n)
        {
            return String.format(Locale.ROOT, "%016X", Double.doubleToRawLongBits(n.doubleValue()));
        }
        return aValue == null ? "" : aValue.toString().strip();
    }


    private static IDataTable load(Path aFile, String aParallel, String aMmap) throws IOException
    {
        String oldParallel = System.getProperty("bdat.parallel");
        String oldMmap = System.getProperty("bdat.mmap");
        try
        {
            System.setProperty("bdat.parallel", aParallel);
            System.setProperty("bdat.mmap", aMmap);
            return new BdatTableProvider().provide(aFile.toUri(), BdatProviderSupplier.FI_BDAT);
        }
        finally
        {
            restore("bdat.parallel", oldParallel);
            restore("bdat.mmap", oldMmap);
        }
    }


    private static void restore(String aKey, String aValue)
    {
        if (aValue == null)
        {
            System.clearProperty(aKey);
        }
        else
        {
            System.setProperty(aKey, aValue);
        }
    }


    private Path materialise(String aMember) throws IOException
    {
        Path file = dir.resolve(aMember + ".sas7bdat");
        if (!Files.exists(file))
        {
            try (InputStream raw = open(aMember + ".sas7bdat.gz");
                    InputStream in = new GZIPInputStream(raw))
            {
                Files.write(file, in.readAllBytes());
            }
        }
        return file;
    }


    /** A CSV of SAS's output (UTF-8 with a byte order mark), header row dropped. */
    private static List<String[]> csv(String aName)
    {
        try (InputStream in = open(aName))
        {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            List<String[]> rows = new ArrayList<>();
            text.lines().skip(1).filter(l -> !l.isBlank()).forEach(l -> rows.add(split(l)));
            return rows;
        }
        catch (IOException e)
        {
            throw new AssertionError(e);
        }
    }


    /** CSV split honouring double quotes; trailing empty fields kept. */
    private static String[] split(String aLine)
    {
        List<String> f = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < aLine.length(); i++)
        {
            char ch = aLine.charAt(i);
            if (ch == '"')
            {
                quoted = !quoted;
            }
            else if (ch == ',' && !quoted)
            {
                f.add(sb.toString());
                sb.setLength(0);
            }
            else
            {
                sb.append(ch);
            }
        }
        f.add(sb.toString());
        return f.toArray(new String[0]);
    }


    private static InputStream open(String aName)
    {
        InputStream in = BdatTrailingAmdPageTest.class.getResourceAsStream(DIR + aName);
        assertNotNull(in, "fixture missing: " + DIR + aName);
        return in;
    }
}
