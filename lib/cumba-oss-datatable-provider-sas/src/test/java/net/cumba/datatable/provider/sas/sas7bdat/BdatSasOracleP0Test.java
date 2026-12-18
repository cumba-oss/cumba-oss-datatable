package net.cumba.datatable.provider.sas.sas7bdat;

// OSS-IDENTITY provider-sas: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.sasutils.bdat.DatasetBdat;
import net.cumba.sasutils.bdat.ObservationIteratorBdat2;
import net.cumba.sasutils.bdat.ParserBdat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * SAS7BDAT members SAS 9.4 M7 wrote, read through {@link BdatTableProvider} as SAS reads them
 * ({@code sas-oracle-p0/}: byte copies of the master fixtures in {@code cumba-sas-utils}, whose
 * {@code README.md} is their provenance record).
 *
 * <ul>
 * <li>A value SAS cut at its column's byte length mid-character ({@code trunc}, {@code $4} of
 * {@code 'Ä€'} stored {@code C3 84 E2 82}) opens, and shows what SAS's {@code PROC PRINT} shows:
 * the text before the cut ({@code rd_m1_print_trunc.csv}) - on the serial, parallel and mmap paths,
 * and in a big-endian UTF-8 member ({@code hputf8}).</li>
 * <li>A big-endian member declares the encoding of its byte 70 ({@code bigend}, {@code bigend2},
 * {@code solaris}: latin1, as SAS reports) - it was read as US-ASCII.</li>
 * <li>An encrypted member fails naming the file and saying it is encrypted.</li>
 * </ul>
 */
class BdatSasOracleP0Test
{

    private static final String DIR = "sas-oracle-p0/";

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

    /** {@code trunc}'s values are SAS's {@code PROC PRINT} on every load path. */
    @Test
    void aValueSasCutMidCharacterOpensAsSasShowsIt() throws IOException
    {
        List<String> sas = printedValues();
        assertEquals(List.of("Ä", "abc", "日"), sas, "SAS's PROC PRINT of trunc");
        Path file = materialise("trunc");
        for (String[] mode : PATHS)
        {
            IDataTable table = load(file, mode[0], mode[1]);
            assertEquals(sas, column(table, 1), "parallel=" + mode[0] + ", mmap=" + mode[1]);
        }
    }


    /**
     * The same cut values in a big-endian member written with {@code ENCODING=UTF8}: SAS stores the
     * same bytes ({@code rd_values.csv}), and they read the same.
     */
    @Test
    void aBigEndianUtf8MemberWithCutValuesOpens() throws IOException
    {
        List<String> stored = new ArrayList<>();
        for (String[] cells : csv("rd_values.csv"))
        {
            if (cells[0].equals("hputf8") && cells[2].length() == 8)
            {
                stored.add(cells[2]);
            }
        }
        assertEquals(List.of("C384E282", "61626320", "E697A5E6"), stored);

        IDataTable table = new BdatTableProvider().provide(materialise("hputf8").toUri(),
                BdatProviderSupplier.FI_BDAT);

        assertEquals(printedValues(), column(table, 1));
        assertEquals("UTF-8", table.getMetaData().getMetaData("Encoding"));
        assertEquals("DECLARED", table.getMetaData().getMetaData("EncodingSource"));
    }


    /**
     * {@code bigend2} (big-endian, latin1, non-ASCII text and label) opens with SAS's values and
     * label ({@code corpus_bigend2.tsv}, {@code columns-all.tsv}); it was refused as US-ASCII.
     */
    @Test
    void aBigEndianLatin1MemberReadsAsSas() throws IOException
    {
        List<String> sas = new ArrayList<>();
        for (String[] cells : tsv("corpus_bigend2.tsv"))
        {
            if (cells[1].equals("s"))
            {
                sas.add(cells[5]);
            }
        }
        IDataTable table = new BdatTableProvider().provide(materialise("bigend2").toUri(),
                BdatProviderSupplier.FI_BDAT);

        assertEquals(List.of("naïve café", "ÄÖÜß", "plain"), sas);
        assertEquals(sas, column(table, 1));
        assertEquals(sasLabel("BIGEND2", "s"), table.getMetaData().getColumn(1).getLabel());
        assertEquals("ISO-8859-1", table.getMetaData().getMetaData("Encoding"));
        assertEquals("DECLARED", table.getMetaData().getMetaData("EncodingSource"));
    }


    /** The metadata of the other big-endian latin1 members: SAS's encoding, declared. */
    @ParameterizedTest(name = "{0}")
    @CsvSource(
    {
            "bigend", "solaris"
    })
    void aBigEndianMemberDeclaresItsByte70Encoding(String aMember) throws IOException
    {
        DataTableMeta meta = new BdatTableProvider().provideMetaData(materialise(aMember).toUri(),
                BdatProviderSupplier.FI_BDAT);

        assertEquals("ISO-8859-1", meta.getMetaData("Encoding"), aMember);
        assertEquals("DECLARED", meta.getMetaData("EncodingSource"), aMember);
    }


