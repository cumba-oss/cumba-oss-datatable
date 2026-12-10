package net.cumba.cdisc.metadata.store.seed;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreWriter;
import net.cumba.cdisc.metadata.store.StoreFormatException;
import net.cumba.cdisc.metadata.store.StoreManifest;
import net.cumba.cdisc.metadata.store.StoreProvenance;
import net.cumba.cdisc.metadata.store.StoredCodetables;
import net.cumba.cdisc.metadata.store.seed.codetable.CodetableFolderReader;
import net.cumba.cdisc.metadata.store.standards.StoreCatalogue;

/**
 * The codetables-only update of an existing store (PLAN-feature-settings-rework SRW-C10, Metadata
 * Store 8): the store's {@code ct/codetables.json} part is rebuilt from a codetables folder, and
 * nothing else of the store changes — no source is read, no product or CT package is acquired.
 *
 * <ul>
 * <li><b>The folder first:</b> it is read before the store is opened, so a folder the reader
 * refuses ({@link CodetableFolderReader#read(Path)}) fails the update before anything else
 * happens.</li>
 * <li><b>The store:</b> opened as every reader opens it — a store of another format version is
 * refused ({@link StoreFormatException}), a corrupt one fails.</li>
 * <li><b>Never a silent loss:</b> a folder that yields <b>zero editions</b> (an empty or wrong
 * folder: the reader answers a seeded part of zero editions, never "not seeded") over a store whose
 * part holds editions — or a part a newer build wrote — is <b>refused</b>, and nothing is written.
 * Over a store without codetables (or with a part of zero editions) it writes what a seed with that
 * folder writes: a zero-edition part and its provenance line.</li>
 * <li><b>The new store:</b> every entry other than the manifest and the codetables part is copied
 * <b>byte for byte</b>; the manifest keeps the enumerations and every other provenance line, its
 * part hashes are recomputed, and its {@value CodetablesProvenance#SOURCE} line — the line a seed
 * writes for the same part — is replaced in place, or, in a store that has none (seeded first
 * without a folder), inserted immediately before the errata line, which stays last (the order
 * {@link SeedRun} writes).</li>
 * </ul>
 */
public final class StoreCodetablesUpdate
{

    private StoreCodetablesUpdate()
    {
    }


    /**
     * Updates the codetables of the store at {@code aStore} from {@code aCodetablesDir}, writing
     * the result to {@code aTarget}.
     *
     * <p>
     * <b>Contract for a staging caller.</b> {@code aStore} is only read. {@code aTarget} is written
     * by a temp file in its directory and an atomic move, so it is either replaced whole or left as
     * it was; it may be {@code aStore} itself (an in-place update), or a staging copy beside the
     * store that the caller moves over the store after its own checks (the manager's
     * {@code updateCodetables}, staged like its seed). Every refusal — folder, format, codetables
     * kept — and every failure throws before {@code aTarget} is touched. The source store's
     * manifest is compared before it is copied: a store replaced between the open and the copy is
     * refused, never rewritten from a state this update did not decide on.
     * </p>
     *
     * <p>
     * The report counts every held product and CT package as carried (none is acquired), names the
     * folder as its source ref, and carries the folder reader's
     * {@link StoreSeedReport#codetableLines() codetable lines} — a seed with that folder reports
     * the same lines. A dry run reads the folder and the store, applies every refusal and returns
     * the report with {@code storeBytes} 0; it writes nothing.
     * </p>
     *
     * @param aStore
     *            the existing store
     * @param aTarget
     *            the store file to write ({@code aStore}, or a staging file)
     * @param aCodetablesDir
     *            the codetables folder
     * @param aDryRun
     *            read and report only
     * @return the report
     * @throws StoreFormatException
     *             when the store is of another format version
     * @throws IOException
     *             when the folder is refused by the reader; when the folder yields zero editions
     *             while the store holds codetables (the message names the folder and says the
     *             store's codetables are kept); when the store cannot be read or changed meanwhile;
     *             when writing fails
     */
    public static StoreSeedReport update(Path aStore, Path aTarget, Path aCodetablesDir,
            boolean aDryRun)
        throws IOException
    {
        CodetableFolderReader.Result folder = CodetableFolderReader.read(aCodetablesDir);
        StoredCodetables.Seeded codetables = folder.codetables();
        StoreManifest manifest;
        int productsHeld;
        int ctPackagesHeld;
        try (MetadataStore store = MetadataStore.open(aStore))
        {
            refuseLosingCodetables(aCodetablesDir, codetables, store.codetables());
            manifest = store.manifest();
            productsHeld = new StoreCatalogue(store).heldProducts().size();
            ctPackagesHeld = store.heldCtPackageIds().size();
        }
        List<StoreProvenance> provenance = provenance(manifest.provenance(),
                CodetablesProvenance.line(codetables));
        long storeBytes = aDryRun ? 0
                : SeedRun.replaceAtomically(aTarget, temp -> MetadataStoreWriter
                        .replaceCodetables(aStore, manifest, temp, codetables, provenance));
        return new StoreSeedReport(0, productsHeld, 0, ctPackagesHeld, List.of(), List.of(),
                aCodetablesDir.toString(), aTarget, storeBytes, StoreSeedReport.Normalisations.NONE,
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), folder.lines(aCodetablesDir), List.of());
    }


    /**
     * Refuses to replace codetables the store holds by a folder's zero editions (RV-W11-3): there
     * is no reason to do that through this action, and doing it silently loses data.
     */
    private static void refuseLosingCodetables(Path aCodetablesDir,
            StoredCodetables.Seeded aFromFolder, StoredCodetables aHeld)
        throws IOException
    {
        if (!aFromFolder.editions().isEmpty())
        {
            return;
        }
        String kept;
        OptionalInt newer = aHeld.newerReaderRevision();
        if (aHeld instanceof StoredCodetables.Seeded seeded && !seeded.editions().isEmpty())
        {
            kept = seeded.editions().size() + " editions";
        }
        else if (newer.isPresent())
        {
            kept = "written by a newer build, reader revision " + newer.getAsInt();
        }
        else
        {
            return;
        }
        throw new IOException("The folder " + aCodetablesDir
                + " holds no readable codetable mapping file; the store's codetables (" + kept
                + ") are kept.");
    }


    /**
     * The store's provenance with the codetables line set: replaced in place where the store has
     * one (a second one, which no seed writes, is dropped), else inserted immediately before the
     * errata line — or appended, in a store without an errata line.
     */
    static List<StoreProvenance> provenance(List<StoreProvenance> aStored, StoreProvenance aLine)
    {
        List<StoreProvenance> out = new ArrayList<>(aStored.size() + 1);
        boolean placed = false;
        for (StoreProvenance line : aStored)
        {
            if (CodetablesProvenance.SOURCE.equals(line.source()))
            {
                if (!placed)
                {
                    out.add(aLine);
                    placed = true;
                }
                continue;
            }
            out.add(line);
        }
        if (!placed)
        {
            int errata = -1;
            for (int i = 0; i < out.size(); i++)
            {
                if (StoreErrata.PROVENANCE_SOURCE.equals(out.get(i).source()))
                {
                    errata = i;
                }
            }
            out.add(errata < 0 ? out.size() : errata, aLine);
        }
        return List.copyOf(out);
    }
}
