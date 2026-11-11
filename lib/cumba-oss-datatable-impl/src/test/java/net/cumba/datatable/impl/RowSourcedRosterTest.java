package net.cumba.datatable.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.view.ViewDataTable;
import net.cumba.datatable.view.RowSourced;
import org.junit.jupiter.api.Test;

/**
 * MRN-T10, the {@code cumba-oss-datatable} half ({@code PLAN-feature-merge-record-numbers} P5,
 * review H1): a class scan, not a hand list. Every concrete {@link IDataTable} class of this
 * repository's main modules that hold tables — the contract module and this one — is either
 * {@link RowSourced} or named in {@link #LEAVES} with its reason; a new row-mapping wrapper without
 * a step reds here, in its own repo's CI. Classes are found by reading the code-source location
 * (jar or classes directory) of one anchor class per module and loading every class file. Anonymous
 * and synthetic classes are skipped by rule; a class that cannot be loaded is named, never dropped.
 * The scan is the internal twin's; the roster is this twin's own (no derived or report tables).
 */
class RowSourcedRosterTest
{

    /** The table classes whose rows are their own records, each with its reason. */
    private static final Map<String, String> LEAVES = Map.of(//
            "net.cumba.datatable.ColumnCachedDataTable",
            "a loaded or materialised table: its rows are its own records");

    /** The census at P5 (2026-11-11): 7 steps + 1 leaf; the scan never finds fewer. */
    private static final int FLOOR = 8;

    private static Path location(Class<?> aAnchor) throws URISyntaxException
    {
        return Path.of(aAnchor.getProtectionDomain().getCodeSource().getLocation().toURI());
    }


    private static List<String> classNames(Path aLocation) throws IOException
    {
        List<String> names = new ArrayList<>();
        if (Files.isDirectory(aLocation))
        {
            try (Stream<Path> files = Files.walk(aLocation))
            {
                files.filter(p -> p.toString().endsWith(".class")).forEach(p -> names
                        .add(binaryName(aLocation.relativize(p).toString().replace('\\', '/'))));
            }
        }
        else
        {
            try (JarFile jar = new JarFile(aLocation.toFile()))
            {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements())
                {
                    String entry = entries.nextElement().getName();
                    if (entry.endsWith(".class"))
                    {
                        names.add(binaryName(entry));
                    }
                }
            }
        }
        return names;
    }


    private static String binaryName(String aPath)
    {
        return aPath.substring(0, aPath.length() - ".class".length()).replace('/', '.');
    }


    /** Whether a binary name is an anonymous class or nested in one ({@code $<digits>}). */
    private static boolean anonymous(String aName)
    {
        return aName.matches(".*\\$\\d+.*");
    }


    @Test
    void everyTableClass_stepsOrIsANamedLeaf() throws Exception
    {
        Set<String> found = new TreeSet<>();
        Map<String, String> missing = new TreeMap<>();
        List<String> unloadable = new ArrayList<>();
        for (Class<?> anchor : List.of(IDataTable.class, ViewDataTable.class))
        {
            for (String name : classNames(location(anchor)))
            {
                if (!name.startsWith("net.cumba.datatable.") || anonymous(name)
                        || name.endsWith("module-info") || name.endsWith("package-info"))
                {
                    continue;
                }
                Class<?> c;
                try
                {
                    c = Class.forName(name, false, getClass().getClassLoader());
                }
                catch (LinkageError | ClassNotFoundException e)
                {
                    unloadable.add(name + ": " + e);
                    continue;
                }
                if (c.isSynthetic() || c.isInterface() || Modifier.isAbstract(c.getModifiers())
                        || !IDataTable.class.isAssignableFrom(c))
                {
                    continue;
                }
                found.add(name);
                if (!RowSourced.class.isAssignableFrom(c) && !LEAVES.containsKey(name))
                {
                    missing.put(name, "neither RowSourced nor a named leaf");
                }
                if (RowSourced.class.isAssignableFrom(c) && LEAVES.containsKey(name))
                {
                    missing.put(name, "named a leaf but steps");
                }
            }
        }
        assertEquals(List.of(), unloadable, "every class of the scanned modules loads");
        assertEquals(Map.of(), missing, "found: " + found);
        Set<String> stale = new TreeSet<>(LEAVES.keySet());
        stale.removeAll(found);
        assertEquals(Set.of(), stale, "a leaf the scan no longer finds");
        assertTrue(found.size() >= FLOOR, found.size() + " table classes: " + found);
    }
}
