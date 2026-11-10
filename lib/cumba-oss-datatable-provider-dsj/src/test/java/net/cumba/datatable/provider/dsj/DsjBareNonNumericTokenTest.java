package net.cumba.datatable.provider.dsj;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * A bare {@code NaN}, {@code Infinity} or {@code -Infinity} token is not JSON, and one such cell
 * used to fail the whole load. It is now {@link MissingValue#MIS_ERROR} in that cell, in a
 * {@code double} and in a {@code decimal} column alike, and the rest of the file loads (owner
 * ruling CX-D48 O6, 2026-11-10: JSON has no NaN value; option (a), the parser reads such a token
 * leniently; the 2026-09-25 precedent: a bad cell is never a failed load). Every transport has its
 * own route into the parser, so each is covered.
 */
class DsjBareNonNumericTokenTest
{

    private static final String META = "\"datasetJSONCreationDateTime\":\"2026-11-10T10:00:00\","
            + "\"datasetJSONVersion\":\"1.1.0\",\"itemGroupOID\":\"IG.TOK\",\"name\":\"TOK\","
            + "\"label\":\"Bare tokens\",\"records\":5,\"columns\":["
            + "{\"itemOID\":\"IT.D\",\"name\":\"D\",\"label\":\"D\",\"dataType\":\"double\"},"
            + "{\"itemOID\":\"IT.DEC\",\"name\":\"DEC\",\"label\":\"DEC\",\"dataType\":\"decimal\","
            + "\"targetDataType\":\"decimal\"},"
            + "{\"itemOID\":\"IT.S\",\"name\":\"S\",\"label\":\"S\",\"dataType\":\"string\"}]";

    private static final String[] ROWS =
    {
            "[1.5,\"2.5\",\"a\"]", "[NaN,NaN,\"b\"]", "[Infinity,Infinity,\"c\"]",
            "[-Infinity,-Infinity,\"d\"]", "[3.5,\"4.5\",\"e\"]"
    };

    /** The transports, each its own route into the parser. */
    enum Transport
    {
        JSON, NDJSON_SINGLE, NDJSON_PARALLEL, DSJC
    }

    @TempDir
    Path tmp;

    private IDataTable load(Transport aTransport) throws IOException
    {
        DsjTableProvider provider = new DsjTableProvider();
        String ndjson = "{" + META + "}\n" + String.join("\n", ROWS) + "\n";
        return switch (aTransport)
        {
        case JSON ->
        {
            Path f = tmp.resolve("tok.json");
            Files.writeString(f, "{" + META + ",\"rows\":[" + String.join(",", ROWS) + "]}",
                    StandardCharsets.UTF_8);
            yield provider.provide(f.toUri(), DsjProviderSupplier.FI_DSJ_JSON);
        }
        case NDJSON_SINGLE, NDJSON_PARALLEL ->
        {
            Path f = tmp.resolve("tok.ndjson");
            Files.writeString(f, ndjson, StandardCharsets.UTF_8);
            provider.setMinBytesForParallel(
                    aTransport == Transport.NDJSON_PARALLEL ? 0L : Long.MAX_VALUE);
            provider.setParallelism(2);
            yield provider.provide(f.toUri(), DsjProviderSupplier.FI_DSJ_NDJSON);
        }
        case DSJC ->
        {
            Path f = tmp.resolve("tok.dsjc");
            try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(f)))
            {
                out.write(ndjson.getBytes(StandardCharsets.UTF_8));
            }
            yield provider.provide(f.toUri(), DsjProviderSupplier.FI_DSJ_DSJC);
        }
        };
    }


    @ParameterizedTest
    @EnumSource(Transport.class)
    void aBareNonNumericTokenIsAnErrorCellAndTheFileLoads(Transport aTransport) throws IOException
    {
        IDataTable table = load(aTransport);

        assertEquals(5, table.getRowCount());
        for (int row = 1; row <= 3; row++)
        {
            assertEquals(MissingValue.MIS_ERROR, table.getValue(row, 0), "double, row " + row);
            assertEquals(MissingValue.MIS_ERROR, table.getValue(row, 1), "decimal, row " + row);
        }
        assertEquals(1.5, table.getDataValue(0, 0).getValueAsDouble());
        assertEquals(4.5, table.getDataValue(4, 1).getValueAsDouble());
        assertEquals("d", table.getValue(3, 2));
    }
}
