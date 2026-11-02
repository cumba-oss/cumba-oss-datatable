package net.cumba.datatable.impl.io;

// OSS-IDENTITY datatable-host-route: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.io.File;
import java.net.URI;
import java.nio.file.Path;
import java.util.function.Function;
import net.cumba.datatable.help.URIHelper;

/**
 * The local {@link File} of a {@code file:} URI, by the dispatch rule of
 * {@link URIHelper#openStream(URI)} (PLAN-file-uri-unc-access FU5): a {@code file:} URI with a host
 * that {@code Path.of} accepts ({@code file://HOST/share/x}, a Windows UNC path, incl.
 * {@code localhost}) is mapped through that path, its fragment dropped first; every other URI is
 * {@link File#File(URI)}, exactly as before — including a host {@code Path.of} refuses (every host
 * off Windows), which keeps that constructor's refusal.
 */
public final class LocalFileUris
{

    private LocalFileUris()
    {
        // static helpers only
    }


    /**
     * The local file of {@code aFileUri}; see the class comment.
     *
     * @param aFileUri
     *            a {@code file:} URI.
     * @return the file.
     * @throws IllegalArgumentException
     *             where {@link File#File(URI)} refuses the URI and the host route does not apply.
     */
    public static File asFile(URI aFileUri)
    {
        return asFile(aFileUri, Path::of);
    }


    /**
     * Visible for tests: {@link #asFile(URI)} with the host route's resolver injected (the
     * one-argument form passes {@code Path::of}, which refuses every host off Windows), so a test
     * can drive the host route on any platform.
     *
     * @param aFileUri
     *            a {@code file:} URI.
     * @param aHostResolver
     *            maps a fragment-free {@code file:} URI with a host to its path; throws
     *            {@link IllegalArgumentException} for a host it refuses.
     * @return the file.
     * @throws IllegalArgumentException
     *             where {@link File#File(URI)} refuses the URI and the host route does not apply.
     */
    @SuppressWarnings("PMD.EmptyCatchBlock")
    public static File asFile(URI aFileUri, Function<URI, Path> aHostResolver)
    {
        String authority = aFileUri.getAuthority();
        if ("file".equalsIgnoreCase(aFileUri.getScheme()) && authority != null
                && !authority.isEmpty())
        {
            URI bare = aFileUri.getFragment() == null ? aFileUri
                    : URIHelper.replaceFragment(aFileUri, null);
            try
            {
                return aHostResolver.apply(bare).toFile();
            }
            catch (IllegalArgumentException _)
            {
                // A host the resolver refuses (Path.of off Windows): today's route below.
            }
        }
        return new File(aFileUri);
    }
}
