package net.cumba.datatable.provider.sas.sas7bdat;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * DL15 (INV-20, DL-Q2 (a) by precedent — SAS 9.4 is the authority for a valid file, owner
 * 2026-10-15): a SAS7BDAT shorter than its declared page count is corrupt on every read path. The
 * stream paths failed on the EOF; the memory-mapped fast path skipped the declared pages beyond the
 * mapped size with a WARNING and loaded what was there, so the two paths disagreed whenever the
 * missing tail held no rows ({@code doubles_12x25} cut to 9 216 bytes: three pages declared, two
 * present, all 25 rows on the second). Measured 2026-10-25 over 358 SAS7BDAT files, the owner's SAS
 * 9.4 outputs included: every real file ends exactly at its declared page count; only the two
 * deliberately corrupt parso fixtures are short.
 */
class BdatTruncatedFileTest
{

    /** The fixture's header + two of its three 4 096-byte pages. */
    private static final int CUT = 9_216;

    private static Path truncatedCopy(Path aDir) throws IOException
    {
        try (InputStream in = BdatTruncatedFileTest.class
                .getResourceAsStream("doubles_12x25.sas7bdat"))
        {
            assertNotNull(in, "fixture");
            byte[] all = in.readAllBytes();
            assertTrue(all.length > CUT, "fixture longer than the cut: " + all.length);
            Path cut = aDir.resolve("doubles_12x25_cut.sas7bdat");
            Files.write(cut, Arrays.copyOf(all, CUT));
            return cut;
        }
    }


    @Test
    void theMmapPathRefusesAFileShorterThanItsDeclaredPages(@TempDir Path aDir) throws IOException
    {
        Path cut = truncatedCopy(aDir);
        String mmap = System.getProperty("bdat.mmap");
        System.clearProperty("bdat.mmap");
        try
        {
            IOException ex = assertThrows(IOException.class, () -> new BdatTableProvider()
                    .provide(cut.toUri(), BdatProviderSupplier.FI_BDAT));
            assertTrue(ex.getMessage() != null && ex.getMessage().contains("page"),
                    "names the missing pages: " + ex.getMessage());
        }
        finally
        {
            restore("bdat.mmap", mmap);
        }
    }


    /** The control: the stream path failed already and still does. */
    @Test
    void theStreamPathRefusesItToo(@TempDir Path aDir) throws IOException
    {
        Path cut = truncatedCopy(aDir);
        String mmap = System.getProperty("bdat.mmap");
        System.setProperty("bdat.mmap", "false");
        try
        {
            assertThrows(IOException.class, () -> new BdatTableProvider().provide(cut.toUri(),
                    BdatProviderSupplier.FI_BDAT));
        }
        finally
        {
            restore("bdat.mmap", mmap);
        }
    }


    private static void restore(String aKey, String aValue)
    {
        if (aValue == null)
        {
            System.clearProperty(aKey);
        }
        else
        {
            System.setProperty(aKey, aValue);
        }
    }
}
