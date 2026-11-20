package net.cumba.datatable.library.folder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.cumba.datatable.impl.provider.DataTableProviderFactory;
import net.cumba.datatable.io.FileInfo;
import org.junit.jupiter.api.Test;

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
}
