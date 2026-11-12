package net.cumba.datatable.library;

import java.net.URI;
import java.util.List;

import net.cumba.datatable.io.FileInfo;
import org.jspecify.annotations.Nullable;

/**
 * Interface for elements that are library members.
 */
public interface ILibraryMember
{

    /**
     * Returns the name of the member.
     *
     * @return the name of the member.
     */
    String getName();


    /**
     * Returns the optional label of the member.
     *
     * @return the optional label of the member.
     */
    @Nullable
    String getLabel();


    /**
     * Returns a URI that is referenced by the member.
     *
     * @return a URI that is referenced by the member.
     */
    URI getUri();


    /**
     * Returns the file type to read the member as when the caller gives none; provider suppliers
     * use it to choose and call a provider for the member's {@link #getUri()}.
     *
     * @return the default file info of the member, or {@code null} (the default) when it is not
     *         known and the type is derived from the URI.
     */
    default @Nullable FileInfo getFileInfo()
    {
        return null;
    }


    /**
     * Returns the library, this member is from.
     *
     * @return the library, this member is from.
     */
    IDataTableLibrary getLibrary();


    /**
     * The groups the member sits in inside its library, outermost first (PLAN-library-member-groups
     * LG-D1, LG-D16): a folder library's sub-folders, an R or Python environment's containers.
     * Empty (the default) for a member at the library's root, which is every member of a library
     * without groups. The member's {@link #getName() name} stays its own name; two members of one
     * name in different groups are two members, each with its own {@link #getUri() URI}.
     *
     * @return the group path, immutable, never {@code null}.
     */
    default List<String> getGroupPath()
    {
        return List.of();
    }
}
