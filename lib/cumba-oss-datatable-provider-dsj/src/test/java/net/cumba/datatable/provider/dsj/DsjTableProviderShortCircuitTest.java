package net.cumba.datatable.provider.dsj;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import net.cumba.cdisc.dsj.DataSetJsonTableParser;
import net.cumba.datatable.DataTableMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Short-circuit tests for the dsj2 {@link DsjTableProvider#provideMetaData}. See the dsj v1 variant
 * for the rationale behind each assertion.
 */
class DsjTableProviderShortCircuitTest
{

    private DsjTableProvider provider;

    @BeforeEach
    void setUp()
    {
        provider = new DsjTableProvider();
    }


    private URI writeBytesToTempUri(byte[] bytes, String suffix) throws IOException
    {
        File tmp = File.createTempFile("dsj2shortcircuit", suffix);
        tmp.deleteOnExit();
        Files.write(tmp.toPath(), bytes);
        return tmp.toURI();
    }


    @Test
    void provideMetaData_skipsRowsEvenIfRowSectionIsCorrupt() throws Exception
    {
        // Load the valid 5-row fixture, then corrupt the row data section.
        Path validPath;
        try (InputStream in = getClass()
                .getResourceAsStream("/fixtures/dsj2/shortcircuit-test-5rows.json"))
        {
            assertNotNull(in, "fixture not found");
            File tmp = File.createTempFile("dsj2valid", ".json");
            tmp.deleteOnExit();
            Files.copy(in, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
            validPath = tmp.toPath();
        }
        String json = Files.readString(validPath, StandardCharsets.UTF_8);

        int rowsIdx = json.indexOf("\"rows\"");
        assertTrue(rowsIdx > 0, "fixture should contain a 'rows' array");
        int firstRowStart = json.indexOf('[', rowsIdx);
        assertTrue(firstRowStart > 0);

        String corrupted = json.substring(0, firstRowStart) + "[ @@@ not json @@@ ";
        byte[] corruptedBytes = corrupted.getBytes(StandardCharsets.UTF_8);
        URI uri = writeBytesToTempUri(corruptedBytes, ".json");

        DataTableMeta meta = provider.provideMetaData(uri, DsjProviderSupplier.FI_DSJ_JSON);
        assertNotNull(meta);
        assertEquals(2, meta.getColumnCount());
        assertEquals("TEST", meta.getName());

        assertThrows(Exception.class, () -> provider.provide(uri, DsjProviderSupplier.FI_DSJ_JSON));
    }


    @Test
    void provideMetaData_malformedHeaderThrows() throws Exception
    {
        byte[] malformed = "{\"datasetJSONVersion\":\"1.1.0\",\"name\":\"BROKEN"
                .getBytes(StandardCharsets.UTF_8);
        URI uri = writeBytesToTempUri(malformed, ".json");

        assertThrows(IOException.class,
                () -> provider.provideMetaData(uri, DsjProviderSupplier.FI_DSJ_JSON));
    }


    /** The valid 5-row fixture, as text. */
    private String fixtureJson() throws IOException
    {
        try (InputStream in = getClass()
                .getResourceAsStream("/fixtures/dsj2/shortcircuit-test-5rows.json"))
        {
            assertNotNull(in, "fixture not found");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }


    /**
     * The metadata read stops at the rows: nothing after them is read. The parser warns about an
     * attribute it finds after the rows, so a document carrying one shows whether the read went on
     * past them; {@code provide()}, which does read the rows, is the control that the warning is
     * observable at all.
     */
    @Test
    void provideMetaData_readsNothingPastTheRows() throws Exception
    {
        String json = fixtureJson().strip();
        assertTrue(json.endsWith("}"), "fixture should end with the top-level object");
        URI uri = writeBytesToTempUri(
                (json.substring(0, json.length() - 1) + ",\"lateAttr\":\"late\"}")
                        .getBytes(StandardCharsets.UTF_8),
                ".json");

        Logger parserLog = Logger.getLogger(DataSetJsonTableParser.class.getName());
        List<LogRecord> records = new CopyOnWriteArrayList<>();
        Handler capture = new Handler()
        {

            @Override
            public void publish(LogRecord aRecord)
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
        parserLog.addHandler(capture);
        try
        {
            DataTableMeta meta = provider.provideMetaData(uri, DsjProviderSupplier.FI_DSJ_JSON);
            assertEquals(2, meta.getColumnCount());
            assertEquals(List.of(), lateAttributeWarnings(records),
                    "the metadata read went on past the rows");

            assertEquals(5, provider.provide(uri, DsjProviderSupplier.FI_DSJ_JSON).getRowCount());
            assertEquals(1, lateAttributeWarnings(records).size(),
                    "control: a read of the rows sees the late attribute");
        }
        finally
        {
            parserLog.removeHandler(capture);
        }
    }


    private static List<String> lateAttributeWarnings(List<LogRecord> aRecords)
    {
        SimpleFormatter formatter = new SimpleFormatter();
        return aRecords.stream().map(formatter::formatMessage)
                .filter(m -> m.contains("\"lateAttr\"")).toList();
    }
}
