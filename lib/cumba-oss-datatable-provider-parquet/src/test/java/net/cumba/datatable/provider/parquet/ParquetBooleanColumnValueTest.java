package net.cumba.datatable.provider.parquet;

// OSS-IDENTITY datatable-boolean-value: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.nio.file.Path;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.MissingValue;
import org.apache.hadoop.conf.Configuration;
import org.apache.parquet.example.data.Group;
import org.apache.parquet.example.data.simple.SimpleGroupFactory;
import org.apache.parquet.hadoop.ParquetWriter;
import org.apache.parquet.hadoop.example.ExampleParquetWriter;
import org.apache.parquet.io.LocalOutputFile;
import org.apache.parquet.schema.MessageType;
import org.apache.parquet.schema.PrimitiveType.PrimitiveTypeName;
import org.apache.parquet.schema.Types;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A BOOLEAN column loaded from Parquet answers its cells in their native type: {@code getValue} is
 * the {@link Boolean} (a null cell the missing value {@code MIS}), {@code hashCodeAt} the
 * {@code Boolean}'s hash, and {@code getDataValue} agrees. Both twins answer alike (FL-b W1 finding
 * A6-5: the OSS twin answered {@code Long} 1 / 0).
 */
class ParquetBooleanColumnValueTest
{

    @TempDir
    Path tempDir;

    private IDataTable load() throws IOException
    {
        MessageType schema = Types.buildMessage().optional(PrimitiveTypeName.BOOLEAN).named("FLAG")
                .named("table");
        Path file = tempDir.resolve("flag.parquet");
        SimpleGroupFactory factory = new SimpleGroupFactory(schema);
        try (ParquetWriter<Group> writer = ExampleParquetWriter.builder(new LocalOutputFile(file))
                .withType(schema).withConf(new Configuration()).build())
        {
            writer.write(factory.newGroup().append("FLAG", true));
            writer.write(factory.newGroup().append("FLAG", false));
            writer.write(factory.newGroup());
        }
        return new ParquetTableProvider().provide(file.toUri(), ParquetProviderSupplier.FI_PARQUET);
    }


    @Test
    void aBooleanColumnAnswersBooleans() throws IOException
    {
        IDataTable table = load();

        assertEquals(3, table.getRowCount());
        assertSame(true, table.getValue(0, 0));
        assertSame(false, table.getValue(1, 0));
        assertSame(MissingValue.MIS, table.getValue(2, 0));
        assertEquals(Boolean.hashCode(true), table.hashCodeAt(0, 0));
        assertEquals(Boolean.hashCode(false), table.hashCodeAt(1, 0));
        assertEquals(table.getValue(0, 0), table.getDataValue(0, 0).getValue());
        assertEquals(table.getValue(1, 0), table.getDataValue(1, 0).getValue());
    }
}
