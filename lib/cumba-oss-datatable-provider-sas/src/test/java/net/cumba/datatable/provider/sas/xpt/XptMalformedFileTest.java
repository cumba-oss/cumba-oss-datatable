package net.cumba.datatable.provider.sas.xpt;

import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_CREATED;
import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_MODIFIED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import java.util.Locale;
import java.util.Objects;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryMember;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryProvider;
import net.cumba.sasutils.VariableType;
import net.cumba.sasutils.xpt.DatasetXpt;
import net.cumba.sasutils.xpt.ParserXpt;
import net.cumba.sasutils.xpt.XptFormatException;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A malformed XPT file fails the provider entry points as an {@link IOException} (owner ruling,
 * 2026-10-21: "malformed XPT always fail as an I/O error"). Damage to the file layout fails every
 * entry point - the load, the metadata-only read and the library listing. A NAMESTR defect (an
 * impossible variable type or length, a repeated name) fails only the load and the metadata read of
 * its member: the listing and the other members still read, as they did before the defect was
 * checked. A header timestamp that does not parse is absent, not a failure. Callers catch
 * {@code IOException}; before, a damaged header escaped them as the struct reader's
 * {@code ConstantMismatchException}, a bad variable type as an {@code IllegalArgumentException}
 * from {@code addColumn}, and a numeric length beyond 8 as an {@code IllegalArgumentException} from
 * the row decoder.
 */
class XptMalformedFileTest
{

    private static final int RECORD = 80;

    private static final int NAMESTR = 140;

    private static final int LIBRARY_HEADER = 3 * RECORD;

    private static final String FIXTURE = "testdata/xpt/01_plain/small_dif_num_len.xpt";

    @TempDir
    Path tmp;

    private static byte[] fixture() throws IOException
    {
        return Files.readAllBytes(new File(System.getProperty("repoRoot"), FIXTURE).toPath());
    }


    private Path write(byte[] aBytes) throws IOException
    {
        return write("damaged.xpt", aBytes);
    }


    private Path write(String aName, byte[] aBytes) throws IOException
    {
        Path file = tmp.resolve(aName);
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


    /**
     * A NAMESTR defect of the fixture's only member (M1): the library lists the member without
     * columns, and its load and its metadata read fail as an {@link XptFormatException}.
     */
    private static void assertMemberRefused(Path aFile) throws IOException
    {
        URI uri = aFile.toUri();
        assertInstanceOf(XptFormatException.class, assertThrows(IOException.class,
                () -> new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT)));
        assertInstanceOf(XptFormatException.class, assertThrows(IOException.class,
                () -> new XptTableProvider().provideMetaData(uri, XptProviderSupplier.FI_XPT)));
        try (IDataTableLibrary library = new XptLibraryProvider().provide(uri,
                XptProviderSupplier.FI_XPT))
        {
            List<XptLibraryMember> members = ((XptLibrary) Objects.requireNonNull(library))
                    .getMembers().toList();
            assertEquals(1, members.size());
            assertEquals(0, members.get(0).getColumns().length);
            assertInstanceOf(XptFormatException.class,
                    assertThrows(IOException.class, () -> new XptTableProvider()
                            .provide(members.get(0), XptProviderSupplier.FI_XPT)));
        }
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
    void aMemberTimestampThatDoesNotParseIsAbsent() throws IOException
    {
        byte[] intact = fixture();
        byte[] bytes = intact.clone();
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        // the member descriptor record follows the DSCRPTR header; its created stamp is at 64
        int descriptor = text.indexOf("DSCRPTR HEADER RECORD") - 20 + RECORD;
        bytes[descriptor + 64] = 'x';
        URI good = write("intact.xpt", intact).toUri();
        URI uri = write(bytes).toUri();

        // An unparseable stamp is absent, never a refusal: every entry point reads the file, the
        // table carries no creation stamp and keeps the modification stamp.
        IDataTable expected = new XptTableProvider().provide(good, XptProviderSupplier.FI_XPT);
        IDataTable table = new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT);
        assertSameRows(expected, table);
        DataTableMeta meta = new XptTableProvider().provideMetaData(uri,
                XptProviderSupplier.FI_XPT);
        for (DataTableMeta read : List.of(table.getMetaData(), meta))
        {
            assertNotNull(expected.getMetaData().getMetaData(META_KEY_CREATED));
            assertNull(read.getMetaData(META_KEY_CREATED));
            assertEquals(expected.getMetaData().getMetaData(META_KEY_MODIFIED),
                    read.getMetaData(META_KEY_MODIFIED));
        }
        try (IDataTableLibrary library = new XptLibraryProvider().provide(uri,
                XptProviderSupplier.FI_XPT))
        {
            assertEquals(1, ((XptLibrary) Objects.requireNonNull(library)).getMembers().count());
        }
    }


