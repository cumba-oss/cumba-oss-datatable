package net.cumba.datatable.impl.library.dblib;

// OSS-IDENTITY datatable-dblib: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserGroupBean;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserLibraryBean;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserSourceBean;
import net.cumba.datatable.library.GroupPath;
import org.jspecify.annotations.Nullable;

/**
 * The one reader and the one writer of {@code .dblib} files
 * (PLAN-library-groups-dblib-jdbc-databricks LGX-C2 - LGX-C4).
 *
 * <p>
 * <b>Versions.</b> A file without a {@code version} field, or with {@code "version": 1}, is a
 * version 1 file and reads exactly as before groups; it may not hold {@code groups}. A file with
 * {@code "version": 2} may hold them. Any other version is refused, naming it. Unknown fields stay
 * an error, so a typo in a hand-written file fails loudly.
 * </p>
 * <p>
 * <b>Version 2 checks.</b> Every group has a name, unique among its siblings; a group states only
 * the four group settings ({@value #DEFINE_XML}, {@value #STANDARD}, {@value #CT_PACKAGES},
 * {@value #USE_STANDARD_CATALOG}); and no source URI is listed twice in the file. Each refusal
 * names the file and what to fix.
 * </p>
 * <p>
 * <b>Writing</b> follows the owner's ruling LGX-D1: a library without groups is written as version
 * 1 - with no {@code version} field at all, readable by every older reader - and a library with
 * groups as version 2. Null fields are omitted.
 * </p>
 */
public final class DataBrowserLibraryFiles
{

    /** The group setting naming the group's define (the open option of the same name). */
    public static final String DEFINE_XML = "Define-XML";

    /** The group setting naming the group's standard. */
    public static final String STANDARD = "Standard";

    /** The group setting naming the group's controlled terminology packages. */
    public static final String CT_PACKAGES = "CT Packages";

    /** The group setting switching the group's standard catalog on or off. */
    public static final String USE_STANDARD_CATALOG = "Use Standard Catalog";

    /** The four setting names a group may state, in the order the messages list them. */
    public static final List<String> SETTING_NAMES = List.of(DEFINE_XML, STANDARD, CT_PACKAGES,
            USE_STANDARD_CATALOG);

    /** The version of a file with groups. */
    public static final int VERSION_GROUPS = 2;

    private DataBrowserLibraryFiles()
    {
    }


    /**
     * Read and check a {@code .dblib} file.
     *
     * @param aIn
     *            the file's content; not closed here.
     * @param aFile
     *            the file's URI, named by every refusal.
     * @return the library definition.
     * @throws IOException
     *             if the content is no library definition (Jackson's message), or a version / group
     *             check refuses it.
     */
    public static DataBrowserLibraryBean read(InputStream aIn, URI aFile) throws IOException
    {
        DataBrowserLibraryBean bean = new ObjectMapper().readValue(aIn,
                DataBrowserLibraryBean.class);
        check(bean, aFile);
        return bean;
    }


