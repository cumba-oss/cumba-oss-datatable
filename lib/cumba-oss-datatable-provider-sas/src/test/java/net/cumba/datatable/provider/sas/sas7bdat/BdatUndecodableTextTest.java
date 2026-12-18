package net.cumba.datatable.provider.sas.sas7bdat;

// OSS-IDENTITY provider-sas: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.io.Property;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.library.ILibraryMember;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * SAS7BDAT text decodes strictly with the declared encoding, or with the "Charset" override, and a
 * mismatch fails the load naming the column, the row (or the metadata field), the charset and where
 * it came from (owner rulings XU-Q1, XU-Q3; PLAN-xpt-undecodable-bytes D9). An unmapped encoding
 * byte reads as strict US-ASCII (XU-Q9 Ⓑ).
 * <p>
 * The fixture {@code undecodable/undecodable_utf8.sas7bdat} (see its README) declares UTF-8 and is
 * all ASCII; each arm patches a copy: {@code CELL-MARK} (TXT, row 700, third page),
 * {@code COLUMN-LBL} (TXT's label), {@code DSLABEL-MARK} (the dataset label), the encoding byte at
 * offset 70.
 */
class BdatUndecodableTextTest
{

    private static final int ENCODING_BYTE = 70;

    @TempDir
    Path tmp;

    private static byte[] fixture() throws IOException
    {
        return Files.readAllBytes(new File(System.getProperty("projectBasedir"),
                "src/test/resources/net/cumba/datatable/provider/sas/sas7bdat/undecodable/"
                        + "undecodable_utf8.sas7bdat").toPath());
    }


    /** Replaces the byte at {@code aIndex} of the only occurrence of {@code aMarker}. */
    private static byte[] patch(byte[] aBytes, String aMarker, int aIndex, int aValue)
    {
        String text = new String(aBytes, StandardCharsets.ISO_8859_1);
        int at = text.indexOf(aMarker);
        assertTrue(at > 0 && text.indexOf(aMarker, at + 1) < 0, aMarker + " occurs once");
        aBytes[at + aIndex] = (byte) aValue;
        return aBytes;
    }


    private URI write(byte[] aBytes) throws IOException
    {
        Path file = Files.createTempFile(tmp, "undecodable", ".sas7bdat");
        Files.write(file, aBytes);
        return file.toUri();
    }


    private static void assertNames(@Nullable String aMessage, String... aTokens)
    {
        String message = String.valueOf(aMessage);
        for (String token : aTokens)
        {
            assertTrue(message.contains(token), "'" + token + "' in: " + message);
        }
    }


    /** Loads on the serial, the parallel-stream or the mmap path ({@code null} = default). */
    private static IDataTable load(URI aUri, Map<Property, String> aProperties,
            @Nullable String aParallel, @Nullable String aMmap)
        throws IOException
    {
        String oldParallel = System.getProperty("bdat.parallel");
        String oldMmap = System.getProperty("bdat.mmap");
        try
        {
            setOrClear("bdat.parallel", aParallel);
            setOrClear("bdat.mmap", aMmap);
            return new BdatTableProvider().provide(aUri, BdatProviderSupplier.FI_BDAT, aProperties);
        }
        finally
        {
            setOrClear("bdat.parallel", oldParallel);
            setOrClear("bdat.mmap", oldMmap);
        }
    }


    private static void setOrClear(String aKey, @Nullable String aValue)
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

    private static final List<String[]> PATHS = List.of(new String[]
    {
            "false", null
    }, new String[]
    {
            null, "false"
    }, new String[]
    {
            null, null
    });

    @Test
    void anUndecodableCellNamesTheSameColumnAndRowOnEveryPath() throws IOException
    {
        URI uri = write(patch(fixture(), "CELL-MARK", 4, 0x92));
        for (String[] path : PATHS)
        {
            IOException e = assertThrows(IOException.class,
                    () -> load(uri, Map.of(), path[0], path[1]),
                    "parallel=" + path[0] + " mmap=" + path[1]);
            assertNames(e.getMessage(), "TXT", "row 700", "UTF-8", "declared encoding", "Charset",
                    "92");
        }
    }


    @Test
    void theCharsetOverrideDecodesTheCellAndReportsConfigured() throws IOException
    {
        URI uri = write(patch(fixture(), "CELL-MARK", 4, 0x92));
        for (String[] path : PATHS)
        {
            IDataTable t = load(uri, Map.of(BdatTableProvider.PROP_CHARSET, "windows-1252"),
                    path[0], path[1]);
            int col = t.getMetaData().getColumnIndex("TXT");
            assertEquals("CELL’MARK", t.getValue(699, col));
            assertEquals("row 1000", t.getValue(999, col));
            assertEquals("CONFIGURED", t.getMetaData().getMetaData("EncodingSource"));
            assertEquals("windows-1252", t.getMetaData().getMetaData("Encoding"));
        }
    }


    @Test
    void theDefaultAndAnOverrideEqualToTheDeclaredReportDeclared() throws IOException
    {
        URI uri = write(fixture());
        assertEquals("DECLARED",
                load(uri, Map.of(), null, null).getMetaData().getMetaData("EncodingSource"));
        assertEquals("DECLARED",
                load(uri,
                        Map.of(BdatTableProvider.PROP_CHARSET, BdatTableProvider.DECLARED_CHARSET),
                        null, null).getMetaData().getMetaData("EncodingSource"));
        assertEquals("DECLARED",
                load(uri, Map.of(BdatTableProvider.PROP_CHARSET, "UTF-8"), null, null).getMetaData()
                        .getMetaData("EncodingSource"));
    }


    @Test
    void anIllegalOrUnsupportedCharsetNameFailsNamingIt() throws IOException
    {
        URI uri = write(fixture());
        IOException unsupported = assertThrows(IOException.class, () -> load(uri,
                Map.of(BdatTableProvider.PROP_CHARSET, "NOT-A-CHARSET"), null, null));
        assertNames(unsupported.getMessage(), "NOT-A-CHARSET", "\"Charset\"");
        IOException illegal = assertThrows(IOException.class,
                () -> load(uri, Map.of(BdatTableProvider.PROP_CHARSET, "not a name!"), null, null));
        assertNames(illegal.getMessage(), "not a name!", "not a legal charset name");
    }


    /** H1: the override reaches a folder-library member and its metadata-only read. */
    @Test
    void theOverrideReachesALibraryMember() throws IOException
    {
        URI uri = write(patch(fixture(), "CELL-MARK", 4, 0x92));
        ILibraryMember member = new FolderMember(uri);
        Map<Property, String> cp1252 = Map.of(BdatTableProvider.PROP_CHARSET, "windows-1252");

        IDataTable t = new BdatTableProvider().provide(member, BdatProviderSupplier.FI_BDAT,
                cp1252);
        assertEquals("CELL’MARK", t.getValue(699, t.getMetaData().getColumnIndex("TXT")));
        DataTableMeta meta = new BdatTableProvider().provideMetaData(member,
                BdatProviderSupplier.FI_BDAT, cp1252);
        assertEquals("CONFIGURED", meta.getMetaData("EncodingSource"));

        assertThrows(IOException.class, () -> new BdatTableProvider().provide(member,
                BdatProviderSupplier.FI_BDAT, Map.of()));
    }


    /** H2: an undecodable column label fails naming the column and the field, not sas-utils. */
    @Test
    void anUndecodableLabelFailsNamingTheColumnAndTheField() throws IOException
    {
        URI uri = write(patch(fixture(), "COLUMN-LBL", 6, 0x92));

        IOException e = assertThrows(IOException.class, () -> load(uri, Map.of(), null, null));
        assertNames(e.getMessage(), "label of variable TXT", "UTF-8", "declared encoding", "92");
        IOException meta = assertThrows(IOException.class, () -> new BdatTableProvider()
                .provideMetaData(uri, BdatProviderSupplier.FI_BDAT, Map.of()));
        assertNames(meta.getMessage(), "label of variable TXT");

        IDataTable t = load(uri, Map.of(BdatTableProvider.PROP_CHARSET, "windows-1252"), null,
                null);
        assertEquals("COLUMN’LBL",
                t.getMetaData().getColumn(t.getMetaData().getColumnIndex("TXT")).getLabel());
    }


    @Test
    void anUndecodableDatasetLabelFailsNamingTheField() throws IOException
    {
        URI uri = write(patch(fixture(), "DSLABEL-MARK", 7, 0x92));

        IOException e = assertThrows(IOException.class, () -> load(uri, Map.of(), null, null));
        assertNames(e.getMessage(), "the dataset label cannot be decoded", "UTF-8", "92");
        assertEquals("DSLABEL’MARK",
                load(uri, Map.of(BdatTableProvider.PROP_CHARSET, "windows-1252"), null, null)
                        .getMetaData().getLabel());
    }


    /**
     * XU-Q9 Ⓑ: with the encoding byte unmapped (0x00) the text reads as strict US-ASCII; a byte of
     * 0x80 or above fails naming the encoding byte, the column and the row; an all-ASCII file opens
     * without any Charset.
     */
    @Test
    void anUnmappedEncodingByteReadsAsStrictAscii() throws IOException
    {
        byte[] ascii = fixture();
        assertEquals(0x14, ascii[ENCODING_BYTE] & 0xFF, "the fixture declares UTF-8");
        ascii[ENCODING_BYTE] = 0x00;
        IDataTable t = load(write(ascii.clone()), Map.of(), null, null);
        assertEquals("CELL-MARK", t.getValue(699, t.getMetaData().getColumnIndex("TXT")));
        assertEquals("DEFAULT", t.getMetaData().getMetaData("EncodingSource"));

        URI bad = write(patch(ascii, "CELL-MARK", 4, 0xE9));
        IOException e = assertThrows(IOException.class, () -> load(bad, Map.of(), null, null));
        assertNames(e.getMessage(), "0x00", "TXT", "row 700", "US-ASCII", "E9", "Charset");
        assertFalse(String.valueOf(e.getMessage()).contains("the file's declared encoding"),
                "no encoding was declared: " + e.getMessage());
    }


    /**
     * The origin of the charset sits in parentheses after its name, and the remedy closes the
     * message; both mention the declared encoding or the "Charset" option, so each is asserted in
     * its own position (XU-P4).
     */
    @Test
    void theMessageNamesWhereTheCharsetCameFromAndTheRemedyThatFits() throws IOException
    {
        URI uri = write(patch(fixture(), "CELL-MARK", 4, 0x92));
        for (String[] path : PATHS)
        {
            String declared = String.valueOf(
                    assertThrows(IOException.class, () -> load(uri, Map.of(), path[0], path[1]))
                            .getMessage());
            assertNames(declared, "charset UTF-8 (the file's declared encoding): bytes 92");
            assertTrue(declared.endsWith(BdatTableProvider.REMEDY_DECLARED), declared);

            String chosen = String.valueOf(assertThrows(IOException.class, () -> load(uri,
                    Map.of(BdatTableProvider.PROP_CHARSET, "UTF-8"), path[0], path[1]))
                            .getMessage());
            assertNames(chosen, "charset UTF-8 (the \"Charset\" option): bytes 92");
            assertTrue(chosen.endsWith(BdatTableProvider.REMEDY_OVERRIDE), chosen);
        }
    }


    /** A column whose name does not decode is named by its 1-based number (D9). */
    @Test
    void anUndecodableColumnNameNamesTheColumnByItsNumber() throws IOException
    {
        URI uri = write(patch(fixture(), "TXT", 2, 0x92));

        IOException e = assertThrows(IOException.class, () -> load(uri, Map.of(), null, null));
        assertNames(e.getMessage(), "undecodable",
                "the name of variable column 2 cannot be decoded", "UTF-8", "92");
        IOException meta = assertThrows(IOException.class, () -> new BdatTableProvider()
                .provideMetaData(uri, BdatProviderSupplier.FI_BDAT, Map.of()));
        assertNames(meta.getMessage(), "the name of variable column 2 cannot be decoded");
    }


    /**
     * RD-T6 (PLAN-bugfix-sas7bdat-reader-p0-differences RD-D2, owner RD-Q1 (a)): a value whose
     * stored field (TXT, 16 bytes) ends inside a multi-byte character - SAS's cut at the column's
     * byte length - loads on every path, the cut character dropped, as SAS's PROC PRINT shows it.
     */
    @Test
    void aValueCutAtTheEndOfItsFieldLoadsWithoutTheCutCharacter() throws IOException
    {
        URI uri = write(patch(patch(fixture(), "CELL-MARK", 14, 0xE2), "CELL-MARK", 15, 0x82));
        for (String[] path : PATHS)
        {
            IDataTable t = load(uri, Map.of(), path[0], path[1]);
            assertEquals("CELL-MARK", t.getValue(699, t.getMetaData().getColumnIndex("TXT")));
        }
    }


    /**
     * The same two bytes followed by blanks are no cut SAS writes: the strict rule stands and the
     * load fails naming them, on every path.
     */
    @Test
    void anUnfinishedCharacterBeforeBlanksStillFails() throws IOException
    {
        URI uri = write(patch(patch(fixture(), "CELL-MARK", 9, 0xE2), "CELL-MARK", 10, 0x82));
        for (String[] path : PATHS)
        {
            IOException e = assertThrows(IOException.class,
                    () -> load(uri, Map.of(), path[0], path[1]));
            assertNames(e.getMessage(), "TXT", "row 700", "UTF-8", "E2 82");
            assertFalse(String.valueOf(e.getMessage()).contains("truncated"), e.getMessage());
        }
    }


    /**
     * The tolerance holds only under the declared charset (RD-D2, review MED-2): a "Charset" option
     * equal to the declared UTF-8 keeps it; a file declaring windows-1252 (byte 70 = 0x3E) read
     * with "Charset" UTF-8 fails on the same cut bytes, naming them - SAS cuts in the declared
     * encoding, so under another one a cut-looking tail is the wrong charset.
     */
    @Test
    void theCutIsDroppedOnlyUnderTheDeclaredCharset() throws IOException
    {
        byte[] cut = patch(patch(fixture(), "CELL-MARK", 14, 0xE2), "CELL-MARK", 15, 0x82);
        IDataTable same = load(write(cut.clone()), Map.of(BdatTableProvider.PROP_CHARSET, "UTF-8"),
                null, null);
        assertEquals("CELL-MARK", same.getValue(699, same.getMetaData().getColumnIndex("TXT")));

        byte[] wlatin1 = cut.clone();
        wlatin1[ENCODING_BYTE] = 0x3E;
        URI other = write(wlatin1);
        IOException e = assertThrows(IOException.class,
                () -> load(other, Map.of(BdatTableProvider.PROP_CHARSET, "UTF-8"), null, null));
        assertNames(e.getMessage(), "TXT", "row 700", "UTF-8", "E2 82", "probably truncated");
    }


    /** The metadata-only read adopts the "Charset" option as a load does. */
    @Test
    void theMetadataReadDecodesWithTheCharsetOption() throws IOException
    {
        URI uri = write(patch(fixture(), "COLUMN-LBL", 6, 0x92));

        DataTableMeta meta = new BdatTableProvider().provideMetaData(uri,
                BdatProviderSupplier.FI_BDAT,
                Map.of(BdatTableProvider.PROP_CHARSET, "windows-1252"));

        assertEquals("COLUMN’LBL", meta.getColumn(meta.getColumnIndex("TXT")).getLabel());
        assertEquals("CONFIGURED", meta.getMetaData("EncodingSource"));
        assertEquals("windows-1252", meta.getMetaData("Encoding"));
    }


    @Test
    void theCharsetIsTheOneOptionOfAFileAndOfALibraryMember() throws IOException
    {
        URI uri = write(fixture());
        BdatTableProvider provider = new BdatTableProvider();
        assertEquals(List.of(BdatTableProvider.PROP_CHARSET),
                provider.getProviderProperties(uri, BdatProviderSupplier.FI_BDAT));
        assertEquals(List.of(BdatTableProvider.PROP_CHARSET), provider
                .getProviderProperties(new FolderMember(uri), BdatProviderSupplier.FI_BDAT));
    }


    @Test
    void aMessageNamesTheFileByTheLastSegmentOfItsUri()
    {
        assertEquals("dm.sas7bdat",
                BdatTableProvider.sourceLabel(URI.create("file:///study/sdtm/dm.sas7bdat")));
        assertEquals("dm.sas7bdat",
                BdatTableProvider.sourceLabel(URI.create("http://h/dm.sas7bdat")));
        // an opaque URI has no path: the URI itself
        assertEquals("urn:study:dm", BdatTableProvider.sourceLabel(URI.create("urn:study:dm")));
    }


    /** {@code -Dbdat.parallel=false} (any case) selects the serial loop; anything else does not. */
    @Test
    void theParallelLoaderIsOnUnlessTheSwitchSaysFalse()
    {
        String old = System.getProperty("bdat.parallel");
        try
        {
            System.clearProperty("bdat.parallel");
            assertTrue(BdatTableProvider.isParallelEnabled());
            System.setProperty("bdat.parallel", "FALSE");
            assertFalse(BdatTableProvider.isParallelEnabled());
            System.setProperty("bdat.parallel", "false");
            assertFalse(BdatTableProvider.isParallelEnabled());
            System.setProperty("bdat.parallel", "true");
            assertTrue(BdatTableProvider.isParallelEnabled());
        }
        finally
        {
            setOrClear("bdat.parallel", old);
        }
    }

    /** A member of a folder library: the provider loads it through its URI. */
    private record FolderMember(URI uri) implements ILibraryMember
    {

        @Override
        public String getName()
        {
            return "UNDEC";
        }


        @Override
        public String getLabel()
        {
            return "";
        }


        @Override
        public URI getUri()
        {
            return uri;
        }


        @Override
        public IDataTableLibrary getLibrary()
        {
            throw new UnsupportedOperationException("not needed to load the member");
        }
    }
}