    /**
     * The dropped tails are counted per column, and the provider logs them in one DEBUG line per
     * member (RD-Q1 (a): silent in the data, visible for diagnosis): {@code trunc}'s column
     * {@code c} has two - rows 1 and 3; row 2 is ASCII.
     */
    @Test
    void theDroppedTailsAreCountedAndLoggedPerMember() throws IOException
    {
        Path file = materialise("trunc");
        DatasetBdat bdat = new ParserBdat().parseDataset(file.toFile());
        BdatVarParser tolerant = new BdatVarParser(bdat.getVariables().get(1),
                StandardCharsets.UTF_8, bdat.getByteOrder().getByteOrder(), true);
        List<String> values = new ArrayList<>();
        try (InputStream in = Files.newInputStream(file))
        {
            ObservationIteratorBdat2 rows = new ObservationIteratorBdat2(bdat, in);
            while (rows.hasNext())
            {
                // the parser decodes the whole field; the table loader right-trims it
                values.add(tolerant.parseString(rows.next()).stripTrailing());
            }
        }
        assertEquals(printedValues(), values);
        assertEquals(2, tolerant.getCutTails());

        java.util.logging.Logger jul = java.util.logging.Logger
                .getLogger(BdatTableProvider.class.getName());
        List<java.util.logging.LogRecord> records = new ArrayList<>();
        java.util.logging.Handler handler = new java.util.logging.Handler()
        {

            @Override
            public void publish(java.util.logging.LogRecord aRecord)
            {
                records.add(aRecord);
            }


            @Override
            public void flush()
            {
                // nothing buffered
            }


            @Override
            public void close()
            {
                // nothing held
            }
        };
        java.util.logging.Level level = jul.getLevel();
        jul.setLevel(java.util.logging.Level.ALL);
        jul.addHandler(handler);
        try
        {
            load(file, "false", "false");
        }
        finally
        {
            jul.removeHandler(handler);
            jul.setLevel(level);
        }
        List<List<Object>> cutLines = records.stream()
                .filter(r -> String.valueOf(r.getMessage()).contains("dropped the cut"))
                .map(r -> List.of(r.getParameters())).toList();
        assertEquals(List.of(List.of("trunc.sas7bdat", 2L, "c: 2")), cutLines.stream()
                .map(l -> List.of(l.get(0), l.get(1), String.valueOf(l.get(2)))).toList());
    }


    /** An encrypted member fails naming the file, the kind and what it needs. */
    @ParameterizedTest(name = "{0}")
    @CsvSource(
    {
            "encrypt, ENCRYPT=YES, password", "aes, ENCRYPT=AES, key",
            "hpenc, ENCRYPT=YES, password", "w32aes, ENCRYPT=AES, key"
    })
    void anEncryptedMemberFailsSayingSo(String aMember, String aOption, String aNeeds)
        throws IOException
    {
        Path file = materialise(aMember);
        for (String[] mode : PATHS)
        {
            IOException e = assertThrows(IOException.class, () -> load(file, mode[0], mode[1]));
            assertMessage(e, aMember, aOption, aNeeds);
        }
        IOException meta = assertThrows(IOException.class, () -> new BdatTableProvider()
                .provideMetaData(file.toUri(), BdatProviderSupplier.FI_BDAT));
        assertMessage(meta, aMember, aOption, aNeeds);
    }

    // ------------------------------------------------------------------ helpers


    private static void assertMessage(IOException aFailure, String aMember, String aOption,
            String aNeeds)
    {
        String message = String.valueOf(aFailure.getMessage());
        assertTrue(message.contains(aMember + ".sas7bdat") && message.contains("encrypted")
                && message.contains(aOption) && message.contains(aNeeds), message);
    }


    /** SAS's {@code PROC PRINT} of {@code trunc}, column {@code c} (ODS CSV). */
    private static List<String> printedValues()
    {
        List<String> values = new ArrayList<>();
        for (String[] cells : csv("rd_m1_print_trunc.csv"))
        {
            values.add(cells[2].replace("\"", ""));
        }
        return values;
    }


    private static String sasLabel(String aMember, String aColumn)
    {
        for (String[] cells : tsv("columns-all.tsv"))
        {
            if (cells[1].equals(aMember) && cells[3].equals(aColumn))
            {
                return cells[7];
            }
        }
        throw new AssertionError("SAS reports no column " + aMember + "." + aColumn);
    }


    private static List<String> column(IDataTable aTable, int aColumn)
    {
        List<String> values = new ArrayList<>();
        for (int r = 0; r < aTable.getRowCount(); r++)
        {
            values.add(String.valueOf(aTable.getValue(r, aColumn)));
        }
        return values;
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


    /** A CSV of SAS's output, header dropped; these files hold no comma inside a field. */
    private static List<String[]> csv(String aName)
    {
        return lines(aName).stream().map(l -> l.split(",", -1)).toList();
    }


    private static List<String[]> tsv(String aName)
    {
        return lines(aName).stream().map(l -> l.split("\t", -1)).toList();
    }


    private static List<String> lines(String aName)
    {
        try (InputStream in = open(aName))
        {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("﻿", "").lines()
                    .skip(1).filter(l -> !l.isBlank()).toList();
        }
        catch (IOException e)
        {
            throw new AssertionError(e);
        }
    }


    private static InputStream open(String aName)
    {
        InputStream in = BdatSasOracleP0Test.class.getResourceAsStream(DIR + aName);
        assertNotNull(in, "fixture missing: " + DIR + aName);
        return in;
    }

}
