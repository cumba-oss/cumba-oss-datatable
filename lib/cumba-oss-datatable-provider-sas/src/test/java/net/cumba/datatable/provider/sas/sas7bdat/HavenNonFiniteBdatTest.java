package net.cumba.datatable.provider.sas.sas7bdat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueSupport;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * A SAS7BDAT file R's {@code haven} wrote, with three cells patched to the IEEE bits of
 * {@code +Infinity}, {@code -Infinity} and the bare NaN ({@code haven_nonfinite.sas7bdat}; its
 * generator, patch script and the oracle readings: {@code haven_nonfinite.README.md} in
 * {@code cumba-datatable-provider-sas7bdat/src/test/resources/sas7bdat}).
 *
 * <ul>
 * <li>An IEEE infinity is {@link MissingValue#POS_INF} / {@link MissingValue#NEG_INF} (owner
 * rulings IF-D4 / IF-D6, 2026-11-15, <i>one rule everywhere</i>; {@code MIS_ERROR} under B2-Q1
 * until then). pyreadstat and haven read {@code inf} / {@code -inf} there.</li>
 * <li><i>Pin</i>: the bare NaN stays {@link MissingValue#MIS} (rulings E5 / N1, kept for SAS): SAS
 * has no NaN apart from its missings, and both oracles read a missing.</li>
 * <li>haven's own missing &mdash; what {@code write_sas} stores for {@code NA}, {@code NaN} and
 * {@code Inf} alike, the bits {@code 0x7FF8D10000000000} in ReadStat's tag scheme &mdash; is
 * {@link MissingValue#MIS}. It read {@code MIS_UNKNOWN} until 2026-11-19: only SAS's own tag scheme
 * was decoded, so every missing cell of every haven-written file showed {@code <UKN>}.</li>
 * </ul>
 */
class HavenNonFiniteBdatTest
{

    private static final String RESOURCE = "/net/cumba/datatable/provider/sas/sas7bdat/haven_nonfinite.sas7bdat";

    private static final String SHA256 = "50d3d3c8e2a9a22a0f234d050703ce8ace811cea9b2974afab7f0fcf5e2f3f92";

    /** The byte offsets the patch script reported for rows 2, 3 and 4 of {@code X}. */
    private static final int ROW2_OFFSET = 12368;

    private static final long HAVEN_MISSING_BITS = 0x7FF8_D100_0000_0000L;

    private static byte[] bytes() throws IOException
    {
        try (InputStream in = HavenNonFiniteBdatTest.class.getResourceAsStream(RESOURCE))
        {
            assertNotNull(in, RESOURCE);
            return in.readAllBytes();
        }
    }


    /**
     * Non-vacuity: the file is the documented one and holds the raw bits &mdash; the three patched
     * cells and, in rows 1, 5 and 6, haven's own missing (16-byte rows: {@code ID}, {@code X}).
     */
    @Test
    void theFixtureHoldsTheBitsItsReadmeNames() throws IOException, NoSuchAlgorithmException
    {
        byte[] bytes = bytes();
        assertEquals(SHA256,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)),
                "the fixture is a byte copy of the documented file");
        ByteBuffer file = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int x0 = ROW2_OFFSET - 2 * 16;
        long[] expected =
        {
                Double.doubleToRawLongBits(1.5), HAVEN_MISSING_BITS, 0x7FF0_0000_0000_0000L,
                0xFFF0_0000_0000_0000L, 0x7FF8_0000_0000_0000L, HAVEN_MISSING_BITS,
                HAVEN_MISSING_BITS, Double.doubleToRawLongBits(2.25)
        };
        for (int r = 0; r < expected.length; r++)
        {
            assertEquals(Long.toHexString(expected[r]), Long.toHexString(file.getLong(x0 + r * 16)),
                    "X row " + r);
        }
    }


    @Test
    void everyCellReadsAsReadStatAndHavenReadIt() throws IOException, URISyntaxException
    {
        URL url = HavenNonFiniteBdatTest.class.getResource(RESOURCE);
        assertNotNull(url, RESOURCE);
        IDataTable table = load(Path.of(url.toURI()));

        assertEquals(8L, table.getRowCount());
        int x = table.getMetaData().getColumnIndex("X");
        Object[] expected =
        {
                1.5, MissingValue.MIS, MissingValue.POS_INF, MissingValue.NEG_INF, MissingValue.MIS,
                MissingValue.MIS, MissingValue.MIS, 2.25
        };
        String[] what =
        {
                "1.5", "haven's missing (NA)", "+Infinity", "-Infinity", "the bare NaN",
                "haven's missing (NaN)", "haven's missing (Inf)", "2.25"
        };
        for (int r = 0; r < expected.length; r++)
        {
            String where = "X row " + r + " (" + what[r] + ")";
            if (expected[r] instanceof MissingValue mv)
            {
                assertSame(mv, table.getValue(r, x), where + ": getValue");
                assertSame(mv, DataValueSupport.getMissingValue(table.getDataValue(r, x)),
                        where + ": getDataValue");
            }
            else
            {
                assertEquals((Double) expected[r],
                        assertInstanceOf(Number.class, table.getValue(r, x), where).doubleValue(),
                        where);
            }
        }
    }


    private static IDataTable load(Path aFile) throws IOException
    {
        return new BdatTableProvider().provide(aFile.toUri(), BdatProviderSupplier.FI_BDAT);
    }
}
