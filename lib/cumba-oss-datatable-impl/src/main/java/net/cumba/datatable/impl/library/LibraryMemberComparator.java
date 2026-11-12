package net.cumba.datatable.impl.library;

// OSS-IDENTITY datatable-library-groups: byte-identical in cumba-datatable and
// cumba-oss-datatable. Edit in cumba-datatable, then copy; check_oss_identity.py fails on any
// divergence.

import java.util.Comparator;
import java.util.List;

import net.cumba.datatable.library.ILibraryMember;

/**
 * Orders library members as a tree shows them (PLAN-library-member-groups LG-D19): at every level
 * the groups come first, then the members, each by name ignoring case. Two members are compared
 * along their {@link ILibraryMember#getGroupPath() group paths}: where the paths part, the group
 * names decide; a member whose path ends there sorts after every member below a group of that
 * level. Members of one group are ordered by name, ignoring case. In a library without groups this
 * is the order by name it always was; a {@code null} member or a member without a name sorts last.
 */
public class LibraryMemberComparator implements Comparator<ILibraryMember>
{

    @Override
    public int compare(ILibraryMember aMember1, ILibraryMember aMember2)
    {
        String name1 = (aMember1 != null) ? aMember1.getName() : null;
        String name2 = (aMember2 != null) ? aMember2.getName() : null;
        if (name1 == null)
        {
            return name2 == null ? 0 : 1;
        }
        if (name2 == null)
        {
            return -1;
        }
        int byPath = comparePaths(aMember1.getGroupPath(), aMember2.getGroupPath());
        return byPath != 0 ? byPath : name1.compareToIgnoreCase(name2);
    }


    /**
     * The order of two group paths: by group name, ignoring case, where they part; the path that
     * goes on (a group at that level) before the one that ends there (a member at that level).
     * Names equal but for their case are told apart exactly, so two groups never tie.
     *
     * @param aPath1
     *            the first path.
     * @param aPath2
     *            the second path.
     * @return negative, zero or positive.
     */
    public static int comparePaths(List<String> aPath1, List<String> aPath2)
    {
        int common = Math.min(aPath1.size(), aPath2.size());
        for (int i = 0; i < common; i++)
        {
            int c = aPath1.get(i).compareToIgnoreCase(aPath2.get(i));
            if (c == 0)
            {
                c = aPath1.get(i).compareTo(aPath2.get(i));
            }
            if (c != 0)
            {
                return c;
            }
        }
        // the deeper path sits in a group of this level: groups before members
        return Integer.compare(aPath2.size(), aPath1.size());
    }
}