    @Test
    void aVariableTypeOtherThanNumericOrCharacterIsRefused() throws IOException
    {
        byte[] bytes = fixture();
        int namestr = firstNumericNamestr(bytes);
        bytes[namestr] = 0;
        bytes[namestr + 1] = 3;
        assertMemberRefused(write(bytes));
    }


    @Test
    void aNumericVariableLongerThanEightBytesIsRefused() throws IOException
    {
        byte[] bytes = fixture();
        int namestr = firstNumericNamestr(bytes);
        bytes[namestr + 4] = 0;
        bytes[namestr + 5] = 9;
        assertMemberRefused(write(bytes));
    }


    @Test
    void aVariableTypeDefectInTheSecondMemberLeavesTheFirstReadable() throws IOException
    {
        byte[] single = fixture();
        byte[] bytes = twoMembers(single);
        int namestr = secondMembersFirstNumericNamestr(bytes, single);
        bytes[namestr] = 0;
        bytes[namestr + 1] = 3;
        assertOnlyTheSecondMemberRefused(single, bytes);
    }


    @Test
    void aRepeatedVariableNameInTheSecondMemberLeavesTheFirstReadable() throws IOException
    {
        byte[] single = fixture();
        byte[] bytes = twoMembers(single);
        int first = namestrs(bytes, single.length);
        // the second variable takes the first one's name in lower case: the same SAS name
        String name = new String(bytes, first + 8, 8, StandardCharsets.US_ASCII);
        System.arraycopy(name.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII), 0,
                bytes, first + NAMESTR + 8, 8);
        assertOnlyTheSecondMemberRefused(single, bytes);
    }


    /**
     * A defect in the NAMESTR records of one member (M1) refuses that member only: the library
     * lists both members, the first one loads (by the first-member URI, by its fragment and as a
     * library member) exactly as the intact single-member file does, and every way of opening the
     * second fails as an {@link XptFormatException}.
     */
    private void assertOnlyTheSecondMemberRefused(byte[] aSingle, byte[] aTwo) throws IOException
    {
        URI intact = write("intact.xpt", aSingle).toUri();
        IDataTable expected = new XptTableProvider().provide(intact, XptProviderSupplier.FI_XPT);
        assertTrue(expected.getRowCount() > 0, "the fixture holds rows");
        String firstName = expected.getMetaData().getName();
        URI uri = write("two.xpt", aTwo).toUri();

        try (IDataTableLibrary library = new XptLibraryProvider().provide(uri,
                XptProviderSupplier.FI_XPT))
        {
            List<XptLibraryMember> members = ((XptLibrary) Objects.requireNonNull(library))
                    .getMembers().toList();
            assertEquals(List.of(firstName, "SECOND"),
                    members.stream().map(XptLibraryMember::getName).toList());
            assertEquals(columnNames(expected), Arrays.stream(members.get(0).getColumns())
                    .map(DataTableColumnMeta::getName).toList());
            assertSameRows(expected,
                    new XptTableProvider().provide(members.get(0), XptProviderSupplier.FI_XPT));
            XptLibraryMember second = members.get(1);
            assertInstanceOf(XptFormatException.class, assertThrows(IOException.class,
                    () -> new XptTableProvider().provide(second, XptProviderSupplier.FI_XPT)));
            assertInstanceOf(XptFormatException.class,
                    assertThrows(IOException.class, () -> new XptTableProvider()
                            .provideMetaData(second, XptProviderSupplier.FI_XPT)));
        }

        assertSameRows(expected, new XptTableProvider().provide(uri, XptProviderSupplier.FI_XPT));
        URI firstUri = URI.create(uri + "#" + firstName);
        assertSameRows(expected,
                new XptTableProvider().provide(firstUri, XptProviderSupplier.FI_XPT));
        assertEquals(columnNames(expected),
                Arrays.stream(new XptTableProvider()
                        .provideMetaData(firstUri, XptProviderSupplier.FI_XPT).getColumns())
                        .map(DataTableColumnMeta::getName).toList());

        URI secondUri = URI.create(uri + "#SECOND");
        assertInstanceOf(XptFormatException.class, assertThrows(IOException.class,
                () -> new XptTableProvider().provide(secondUri, XptProviderSupplier.FI_XPT)));
        assertInstanceOf(XptFormatException.class,
                assertThrows(IOException.class, () -> new XptTableProvider()
                        .provideMetaData(secondUri, XptProviderSupplier.FI_XPT)));
    }


    private static List<String> columnNames(IDataTable aTable)
    {
        return Arrays.stream(aTable.getMetaData().getColumns()).map(DataTableColumnMeta::getName)
                .toList();
    }


    private static void assertSameRows(IDataTable aExpected, @Nullable IDataTable aActual)
    {
        assertNotNull(aActual);
        assertEquals(columnNames(aExpected), columnNames(aActual));
        assertEquals(aExpected.getRowCount(), aActual.getRowCount());
        for (long row = 0; row < aExpected.getRowCount(); row++)
        {
            for (int col = 0; col < aExpected.getMetaData().getColumnCount(); col++)
            {
                assertEquals(aExpected.getValue(row, col), aActual.getValue(row, col),
                        "row " + row + ", column " + col);
            }
        }
    }


    /**
     * The fixture's library header and member, followed by the same member again under the name
     * SECOND: a two-member file whose members are both intact.
     */
    private static byte[] twoMembers(byte[] aSingle)
    {
        byte[] second = Arrays.copyOfRange(aSingle, LIBRARY_HEADER, aSingle.length);
        String text = new String(second, StandardCharsets.ISO_8859_1);
        // the member name is the second 8-byte field of the record after the DSCRPTR header
        int name = text.indexOf("DSCRPTR HEADER RECORD") - 20 + RECORD + 8;
        System.arraycopy("SECOND  ".getBytes(StandardCharsets.US_ASCII), 0, second, name, 8);
        byte[] two = Arrays.copyOf(aSingle, aSingle.length + second.length);
        System.arraycopy(second, 0, two, aSingle.length, second.length);
        return two;
    }


    /** The offset of the first NAMESTR record after {@code aFrom}. */
    private static int namestrs(byte[] aBytes, int aFrom)
    {
        int header = new String(aBytes, StandardCharsets.ISO_8859_1)
                .indexOf("HEADER RECORD*******NAMESTR HEADER RECORD", aFrom);
        assertEquals(0, header % RECORD, "the NAMESTR header record was found");
        return header + RECORD;
    }


    /** The NAMESTR record of the second member's first numeric variable. */
    private int secondMembersFirstNumericNamestr(byte[] aTwo, byte[] aSingle) throws IOException
    {
        int inFirst = firstNumericNamestr(aSingle) - namestrs(aSingle, 0);
        return namestrs(aTwo, aSingle.length) + inFirst;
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
            ((XptLibrary) library).getMembers().forEach(m -> assertNotNull(m.getColumns()));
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
