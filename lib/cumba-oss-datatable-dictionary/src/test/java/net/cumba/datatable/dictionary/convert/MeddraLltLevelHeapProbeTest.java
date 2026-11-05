package net.cumba.datatable.dictionary.convert;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.ref.Reference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.cumba.datatable.dictionary.house.ValueMapDictionary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

/**
 * U-14 (PLAN-engine-corpus-unowned-gaps UG-5, open measurement OM-2): the retained-heap cost of the
 * house-format-3 LLT levels on the engine's load of a MedDRA file, measured on a SYNTHETIC raw
 * release at a real release's row counts (MedDRA is licensed; no release is on the build machine).
 * The default counts are MedDRA 28.1's published ones (27 SOC, 337 HLGT, 1 739 HLT, 27 163 PT, 90
 * 471 LLT); {@code -Dmeddra.probe.pt=…} / {@code -Dmeddra.probe.llt=…} override them.
 *
 * <p>
 * ⚑ <b>Not part of the suite's assertions</b>: it runs only with {@code -Dmeddra.heapProbe=true}
 * (the {@code BdatLoadBenchmarkTest} precedent: {@code -Dtest=MeddraLltLevelHeapProbeTest
 * -Dmeddra.heapProbe=true}), and is skipped otherwise. It prints the figures and asserts only a
 * loose budget — the figure itself goes into the converter javadoc and the plan's results, never
 * into a pom.
 * </p>
 *
 * <p>
 * Measured: the same converted document loaded twice in the engine's load profile
 * ({@link ValueMapDictionary#load(Path, ValueMapDictionary.Profile)} with {@code ENGINE}, which —
 * unlike the store's load — bypasses the process-wide file cache) — once as written, once with the
 * {@code LLT} and {@code LLTCD} levels removed from {@code hierarchy_by_level} — the used heap
 * after repeated full collections, while the loaded provider is held; then again after one folded
 * ({@code case_sensitive=false}) LLT lookup, which builds the case-folded twin.
 * </p>
 */
@EnabledIfSystemProperty(named = "meddra.heapProbe", matches = "true")
class MeddraLltLevelHeapProbeTest
{

    private static final int SOC = 27;

    private static final int HLGT = 337;

    private static final int HLT = 1_739;

    private static final int PT = Integer.getInteger("meddra.probe.pt", 27_163);

    private static final int LLT = Integer.getInteger("meddra.probe.llt", 90_471);

    /** The budget the delta must stay under: a loose ceiling, not the measured figure. */
    private static final long BUDGET_BYTES = 64L * 1024 * 1024;

    private static final int GC_ROUNDS = 6;

    @TempDir
    private Path dir;

    @Test
    void theLltLevelsCostOneEntryPerLltAndLevel() throws IOException, InterruptedException
    {
        Path withoutDir = convertAndWrite(false);
        Path with = convertAndWrite(true);

        // alternate twice and keep the second round: the first pays for class loading and JIT
        measure(withoutDir, false);
        measure(with, true);
        long[] withoutLlt = measure(withoutDir, false);
        long[] withLlt = measure(with, true);
        long loaded = withLlt[0] - withoutLlt[0];
        long exact = withLlt[1] - withoutLlt[1];
        long folded = withLlt[2] - withoutLlt[2];
        System.out.printf(Locale.ROOT,
                "MeddraLltLevelHeapProbeTest: PT %d, LLT %d | retained (MB) without LLT / with / delta:"
                        + " loaded %.1f / %.1f / %.1f; after an exact lookup %.1f / %.1f / %.1f;"
                        + " after a folded lookup %.1f / %.1f / %.1f | files %.1f / %.1f MB%n",
                PT, LLT, mb(withoutLlt[0]), mb(withLlt[0]), mb(loaded), mb(withoutLlt[1]),
                mb(withLlt[1]), mb(exact), mb(withoutLlt[2]), mb(withLlt[2]), mb(folded),
                mb(Files.size(withoutDir.resolve("meddra.json"))),
                mb(Files.size(with.resolve("meddra.json"))));
        assertTrue(loaded < BUDGET_BYTES && exact < BUDGET_BYTES && folded < BUDGET_BYTES,
                "the LLT levels stay under the budget: " + mb(loaded) + " / " + mb(exact) + " / "
                        + mb(folded) + " MB");
    }


    /**
     * Converts the synthetic release and writes it as format 3, or with the LLT levels removed as
     * format 2; the document goes out of scope before anything is measured.
     */
    private Path convertAndWrite(boolean aWithLlt) throws IOException
    {
        Path raw = dir.resolve("raw");
        if (!Files.isDirectory(raw))
        {
            writeRelease(Files.createDirectories(raw));
        }
        ObjectNode doc = new MedDraConverter().convert(raw);
        doc.put("type", "meddra");
        doc.put("version", "probe");
        if (aWithLlt)
        {
            doc.put(ValueMapDictionary.HOUSE_FORMAT, ValueMapDictionary.HOUSE_FORMAT_3);
        }
        else
        {
            ObjectNode byLevel = (ObjectNode) doc.path(ValueMapDictionary.HIERARCHY_BY_LEVEL);
            byLevel.remove("LLT");
            byLevel.remove("LLTCD");
            doc.put(ValueMapDictionary.HOUSE_FORMAT, ValueMapDictionary.HOUSE_FORMAT_2);
        }
        return write(doc, aWithLlt ? "with" : "without");
    }


