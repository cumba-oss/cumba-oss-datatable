package net.cumba.datatable.provider.sas.xpt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryProvider;
import net.cumba.sasutils.VariableType;
import net.cumba.sasutils.xpt.DatasetXpt;
import net.cumba.sasutils.xpt.ParserXpt;
import net.cumba.sasutils.xpt.XptFormatException;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A malformed XPT file fails every provider entry point - the load, the metadata-only read and the
 * library listing - as an {@link IOException} (owner ruling, 2026-10-21: "malformed XPT always fail
 * as an I/O error"). Callers catch {@code IOException}; before, a damaged header escaped them as
 * the struct reader's {@code ConstantMismatchException}, a bad timestamp as a
 * {@code DateTimeParseException} from {@code applyTableMetaData}, a bad variable type as an
 * {@code IllegalArgumentException} from {@code addColumn}, and a numeric length beyond 8 as an
 * {@code IllegalArgumentException} from the row decoder.
 */
class XptMalformedFileTest
{

    private static final int RECORD = 80;

    private static final int NAMESTR = 140;

    private static final String FIXTURE = "testdata/xpt/01_plain/small_dif_num_len.xpt";

    @TempDir
    Path tmp;

    private static byte[] fixture() throws IOException
    {
        return Files.readAllBytes(new File(System.getProperty("repoRoot"), FIXTURE).toPath());
    }


    private Path write(byte[] aBytes) throws IOException
    {
        Path file = tmp.resolve("damaged.xpt");
        Files.write(file, aBytes);
        return file;
    }


    /** The offset of the NAMESTR record of the first numeric variable of the first member. */
    private int firstNumericNamestr(byte[] aBytes) throws IOException
    {
        DatasetXpt member = new ParserXpt().parseLibrary(write(aBytes).toFile()).getDatasets()
                .get(0);
        int index = 0;
        while (member.getVariables().get(index).getType() != VariableType.NUMERIC)
        {
            index++;
        }
        String text = new String(aBytes, StandardCharsets.ISO_8859_1);
        int header = text.indexOf("HEADER RECORD*******NAMESTR HEADER RECORD");
        assertEquals(0, header % RECORD, "the NAMESTR header record was found");
        return header + RECORD + index * NAMESTR;
    }


    private static void assertRefusedEverywhere(Path aFile)
    {
        URI uri = aFile.toUri();
        assertInstanceOf(XptFormatException.class, assertThrows(IOException.class,
                () -> new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT)));
        assertInstanceOf(XptFormatException.class, assertThrows(IOException.class,
                () -> new XptTableProvider().provideMetaData(uri, XptProviderSupplier.FI_XPT)));
        assertInstanceOf(XptFormatException.class, assertThrows(IOException.class,
                () -> new XptLibraryProvider().provide(uri, XptProviderSupplier.FI_XPT)));
    }


    @Test
    void aFileThatIsNotATransportFileIsRefused() throws IOException
    {
        assertRefusedEverywhere(
                write("not a SAS transport file ".repeat(40).getBytes(StandardCharsets.US_ASCII)));
    }


    @Test
    void aDamagedMemberHeaderRecordIsRefused() throws IOException
    {
        byte[] bytes = fixture();
        bytes[new String(bytes, StandardCharsets.ISO_8859_1).indexOf("MEMBER  HEADER")] = 'X';
        assertRefusedEverywhere(write(bytes));
    }


    @Test
    void aMemberTimestampThatDoesNotParseIsRefused() throws IOException
    {
        byte[] bytes = fixture();
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        // the member descriptor record follows the DSCRPTR header; its created stamp is at 64
        int descriptor = text.indexOf("DSCRPTR HEADER RECORD") - 20 + RECORD;
        bytes[descriptor + 64] = 'x';
        assertRefusedEverywhere(write(bytes));
    }


    @Test
    void aVariableTypeOtherThanNumericOrCharacterIsRefused() throws IOException
    {
        byte[] bytes = fixture();
        int namestr = firstNumericNamestr(bytes);
        bytes[namestr] = 0;
        bytes[namestr + 1] = 3;
        assertRefusedEverywhere(write(bytes));
    }


    @Test
    void aNumericVariableLongerThanEightBytesIsRefused() throws IOException
    {
        byte[] bytes = fixture();
        int namestr = firstNumericNamestr(bytes);
        bytes[namestr + 4] = 0;
        bytes[namestr + 5] = 9;
        assertRefusedEverywhere(write(bytes));
    }


    @Test
    void aMemberWith136ByteNamestrsIsRefused() throws IOException
    {
        byte[] bytes = fixture();
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        int size = text.indexOf("0140  ", text.indexOf("MEMBER  HEADER RECORD"));
        bytes[size + 2] = '3';
        bytes[size + 3] = '6';
        assertRefusedEverywhere(write(bytes));
    }


    @Test
    void aFileCutOffInsideAnObservationFailsTheLoad() throws IOException
    {
        byte[] bytes = fixture();
        int end = bytes.length;
        while (bytes[end - 1] == ' ')
        {
            end--;
        }
        URI uri = write(Arrays.copyOf(bytes, end - 1)).toUri();

        // the metadata is intact; only reading the rows finds the cut
        assertNotNull(new XptTableProvider().provideMetaData(uri, XptProviderSupplier.FI_XPT));
        IOException e = assertThrows(IOException.class,
                () -> new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT));
        assertInstanceOf(XptFormatException.class, e);
        assertTrue(e.getMessage().contains("Truncated XPT file"), e.getMessage());
    }


    @Test
    void everySingleByteCorruptionLoadsOrFailsAsAnIoException() throws IOException
    {
        byte[] original = fixture();
        List<String> wrong = new ArrayList<>();
        int[] refusals =
        {
                0
        };
        for (int mask : new int[]
        {
                0x01, 0x55
        })
        {
            for (int i = 0; i < original.length; i++)
            {
                byte[] bytes = original.clone();
                bytes[i] = (byte) (bytes[i] ^ mask);
                String failure = readEverywhere(write(bytes), refusals);
                if (failure != null)
                {
                    wrong.add("byte " + i + " ^ 0x" + Integer.toHexString(mask) + ": " + failure);
                }
            }
        }
        assertTrue(wrong.isEmpty(), wrong.size() + " corruption(s) escaped as unchecked: "
                + wrong.subList(0, Math.min(20, wrong.size())));
        assertTrue(refusals[0] > 0, "no corruption was refused - the sweep tested nothing");
    }


    @Test
    void everyTruncationLoadsOrFailsAsAnIoException() throws IOException
    {
        byte[] original = fixture();
        List<String> wrong = new ArrayList<>();
        int[] refusals =
        {
                0
        };
        for (int length = 0; length < original.length; length++)
        {
            String failure = readEverywhere(write(Arrays.copyOf(original, length)), refusals);
            if (failure != null)
            {
                wrong.add("length " + length + ": " + failure);
            }
        }
        assertTrue(wrong.isEmpty(), wrong.size() + " truncation(s) escaped as unchecked: "
                + wrong.subList(0, Math.min(20, wrong.size())));
        assertTrue(refusals[0] > 0, "no truncation was refused - the sweep tested nothing");
    }


    /**
     * Drives the three entry points over {@code aFile}.
     *
     * @return {@code null} when each of them returned or failed with an {@code IOException}, else
     *         what escaped
     */
    private static @Nullable String readEverywhere(Path aFile, int[] aRefusals)
    {
        URI uri = aFile.toUri();
        List<String> escaped = new ArrayList<>();
        try
        {
            IDataTable table = new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT);
            assertNotNull(table);
        }
        catch (IOException _)
        {
            aRefusals[0]++;
        }
        catch (RuntimeException e)
        {
            escaped.add("provide: " + e);
        }
        try
        {
            assertNotNull(new XptTableProvider().provideMetaData(uri, XptProviderSupplier.FI_XPT));
        }
        catch (IOException _)
        {
            aRefusals[0]++;
        }
        catch (RuntimeException e)
        {
            escaped.add("provideMetaData: " + e);
        }
        try (IDataTableLibrary library = new XptLibraryProvider().provide(uri,
                XptProviderSupplier.FI_XPT))
        {
            assertNotNull(library);
        }
        catch (IOException _)
        {
            aRefusals[0]++;
        }
        catch (RuntimeException e)
        {
            escaped.add("library: " + e);
        }
        return escaped.isEmpty() ? null : String.join("; ", escaped);
    }
}
