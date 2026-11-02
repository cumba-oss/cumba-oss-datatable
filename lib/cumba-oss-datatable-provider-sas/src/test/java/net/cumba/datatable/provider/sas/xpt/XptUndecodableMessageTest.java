package net.cumba.datatable.provider.sas.xpt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.library.ILibraryMember;
import net.cumba.datatable.provider.sas.xpt.library.XptLibrary;
import net.cumba.datatable.provider.sas.xpt.library.XptLibraryProvider;
import net.cumba.sasutils.xpt.DatasetXpt;
import net.cumba.sasutils.xpt.ParserXpt;
import net.cumba.sasutils.xpt.XptFormatException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What an undecodable XPT value or label tells the user (XU-P4, XU-Q6): the source (the file, or
 * {@code file#MEMBER} for a library member), where the charset came from, in parentheses after its
 * name, and the remedy that fits — choose the charset of the file, or reopen the library. The
 * charset origin and the file remedy both mention the "Charset" option, so each is asserted in its
 * own position. A member defect that is not a text one gets no charset remedy at all.
 */
class XptUndecodableMessageTest
{

    /** {@code "Café"} in windows-1252, blank-padded to 8: malformed under the default UTF-8. */
    private static final byte[] CAFE =
    {
            'C', 'a', 'f', (byte) 0xE9, ' ', ' ', ' ', ' '
    };

    private static final byte[] OK = "ok      ".getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path tmp;

    private Path write(String aName, byte[] aBytes) throws IOException
    {
        Path file = tmp.resolve(aName);
        Files.write(file, aBytes);
        return file;
    }


    private static String message(Throwable aThrowable)
    {
        return String.valueOf(aThrowable.getMessage());
    }


    @Test
    void aSingleFileNamesItselfTheCharsetOptionAndTheFileRemedy() throws IOException
    {
        Path file = write("one.xpt", XptTestFiles
                .xptLibrary(XptTestFiles.xptMember("ONE", 8, new byte[0], List.of(OK, CAFE))));

        String message = message(assertThrows(IOException.class,
                () -> new XptTableProvider().provide(file.toUri(), XptProviderSupplier.FI_XPT)));

        assertTrue(message.startsWith("one.xpt: the value of variable TXT in row 2 "), message);
        assertTrue(message.contains("charset UTF-8 (the \"Charset\" option): bytes E9"), message);
        assertTrue(message.endsWith(XptTableProvider.REMEDY_FILE), message);
    }


    @Test
    void aLibraryMemberNamesItselfTheLibrarysCharsetAndTheLibraryRemedy() throws IOException
    {
        Path file = write("two.xpt",
                XptTestFiles.xptLibrary(XptTestFiles.xptMember("GOOD", 8, new byte[0], List.of(OK)),
                        XptTestFiles.xptMember("BAD", 8, new byte[0], List.of(CAFE))));

        try (IDataTableLibrary lib = new XptLibraryProvider().provide(file.toUri(),
                XptProviderSupplier.FI_XPT, Map.of()))
        {
            ILibraryMember bad = ((XptLibrary) lib).getMembers().toList().get(1);
            String message = message(assertThrows(IOException.class, () -> new XptTableProvider()
                    .provide(bad, XptProviderSupplier.FI_XPT, Map.of())));

            assertTrue(message.startsWith("two.xpt#BAD: the value of variable TXT in row 1 "),
                    message);
            assertTrue(message.contains("charset UTF-8 (the library's \"Charset\" option): bytes"),
                    message);
            assertTrue(message.endsWith(XptTableProvider.REMEDY_MEMBER), message);
        }
    }


    /**
     * A NAMESTR defect that is no decoding failure (a variable type 3) fails as the parser
     * described it: choosing another charset would not help, so no charset remedy is added.
     */
    @Test
    void aMemberDefectThatIsNotATextOneGetsNoCharsetRemedy() throws IOException
    {
        byte[] bytes = XptTestFiles
                .xptLibrary(XptTestFiles.xptMember("ONE", 8, new byte[0], List.of(OK)));
        // ntype is the first short of the namestr record, whose name field (TXT) follows at +8
        int name = new String(bytes, StandardCharsets.ISO_8859_1).indexOf("TXT     ");
        bytes[name - 8] = 0;
        bytes[name - 7] = 3;
        Path file = write("type3.xpt", bytes);

        IOException e = assertThrows(IOException.class,
                () -> new XptTableProvider().provide(file.toUri(), XptProviderSupplier.FI_XPT));

        assertInstanceOf(XptFormatException.class, e);
        assertTrue(message(e).contains("only 1 (numeric) and 2 (character) exist"), message(e));
        assertFalse(message(e).contains("Charset"), message(e));
        assertFalse(message(e).contains("Reopen"), message(e));
    }


    /** A label the charset cannot decode is a text defect: it gets the origin and the remedy. */
    @Test
    void anUndecodableLabelOfASingleFileGetsTheOriginAndTheFileRemedy() throws IOException
    {
        byte[] groesse =
        {
                0x47, 0x72, (byte) 0xF6, (byte) 0xDF, 0x65
        };
        Path file = write("label.xpt",
                XptTestFiles.xptLibrary(XptTestFiles.xptMember("ONE", 8, groesse, List.of(OK))));

        String message = message(assertThrows(IOException.class,
                () -> new XptTableProvider().provide(file.toUri(), XptProviderSupplier.FI_XPT)));

        assertTrue(message.contains("label"), message);
        assertTrue(message.endsWith(" (the \"Charset\" option). " + XptTableProvider.REMEDY_FILE),
                message);
    }


    @Test
    void theSourceLabelIsTheFileNameAndTheMemberOnlyWhenTheUriSelectsOne() throws IOException
    {
        Path file = write("dm.xpt",
                XptTestFiles.xptLibrary(XptTestFiles.xptMember("DM", 8, new byte[0], List.of(OK))));
        DatasetXpt dm = new ParserXpt().parseLibrary(file.toFile(), true, StandardCharsets.UTF_8)
                .getDatasets().get(0);

        assertEquals("dm.xpt", XptTableProvider.sourceLabel(file.toUri(), dm));
        assertEquals("dm.xpt#DM",
                XptTableProvider.sourceLabel(URI.create(file.toUri() + "#DM"), dm));
    }
}
