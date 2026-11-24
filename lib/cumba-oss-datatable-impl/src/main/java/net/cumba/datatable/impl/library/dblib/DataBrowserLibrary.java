package net.cumba.datatable.impl.library.dblib;

// OSS-IDENTITY datatable-dblib: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import lombok.CustomLog;
import lombok.Getter;
import lombok.NonNull;
import net.cumba.datatable.help.CDT;
import net.cumba.datatable.impl.library.AbstractDataTableLibrary;
import net.cumba.datatable.impl.library.LibraryMemberComparator;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserGroupBean;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserLibraryBean;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserSourceBean;
import net.cumba.datatable.library.GroupPath;
import org.jspecify.annotations.Nullable;

/**
 * A configurable library implementation that supports multiple source types including local files,
 * directories, and remote URIs. The library definition is stored as a JSON file with the
 * {@code .dblib} extension.
 * <p>
 * File system sources are re-evaluated on each member listing to reflect backend changes.
 * </p>
 * <p>
 * A version 2 file declares groups (PLAN-library-groups-dblib-jdbc-databricks LGX-C5): each group's
 * sources resolve as the top-level ones, their members carrying the group's path. Member URIs are
 * unique in a version 2 listing (LGX-C6): a member a later source finds again - a directory source
 * of one group and a file in that directory named by another - is kept where it was first declared
 * (the root's sources first, then the groups depth-first in file order), and the listing's
 * {@link #getListingNotes() notes} name the URI and both places. A version 1 file lists as it
 * always did.
 * </p>
 */
@CustomLog
public class DataBrowserLibrary extends AbstractDataTableLibrary
{

    @Getter
    private final DataBrowserLibraryBean bean;

    /** The notes of the latest listing (LGX-C6), replaced as a whole by every listing. */
    private volatile List<String> listingNotes = List.of();

    /**
     * Create the library described by a parsed {@code .dblib} definition; its name and label are
     * the definition's. The sources are not resolved here but on every {@link #getMembers()}.
     *
     * @param aUri
     *            the URI of the {@code .dblib} file, which identifies the library.
     * @param aBean
     *            the parsed library definition.
     */
    public DataBrowserLibrary(@NonNull URI aUri, @NonNull DataBrowserLibraryBean aBean)
    {
        super(aBean.getName(), aBean.getLabel(), aUri, DataBrowserLibrarySupplier.FI_DBLIB);
        bean = aBean;
    }


    @Override
    public String getType()
    {
        return "databrowser";
    }


    /**
     * Resolves all configured sources to library members. File system paths are evaluated against
     * the current file system state on each call.
     *
     * @return a stream of resolved library members, sorted by group path and name.
     * @throws IOException
     *             if an I/O error occurs during directory listing.
     */
    public Stream<DataBrowserMember> getMembers() throws IOException
    {
        List<DataBrowserMember> members = new ArrayList<>();
        resolveSources(bean.getSources(), GroupPath.ROOT, members);
        resolveGroups(bean.getGroups(), GroupPath.ROOT, members);
        if (DataBrowserLibraryFiles.isVersion2(bean))
        {
            members = withoutOverlaps(members);
        }
        members.sort(new LibraryMemberComparator());
        return members.stream();
    }


    /**
     * The notes of the latest {@link #getMembers() listing}: one line per member URI a later source
     * found again (version 2 only, LGX-C6). Read without listing.
     *
     * @return the notes; empty for none.
     */
    public List<String> getListingNotes()
    {
        return listingNotes;
    }


    /**
     * How deep the file's declared groups go: {@code 0} for a file without groups.
     *
     * @return the depth of the declared group tree.
     */
    public int getDeclaredGroupDepth()
    {
        return depth(bean.getGroups());
    }


    private static int depth(DataBrowserGroupBean @Nullable [] aGroups)
    {
        int max = 0;
        if (aGroups != null)
        {
            for (DataBrowserGroupBean group : aGroups)
            {
                if (group != null)
                {
                    max = Math.max(max, 1 + depth(group.getGroups()));
                }
            }
        }
        return max;
    }


    private void resolveSources(DataBrowserSourceBean @Nullable [] aSources, GroupPath aPath,
            List<DataBrowserMember> aMembers)
    {
        if (aSources == null)
        {
            return;
        }
        for (DataBrowserSourceBean source : aSources)
        {
            if (source == null)
            {
                continue;
            }
            resolveSource(source, aPath, aMembers);
        }
    }


    private void resolveGroups(DataBrowserGroupBean @Nullable [] aGroups, GroupPath aParent,
            List<DataBrowserMember> aMembers)
    {
        if (aGroups == null)
        {
            return;
        }
        for (DataBrowserGroupBean group : aGroups)
        {
            String name = group == null ? null : group.getName();
            if (name == null || name.isBlank())
            {
                continue;
            }
            GroupPath path = aParent.child(name);
            resolveSources(group.getSources(), path, aMembers);
            resolveGroups(group.getGroups(), path, aMembers);
        }
    }


