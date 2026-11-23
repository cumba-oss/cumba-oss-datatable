package net.cumba.cdisc.metadata.store.seed;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.ReferenceListState;
import net.cumba.cdisc.metadata.store.StoreProvenance;
import net.cumba.cdisc.metadata.store.StoredReferenceLists;
import org.jspecify.annotations.Nullable;

/**
 * The shipped reference lists (PLAN-feature-store-iso3166-countries ISO-D4, exception E17 of
 * {@code cdisc-library-access.md}): the class-path resource {@value #RESOURCE} beside the errata
 * register — today the ISO 3166-1 alpha-3 code elements compiled from Unicode CLDR release 49,
 * codes only, under the Unicode License v3 whose notice ships beside it
 * ({@code metadata/store/LICENSE-Unicode-3.0-cldr.txt}). Every seed writes them into the store's
 * {@code ref/reference-lists.json} part ({@link SeedRun}); no seed source is read for them and
 * nothing is downloaded at seed or validation time.
 *
 * <p>
 * The loader refuses — a build defect, never a runtime condition — a missing resource, one that is
 * not the part's allowlisted shape, and one whose revision is not
 * {@link StoredReferenceLists#REVISION} or that lacks a list this build knows.
 * </p>
 *
 * <p>
 * The resource's sha256 is recorded as the {@value #PROVENANCE_SOURCE} provenance line (ref
 * {@code sha256:<hex> lists:<id@edition,…>}). {@link #shippedDigest()},
 * {@link #recordedDigest(MetadataStore)} and {@link #isCurrent(MetadataStore)} — the
 * {@link StoreErrata} trio — let a surface that opens an existing store (coreJ REST, the rule
 * editor) re-seed a store whose lists are not this build's (LOW-3); {@link #writtenByNewerBuild}
 * tells it not to, for a newer build's part (MED-B).
 * </p>
 */
public final class StoreReferenceLists
{

    /** The class-path resource. */
    static final String RESOURCE = "/metadata/store/reference-lists.json";

    /** The manifest provenance source of the reference-lists line. */
    public static final String PROVENANCE_SOURCE = "store-reference-lists";

    /** The ref prefix of the digest, as the errata register's. */
    static final String DIGEST_PREFIX = "sha256:";

    /** Separates the digest from the written lists in the provenance ref. */
    static final String LISTS_SEPARATOR = " lists:";

    /** The part's zip entry name (the store format's {@code ENTRY_REF_LISTS}). */
    private static final String PART = "ref/reference-lists.json";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final StoredReferenceLists lists;

    private final String digest;

    private StoreReferenceLists(StoredReferenceLists aLists, String aDigest)
    {
        lists = aLists;
        digest = aDigest;
    }


    /**
     * Loads the shipped lists from the class path.
     *
     * @return the shipped lists
     * @throws IllegalStateException
     *             when the resource is missing or malformed — a build defect
     */
    static StoreReferenceLists load()
    {
        try (InputStream in = StoreReferenceLists.class.getResourceAsStream(RESOURCE))
        {
            if (in == null)
            {
                throw new IllegalStateException("reference lists missing: " + RESOURCE);
            }
            return parse(in.readAllBytes(), RESOURCE);
        }
        catch (IOException e)
        {
            throw new UncheckedIOException("reference lists unreadable: " + RESOURCE, e);
        }
    }


    /**
     * Parses a reference-lists document as the shipped resource must be.
     *
     * @param aBytes
     *            the document
     * @param aWhere
     *            names the document in a refusal
     * @return the lists
     * @throws IllegalStateException
     *             when the document is not the allowlisted shape, not of this build's revision, or
     *             lacks a list this build knows
     */
    static StoreReferenceLists parse(byte[] aBytes, String aWhere)
    {
        StoredReferenceLists parsed;
        try
        {
            parsed = StoredReferenceLists.fromJson(aBytes);
        }
        catch (IOException e)
        {
            throw new IllegalStateException("reference lists " + aWhere
                    + " are malformed (a build defect): " + e.getMessage(), e);
        }
        if (parsed.state() != ReferenceListState.SEEDED
                || parsed.revision() != StoredReferenceLists.REVISION)
        {
            throw new IllegalStateException("reference lists " + aWhere + " are revision "
                    + parsed.revision() + "; this build writes revision "
                    + StoredReferenceLists.REVISION + " (a build defect)");
        }
        for (String known : StoredReferenceLists.KNOWN_GRAMMARS.keySet())
        {
            if (parsed.entry(known).isEmpty())
            {
                throw new IllegalStateException("reference lists " + aWhere + " lack the list "
                        + known + " this build serves (a build defect)");
            }
        }
        return new StoreReferenceLists(parsed, sha256(aBytes));
    }


    /**
     * The shipped lists.
     *
     * @return the lists, {@link ReferenceListState#SEEDED}
     */
    StoredReferenceLists lists()
    {
        return lists;
    }


    /**
     * The lowercase sha256 hex of the shipped resource's bytes.
     *
     * @return the digest
     */
    String digest()
    {
        return digest;
    }


    /**
     * The ref of the provenance line a seed writes:
     * {@code sha256:<resource hex> lists:<id@edition,…>} over the lists it wrote (the shipped ones,
     * then any carried).
     *
     * @param aWritten
     *            the lists the seed writes
     * @return the ref
     */
    String provenanceRef(StoredReferenceLists aWritten)
    {
        return DIGEST_PREFIX + digest + LISTS_SEPARATOR + String.join(",",
                aWritten.lists().stream().map(e -> e.id() + "@" + e.edition()).toList());
    }


