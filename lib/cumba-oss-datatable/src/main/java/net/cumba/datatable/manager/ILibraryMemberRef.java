package net.cumba.datatable.manager;

import java.util.List;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.library.ILibraryMember;
import org.jspecify.annotations.Nullable;

/**
 * A LibraryMemberRef is a reference to an {@link ILibraryMember} with an attached manager. The
 * reference itself is not able to provide any extended information, but it knows the manager the
 * reference is handled from.
 */
public interface ILibraryMemberRef
{

    /**
     * Returns the manager that can be used to access the content of the related
     * {@link IDataTableLibrary}.
     *
     * @return the manager, that can be used to a access the content of the related
     *         {@link IDataTableLibrary}.
     */
    IDataTableManager getManager();


    /**
     * Returns the name of the referenced member (not of its library).
     *
     * @return the name of the member.
     */
    String getName();


    /**
     * Returns the label of the member.
     *
     * @return the label of the member.
     */
    @Nullable
    String getLabel();


    /**
     * Returns the URI of the member.
     *
     * @return the URI of the member.
     */
    @Nullable
    String getUri();


    /**
     * The groups the member sits in inside its library, outermost first (PLAN-library-member-groups
     * LG-D1, LG-D8, LG-D16), as {@link ILibraryMember#getGroupPath()} answers it. Empty (the
     * default) for a member at the library's root. Part of what names a member: in a library with
     * groups, the member {@code AE} of group {@code SDTM} and the member {@code AE} of group
     * {@code RAW} are two members ({@link net.cumba.datatable.library.MemberNames#of}).
     *
     * @return the group path, immutable, never {@code null}.
     */
    default List<String> getGroupPath()
    {
        return List.of();
    }
}
