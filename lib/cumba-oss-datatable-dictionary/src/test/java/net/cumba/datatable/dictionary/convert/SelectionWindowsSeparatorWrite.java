package net.cumba.datatable.dictionary.convert;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Entry point for {@link SelectionManifestLineEndingTest}'s forked install
 * ({@code PLAN-engine-lf-output} T1): installs the fixed medrt document of {@link #install} into a
 * store at {@code args[0]}, so the installer writes the store's selection manifest, plus
 * {@value #SEPARATOR_FILE} beside the store recording the separator this JVM really ran on.
 * Launched with {@code -Dline.separator=\r\n}: the separator is fixed at JVM start and Jackson's
 * default indenter reads it once, so an in-process switch is unsound.
 */
public final class SelectionWindowsSeparatorWrite
{

    /** The anti-vacuity record, written beside the store. */
    static final String SEPARATOR_FILE = "separator.txt";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private SelectionWindowsSeparatorWrite()
    {
    }


    /** Installs the fixed medrt release into the store, which records it as selected. */
    static void install(Path aStore) throws IOException
    {
        new DictionaryInstaller(aStore).install(new LocalDictionarySource(aStore),
                new DictionaryConverter()
                {

                    @Override
                    public String type()
                    {
                        return "medrt";
                    }


                    @Override
                    public ObjectNode convert(Path aRawDir) throws IOException
                    {
                        return (ObjectNode) MAPPER.readTree(medrtJson());
                    }


                    @Override
                    public String versionOf(Path aRawDir)
                    {
                        return "2026.07.06";
                    }
                }, "MED-RT terms of use: none published.", false);
    }


    /** A floor-clearing medrt document (medrt requires at least 1 000 MEDRTCD entries). */
    private static String medrtJson()
    {
        StringBuilder names = new StringBuilder("\"A\":\"A\"");
        StringBuilder codes = new StringBuilder("\"N1\":\"N1\"");
        StringBuilder pairs = new StringBuilder("\"N1\":\"A\"");
        for (int i = 0; i < 1_100; i++)
        {
            String name = "Filler " + i + " [EPC]";
            String nui = "N" + String.format(Locale.ROOT, "%09d", i);
            names.append(",\"").append(name.toUpperCase(Locale.ROOT)).append("\":\"").append(name)
                    .append('"');
            codes.append(",\"").append(nui).append("\":\"").append(nui).append('"');
            pairs.append(",\"").append(nui).append("\":\"").append(name).append('"');
        }
        return "{\"levels\":{\"MEDRT\":{" + names + "},\"MEDRTCD\":{" + codes + "}},"
                + "\"pairs\":{\"medrt\":{" + pairs + "}}}";
    }


    /** Escapes CR and LF so the record reads the same on any host. */
    static String escaped(String aText)
    {
        return aText.replace("\r", "\\r").replace("\n", "\\n");
    }


    /**
     * Installs into the store and writes the separator record beside it.
     *
     * @param aArgs
     *            {@code aArgs[0]}: the store directory (exists).
     * @throws IOException
     *             if a write fails; the forked JVM then exits non-zero.
     */
    public static void main(String[] aArgs) throws IOException
    {
        Path store = Path.of(aArgs[0]);
        install(store);
        Files.writeString(store.resolveSibling(SEPARATOR_FILE),
                "line.separator=" + escaped(System.lineSeparator()) + "\nindenter="
                        + escaped(DefaultIndenter.SYSTEM_LINEFEED_INSTANCE.getEol()) + "\n",
                StandardCharsets.UTF_8);
    }
}
