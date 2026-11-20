package net.cumba.datatable.impl.library.dblib;

// OSS-IDENTITY datatable-dblib: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.net.URI;
import java.util.List;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import net.cumba.datatable.library.ILibraryMember;
import org.jspecify.annotations.Nullable;

/**
 * A member of a {@link DataBrowserLibrary}. Each member represents a single dataset that can be
 * loaded from its URI.
 */
@EqualsAndHashCode(onlyExplicitlyIncluded = true)
public class DataBrowserMember implements ILibraryMember
{

    @Getter
    @EqualsAndHashCode.Include
    private final DataBrowserLibrary library;

    @Getter
    @EqualsAndHashCode.Include
    private final URI uri;

    @Getter
    private final String name;

    @Getter
    private final @Nullable String label;

    /**
     * The member's group path (PLAN-library-groups-dblib-jdbc-databricks LGX-C5); empty at the
     * root.
     */
    private final List<String> groupPath;

    /**
     * Create a member; two members are equal when they have the same library and URI.
     *
     * @param aLibrary
     *            the library that resolved the member.
     * @param aUri
     *            the URI the dataset is loaded from.
     * @param aName
     *            the member name.
     * @param aLabel
     *            the member label, may be null.
     */
    public DataBrowserMember(DataBrowserLibrary aLibrary, URI aUri, String aName,
            @Nullable String aLabel)
    {
        this(aLibrary, aUri, aName, aLabel, List.of());
    }


    /**
     * Create a member of a group; two members are equal when they have the same library and URI
     * (member URIs are unique in a listing, so the path takes no part).
     *
     * @param aLibrary
     *            the library that resolved the member.
     * @param aUri
     *            the URI the dataset is loaded from.
     * @param aName
     *            the member name.
     * @param aLabel
     *            the member label, may be null.
     * @param aGroupPath
     *            the group names, outermost first; empty at the library's root.
     */
    public DataBrowserMember(DataBrowserLibrary aLibrary, URI aUri, String aName,
            @Nullable String aLabel, List<String> aGroupPath)
    {
        library = aLibrary;
        uri = aUri;
        name = aName;
        label = aLabel;
        groupPath = List.copyOf(aGroupPath);
    }


    @Override
    public List<String> getGroupPath()
    {
        return groupPath;
    }

}
