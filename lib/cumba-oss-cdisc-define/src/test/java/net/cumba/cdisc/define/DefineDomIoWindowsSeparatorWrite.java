package net.cumba.cdisc.define;

// OSS-IDENTITY cdisc-define-cache: byte-identical in cumba-cdisc and cumba-oss-datatable.
// Edit in cumba-cdisc, then copy; check_oss_identity.py fails on any divergence.

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.w3c.dom.Document;

/**
 * Entry point for {@link DefineDomIoLineEndingTest}'s forked write ({@code PLAN-engine-lf-output}
 * T2): parses the fixed define of {@link #SOURCE} and writes it through {@link DefineDomIo#write}
 * to {@code args[0]}/{@value #DEFINE}, plus {@value #SEPARATOR_FILE} recording the separator this
 * JVM really ran on. Launched with {@code -Dline.separator=\r\n}: the separator is fixed at JVM
 * start (and the serializer reads it), so an in-process switch is unsound.
 */
public final class DefineDomIoWindowsSeparatorWrite
{

    /** The anti-vacuity record. */
    static final String SEPARATOR_FILE = "separator.txt";

    /** The written define. */
    static final String DEFINE = "define.xml";

    /**
     * A small define: nested elements, an attribute and a text node holding a CR (as a character
     * reference, which the parser keeps), and a multi-line description (a text node holding LF).
     */
    static final String SOURCE = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<ODM xmlns=\"http://www.cdisc.org/ns/odm/v1.3\" FileOID=\"F&#13;1\">\n"
            + "  <Study OID=\"S1\">\n" + "    <MetaDataVersion OID=\"MDV1\" Name=\"v1\">\n"
            + "      <ItemDef OID=\"IT.AE.AETERM\" Name=\"AETERM\" DataType=\"text\">\n"
            + "        <Description><TranslatedText>Reported term&#13;for the adverse event\n"
            + "second line</TranslatedText></Description>\n" + "      </ItemDef>\n"
            + "    </MetaDataVersion>\n" + "  </Study>\n" + "</ODM>\n";

    private DefineDomIoWindowsSeparatorWrite()
    {
    }


    /** Parses {@link #SOURCE} and writes it through {@link DefineDomIo#write}. */
    static byte[] written() throws Exception
    {
        Document doc = DefineDomIo
                .parse(new ByteArrayInputStream(SOURCE.getBytes(StandardCharsets.UTF_8)));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DefineDomIo.write(doc, out);
        return out.toByteArray();
    }


    /**
     * Writes the define and the separator record into the given directory.
     *
     * @param aArgs
     *            {@code aArgs[0]}: the output directory (exists).
     * @throws Exception
     *             if parsing or writing fails; the forked JVM then exits non-zero.
     */
    public static void main(String[] aArgs) throws Exception
    {
        Path dir = Path.of(aArgs[0]);
        Files.write(dir.resolve(DEFINE), written());
        Files.writeString(
                dir.resolve(SEPARATOR_FILE), "line.separator="
                        + System.lineSeparator().replace("\r", "\\r").replace("\n", "\\n") + "\n",
                StandardCharsets.UTF_8);
    }
}