    /**
     * The retained heap of the engine's load of one directory: [0] as loaded, [1] after one exact
     * lookup, [2] after one folded lookup, which builds the case-folded twin (the LLT lookups on a
     * file without the level answer {@code false} at once).
     */
    private static long[] measure(Path aDir, boolean aWithLlt)
        throws IOException, InterruptedException
    {
        long base = usedAfterGc();
        ValueMapDictionary p = ValueMapDictionary.load(aDir.resolve("meddra.json"),
                ValueMapDictionary.Profile.ENGINE);
        try
        {
            long loaded = usedAfterGc() - base;
            boolean lltExact = p.onHierarchyPath("LLT", "Synthetic preferred term 1", "SOC",
                    "Synthetic system organ class 1", true);
            boolean ptExact = p.onHierarchyPath("PT", "Synthetic preferred term 1", "SOC",
                    "Synthetic system organ class 1", true);
            long afterExact = usedAfterGc() - base;
            boolean lltFolded = p.onHierarchyPath("LLT", "synthetic preferred term 1", "SOC",
                    "SYNTHETIC SYSTEM ORGAN CLASS 1", false);
            boolean ptFolded = p.onHierarchyPath("PT", "synthetic preferred term 1", "SOC",
                    "SYNTHETIC SYSTEM ORGAN CLASS 1", false);
            long afterFolded = usedAfterGc() - base;
            assertTrue(ptExact && ptFolded && lltExact == aWithLlt && lltFolded == aWithLlt,
                    "the probe's lookups run against the loaded file");
            return new long[]
            {
                    loaded, afterExact, afterFolded
            };
        }
        finally
        {
            Reference.reachabilityFence(p);
        }
    }


    @SuppressWarnings("PMD.DoNotCallGarbageCollectionExplicitly") // the measurement itself
    private static long usedAfterGc() throws InterruptedException
    {
        long min = Long.MAX_VALUE;
        for (int i = 0; i < GC_ROUNDS; i++)
        {
            System.gc();
            Thread.sleep(40);
            min = Math.min(min, ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
        }
        return min;
    }


    private Path write(ObjectNode aDoc, String aName) throws IOException
    {
        Path out = Files.createDirectories(dir.resolve(aName));
        new ObjectMapper().writeValue(out.resolve("meddra.json").toFile(), aDoc);
        return out;
    }


    /**
     * A synthetic MedAscii release: every PT its self-LLT plus the remaining LLTs spread over the
     * PTs; one primary {@code mdhier.asc} row per PT and a secondary one for every third PT; names
     * about as long as real ones.
     */
    private static void writeRelease(Path aRaw) throws IOException
    {
        lines(aRaw.resolve("soc.asc"), SOC,
                i -> code(1, i) + "$Synthetic system organ class " + i + "$S" + i + "$");
        lines(aRaw.resolve("hlgt.asc"), HLGT,
                i -> code(2, i) + "$Synthetic high level group term " + i + "$");
        lines(aRaw.resolve("hlt.asc"), HLT,
                i -> code(3, i) + "$Synthetic high level term " + i + "$");
        lines(aRaw.resolve("pt.asc"), PT,
                i -> code(4, i) + "$Synthetic preferred term " + i + "$$" + code(1, i % SOC) + "$");
        lines(aRaw.resolve("llt.asc"), LLT, i -> i < PT
                ? code(4, i) + "$Synthetic preferred term " + i + "$" + code(4, i) + "$"
                : code(5, i) + "$Synthetic lowest level term " + i + "$" + code(4, i % PT) + "$");
        try (BufferedWriter out = Files.newBufferedWriter(aRaw.resolve("mdhier.asc"),
                StandardCharsets.UTF_8))
        {
            for (int i = 0; i < PT; i++)
            {
                hierRow(out, i, i % HLT, "Y");
                if (i % 3 == 0)
                {
                    hierRow(out, i, (i + 7) % HLT, "N");
                }
            }
        }
        Files.writeString(aRaw.resolve("meddra_release.asc"), "probe$English$$\n");
    }


    private static void hierRow(BufferedWriter aOut, int aPt, int aHlt, String aPrimary)
        throws IOException
    {
        int hlgt = aHlt % HLGT;
        int soc = hlgt % SOC;
        aOut.write(code(4, aPt) + "$" + code(3, aHlt) + "$" + code(2, hlgt) + "$" + code(1, soc)
                + "$pt$hlt$hlgt$soc$S$$" + code(1, soc) + "$" + aPrimary + "$\n");
    }


    private static void lines(Path aFile, int aCount, java.util.function.IntFunction<String> aLine)
        throws IOException
    {
        try (BufferedWriter out = Files.newBufferedWriter(aFile, StandardCharsets.UTF_8))
        {
            for (int i = 0; i < aCount; i++)
            {
                out.write(aLine.apply(i));
                out.write('\n');
            }
        }
    }


    /** An 8-digit MedDRA-shaped code: the level digit, then seven digits. */
    private static String code(int aLevel, int aIndex)
    {
        return String.format(Locale.ROOT, "%d%07d", aLevel, aIndex);
    }


    private static double mb(long aBytes)
    {
        return aBytes / (1024.0 * 1024.0);
    }

}
