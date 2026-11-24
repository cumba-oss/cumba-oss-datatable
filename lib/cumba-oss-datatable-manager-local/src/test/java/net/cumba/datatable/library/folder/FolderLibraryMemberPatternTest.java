package net.cumba.datatable.library.folder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.cumba.datatable.impl.provider.DataTableProviderFactory;
import net.cumba.datatable.io.FileInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * PLAN-bugfix-file-chooser-type-list case 11 (guard, F4): the folder library's member pattern - the
 * combination of the registered table types that {@link FolderLibrary}'s constructor compiles - is
 * the string it was before the combination learned non-standard patterns and the non-file mark:
 * every registered table type is standard or not a file, so the change moves no folder member.
 * Green before and after the fix.
 */
class FolderLibraryMemberPatternTest
{

    @Test
    void theMemberPatternIsTheExtensionGroupOfBefore()
    {
        List<FileInfo> fis = DataTableProviderFactory.getFactory().getFileInfos();
        assertFalse(fis.isEmpty());

        // the combination before the fix: every non-blank extension, once ignoring case, sorted
        Map<String, String> unique = new TreeMap<>();
        for (FileInfo fi : fis)
        {
            String ext = fi.getFileExtension();
            if (ext != null && !ext.isBlank())
            {
                unique.putIfAbsent(ext.strip().toLowerCase(Locale.ROOT), ext.strip());
            }
            assertTrue(
                    ext == null || ext.isBlank()
                            || ("(?i).*\\." + ext).equals(fi.getFileNamePattern()),
                    "the premise: a registered table type with an extension is standard: " + fi);
        }
        String before = "(?i).*\\.(" + String.join("|", unique.values()) + ")";

        assertEquals(before, FileInfo.createCombined(fis).getFileNamePattern());
        assertTrue(before.contains("csv"), "a table type is registered: " + before);
    }


    /**
     * RV-P08 (the Note, coordinator ruling (a)): the member test matches the file name as it is - a
     * case-sensitive alternative ({@code (?-i:README\.txt)}) with an uppercase literal takes
     * {@code README.txt}, a standard {@code (?i)} type keeps taking {@code A.CSV}. Red before: the
     * name was lower-cased first, so {@code README.txt} was no member.
     */
    @Test
    void theMemberTestMatchesTheNameAsItIs(@TempDir Path aFolder) throws Exception
    {
        for (String name : List.of("README.txt", "other.txt", "A.CSV"))
        {
            Files.writeString(aFolder.resolve(name), "ID\n1\n", StandardCharsets.UTF_8);
        }
        List<FileInfo> types = List.of(FileInfo.createFor("csv", "Comma Separated Values", "u-csv"),
                FileInfo.create("txt", "README\\.txt", "Read me", "u-readme"));

        try (FolderLibrary lib = new FolderLibrary(aFolder, "f", types))
        {
            List<String> members = lib.getMembers().map(FolderMember::getName).sorted().toList();
            assertEquals(List.of("A", "README"), members);
        }
    }


    /**
     * RV-UNCb LOW: two table types whose patterns declare the same named group compile one by one
     * but not combined; the constructor still builds the member pattern (both join the extension
     * group). Red before: the constructor threw "Named capturing group <n> is already defined".
     */
    @Test
    void typesThatCompileOnlyApartStillBuildTheMemberPattern(@TempDir Path aFolder) throws Exception
    {
        for (String name : List.of("a1.p", "b2.q", "other.txt"))
        {
            Files.writeString(aFolder.resolve(name), "ID\n1\n", StandardCharsets.UTF_8);
        }
        List<FileInfo> types = List.of(FileInfo.create("p", "(?<n>a).*\\.p", "First", "u-first"),
                FileInfo.create("q", "(?<n>b).*\\.q", "Second", "u-second"));

        try (FolderLibrary lib = new FolderLibrary(aFolder, "f", types))
        {
            List<String> members = lib.getMembers().map(FolderMember::getName).sorted().toList();
            assertEquals(List.of("A1", "B2"), members);
        }
    }
}
