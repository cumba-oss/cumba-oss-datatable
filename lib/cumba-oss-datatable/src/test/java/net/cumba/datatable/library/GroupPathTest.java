package net.cumba.datatable.library;

// OSS-IDENTITY datatable-library-groups: byte-identical in cumba-datatable and
// cumba-oss-datatable. Edit in cumba-datatable, then copy; check_oss_identity.py fails on any
// divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/** {@link GroupPath}: the path of groups inside a library (PLAN-library-member-groups LG-D2). */
class GroupPathTest
{

    @Test
    void theRootIsTheEmptyPath()
    {
        assertTrue(GroupPath.ROOT.isRoot());
        assertEquals(0, GroupPath.ROOT.depth());
        assertNull(GroupPath.ROOT.parent());
        assertSame(GroupPath.ROOT, GroupPath.of());
        assertSame(GroupPath.ROOT, GroupPath.of((List<String>) null));
        assertSame(GroupPath.ROOT, GroupPath.of(List.of()));
        assertEquals("", GroupPath.ROOT.toString());
    }


    @Test
    void childAndParentWalkThePath()
    {
        GroupPath sdtm = GroupPath.ROOT.child("SDTM");
        GroupPath sub = sdtm.child("SUB");
        assertEquals(List.of("SDTM", "SUB"), sub.segments());
        assertEquals(2, sub.depth());
        assertFalse(sub.isRoot());
        assertEquals(sdtm, sub.parent());
        assertSame(GroupPath.ROOT, sdtm.parent());
        assertEquals(GroupPath.of("SDTM", "SUB"), sub);
        assertEquals(sub.hashCode(), GroupPath.of(List.of("SDTM", "SUB")).hashCode());
    }


    @Test
    void namesAreComparedExactly()
    {
        assertNotEquals(GroupPath.of("sdtm"), GroupPath.of("SDTM"));
        assertFalse(GroupPath.of("SDTM").isPrefixOf(GroupPath.of("sdtm", "AE")));
    }


    @Test
    void isPrefixOfIsTheSubtreeTest()
    {
        GroupPath sdtm = GroupPath.of("SDTM");
        assertTrue(GroupPath.ROOT.isPrefixOf(GroupPath.ROOT));
        assertTrue(GroupPath.ROOT.isPrefixOf(sdtm));
        assertTrue(sdtm.isPrefixOf(sdtm));
        assertTrue(sdtm.isPrefixOf(GroupPath.of("SDTM", "SUB")));
        assertFalse(sdtm.isPrefixOf(GroupPath.ROOT));
        assertFalse(sdtm.isPrefixOf(GroupPath.of("ADAM", "SDTM")));
        assertFalse(GroupPath.of("SDTM", "SUB").isPrefixOf(sdtm));
        // a name that starts like the group is another group
        assertFalse(sdtm.isPrefixOf(GroupPath.of("SDTM2")));
    }


    @Test
    void truncateKeepsTheFirstGroups()
    {
        GroupPath deep = GroupPath.of("A", "B", "C");
        assertSame(deep, deep.truncate(3));
        assertSame(deep, deep.truncate(GroupPath.UNLIMITED));
        assertEquals(GroupPath.of("A", "B"), deep.truncate(2));
        assertSame(GroupPath.ROOT, deep.truncate(0));
        assertThrows(IllegalArgumentException.class, () -> deep.truncate(-1));
    }


    @Test
    void thePathIsAnImmutableCopy()
    {
        List<String> source = new ArrayList<>(Arrays.asList("SDTM", "SUB"));
        GroupPath path = new GroupPath(source);
        source.set(0, "changed");
        assertEquals(List.of("SDTM", "SUB"), path.segments());
        assertThrows(UnsupportedOperationException.class, () -> path.segments().add("X"));
    }


    @Test
    void anEmptyOrMissingNameIsRefused()
    {
        assertThrows(IllegalArgumentException.class, () -> GroupPath.of("SDTM", ""));
        assertThrows(IllegalArgumentException.class, () -> GroupPath.ROOT.child(""));
        assertThrows(NullPointerException.class, () -> new GroupPath(Arrays.asList("A", null)));
        assertThrows(NullPointerException.class, () -> new GroupPath(null));
    }


    @Test
    void toStringIsTheUsersSpelling()
    {
        assertEquals("SDTM.SUB", GroupPath.of("SDTM", "SUB").toString());
        assertEquals("\"data.v2\".SUB", GroupPath.of("data.v2", "SUB").toString());
    }
}
