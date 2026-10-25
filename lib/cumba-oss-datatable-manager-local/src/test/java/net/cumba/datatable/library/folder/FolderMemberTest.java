package net.cumba.datatable.library.folder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import net.cumba.datatable.DataTableColumnMeta;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FolderMemberTest
{

    @TempDir
    File tempDir;

    private FolderLibrary createLibrary(File folder)
    {
        return new FolderLibrary(folder);
    }

    // ==================== Constructor ====================


    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(
    {
            // Name is filename without extension, uppercased
            "mydata.csv, MYDATA", "LowerCase.sas7bdat, LOWERCASE",
            // CDT.getBeforeLast returns the string itself when char is not found
            "noext, NOEXT",
            // getBeforeLast uses lastIndexOf('.'), so "file.name" is extracted
            "file.name.csv, FILE.NAME"
    })
    void testConstructorExtractsName(String aFileName, String aExpectedName)
    {
        Path file = new File(tempDir, aFileName).toPath();
        FolderMember member = new FolderMember(createLibrary(tempDir), file);

        assertEquals(aExpectedName, member.getName());
    }

    // ==================== getLabel ====================


    @Test
    void testGetLabelAlwaysNull()
    {
        Path file = new File(tempDir, "data.csv").toPath();
        FolderMember member = new FolderMember(createLibrary(tempDir), file);

        assertNull(member.getLabel());
    }

    // ==================== getURI ====================


    @Test
    void testGetURI()
    {
        File file = new File(tempDir, "data.csv");
        FolderMember member = new FolderMember(createLibrary(tempDir), file.toPath());

        URI uri = member.getUri();
        assertNotNull(uri);
        assertEquals(file.toURI(), uri);
    }

    // ==================== getLibrary ====================


    @Test
    void testGetLibrary() throws IOException
    {
        try (FolderLibrary lib = createLibrary(tempDir))
        {
            Path file = new File(tempDir, "data.csv").toPath();
            FolderMember member = new FolderMember(lib, file);

            assertSame(lib, member.getLibrary());
        }
    }

    // ==================== getColumns ====================


    @Test
    void testGetColumnsInitiallyEmpty()
    {
        Path file = new File(tempDir, "data.csv").toPath();
        FolderMember member = new FolderMember(createLibrary(tempDir), file);

        List<DataTableColumnMeta> cols = member.getColumns();
        assertNotNull(cols);
        assertTrue(cols.isEmpty());
    }


    @Test
    void testGetColumnsLazyInitialized()
    {
        Path file = new File(tempDir, "data.csv").toPath();
        FolderMember member = new FolderMember(createLibrary(tempDir), file);

        // First call initializes the list
        List<DataTableColumnMeta> cols1 = member.getColumns();
        // Second call returns the same list
        List<DataTableColumnMeta> cols2 = member.getColumns();
        assertSame(cols1, cols2);
    }


    @Test
    void testGetColumnsReadsRealColumnsFromDataFile() throws IOException
    {
        File csv = new File(tempDir, "DM.csv");
        java.nio.file.Files.writeString(csv.toPath(), "USUBJID,AGE\nS01,65\n",
                java.nio.charset.StandardCharsets.UTF_8);
        FolderMember member = new FolderMember(createLibrary(tempDir), csv.toPath());

        List<DataTableColumnMeta> cols = member.getColumns();
        assertEquals(2, cols.size());
        assertEquals("USUBJID", cols.get(0).getName());
        assertEquals("AGE", cols.get(1).getName());
    }


    /**
     * A member that EXISTS but cannot be read as a data table must not be indistinguishable from
     * one with no columns: the empty list is a legitimate-looking answer that flows into column
     * pickers and metadata comparisons. The read failure surfaces at WARNING.
     */
    @Test
    void unreadableMemberFile_yieldsEmptyColumnsAndAWarning() throws IOException
    {
        File csv = new File(tempDir, "broken.csv");
        java.nio.file.Files.writeString(csv.toPath(), "A,B\n1,2\n",
                java.nio.charset.StandardCharsets.UTF_8);
        org.junit.jupiter.api.Assumptions.assumeTrue(
                csv.setReadable(false, false) && !csv.canRead(),
                "cannot make the member file unreadable on this filesystem");
        FolderMember member = new FolderMember(createLibrary(tempDir), csv.toPath());

        java.util.logging.Logger jul = java.util.logging.Logger
                .getLogger(FolderMember.class.getName());
        List<java.util.logging.LogRecord> records = new java.util.ArrayList<>();
        java.util.logging.Handler handler = new java.util.logging.Handler()
        {

            @Override
            public void publish(java.util.logging.LogRecord aRecord)
            {
                records.add(aRecord);
            }


            @Override
            public void flush()
            {
                // nothing buffered
            }


            @Override
            public void close()
            {
                // nothing to release
            }
        };
        java.util.logging.Level saved = jul.getLevel();
        jul.setLevel(java.util.logging.Level.ALL);
        jul.addHandler(handler);
        List<DataTableColumnMeta> cols;
        try
        {
            cols = member.getColumns();
        }
        finally
        {
            jul.removeHandler(handler);
            jul.setLevel(saved);
        }
        assertTrue(cols.isEmpty());
        assertTrue(records.stream()
                .anyMatch(r -> r.getLevel().intValue() >= java.util.logging.Level.WARNING.intValue()
                        && String.valueOf(r.getMessage()).contains("BROKEN")),
                "an unreadable member must log a WARNING naming it");
    }
}
