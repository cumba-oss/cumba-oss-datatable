package net.cumba.datatable.library;

// OSS-IDENTITY datatable-library-groups: byte-identical in cumba-datatable and
// cumba-oss-datatable. Edit in cumba-datatable, then copy; check_oss_identity.py fails on any
// divergence.

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * A path of group names inside a library (PLAN-library-member-groups LG-D1, LG-D2, LG-D16): the
 * groups a member sits in, outermost first. The empty path is the library's root, where the members
 * of a library without groups live. A group exists only through the members below it; its name is
 * free text (a folder's name, a container's variable), compared exactly.
 *
 * @param segments
 *            the group names, outermost first; never {@code null}, no segment {@code null} or
 *            empty. Copied, immutable.
 */
public record GroupPath(List<String> segments)
{

    /** The library's root: no group. */
    public static final GroupPath ROOT = new GroupPath(List.of());

    /**
     * The depth a provider declares when it does not bound the depth of its groups
     * ({@link ILibraryProvider#maxGroupDepth}).
     */
    public static final int UNLIMITED = Integer.MAX_VALUE;

    /**
     * Canonical form: an immutable copy; a {@code null} or empty segment is refused.
     */
    public GroupPath
    {
        segments = List.copyOf(Objects.requireNonNull(segments, "segments"));
        for (String segment : segments)
        {
            if (segment.isEmpty())
            {
                throw new IllegalArgumentException("a group name is never empty: " + segments);
            }
        }
    }


    /**
     * The path of the given group names.
     *
     * @param aSegments
     *            the group names, outermost first; {@code null} or empty is {@link #ROOT}.
     * @return the path.
     */
    public static GroupPath of(@Nullable List<String> aSegments)
    {
        return aSegments == null || aSegments.isEmpty() ? ROOT : new GroupPath(aSegments);
    }


    /**
     * The path of the given group names.
     *
     * @param aSegments
     *            the group names, outermost first.
     * @return the path.
     */
    public static GroupPath of(String... aSegments)
    {
        return aSegments.length == 0 ? ROOT : new GroupPath(List.of(aSegments));
    }


    /**
     * Whether this is the library's root.
     *
     * @return {@code true} for the empty path.
     */
    public boolean isRoot()
    {
        return segments.isEmpty();
    }


    /**
     * The number of groups on the path.
     *
     * @return {@code 0} for the root.
     */
    public int depth()
    {
        return segments.size();
    }


    /**
     * The path of the group of the given name inside this one.
     *
     * @param aName
     *            the group's name, not empty.
     * @return the child's path.
     */
    public GroupPath child(String aName)
    {
        List<String> all = new ArrayList<>(segments.size() + 1);
        all.addAll(segments);
        all.add(Objects.requireNonNull(aName, "name"));
        return new GroupPath(all);
    }


    /**
     * The path of the group this one sits in.
     *
     * @return the parent's path, or {@code null} for the root.
     */
    public @Nullable GroupPath parent()
    {
        if (segments.isEmpty())
        {
            return null;
        }
        return segments.size() == 1 ? ROOT
                : new GroupPath(segments.subList(0, segments.size() - 1));
    }


    /**
     * The first {@code aDepth} groups of the path.
     *
     * @param aDepth
     *            the number of groups to keep, not negative.
     * @return this path when it is no deeper, else its ancestor of that depth.
     */
    public GroupPath truncate(int aDepth)
    {
        if (aDepth < 0)
        {
            throw new IllegalArgumentException("depth " + aDepth);
        }
        if (aDepth >= segments.size())
        {
            return this;
        }
        return aDepth == 0 ? ROOT : new GroupPath(segments.subList(0, aDepth));
    }


    /**
     * The subtree test: whether the other path is this group or lies below it. The root is a prefix
     * of every path.
     *
     * @param aOther
     *            the other path.
     * @return {@code true} when this path's groups are the first groups of the other.
     */
    public boolean isPrefixOf(GroupPath aOther)
    {
        List<String> other = aOther.segments;
        return other.size() >= segments.size()
                && other.subList(0, segments.size()).equals(segments);
    }


    /**
     * The path as a user reads it, in the one spelling of {@link MemberNames#format}; the root is
     * the empty text.
     */
    @Override
    public String toString()
    {
        return MemberNames.format(segments);
    }
}
