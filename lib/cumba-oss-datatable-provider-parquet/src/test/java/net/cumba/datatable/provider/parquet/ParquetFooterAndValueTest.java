package net.cumba.datatable.provider.parquet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.provider.DataTableMetaSupport;
import net.cumba.datatable.values.DataValueType;
import org.apache.hadoop.conf.Configuration;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.example.data.simple.SimpleGroupFactory;
import org.apache.parquet.hadoop.ParquetWriter;
import org.apache.parquet.hadoop.example.ExampleParquetWriter;
import org.apache.parquet.io.LocalOutputFile;
import org.apache.parquet.schema.LogicalTypeAnnotation;
import org.apache.parquet.schema.LogicalTypeAnnotation.TimeUnit;
import org.apache.parquet.schema.MessageType;
import org.apache.parquet.schema.PrimitiveType;
import org.apache.parquet.schema.PrimitiveType.PrimitiveTypeName;
import org.apache.parquet.schema.Type;
import org.apache.parquet.schema.Types;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What the footer and the cell values of a real file turn into, on both read paths: the
 * metadata-only read ({@code provideMetaData}) and the full load ({@code provide}). Covers the
 * footer key/value filter (the R and Arrow schema blobs, the Cumba blob and the decode-charset keys
 * stay out, every other key is table metadata), the Cumba blob's table and column labels, the
 * format and size rows, and the value conversions a plain fixture does not reach: a boolean, a
 * sub-second timestamp, and the unsigned 32- and 64-bit integers.
 */
class ParquetFooterAndValueTest
{

    /** Seconds from 1960-01-01 (the SAS epoch) to 1970-01-01. */
    private static final double SAS_EPOCH_SECONDS = 315_619_200.0;

    @TempDir
    Path tempDir;

    private Path writeFooterFile() throws IOException
    {
        MessageType schema = Types.buildMessage().optional(PrimitiveTypeName.BINARY)
                .as(LogicalTypeAnnotation.stringType()).named("USUBJID")
                .optional(PrimitiveTypeName.BOOLEAN).named("FLAG").named("table");
        Map<String, String> extra = new LinkedHashMap<>();
        extra.put("Study", "STUDY-1");
        extra.put("r", "an R attribute blob");
        extra.put("ARROW:schema", "an Arrow schema blob");
        extra.put(ParquetMetadataCodec.META_KEY, "{\"tableLabel\":\"Demographics\","
                + "\"columns\":{\"USUBJID\":{\"label\":\"Unique Subject Identifier\"}}}");
        Path file = tempDir.resolve("footer.parquet");
        try (ParquetWriter<Group> writer = ExampleParquetWriter.builder(new LocalOutputFile(file))
                .withType(schema).withConf(new Configuration()).withExtraMetaData(extra).build())
        {
            SimpleGroupFactory f = new SimpleGroupFactory(schema);
            writer.write(f.newGroup().append("USUBJID", "SUBJ-1").append("FLAG", true));
            writer.write(f.newGroup().append("USUBJID", "SUBJ-2").append("FLAG", false));
        }
        return file;
    }


    @Test
    void bothReadPathsTurnTheFooterIntoTheSameTableMetadata() throws IOException
    {
        Path file = writeFooterFile();
        URI uri = file.toUri();
        IDataTable table = new ParquetTableProvider().provide(uri,
                ParquetProviderSupplier.FI_PARQUET);
        DataTableMeta metaOnly = new ParquetTableProvider().provideMetaData(uri,
                ParquetProviderSupplier.FI_PARQUET);

        for (DataTableMeta meta : List.of(table.getMetaData(), metaOnly))
        {
            assertEquals("PARQUET", meta.getMetaData(DataTableMetaSupport.META_KEY_FILE_FORMAT));
            assertEquals(Files.size(file),
                    ((Number) meta.getMetaData(DataTableMetaSupport.META_KEY_DATASET_SIZE))
                            .longValue());
            assertEquals("STUDY-1", meta.getMetaData("Study"), "a plain footer key is kept");
            assertNull(meta.getMetaData("r"), "the R attribute blob stays out");
            assertNull(meta.getMetaData("ARROW:schema"), "the Arrow schema blob stays out");
            assertNull(meta.getMetaData(ParquetMetadataCodec.META_KEY), "the Cumba blob stays out");
            assertEquals("Demographics", meta.getLabel(), "the Cumba blob's table label");
            assertEquals("Unique Subject Identifier", meta.getColumn(0).getLabel(),
                    "the Cumba blob's column label");
            assertEquals(2, meta.getRowCount());
        }
        assertEquals(DataValueType.BOOLEAN, table.getMetaData().getColumn(1).getType());
        assertEquals(true, table.getDataValue(0, 1).getValue());
        assertEquals(false, table.getDataValue(1, 1).getValue());
    }


    @Test
    void aSubSecondTimestampKeepsItsFraction() throws IOException
    {
        MessageType schema = Types.buildMessage().optional(PrimitiveTypeName.INT64)
                .as(LogicalTypeAnnotation.timestampType(true, TimeUnit.MILLIS)).named("TS")
                .named("table");
        Path file = tempDir.resolve("ts.parquet");
        try (ParquetWriter<Group> writer = ExampleParquetWriter.builder(new LocalOutputFile(file))
                .withType(schema).withConf(new Configuration()).build())
        {
            // 1.5 s after the Unix epoch
            writer.write(new SimpleGroupFactory(schema).newGroup().append("TS", 1_500L));
        }

        IDataTable table = new ParquetTableProvider().provide(file.toUri(),
                ParquetProviderSupplier.FI_PARQUET);

        assertEquals(SAS_EPOCH_SECONDS + 1.5, (double) table.getValue(0, 0), 0.0);
    }


