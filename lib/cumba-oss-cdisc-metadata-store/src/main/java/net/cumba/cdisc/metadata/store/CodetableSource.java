package net.cumba.cdisc.metadata.store;

import java.util.Objects;

/**
 * One codetable mapping file the part was read from: its file name in the user's folder and the
 * lowercase sha256 hex of its bytes. A surface compares these against the folder to tell the user
 * that the folder changed since the last seed.
 *
 * @param file
 *            the file name (no directory)
 * @param sha256
 *            the lowercase sha256 hex of the file's bytes
 */
public record CodetableSource(String file, String sha256)
{

    /** Validates the components. */
    public CodetableSource
    {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(sha256, "sha256");
    }
}
