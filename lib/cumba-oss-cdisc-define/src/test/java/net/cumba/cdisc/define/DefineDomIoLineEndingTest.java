package net.cumba.cdisc.define;

// OSS-IDENTITY cdisc-define-cache: byte-identical in cumba-cdisc and cumba-oss-datatable.
// Edit in cumba-cdisc, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.xml.XMLConstants;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;

/**
 * {@code PLAN-engine-lf-output} T2: a define.xml written by {@link DefineDomIo#write} (the builder,
 * converter and pruner) ends every line with {@code \n} on a Windows line separator, and a CR in
 * content stays a character reference. Written in a FORKED JVM started with
 * {@code -Dline.separator=\r\n} ({@link DefineDomIoWindowsSeparatorWrite}): the separator is fixed
 * at JVM start, and Linux CI's separator is already {@code \n}. Listed in the module's
 * {@code pitest.excludedTestClasses}.
 */
class DefineDomIoLineEndingTest
{

    @Test
    void aDefineWrittenOnAWindowsSeparatorEndsEveryLineWithLf(@TempDir Path aTmp) throws Exception
    {
        String host = System.lineSeparator();
        Path forked = Files.createDirectories(aTmp.resolve("fork"));
        Path log = aTmp.resolve("fork.log");
        List<String> command = new ArrayList<>(
                List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString()));
        if (!"\r\n".equals(host))
        {
            // On Windows \r\n already is the default; a raw CR/LF in an argument is best avoided.
            command.add("-Dline.separator=\r\n");
        }
        command.add("-Duser.home=" + System.getProperty("user.home"));
        command.add("-Djava.io.tmpdir=" + System.getProperty("java.io.tmpdir"));
        command.addAll(List.of("-cp", System.getProperty("java.class.path"),
                DefineDomIoWindowsSeparatorWrite.class.getName(), forked.toString()));
        Process fork = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(log.toFile()).start();
        try
        {
            assertTrue(fork.waitFor(120, TimeUnit.SECONDS), "the forked write did not finish");
            assertEquals(0, fork.exitValue(), () -> "the forked write failed: " + readQuietly(log));
        }
        finally
        {
            fork.destroyForcibly();
        }

        // 1. anti-vacuity: the fork really ran on a Windows separator
        assertEquals("line.separator=\\r\\n\n",
                Files.readString(forked.resolve(DefineDomIoWindowsSeparatorWrite.SEPARATOR_FILE)),
                "precondition: the fork did not run on a \\r\\n line separator");
        byte[] windows = Files
                .readAllBytes(forked.resolve(DefineDomIoWindowsSeparatorWrite.DEFINE));
        String text = new String(windows, StandardCharsets.UTF_8);
        // 2. no raw CR anywhere: line ends are \n, a CR in content is the reference &#13;
        long crs = text.chars().filter(c -> c == '\r').count();
        assertEquals(0, crs, () -> "the define holds " + crs + " raw \\r, first at offset "
                + text.indexOf('\r') + ":\n" + text);
        assertEquals(2, text.split("&#13;", -1).length - 1,
                "the CR in the attribute and the text node stay character references");
        assertTrue(text.contains("for the adverse event\nsecond line"),
                "the text node's LF stays one \\n");
        // 3. byte-identical to the in-process write of the same define
        byte[] here = DefineDomIoWindowsSeparatorWrite.written();
        assertArrayEquals(here, windows, "the Windows write differs from the in-process one");
        // 4. no movement on a \n host: the pre-fix transformer gives the same bytes
        if ("\n".equals(host))
        {
            assertArrayEquals(preFixWrite(), here,
                    "the fix moved the define's bytes on a \\n host");
        }
    }


    /** The serialisation as it was before the fix: the bare indenting transformer. */
    private static byte[] preFixWrite() throws Exception
    {
        Document doc = DefineDomIo.parse(new ByteArrayInputStream(
                DefineDomIoWindowsSeparatorWrite.SOURCE.getBytes(StandardCharsets.UTF_8)));
        DefineDomIo.stripEmptyTextNodes(doc.getDocumentElement());
        TransformerFactory tf = TransformerFactory.newInstance();
        tf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        Transformer transformer = tf.newTransformer();
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        transformer.transform(new DOMSource(doc), new StreamResult(out));
        return out.toByteArray();
    }


    private static String readQuietly(Path aLog)
    {
        try
        {
            return Files.readString(aLog);
        }
        catch (IOException e)
        {
            return "(log unreadable: " + e + ")";
        }
    }
}