    /**
     * This build's lists as a seed records them: {@code sha256:<lower-case hex>} over the bytes of
     * the shipped resource {@value #RESOURCE} — the first token of the {@value #PROVENANCE_SOURCE}
     * line's ref.
     *
     * @return the digest ref, never {@code null}
     * @throws IllegalStateException
     *             when the shipped resource is missing or malformed — a build defect
     */
    public static String shippedDigest()
    {
        return Shipped.DIGEST;
    }


    /**
     * The reference-lists digest {@code aStore} records: the first token of the ref of its first
     * {@value #PROVENANCE_SOURCE} provenance line, in the form {@link #shippedDigest()} returns.
     *
     * @param aStore
     *            an open store
     * @return the recorded digest, or {@code null} when the store records none (seeded by a build
     *         that did not know the lists, or written by hand)
     */
    public static @Nullable String recordedDigest(MetadataStore aStore)
    {
        for (StoreProvenance line : aStore.manifest().provenance())
        {
            if (PROVENANCE_SOURCE.equals(line.source()))
            {
                int end = line.ref().indexOf(' ');
                return end < 0 ? line.ref() : line.ref().substring(0, end);
            }
        }
        return null;
    }


    /**
     * Whether {@code aStore} holds this build's reference lists: its part is bound
     * ({@link ReferenceListState#SEEDED}) and its provenance records {@link #shippedDigest()},
     * which every seed of this build writes. {@code false} for a store seeded before the lists
     * existed, by a build with other lists, or re-seeded by an older build that dropped the part
     * while it carried the line (the part decides, never the line alone).
     *
     * @param aStore
     *            an open store
     * @return whether the store holds this build's lists
     */
    public static boolean isCurrent(MetadataStore aStore)
    {
        return aStore.referenceLists().state() == ReferenceListState.SEEDED
                && shippedDigest().equals(recordedDigest(aStore));
    }


    /**
     * Whether {@code aStore}'s reference-lists part was written by a NEWER build
     * ({@link ReferenceListState#FROM_NEWER_READER}): a surface that re-seeds a stale store on its
     * own must leave such a store alone (CL-P56 MED-B), or two builds sharing it would re-seed it
     * at every start.
     *
     * @param aStore
     *            an open store
     * @return whether a newer build wrote the part
     */
    public static boolean writtenByNewerBuild(MetadataStore aStore)
    {
        return aStore.referenceLists().state() == ReferenceListState.FROM_NEWER_READER;
    }


    /**
     * The revision of a reference-lists part at {@code aStoreFile} that a NEWER build wrote, read
     * from that one entry without opening the store (a refresh seed ignores the baseline but still
     * reports the downgrade). Anything unreadable answers empty.
     *
     * @param aStoreFile
     *            the store file
     * @return the newer revision, or empty
     */
    static OptionalInt newerRevisionAt(Path aStoreFile)
    {
        try
        {
            Optional<byte[]> part = partAt(aStoreFile);
            if (part.isEmpty())
            {
                return OptionalInt.empty();
            }
            JsonNode revision = MAPPER.readTree(part.get()).path("revision");
            return revision.isInt() && revision.intValue() > StoredReferenceLists.REVISION
                    ? OptionalInt.of(revision.intValue())
                    : OptionalInt.empty();
        }
        catch (IOException e)
        {
            return OptionalInt.empty();
        }
    }


    /**
     * The lists of a reference-lists part at {@code aStoreFile} of a revision this build binds
     * whose ids are not in {@code aShippedIds}, read from that one entry without opening the store:
     * a refresh seed ignores the baseline, so it drops them, and reports the drop (RV-P56T2 LOW-3).
     * A newer build's part (the {@link #newerRevisionAt revision probe}'s case), no part and
     * anything unreadable answer an empty list.
     *
     * @param aStoreFile
     *            the store file
     * @param aShippedIds
     *            the list ids this build ships
     * @return the part's lists of the other ids, in the part's order
     */
    static List<StoredReferenceLists.Entry> unknownListsAt(Path aStoreFile, Set<String> aShippedIds)
    {
        try
        {
            Optional<byte[]> part = partAt(aStoreFile);
            if (part.isEmpty())
            {
                return List.of();
            }
            return StoredReferenceLists.fromJson(part.get()).lists().stream()
                    .filter(e -> !aShippedIds.contains(e.id())).toList();
        }
        catch (IOException | IllegalArgumentException e)
        {
            return List.of();
        }
    }


    /** The part's bytes at {@code aStoreFile}; empty without a file or without the part. */
    private static Optional<byte[]> partAt(Path aStoreFile) throws IOException
    {
        if (!Files.isRegularFile(aStoreFile))
        {
            return Optional.empty();
        }
        try (ZipFile zip = new ZipFile(aStoreFile.toFile()))
        {
            ZipEntry entry = zip.getEntry(PART);
            if (entry == null)
            {
                return Optional.empty();
            }
            try (InputStream in = zip.getInputStream(entry))
            {
                return Optional.of(in.readAllBytes());
            }
        }
    }


    private static String sha256(byte[] aBytes)
    {
        try
        {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(aBytes));
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException("JVM without SHA-256", e);
        }
    }

    /** This build's lists digest, computed once on first use (a holder, as the errata's). */
    private static final class Shipped
    {

        static final String DIGEST = DIGEST_PREFIX + load().digest();
    }
}
