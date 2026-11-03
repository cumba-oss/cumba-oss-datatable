package net.cumba.cdisc.metadata.store.seed.codetable;

import java.io.IOException;
import java.nio.file.Path;

/**
 * A metadata store whose codetables part was written by a NEWER codetable reader than this build's
 * ({@code readerRevision > }{@link CodetableFolderReader#REVISION}), so this build cannot bind it.
 * Typed, the sibling of {@code StoreFormatException} for the codetables part, so every surface can
 * recognise the case without parsing a message (review REV-C L-2).
 *
 * <p>
 * The message is deliberately NEUTRAL, like {@code StoreFormatException}'s (review round 2, M-NEWER
 * d): it names the file and the two revisions and says a newer build wrote the part — never what to
 * do, because the core cannot know the surface. Each surface appends its own remedy: its codetables
 * folder option, or its own explicit-refresh switch, or an upgrade of that tool.
 * </p>
 */
public final class CodetablesFromNewerReaderException extends IOException
{

    private static final long serialVersionUID = 1L;

    private final String store;

    private final int foundRevision;

    /**
     * @param aStore
     *            the store file
     * @param aFoundRevision
     *            the {@code readerRevision} its codetables part declares, greater than
     *            {@link CodetableFolderReader#REVISION}
     */
    public CodetablesFromNewerReaderException(Path aStore, int aFoundRevision)
    {
        super(describe(aStore.toString(), aFoundRevision));
        store = aStore.toString();
        foundRevision = aFoundRevision;
    }


    /**
     * The neutral message, rebuilt from the fields — never {@code null}, unlike
     * {@link #getMessage()}'s contract, so a surface can wrap it without a null check.
     */
    public String describe()
    {
        return describe(store, foundRevision);
    }


    private static String describe(String aStore, int aFoundRevision)
    {
        return "metadata store " + aStore + " holds codetables of reader revision " + aFoundRevision
                + "; this build reads revision " + CodetableFolderReader.REVISION
                + "; they were written by a newer build";
    }


    /** The reader revision the store's codetables part declares. */
    public int foundRevision()
    {
        return foundRevision;
    }


    /** The reader revision this build reads ({@link CodetableFolderReader#REVISION}). */
    public int knownRevision()
    {
        return CodetableFolderReader.REVISION;
    }
}