    /**
     * The members with every URI once, the first found kept (LGX-C6); sets the listing's notes.
     */
    private List<DataBrowserMember> withoutOverlaps(List<DataBrowserMember> aMembers)
    {
        Map<String, DataBrowserMember> first = new LinkedHashMap<>();
        List<String> notes = new ArrayList<>();
        DataBrowserLibraryFiles.ListingKeys keys = new DataBrowserLibraryFiles.ListingKeys();
        for (DataBrowserMember member : aMembers)
        {
            String key = keys.keyOf(member.getUri());
            DataBrowserMember kept = first.putIfAbsent(key, member);
            if (kept != null)
            {
                GroupPath keptAt = GroupPath.of(kept.getGroupPath());
                notes.add(member.getUri() + " is found in " + DataBrowserLibraryFiles.where(keptAt)
                        + " and in "
                        + DataBrowserLibraryFiles.where(GroupPath.of(member.getGroupPath()))
                        + "; it is listed in " + DataBrowserLibraryFiles.where(keptAt) + " only");
            }
        }
        listingNotes = List.copyOf(notes);
        return new ArrayList<>(first.values());
    }


    private void resolveSource(DataBrowserSourceBean aSource, GroupPath aPath,
            List<DataBrowserMember> aMembers)
    {
        URI sourceUri;
        try
        {
            sourceUri = new URI(aSource.getUri());
        }
        catch (URISyntaxException ex)
        {
            LOGGER.log(System.Logger.Level.WARNING, "Invalid source URI: {0}", aSource.getUri(),
                    ex);
            return;
        }

        if ("file".equalsIgnoreCase(sourceUri.getScheme()))
        {
            resolveFileSource(sourceUri, aSource, aPath, aMembers);
        }
        else
        {
            resolveSingleMember(sourceUri, aSource, aPath, aMembers);
        }
    }


    private void resolveFileSource(URI aUri, DataBrowserSourceBean aSource, GroupPath aPath,
            List<DataBrowserMember> aMembers)
    {
        Path path;
        try
        {
            // A source naming one member of a multi-table file carries the member as its fragment
            // (lib.xpt#DM, the leaf of a single-file define, PLAN-convert-dialog-fixes CD6), which
            // Path.of refuses. The file is the URI without it; the member keeps the whole URI and
            // the format's provider picks the member by the fragment.
            path = Path.of(withoutFragment(aUri));
        }
        catch (Exception ex)
        {
            LOGGER.log(System.Logger.Level.WARNING, "Cannot resolve file path: {0}", aUri, ex);
            return;
        }

        if (!Files.exists(path))
        {
            // Silently ignore non-existing paths
            return;
        }

        if (Files.isDirectory(path))
        {
            resolveDirectorySource(path, aPath, aMembers);
        }
        else
        {
            // Single file: use source name/label, default name from the fragment (the member of a
            // multi-table file), else from the filename
            String name = aSource.getName();
            if (CDT.isBlankOrNull(name))
            {
                String fragment = aUri.getFragment();
                if (!CDT.isBlankOrNull(fragment))
                {
                    name = fragment.toUpperCase(Locale.ROOT);
                }
                else
                {
                    String fileName = path.getFileName() != null ? path.getFileName().toString()
                            : path.toString();
                    name = CDT.getBeforeLast(fileName, '.').toUpperCase(Locale.ROOT);
                }
            }
            aMembers.add(
                    new DataBrowserMember(this, aUri, name, aSource.getLabel(), aPath.segments()));
        }
    }


    /**
     * The URI without its fragment: the file a {@code file.xpt#MEMBER} source names.
     *
     * <p>
     * ⚠ Cut from the <b>raw</b> string. Rebuilding it from the decoded scheme-specific part
     * ({@code new URI(scheme, ssp, null)}) turns an encoded {@code %3F} back into a {@code ?},
     * which the parser then reads as a query — {@code Path.of} refuses a URI with a query, and the
     * member was dropped (CD5 review LOW-1).
     * </p>
     */
    private static URI withoutFragment(URI aUri) throws URISyntaxException
    {
        String fragment = aUri.getRawFragment();
        if (fragment == null)
        {
            return aUri;
        }
        String raw = aUri.toString();
        return new URI(raw.substring(0, raw.length() - fragment.length() - 1));
    }


    private void resolveDirectorySource(Path aDirectory, GroupPath aPath,
            List<DataBrowserMember> aMembers)
    {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(aDirectory))
        {
            for (Path entry : stream)
            {
                if (Files.isRegularFile(entry))
                {
                    String fileName = entry.getFileName() != null ? entry.getFileName().toString()
                            : entry.toString();
                    String name = CDT.getBeforeLast(fileName, '.').toUpperCase(Locale.ROOT);
                    aMembers.add(new DataBrowserMember(this, entry.toUri(), name, null,
                            aPath.segments()));
                }
            }
        }
        catch (IOException ex)
        {
            LOGGER.log(System.Logger.Level.WARNING, "Failed to list directory: {0}", aDirectory,
                    ex);
        }
    }


    private void resolveSingleMember(URI aUri, DataBrowserSourceBean aSource, GroupPath aPath,
            List<DataBrowserMember> aMembers)
    {
        String name = aSource.getName();
        if (CDT.isBlankOrNull(name))
        {
            name = aUri.toString();
        }
        aMembers.add(new DataBrowserMember(this, aUri, name, aSource.getLabel(), aPath.segments()));
    }

}
