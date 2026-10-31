package net.cumba.datatable.provider.sas.xpt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryMember;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The charset a caller chooses must reach the decoder. An XPT file records no encoding, so
 * {@link XptTableProvider#PROP_CHARSET} is the only way to read a non-ASCII file correctly, and a
 * library member carries the charset its library was opened with. Each arm loads a one-row,
 * one-variable file whose single character cell holds the byte {@code 0xE9}: {@code "é"} in
 * windows-1252, a malformed sequence under UTF-8 - which fails the load naming the variable, the
 * row, the charset, the option and the byte (owner ruling XU-Q1, PLAN-xpt-undecodable-bytes D4).
 *
 * <p>
 * The file is crafted in-test, as {@code NegativeZeroOnLoadXptTest} does for a numeric variable:
 * library, member and descriptor headers, one 140-byte CHAR(8) namestr padded to 80, the OBS
 * header, then the single observation padded with blanks.
 * </p>
 */
public class XptCharsetReachesTheDecoderTest
{

    /** {@code "Café"} in windows-1252, blank-padded to the variable's width of 8. */
    private static final byte[] ROW =
    {
            'C', 'a', 'f', (byte) 0xE9, ' ', ' ', ' ', ' '
    };

    private static final String STAMP = "01OCT26:00:00:00";

    @TempDir
    Path tmp;

    private Path xpt() throws IOException
    {
        Path file = tmp.resolve("charset.xpt");
        Files.write(file, xptBytes());
        return file;
    }


    private static void assertNames(String aMessage, String... aTokens)
    {
        for (String token : aTokens)
        {
            assertTrue(aMessage.contains(token), "'" + token + "' in: " + aMessage);
        }
    }


    /**
     * Sensitivity arm: under the default UTF-8 the byte is malformed and fails the load (it used to
     * decode silently as U+FFFD).
     */
    @Test
    void sensitivityArm_utf8FailsTheLoadNamingTheCell() throws IOException
    {
        Path file = xpt();
        IOException e = assertThrows(IOException.class,
                () -> new XptTableProvider().provide(file.toUri(), XptProviderSupplier.FI_XPT));
        assertNames(String.valueOf(e.getMessage()), "charset.xpt", "TXT", "row 1", "UTF-8",
                "\"Charset\"", "E9", "Open With Properties");
    }


    /** A windows-1252 apostrophe in row 3 of 5: UTF-8 names row 3, windows-1252 loads it. */
    @Test
    void anApostropheInRowThreeNamesRowThreeAndLoadsAsWindows1252() throws IOException
    {
        List<byte[]> rows = new ArrayList<>();
        for (int i = 1; i <= 5; i++)
        {
            rows.add(ascii("row " + i, 16));
        }
        byte[] alzheimer = ascii("Alzheimer's", 16);
        alzheimer[9] = (byte) 0x92;
        rows.set(2, alzheimer);
        Path file = write(xptBytes(16, "", rows));

        IOException e = assertThrows(IOException.class,
                () -> new XptTableProvider().provide(file.toUri(), XptProviderSupplier.FI_XPT));
        assertNames(String.valueOf(e.getMessage()), "row 3", "UTF-8", "92");

        IDataTable t = new XptTableProvider().provide(file.toUri(), XptProviderSupplier.FI_XPT,
                Map.of(XptTableProvider.PROP_CHARSET, "windows-1252"));
        assertEquals("Alzheimer\u2019s", t.getValue(2, 0));
        assertEquals("row 5", t.getValue(4, 0));
    }


    /** The row is the table row across row slices (10 000 rows each): row 10 001 is named. */
    @Test
    void aBadCellInTheSecondRowSliceNamesItsTableRow() throws IOException
    {
        List<byte[]> rows = new ArrayList<>();
        for (int i = 0; i < 10_002; i++)
        {
            rows.add(ascii("ok", 8));
        }
        rows.set(10_000, ROW);
        Path file = write(xptBytes(8, "", rows));

        IOException e = assertThrows(IOException.class,
                () -> new XptTableProvider().provide(file.toUri(), XptProviderSupplier.FI_XPT));
        assertNames(String.valueOf(e.getMessage()), "row 10001", "E9");
    }


    /**
     * A multi-byte character cut off at the end of the value fails like any other malformed
     * sequence, and says it was probably truncated (owner ruling XU-Q8 ⓐ).
     */
    @Test
    void aValueEndingInsideAMultiByteCharacterFailsWithTheTruncationHint() throws IOException
    {
        byte[] cut =
        {
                'a', 'b', 'c', 'd', 'e', 'f', (byte) 0xE2, (byte) 0x80
        };
        Path file = write(xptBytes(8, "", List.of(cut)));

        IOException e = assertThrows(IOException.class,
                () -> new XptTableProvider().provide(file.toUri(), XptProviderSupplier.FI_XPT));
        assertNames(String.valueOf(e.getMessage()), "E2 80", "probably truncated");
        // a malformed byte that does not reach the end gives no such hint
        IOException mid = assertThrows(IOException.class,
                () -> new XptTableProvider().provide(xpt().toUri(), XptProviderSupplier.FI_XPT));
        assertTrue(!String.valueOf(mid.getMessage()).contains("truncated"), mid.getMessage());
    }


    /**
     * A member of a library opened under UTF-8 fails and tells the user to reopen the library with
     * another Charset (XU-Q6).
     */
    @Test
    void aLibraryMemberThatDoesNotDecodeSaysToReopenTheLibrary() throws IOException
    {
        try (IDataTableLibrary lib = new XptLibraryProvider().provide(xpt().toUri(),
                XptProviderSupplier.FI_XPT, Map.of()))
        {
            XptLibraryMember m = ((XptLibrary) lib).getMembers().toList().get(0);
            IOException e = assertThrows(IOException.class,
                    () -> new XptTableProvider().provide(m, XptProviderSupplier.FI_XPT, Map.of()));
            assertNames(String.valueOf(e.getMessage()), "#CS", "TXT", "row 1", "UTF-8",
                    "Reopen the library");
        }
    }


    /** The metadata-only read of a file whose variable label does not decode fails too (F4). */
    @Test
    void theMetadataReadOfAnUndecodableLabelFailsNamingTheLabel() throws IOException
    {
        byte[] label = ascii("Gr" + "xxe", 5);
        label[2] = (byte) 0xF6;
        label[3] = (byte) 0xDF;
        Path file = write(xptBytes(8, label, List.of(ascii("x", 8))));

        IOException e = assertThrows(IOException.class, () -> new XptTableProvider()
                .provideMetaData(file.toUri(), XptProviderSupplier.FI_XPT));
        assertNames(String.valueOf(e.getMessage()), "TXT", "label", "UTF-8", "F6", "\"Charset\"");

        assertEquals("Größe",
                new XptTableProvider()
                        .provideMetaData(file.toUri(), XptProviderSupplier.FI_XPT,
                                Map.of(XptTableProvider.PROP_CHARSET, "windows-1252"))
                        .getColumn(0).getLabel());
    }


    private Path write(byte[] aBytes) throws IOException
    {
        Path file = Files.createTempFile(tmp, "charset", ".xpt");
        Files.write(file, aBytes);
        return file;
    }


    private static byte[] ascii(String aText, int aWidth)
    {
        return blankPadded(aText, aWidth);
    }


    /** The URI path: the property map's charset decides the decoded text. */
    @Test
    void theUriPathHonoursTheCharsetProperty() throws IOException
    {
        IDataTable t = new XptTableProvider().provide(xpt().toUri(), XptProviderSupplier.FI_XPT,
                Map.of(XptTableProvider.PROP_CHARSET, "windows-1252"));
        assertEquals("Café", t.getValue(0, 0));
    }


    /**
     * The library path: a member stamped with the library's charset is decoded with it, even when
     * the member load itself passes no property.
     */
    @Test
    void aLibraryMembersCharsetReachesTheDecoder() throws IOException
    {
        try (IDataTableLibrary lib = new XptLibraryProvider().provide(xpt().toUri(),
                XptProviderSupplier.FI_XPT, Map.of(XptTableProvider.PROP_CHARSET, "windows-1252")))
        {
            XptLibraryMember m = ((XptLibrary) lib).getMembers().toList().get(0);
            // non-vacuity: the member really carries the chosen charset
            assertEquals("windows-1252", m.getCharset().name());
            IDataTable t = new XptTableProvider().provide(m, XptProviderSupplier.FI_XPT, Map.of());
            assertEquals("Café", t.getValue(0, 0));
        }
    }


    /**
     * The XPT v5 transport file, crafted byte by byte: one CHAR(8) variable {@code TXT}
     * ({@code ntype = 2}) and one observation, {@link #ROW}.
     */
    static byte[] xptBytes()
    {
        return xptBytes(8, "", List.of(ROW));
    }


    static byte[] xptBytes(int aWidth, String aLabel, List<byte[]> aRows)
    {
        return xptBytes(aWidth, blankPadded(aLabel, aLabel.length()), aRows);
    }


    /**
     * The file with one CHAR({@code aWidth}) variable {@code TXT} labelled {@code aLabel} (raw
     * bytes) and the given observations, each {@code aWidth} bytes.
     */
    static byte[] xptBytes(int aWidth, byte[] aLabel, List<byte[]> aRows)
    {
        return xptLibrary(xptMember("CS", aWidth, aLabel, aRows));
    }


    /** The library header records followed by the given member sections. */
    public static byte[] xptLibrary(byte[]... aMembers)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        record80(out, "HEADER RECORD*******LIBRARY HEADER RECORD!!!!!!!"
                + "000000000000000000000000000000  ");
        record80(out, "SAS     SAS     SASLIB  9.4     Linux" + " ".repeat(27) + STAMP);
        record80(out, STAMP);
        for (byte[] member : aMembers)
        {
            out.writeBytes(member);
        }
        return out.toByteArray();
    }


    /**
     * One member section: member {@code aName} with one CHAR({@code aWidth}) variable {@code TXT}
     * labelled {@code aLabel} (raw bytes) and the given observations, each {@code aWidth} bytes.
     */
    public static byte[] xptMember(String aName, int aWidth, byte[] aLabel, List<byte[]> aRows)
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        record80(out, "HEADER RECORD*******MEMBER  HEADER RECORD!!!!!!!"
                + "000000000000000001600000000140  ");
        record80(out, "HEADER RECORD*******DSCRPTR HEADER RECORD!!!!!!!"
                + "000000000000000000000000000000  ");
        record80(out, "SAS     " + new String(blankPadded(aName, 8), StandardCharsets.US_ASCII)
                + "SASDATA 9.4     Linux" + " ".repeat(27) + STAMP);
        record80(out, STAMP);
        record80(out, "HEADER RECORD*******NAMESTR HEADER RECORD!!!!!!!"
                + "000000000100000000000000000000  ");
        padded80(out, namestr(1, "TXT", aWidth, 0, aLabel));
        record80(out, "HEADER RECORD*******OBS     HEADER RECORD!!!!!!!"
                + "000000000000000000000000000000  ");
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (byte[] row : aRows)
        {
            data.writeBytes(row);
        }
        padded80(out, data.toByteArray());
        return out.toByteArray();
    }


    /** One character namestr record (140 bytes, big-endian shorts, {@code ntype = 2}). */
    private static byte[] namestr(int aVarNum, String aName, int aLength, int aPosition,
            byte[] aLabel)
    {
        byte[] label = blankPadded("", 40);
        System.arraycopy(aLabel, 0, label, 0, aLabel.length);
        ByteBuffer b = ByteBuffer.allocate(140);
        b.putShort((short) 2).putShort((short) 0).putShort((short) aLength)
                .putShort((short) aVarNum);
        b.put(blankPadded(aName, 8)).put(label).put(blankPadded("", 8));
        b.putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0);
        b.put(blankPadded("", 8));
        b.putShort((short) 0).putShort((short) 0).putInt(aPosition);
        return b.array();
    }


    private static byte[] blankPadded(String aText, int aWidth)
    {
        return (aText + " ".repeat(aWidth - aText.length())).getBytes(StandardCharsets.US_ASCII);
    }


    private static void record80(ByteArrayOutputStream aOut, String aText)
    {
        aOut.writeBytes(blankPadded(aText, 80));
    }


    private static void padded80(ByteArrayOutputStream aOut, byte[] aBytes)
    {
        aOut.writeBytes(aBytes);
        int rest = (80 - aBytes.length % 80) % 80;
        aOut.writeBytes(blankPadded("", rest));
    }
}
