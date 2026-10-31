package net.cumba.datatable.provider.sas.xpt;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Crafts XPT v5 transport files byte by byte for the tests: library header records, then member
 * sections with one CHAR variable {@code TXT} each (TS-140 layout: member and descriptor headers,
 * one 140-byte namestr padded to 80, the OBS header, the observations blank-padded to 80).
 */
public final class XptTestFiles
{

    private static final String STAMP = "01OCT26:00:00:00";

    private XptTestFiles()
    {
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


    static byte[] blankPadded(String aText, int aWidth)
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
