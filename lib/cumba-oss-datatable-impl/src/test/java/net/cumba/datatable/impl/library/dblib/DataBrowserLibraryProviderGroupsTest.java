package net.cumba.datatable.impl.library.dblib;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import net.cumba.datatable.library.GroupPath;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.library.ILibraryMember;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A version 2 {@code .dblib} through this stack's hand-ported provider
 * (PLAN-library-groups-dblib-jdbc-databricks LGX-C15): the file opens with its groups, members
 * carry their group paths, {@code maxGroupDepth} is the declared tree's depth, and a group's
 * settings and format catalogs are read, checked and ignored - this stack has no per-group settings
 * or group catalogs. The version gate refuses what it refuses in the internal stack.
 */
class DataBrowserLibraryProviderGroupsTest
{

    @TempDir
    Path tmp;

    private final DataBrowserLibraryProvider provider = new DataBrowserLibraryProvider();

    private URI dblib(String aJson) throws IOException
    {
        Path file = tmp.resolve("study.dblib");
        Files.writeString(file, aJson);
        return file.toUri();
    }


    private Path file(String aRelative) throws IOException
    {
        Path f = tmp.resolve(aRelative);
        Files.createDirectories(f.getParent());
        Files.writeString(f, "x");
        return f;
    }


    private static String uri(Path aPath)
    {
        return aPath.toUri().toString();
    }


    private List<String> listing(IDataTableLibrary aLib) throws IOException
    {
        try (Stream<? extends ILibraryMember> members = provider.provideLibraryMembers(aLib))
        {
            return members.map(m -> GroupPath.of(m.getGroupPath()) + "|" + m.getName()).toList();
        }
    }


    /**
     * Groups with settings, format catalog URIs and inline formats open; every member carries its
     * group's path, the declared depth is 2, and nothing of the settings or catalogs reaches the
     * library (it has no catalog: this provider assembles none).
     */
    @Test
    void aVersion2FileOpensWithItsGroupsAndIgnoresTheirSettingsAndCatalogs() throws IOException
    {
        Path notes = file("raw/notes.csv");
        file("sdtm/dm.xpt");
        file("adam/adsl.xpt");
        Path adae = file("adam/raw/adae.xpt");
        URI lib = dblib("{\"version\":2,\"name\":\"STUDY1\",\"sources\":[{\"uri\":\"" + uri(notes)
                + "\"}],\"groups\":[{\"name\":\"SDTM\",\"sources\":[{\"uri\":\""
                + uri(tmp.resolve("sdtm")) + "\"}],\"settings\":{\"Define-XML\":"
                + "\"sdtm/define.xml\",\"Standard\":\"SDTMIG 3.4\"},\"formatCatalogUris\":"
                + "[\"sdtm/formats.sas7bcat\"]},{\"name\":\"ADAM\",\"sources\":[{\"uri\":\""
                + uri(tmp.resolve("adam")) + "\"}],\"groups\":[{\"name\":\"RAW\",\"sources\":"
                + "[{\"uri\":\"" + uri(adae) + "\",\"name\":\"ADAE_RAW\"}]}]}]}");

        try (IDataTableLibrary opened = provider.provide(lib, null))
        {
            assertEquals("STUDY1", opened.getName());
            assertEquals(List.of("ADAM.RAW|ADAE_RAW", "ADAM|ADSL", "SDTM|DM", "|NOTES"),
                    listing(opened));
            assertEquals(2, provider.maxGroupDepth(opened));
        }
    }


    /** A version 1 file (no version field) lists at the root, depth 0, as it always did. */
    @Test
    void aVersion1FileListsAtTheRoot() throws IOException
    {
        file("sdtm/dm.xpt");
        URI lib = dblib(
                "{\"name\":\"V1\",\"sources\":[{\"uri\":\"" + uri(tmp.resolve("sdtm")) + "\"}]}");
        try (IDataTableLibrary opened = provider.provide(lib, null))
        {
            assertEquals(List.of("|DM"), listing(opened));
            assertEquals(0, provider.maxGroupDepth(opened));
        }
    }


    /**
     * Groups without version 2 are refused at the open, naming the file and what to fix; a version
     * this stack does not read is refused too (the former plain Jackson read refused both with an
     * unknown-field message that named neither).
     */
    @Test
    void theVersionGateRefusesGroupsWithoutVersion2AndUnknownVersions() throws IOException
    {
        URI groups = dblib("{\"name\":\"G\",\"groups\":[{\"name\":\"SDTM\"}]}");
        IOException ex = assertThrows(IOException.class, () -> provider.provide(groups, null));
        assertTrue(ex.getMessage().contains("version 2"), ex.getMessage());
        assertTrue(ex.getMessage().contains("study.dblib"), ex.getMessage());

        URI v3 = dblib("{\"version\":3,\"name\":\"G\"}");
        IOException ex3 = assertThrows(IOException.class, () -> provider.provide(v3, null));
        assertTrue(ex3.getMessage().contains("version 3"), ex3.getMessage());
    }


    /**
     * The library-name probe reads through the same gate: a version 2 file's name is the default.
     */
    @Test
    void theDefaultNameOfAVersion2FileIsItsName() throws IOException
    {
        URI lib = dblib("{\"version\":2,\"name\":\"STUDY2\",\"groups\":[{\"name\":\"SDTM\"}]}");
        assertEquals("STUDY2", provider.getProviderProperties(lib, null).getFirst().defaultValue(),
                "the file's name, not the file name's (STUDY)");
    }
}
