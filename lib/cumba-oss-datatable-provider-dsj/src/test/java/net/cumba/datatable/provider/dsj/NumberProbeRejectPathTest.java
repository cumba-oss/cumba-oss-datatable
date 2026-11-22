package net.cumba.datatable.provider.dsj;

import static net.cumba.datatable.testsupport.RejectPathCost.assertProbeRefusesWithoutThrow;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The reject-path pin of this module's tier-B site (PLAN-engine-exceptions-as-control-flow section
 * 2.3, table 2 "one pin per site that the reject path is taken"): {@code addParsedDoubleOrError},
 * the lenient decimal-string path of a column without {@code targetDataType}, answers a text the
 * {@code NumberText} probe refuses without reaching its kept JDK parse; behind the exact double
 * probe no text reaches that parse only to be refused, so the control is a text that leaves on the
 * same route without a throw plus one direct throw ({@link #jdkRefusesDouble}). Both refusals are
 * {@link MissingValue#MIS_ERROR}; {@link net.cumba.datatable.testsupport.RejectPathCost} tells the
 * paths apart by what they allocate.
 */
class NumberProbeRejectPathTest
{

    private static final int ROWS = 500;

    @TempDir
    Path tempDir;

    @Test
    void lenientDecimalStringRefusesTextWithoutAThrow()
        throws IOException, ReflectiveOperationException
    {
        URI refused = write("refused", "Y123");
        // a misplaced thousands comma leaves on the same route just before the probe
        URI comma = write("comma", "12,3");
        assertSame(MissingValue.MIS_ERROR, load(refused).getValue(0, 0));
        assertSame(MissingValue.MIS_ERROR, load(write("hex", "0x10")).getValue(0, 0),
                "a hex literal without a p exponent: the probe refuses it");
        assertSame(MissingValue.MIS_ERROR, load(comma).getValue(ROWS - 1, 0));
        Method add = Class.forName(DsjTableProvider.class.getName() + "$DsjTableDataParser")
                .getDeclaredMethod("addParsedDoubleOrError", CachedDataTableColumn.class,
                        String.class);
        add.setAccessible(true);
        CachedDataTableColumn probe = new CachedDataTableColumn(0, DataValueType.DOUBLE);
        invoke(add, null, probe, "Y123");
        invoke(add, null, probe, "12,3");
        probe.complete();
        assertSame(MissingValue.MIS_ERROR, probe.getValue(0));
        assertSame(MissingValue.MIS_ERROR, probe.getValue(1));
        boolean[] sink = new boolean[1];
        assertProbeRefusesWithoutThrow("DsjTableProvider.addParsedDoubleOrError", ROWS, () ->
        {
            CachedDataTableColumn column = new CachedDataTableColumn(0, DataValueType.DOUBLE);
            for (int i = 0; i < ROWS; i++)
            {
                invoke(add, null, column, "Y123");
            }
        }, () ->
        {
            CachedDataTableColumn column = new CachedDataTableColumn(0, DataValueType.DOUBLE);
            for (int i = 0; i < ROWS; i++)
            {
                invoke(add, null, column, "12,3");
                sink[0] ^= jdkRefusesDouble("0x10");
            }
        });
    }


    /** A decimal column without {@code targetDataType}, {@link #ROWS} string cells. */
    private URI write(String aName, String aCell) throws IOException
    {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < ROWS; i++)
        {
            rows.append(i == 0 ? "" : ",\n").append("[\"").append(aCell).append("\"]");
        }
        String json = """
                {
                  "datasetJSONCreationDateTime": "2026-11-21T10:00:00",
                  "datasetJSONVersion": "1.1.0",
                  "itemGroupOID": "IG.DEC",
                  "name": "DEC",
                  "label": "Lenient decimal strings",
                  "records": %d,
                  "columns": [
                    {"itemOID": "IT.DEC.VAL", "name": "VAL", "label": "Value",
                     "dataType": "decimal", "length": 16}
                  ],
                  "rows": [
                %s
                  ]
                }
                """.formatted(ROWS, rows);
        Path file = tempDir.resolve(aName + ".json");
        Files.writeString(file, json, StandardCharsets.UTF_8);
        return file.toUri();
    }


    private static IDataTable load(URI aFile)
    {
        try
        {
            return new DsjTableProvider().provide(aFile, DsjProviderSupplier.FI_DSJ_JSON);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    /**
     * The reader's site called directly (reflection, the {@code ExprCompiler.parsesAsNumber} pin's
     * precedent): through a whole load the site throws on a worker thread, whose allocation the
     * counter sees only approximately, and the load's own cost varies by about a throw between
     * passes &mdash; behind the exact probe the control can no longer throw inside the reader, so
     * the site is measured on the test's thread instead.
     */
    private static Object invoke(Method aMethod, Object aTarget, Object... aArgs)
    {
        try
        {
            return aMethod.invoke(aTarget, aArgs);
        }
        catch (IllegalAccessException | InvocationTargetException e)
        {
            throw new IllegalStateException(e);
        }
    }


    /**
     * One JDK refusal of the kind the site's kept catch meets, for the controls of the double pins.
     * {@code NumberText.cannotBeJavaDouble} is exact, so no text reaches a double parse only to be
     * refused: each double pin's control is a text that leaves the site on the same route without a
     * throw (one the JDK reads, or one answered just before the probe), plus one such direct throw
     * per text. The refused text must cost a throw less; without the probe both arms throw once per
     * text and the gap is about zero, so the pin is red-first.
     */
    private static boolean jdkRefusesDouble(String aText)
    {
        try
        {
            Double.parseDouble(aText);
            return false;
        }
        catch (NumberFormatException e)
        {
            return true;
        }
    }
}
