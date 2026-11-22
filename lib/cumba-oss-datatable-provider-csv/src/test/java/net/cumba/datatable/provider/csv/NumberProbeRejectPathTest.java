package net.cumba.datatable.provider.csv;

import static net.cumba.datatable.testsupport.RejectPathCost.assertProbeRefusesWithoutThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The reject-path pins of this module's tier-B sites (PLAN-engine-exceptions-as-control-flow
 * section 2.3, table 2 "one pin per site that the reject path is taken"): each site answers a text
 * the {@code NumberText} probe refuses without reaching its kept JDK parse; a text only the JDK
 * refuses (a long overflow) still reaches that parse and its catch. Behind the exact double probe
 * no such text exists, so a double pin's control is a text that leaves on the same route without a
 * throw plus one direct throw ({@link #jdkRefusesDouble}). The answer is the same on both paths;
 * {@link net.cumba.datatable.testsupport.RejectPathCost} tells the paths apart by what they
 * allocate.
 */
class NumberProbeRejectPathTest
{

    private static final int CALLS = 500;

    @TempDir
    Path tempDir;

    /** {@link CsvRecord#getDoubleValue(int)}. */
    @Test
    void getDoubleValueRefusesTextWithoutAThrow()
    {
        CsvRecord refused = new CsvRecord(new String[]
        {
                "Y123"
        });
        CsvRecord read = new CsvRecord(new String[]
        {
                "1234"
        });
        assertEquals(Double.NaN, refused.getDoubleValue(0));
        assertEquals(Double.NaN, new CsvRecord(new String[]
        {
                "0x10"
        }).getDoubleValue(0));
        assertEquals(1234.0, read.getDoubleValue(0));
        double[] sink = new double[1];
        assertProbeRefusesWithoutThrow("CsvRecord.getDoubleValue", CALLS,
                () -> callsOf(() -> sink[0] += refused.getDoubleValue(0)), () -> callsOf(() ->
                {
                    sink[0] += read.getDoubleValue(0);
                    sink[0] += jdkRefusesDouble("0x10") ? 1 : 0;
                }));
    }


    /** {@link CsvRecord#isDoubleOrMissing(int)}, the type guess. */
    @Test
    void isDoubleOrMissingRefusesTextWithoutAThrow()
    {
        CsvRecord refused = new CsvRecord(new String[]
        {
                "Y123"
        });
        CsvRecord read = new CsvRecord(new String[]
        {
                "1234"
        });
        assertFalse(refused.isDoubleOrMissing(0));
        assertFalse(new CsvRecord(new String[]
        {
                "0x10"
        }).isDoubleOrMissing(0));
        assertTrue(read.isDoubleOrMissing(0));
        boolean[] sink = new boolean[1];
        assertProbeRefusesWithoutThrow("CsvRecord.isDoubleOrMissing", CALLS,
                () -> callsOf(() -> sink[0] ^= refused.isDoubleOrMissing(0)), () -> callsOf(() ->
                {
                    sink[0] ^= read.isDoubleOrMissing(0);
                    sink[0] ^= jdkRefusesDouble("0x10");
                }));
    }


    /** {@link CsvRecord#isLongValue(int)}. */
    @Test
    void isLongValueRefusesTextWithoutAThrow()
    {
        CsvRecord refused = new CsvRecord(new String[]
        {
                "922337203685477580Y"
        });
        CsvRecord jdkOnly = new CsvRecord(new String[]
        {
                "9223372036854775808"
        });
        assertFalse(refused.isLongValue(0));
        assertFalse(jdkOnly.isLongValue(0), "an overflow passes the probe; the JDK refuses it");
        boolean[] sink = new boolean[1];
        assertProbeRefusesWithoutThrow("CsvRecord.isLongValue", CALLS,
                () -> callsOf(() -> sink[0] ^= refused.isLongValue(0)),
                () -> callsOf(() -> sink[0] ^= jdkOnly.isLongValue(0)));
    }


    /**
     * {@code CsvTableProvider}'s {@code numericCell}: text past the type-guessing sample of a
     * column the sample typed {@code DOUBLE} (the EX-C8 shape, a column of malformed cells).
     */
    @Test
    void numericCellRefusesTextPastTheSampleWithoutAThrow()
        throws IOException, ReflectiveOperationException
    {
        URI refused = write("refused", "Y123");
        // the NaN token leaves on the same route just before the probe (read as a token first)
        URI token = write("token", "NaN");
        assertSame(MissingValue.MIS_ERROR, load(refused).getValue(CALLS, 0));
        assertSame(MissingValue.MIS_ERROR, load(write("hex", "0x10")).getValue(CALLS, 0));
        IDataTable control = load(token);
        assertEquals(DataValueType.DOUBLE, control.getMetaData().getColumn(0).getType());
        assertSame(MissingValue.NAN, control.getValue(CALLS, 0));
        Method numericCell = Class.forName(CsvTableProvider.class.getName() + "$CsvTableDataParser")
                .getDeclaredMethod("numericCell", CsvRecord.class, int.class);
        numericCell.setAccessible(true);
        CsvRecord refusedRow = new CsvRecord(new String[]
        {
                "Y123"
        });
        CsvRecord tokenRow = new CsvRecord(new String[]
        {
                "NaN"
        });
        assertSame(MissingValue.MIS_ERROR, invoke(numericCell, null, refusedRow, 0));
        assertSame(MissingValue.NAN, invoke(numericCell, null, tokenRow, 0));
        Object[] sink = new Object[1];
        assertProbeRefusesWithoutThrow("CsvTableProvider.numericCell", CALLS,
                () -> callsOf(() -> sink[0] = invoke(numericCell, null, refusedRow, 0)),
                () -> callsOf(() ->
                {
                    sink[0] = invoke(numericCell, null, tokenRow, 0);
                    sink[0] = jdkRefusesDouble("0x10");
                }));
    }


    /** One number in the sample, then {@link #CALLS} cells of {@code aCell}. */
    private URI write(String aName, String aCell) throws IOException
    {
        StringBuilder csv = new StringBuilder("N\n1\n");
        for (int i = 0; i < CALLS; i++)
        {
            csv.append(aCell).append('\n');
        }
        Path file = tempDir.resolve(aName + ".csv");
        Files.writeString(file, csv, StandardCharsets.UTF_8);
        return file.toUri();
    }


    private static IDataTable load(URI aFile)
    {
        CsvTableProvider provider = new CsvTableProvider();
        provider.setGuessingRowCount(1);
        try
        {
            return provider.provide(aFile, CsvProviderSupplier.FI_CSV);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException(e);
        }
    }


    private static void callsOf(Runnable aCall)
    {
        for (int i = 0; i < CALLS; i++)
        {
            aCall.run();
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