    /**
     * Write a library definition: version 1 (no {@code version} field, no {@code groups}) while it
     * has no group, version 2 when it has one (LGX-D1). Null fields are omitted.
     *
     * @param aBean
     *            the library definition.
     * @param aOut
     *            the stream to write to; not closed here.
     * @throws IOException
     *             if writing fails.
     */
    public static void write(DataBrowserLibraryBean aBean, OutputStream aOut) throws IOException
    {
        ObjectMapper mapper = new ObjectMapper()
                .setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL)
                .enable(SerializationFeature.INDENT_OUTPUT)
                .disable(com.fasterxml.jackson.core.JsonGenerator.Feature.AUTO_CLOSE_TARGET);
        ObjectNode tree = mapper.valueToTree(aBean);
        tree.remove("version");
        tree.remove("groups");
        if (hasGroups(aBean))
        {
            // version first, groups last: the order the documented example reads in
            ObjectNode ordered = mapper.createObjectNode();
            ordered.put("version", VERSION_GROUPS);
            ordered.setAll(tree);
            ordered.set("groups", mapper.valueToTree(aBean.getGroups()));
            tree = ordered;
        }
        mapper.writeValue(aOut, tree);
    }


    /**
     * Whether the definition holds at least one group.
     *
     * @param aBean
     *            the library definition.
     * @return {@code true} for one group or more.
     */
    public static boolean hasGroups(DataBrowserLibraryBean aBean)
    {
        DataBrowserGroupBean[] groups = aBean.getGroups();
        return groups != null && groups.length > 0;
    }


    /**
     * Whether the definition is a version 2 file.
     *
     * @param aBean
     *            the library definition, as {@link #read} accepted it.
     * @return {@code true} for {@code "version": 2}.
     */
    public static boolean isVersion2(DataBrowserLibraryBean aBean)
    {
        Integer version = aBean.getVersion();
        return version != null && version == VERSION_GROUPS;
    }


    /**
     * The group of the definition at a path, walking the nested {@code groups} by name.
     *
     * @param aBean
     *            the library definition.
     * @param aPath
     *            the group's path.
     * @return the group; {@code null} for the root or a path the file does not declare.
     */
    public static @Nullable DataBrowserGroupBean group(DataBrowserLibraryBean aBean,
            GroupPath aPath)
    {
        DataBrowserGroupBean[] level = aBean.getGroups();
        DataBrowserGroupBean found = null;
        for (String segment : aPath.segments())
        {
            found = null;
            if (level != null)
            {
                for (DataBrowserGroupBean group : level)
                {
                    if (group != null && segment.equals(group.getName()))
                    {
                        found = group;
                        break;
                    }
                }
            }
            if (found == null)
            {
                return null;
            }
            level = found.getGroups();
        }
        return found;
    }


    /**
     * The key two source URIs are the same member by: a {@code file:} URI as its absolute,
     * normalized path's URI (so {@code file:/a} and {@code file:///a} meet) plus its fragment, any
     * other URI normalized. A file that exists is keyed by its <b>real</b> path, so a folder
     * reached once through a symbolic link and once directly, or named in another case on a
     * case-insensitive file system (NTFS, APFS), is one source (review RV-T2a LOW-2); a file that
     * cannot be resolved keeps the lexical key.
     *
     * @param aUri
     *            a source or member URI.
     * @return the key.
     */
    static String identityKey(URI aUri)
    {
        return identityKey(aUri, DataBrowserLibraryFiles::realOrNormalized);
    }


    private static String identityKey(URI aUri, UnaryOperator<Path> aReal)
    {
        if ("file".equalsIgnoreCase(aUri.getScheme()))
        {
            try
            {
                String fragment = aUri.getRawFragment();
                String raw = aUri.toString();
                URI file = fragment == null ? aUri
                        : new URI(raw.substring(0, raw.length() - fragment.length() - 1));
                String path = aReal.apply(Path.of(file)).toUri().toString();
                return fragment == null ? path : path + "#" + fragment;
            }
            catch (URISyntaxException | RuntimeException ex)
            {
                // not a usable file URI: compared as written
                return aUri.normalize().toString();
            }
        }
        return aUri.normalize().toString();
    }

    /**
     * The identity keys of one listing (RV-UNCb): {@link #identityKey(URI)}, except that each
     * folder's real path is resolved once per listing and a member is keyed by it plus its name as
     * listed - so a listing pays one resolution per folder, not one per member (a file-system round
     * trip each, a network one on a share). A member that is itself a symbolic link is keyed where
     * it is listed.
     */
    static final class ListingKeys
    {

        private final UnaryOperator<Path> realFolder;

        private final Map<Path, Path> folders = new HashMap<>();

        ListingKeys()
        {
            this(DataBrowserLibraryFiles::realOrNormalized);
        }


        /**
         * The keys of one listing over a given folder resolution.
         *
         * @param aRealFolder
         *            the real path of a folder, else its absolute, normalized one (a test seam).
         */
        ListingKeys(UnaryOperator<Path> aRealFolder)
        {
            this.realFolder = aRealFolder;
        }


        /**
         * The key of a member of this listing.
         *
         * @param aUri
         *            a member URI.
         * @return its key.
         */
        String keyOf(URI aUri)
        {
            return identityKey(aUri, this::real);
        }


        private Path real(Path aPath)
        {
            Path absolute = aPath.toAbsolutePath().normalize();
            Path parent = absolute.getParent();
            Path name = absolute.getFileName();
            if (parent == null || name == null)
            {
                return realFolder.apply(absolute);
            }
            return folders.computeIfAbsent(parent, realFolder).resolve(name);
        }
    }

    /** The real path of an existing file, else the absolute, normalized one. */
    static Path realOrNormalized(Path aPath)
    {
        Path absolute = aPath.toAbsolutePath().normalize();
        try
        {
            return absolute.toRealPath();
        }
        catch (IOException | SecurityException ex)
        {
            // not there (yet), or not to be resolved: the lexical key, as before
            return absolute;
        }
    }


    /**
     * Where a source sits, as a refusal or a note names it.
     *
     * @param aPath
     *            the group's path; the root is the library's top level.
     * @return the readable place.
     */
    static String where(GroupPath aPath)
    {
        return aPath.isRoot() ? "the library root" : "the group " + aPath;
    }


    private static void check(DataBrowserLibraryBean aBean, URI aFile) throws IOException
    {
        Integer version = aBean.getVersion();
        if (version != null && version != 1 && version != VERSION_GROUPS)
        {
            throw new IOException(aFile + " is a version " + version
                    + " library file; this version reads versions 1 and 2");
        }
        if (aBean.getGroups() != null && (version == null || version == 1))
        {
            throw new IOException(aFile + " holds groups, which need version 2 (\"version\": 2)");
        }
        if (!isVersion2(aBean))
        {
            return;
        }
        Map<String, GroupPath> seen = new HashMap<>();
        checkSources(aBean.getSources(), GroupPath.ROOT, seen, aFile);
        checkGroups(aBean.getGroups(), GroupPath.ROOT, seen, aFile);
    }


    private static void checkGroups(DataBrowserGroupBean @Nullable [] aGroups, GroupPath aParent,
            Map<String, GroupPath> aSeen, URI aFile)
        throws IOException
    {
        if (aGroups == null)
        {
            return;
        }
        Set<String> names = new HashSet<>();
        for (DataBrowserGroupBean group : aGroups)
        {
            if (group == null)
            {
                continue;
            }
            String name = group.getName();
            if (name == null || name.isBlank())
            {
                throw new IOException(aFile + ": a group in " + where(aParent) + " has no name");
            }
            GroupPath path = aParent.child(name);
            if (!names.add(name))
            {
                throw new IOException(aFile + ": " + where(path)
                        + " is declared twice; sibling groups need different names");
            }
            Map<String, String> settings = group.getSettings();
            if (settings != null)
            {
                for (String setting : settings.keySet())
                {
                    if (!SETTING_NAMES.contains(setting))
                    {
                        throw new IOException(aFile + ": " + where(path)
                                + " states the unknown setting \"" + setting + "\"; a group states "
                                + String.join(", ", SETTING_NAMES));
                    }
                }
            }
            checkSources(group.getSources(), path, aSeen, aFile);
            checkGroups(group.getGroups(), path, aSeen, aFile);
        }
    }


    private static void checkSources(DataBrowserSourceBean @Nullable [] aSources, GroupPath aPath,
            Map<String, GroupPath> aSeen, URI aFile)
        throws IOException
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
            String key;
            try
            {
                key = identityKey(new URI(source.getUri()));
            }
            catch (URISyntaxException ex)
            {
                // the library skips a source that is no URI, as it always did
                key = source.getUri();
            }
            GroupPath first = aSeen.putIfAbsent(key, aPath);
            if (first != null)
            {
                throw new IOException(aFile + ": the source " + source.getUri()
                        + " is listed twice, in " + where(first) + " and in " + where(aPath)
                        + "; a member belongs to one group");
            }
        }
    }
}