    @Test
    void unsignedIntegersReadAsTheirUnsignedMagnitude() throws IOException
    {
        MessageType schema = Types.buildMessage().optional(PrimitiveTypeName.INT32)
                .as(LogicalTypeAnnotation.intType(32, false)).named("U32")
                .optional(PrimitiveTypeName.INT64).as(LogicalTypeAnnotation.intType(64, false))
                .named("U64").optional(PrimitiveTypeName.INT64)
                .as(LogicalTypeAnnotation.intType(64, true)).named("S64").named("table");
        Path file = tempDir.resolve("unsigned.parquet");
        try (ParquetWriter<Group> writer = ExampleParquetWriter.builder(new LocalOutputFile(file))
                .withType(schema).withConf(new Configuration()).build())
        {
            SimpleGroupFactory f = new SimpleGroupFactory(schema);
            // the all-ones bit patterns: UINT_32 max and UINT_64 max; a signed -1 stays -1
            writer.write(f.newGroup().append("U32", -1).append("U64", -1L).append("S64", -1L));
            writer.write(f.newGroup().append("U32", 7).append("U64", 7L).append("S64", 7L));
            // zero is not negative: it needs no unsigned correction
            writer.write(f.newGroup().append("U32", 0).append("U64", 0L).append("S64", 0L));
        }

        IDataTable table = new ParquetTableProvider().provide(file.toUri(),
                ParquetProviderSupplier.FI_PARQUET);
        DataTableMeta meta = table.getMetaData();

        assertEquals(DataValueType.LONG, meta.getColumn(0).getType());
        assertEquals(DataValueType.DOUBLE, meta.getColumn(1).getType(),
                "UINT_64 exceeds a signed long, so it widens to DOUBLE");
        assertEquals(DataValueType.LONG, meta.getColumn(2).getType());
        assertEquals(4_294_967_295L, table.getValue(0, 0));
        assertEquals(0x1p64, (double) table.getValue(0, 1), 0.0);
        assertEquals(-1L, table.getValue(0, 2));
        assertEquals(7L, table.getValue(1, 0));
        assertEquals(7.0, (double) table.getValue(1, 1), 0.0);
        assertEquals(7L, table.getValue(1, 2));
        assertEquals(0L, table.getValue(2, 0));
        assertEquals(0.0, (double) table.getValue(2, 1), 0.0);
        assertEquals(0L, table.getValue(2, 2));
    }


    /**
     * A UUID column is the real shape the reader hands over as none of the dedicated types (a
     * {@link java.util.UUID}): it reaches the generic text branch, typed STRING by the
     * FIXED_LEN_BYTE_ARRAY fallback, and its text is the canonical UUID form.
     */
    @Test
    void aUuidColumnReadsAsItsCanonicalText() throws IOException
    {
        MessageType schema = Types.buildMessage().optional(PrimitiveTypeName.FIXED_LEN_BYTE_ARRAY)
                .length(16).as(LogicalTypeAnnotation.uuidType()).named("U").named("table");
        java.util.UUID uuid = java.util.UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        byte[] bytes = java.nio.ByteBuffer.allocate(16).putLong(uuid.getMostSignificantBits())
                .putLong(uuid.getLeastSignificantBits()).array();
        Path file = tempDir.resolve("uuid.parquet");
        try (ParquetWriter<Group> writer = ExampleParquetWriter.builder(new LocalOutputFile(file))
                .withType(schema).withConf(new Configuration()).build())
        {
            writer.write(new SimpleGroupFactory(schema).newGroup().append("U",
                    org.apache.parquet.io.api.Binary.fromConstantByteArray(bytes)));
        }

        IDataTable table = new ParquetTableProvider().provide(file.toUri(),
                ParquetProviderSupplier.FI_PARQUET);

        assertEquals(DataValueType.STRING, table.getMetaData().getColumn(0).getType());
        assertEquals("123e4567-e89b-12d3-a456-426614174000", table.getValue(0, 0));
    }


    /**
     * A field without a name gets the fallback name, and the operator is told which field and which
     * name.
     */
    @Test
    void aNamelessFieldIsReportedWithItsFallbackName()
    {
        PrimitiveType realBinary = Types.optional(PrimitiveTypeName.BINARY)
                .as(LogicalTypeAnnotation.stringType()).named("placeholder");
        Type field = mock(Type.class);
        when(field.getName()).thenReturn(null);
        when(field.isPrimitive()).thenReturn(true);
        when(field.asPrimitiveType()).thenReturn(realBinary);
        DataTableMetaSupport support = new DataTableMetaSupport(null);
        support.setTable(URI.create("file:///tmp/test.parquet"));

        Logger log = Logger.getLogger(ParquetTableProvider.class.getName());
        List<LogRecord> records = new ArrayList<>();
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
        log.addHandler(capture);
        try
        {
            new ParquetTableProvider().addMetaColumn(field, 2, null, support);
        }
        finally
        {
            log.removeHandler(capture);
        }

        SimpleFormatter formatter = new SimpleFormatter();
        List<String> warnings = records.stream().filter(r -> r.getLevel() == Level.WARNING)
                .map(formatter::formatMessage).toList();
        assertEquals(List.of("Parquet field 2 has no name; using fallback 'V3'"), warnings);
        assertEquals("V3",
                support.getTableMeta().rowCount(0).totalRowCount(0).build().getColumn(0).getName());
    }
}
