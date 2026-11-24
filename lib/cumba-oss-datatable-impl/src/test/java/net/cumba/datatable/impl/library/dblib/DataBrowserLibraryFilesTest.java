package net.cumba.datatable.impl.library.dblib;

// OSS-IDENTITY datatable-dblib: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserGroupBean;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserLibraryBean;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserSourceBean;
import net.cumba.datatable.library.GroupPath;
import org.junit.jupiter.api.Test;

/**
 * The one {@code .dblib} reader and writer (PLAN-library-groups-dblib-jdbc-databricks LGX-C2 -
 * LGX-C4): the version gate, the version 2 checks and the writer's version rule (LGX-D1).
 */
class DataBrowserLibraryFilesTest
{

    private static final URI FILE = URI.create("file:///studies/s1/study.dblib");

    private static DataBrowserLibraryBean read(String aJson) throws IOException
    {
        return DataBrowserLibraryFiles
                .read(new ByteArrayInputStream(aJson.getBytes(StandardCharsets.UTF_8)), FILE);
    }


    private static String refusal(String aJson)
    {
        return assertThrows(IOException.class, () -> read(aJson)).getMessage();
    }


    private static String write(DataBrowserLibraryBean aBean) throws IOException
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataBrowserLibraryFiles.write(aBean, out);
        return out.toString(StandardCharsets.UTF_8);
    }


    private static DataBrowserSourceBean src(String aUri)
    {
        return DataBrowserSourceBean.builder().uri(aUri).build();
    }

    // ==================== the version gate (case 3) ====================


    @Test
    void aFileWithoutVersionOrWithVersion1ReadsAsVersion1() throws IOException
    {
        DataBrowserLibraryBean none = read("{\"name\":\"L\",\"sources\":[{\"uri\":\"x:a\"}]}");
        DataBrowserLibraryBean one = read("{\"version\":1,\"name\":\"L\"}");

        assertNull(none.getVersion());
        assertFalse(DataBrowserLibraryFiles.isVersion2(none));
        assertEquals(1, one.getVersion());
        assertFalse(DataBrowserLibraryFiles.isVersion2(one));
    }


    @Test
    void version2ReadsWithAndWithoutGroups() throws IOException
    {
        DataBrowserLibraryBean grouped = read(
                "{\"version\":2,\"name\":\"L\",\"groups\":[{\"name\":\"SDTM\"}]}");
        DataBrowserLibraryBean plain = read("{\"version\":2,\"name\":\"L\"}");

        assertTrue(DataBrowserLibraryFiles.isVersion2(grouped));
        assertTrue(DataBrowserLibraryFiles.hasGroups(grouped));
        assertTrue(DataBrowserLibraryFiles.isVersion2(plain));
        assertFalse(DataBrowserLibraryFiles.hasGroups(plain));
    }


    @Test
    void groupsWithoutVersion2AreRefusedNamingVersion2()
    {
        for (String json : new String[]
        {
                "{\"name\":\"L\",\"groups\":[{\"name\":\"SDTM\"}]}",
                "{\"version\":1,\"name\":\"L\",\"groups\":[{\"name\":\"SDTM\"}]}"
        })
        {
            String message = refusal(json);
            assertEquals(FILE + " holds groups, which need version 2 (\"version\": 2)", message);
        }
    }


    @Test
    void anUnknownVersionIsRefusedNamingItAndTheReadVersions()
    {
        assertEquals(FILE + " is a version 3 library file; this version reads versions 1 and 2",
                refusal("{\"version\":3,\"name\":\"L\"}"));
        assertTrue(refusal("{\"version\":0,\"name\":\"L\"}").contains("a version 0 library"));
    }


    @Test
    void anUnknownFieldStaysRefused()
    {
        assertTrue(refusal("{\"name\":\"L\",\"sourcse\":[]}").contains("sourcse"));
        assertTrue(refusal("{\"version\":2,\"name\":\"L\",\"groups\":[{\"name\":\"G\","
                + "\"label\":\"no labels\"}]}").contains("label"));
    }

    // ==================== version 2 checks (cases 5, 9) ====================


    @Test
    void anExplicitSourceListedTwiceIsRefusedNamingBothPlaces()
    {
        String message = refusal(
                "{\"version\":2,\"name\":\"L\"," + "\"sources\":[{\"uri\":\"file:///d/ae.xpt\"}],"
                        + "\"groups\":[{\"name\":\"SDTM\",\"groups\":[{\"name\":\"RAW\","
                        + "\"sources\":[{\"uri\":\"file:/d/ae.xpt\"}]}]}]}");

        assertEquals(FILE + ": the source file:/d/ae.xpt is listed twice, in the library root and "
                + "in the group SDTM.RAW; a member belongs to one group", message);
    }


    @Test
    void anExplicitSourceListedTwiceInTwoGroupsIsRefused()
    {
        String message = refusal("{\"version\":2,\"name\":\"L\",\"groups\":["
                + "{\"name\":\"SDTM\",\"sources\":[{\"uri\":\"https://h/dm.xpt\"}]},"
                + "{\"name\":\"ADAM\",\"sources\":[{\"uri\":\"https://h/dm.xpt\"}]}]}");

        assertTrue(message.contains("in the group SDTM and in the group ADAM"), message);
    }


    @Test
    void twoSiblingGroupsOfOneNameAreRefused()
    {
        String message = refusal("{\"version\":2,\"name\":\"L\",\"groups\":["
                + "{\"name\":\"SDTM\"},{\"name\":\"SDTM\"}]}");

        assertEquals(
                FILE + ": the group SDTM is declared twice; sibling groups need different names",
                message);
    }


    @Test
    void theSameNameUnderTwoParentsIsNoDuplicate() throws IOException
    {
        DataBrowserLibraryBean bean = read("{\"version\":2,\"name\":\"L\",\"groups\":["
                + "{\"name\":\"SDTM\",\"groups\":[{\"name\":\"RAW\"}]},"
                + "{\"name\":\"ADAM\",\"groups\":[{\"name\":\"RAW\"}]}]}");

        assertEquals("RAW",
                DataBrowserLibraryFiles.group(bean, GroupPath.of("ADAM", "RAW")).getName());
    }


    @Test
    void aGroupWithoutNameIsRefused()
    {
        assertEquals(FILE + ": a group in the group SDTM has no name",
                refusal("{\"version\":2,\"name\":\"L\",\"groups\":[{\"name\":\"SDTM\","
                        + "\"groups\":[{\"sources\":[]}]}]}"));
        assertTrue(refusal("{\"version\":2,\"name\":\"L\",\"groups\":[{\"name\":\" \"}]}")
                .contains("a group in the library root has no name"));
    }


    @Test
    void anUnknownSettingIsRefusedNamingTheFour()
    {
        String message = refusal("{\"version\":2,\"name\":\"L\",\"groups\":[{\"name\":\"ADAM\","
                + "\"settings\":{\"Standard\":\"ADaMIG 1.3\",\"Define\":\"adam/define.xml\"}}]}");

        assertEquals(
                FILE + ": the group ADAM states the unknown setting \"Define\"; a group states "
                        + "Define-XML, Standard, CT Packages, Use Standard Catalog",
                message);
    }


    @Test
    void theFourSettingsAreAccepted() throws IOException
    {
        DataBrowserLibraryBean bean = read("{\"version\":2,\"name\":\"L\",\"groups\":[{\"name\":"
                + "\"SDTM\",\"settings\":{\"Define-XML\":\"sdtm/define.xml\",\"Standard\":\"SDTMIG "
                + "3.4\",\"CT Packages\":\"sdtmct-2024-03-29\",\"Use Standard Catalog\":\"true\"}}]}");

        assertEquals(4,
                DataBrowserLibraryFiles.group(bean, GroupPath.of("SDTM")).getSettings().size());
    }


    @Test
    void aVersion1FileKeepsAcceptingADuplicatedSource() throws IOException
    {
        // LGX-C6 applies to version 2 only: version 1 reads as it always did
        DataBrowserLibraryBean bean = read(
                "{\"name\":\"L\",\"sources\":[{\"uri\":\"x:a\"}," + "{\"uri\":\"x:a\"}]}");

        assertEquals(2, bean.getSources().length);
    }

    // ==================== the group lookup ====================


    @Test
    void groupWalksTheNestedGroupsByName() throws IOException
    {
        DataBrowserLibraryBean bean = read("{\"version\":2,\"name\":\"L\",\"groups\":["
                + "{\"name\":\"ADAM\",\"groups\":[{\"name\":\"RAW\"}]}]}");

        assertNull(DataBrowserLibraryFiles.group(bean, GroupPath.ROOT));
        assertNull(DataBrowserLibraryFiles.group(bean, GroupPath.of("SDTM")));
        assertNull(DataBrowserLibraryFiles.group(bean, GroupPath.of("ADAM", "RAW", "X")));
        assertSame(bean.getGroups()[0].getGroups()[0],
                DataBrowserLibraryFiles.group(bean, GroupPath.of("ADAM", "RAW")));
    }

    // ==================== the writer (case 4) ====================


    @Test
    void aLibraryWithoutGroupsIsWrittenAsVersion1ThatTodaysReaderReads() throws IOException
    {
        DataBrowserLibraryBean bean = DataBrowserLibraryBean.builder().version(1).name("L")
                .sources(new DataBrowserSourceBean[]
                {
                        src("file:///d/dm.xpt")
                }).groups(new DataBrowserGroupBean[0]).build();

        String json = write(bean);

        assertFalse(json.contains("\"version\""), json);
        assertFalse(json.contains("\"groups\""), json);
        assertFalse(json.contains("null"), "null fields are omitted: " + json);
        // today's reader: strict Jackson on the bean, no version / groups field known (F3)
        Map<?, ?> keys = new ObjectMapper().readValue(json, Map.class);
        assertEquals(java.util.Set.of("name", "sources"), keys.keySet());
        assertEquals("L", read(json).getName());
    }


    @Test
    void aLibraryWithAGroupIsWrittenAsVersion2AndReadsBack() throws IOException
    {
        DataBrowserGroupBean sdtm = DataBrowserGroupBean.builder().name("SDTM")
                .sources(new DataBrowserSourceBean[]
                {
                        src("file:///d/sdtm/")
                }).settings(Map.of("Standard", "SDTMIG 3.4")).build();
        DataBrowserLibraryBean bean = DataBrowserLibraryBean.builder().name("L")
                .groups(new DataBrowserGroupBean[]
                {
                        sdtm
                }).build();

        String json = write(bean);

        assertTrue(json.startsWith("{\n  \"version\" : 2,"), json);
        DataBrowserLibraryBean back = read(json);
        assertEquals(2, back.getVersion());
        assertEquals(sdtm, back.getGroups()[0]);
    }


    @Test
    void theWriterLeavesTheStreamOpen() throws IOException
    {
        ByteArrayOutputStream out = new ByteArrayOutputStream()
        {

            @Override
            public void close()
            {
                throw new AssertionError("closed by the writer");
            }
        };
        DataBrowserLibraryFiles.write(DataBrowserLibraryBean.builder().name("L").build(), out);
        assertTrue(out.size() > 0);
    }

    // ==================== the identity key (review RV-T2a LOW-2) ====================


    /**
     * A folder reached through a symbolic link and directly is one source: the key of an existing
     * file is its real path (on a case-insensitive file system a name in another case meets the
     * same way).
     */
    @Test
    void anExistingFileIsKeyedByItsRealPath(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path aDir)
        throws IOException
    {
        java.nio.file.Path real = java.nio.file.Files.createDirectories(aDir.resolve("sdtm"));
        java.nio.file.Files.writeString(real.resolve("ae.xpt"), "x");
        java.nio.file.Path link;
        try
        {
            link = java.nio.file.Files.createSymbolicLink(aDir.resolve("linked"), real);
        }
        catch (UnsupportedOperationException | IOException ex)
        {
            org.junit.jupiter.api.Assumptions.abort("no symbolic links here: " + ex);
            return;
        }

        assertEquals(DataBrowserLibraryFiles.identityKey(real.resolve("ae.xpt").toUri()),
                DataBrowserLibraryFiles.identityKey(link.resolve("ae.xpt").toUri()));
        assertEquals(DataBrowserLibraryFiles.identityKey(real.toUri()),
                DataBrowserLibraryFiles.identityKey(link.toUri()));
        assertEquals(DataBrowserLibraryFiles.identityKey(URI.create(real.toUri() + "ae.xpt#AE")),
                DataBrowserLibraryFiles.identityKey(URI.create(link.toUri() + "ae.xpt#AE")),
                "the fragment is kept");
        String json = "{\"version\":2,\"name\":\"L\",\"groups\":[{\"name\":\"A\",\"sources\":"
                + "[{\"uri\":\"" + real.resolve("ae.xpt").toUri() + "\"},{\"uri\":\""
                + link.resolve("ae.xpt").toUri() + "\"}]}]}";
        String refused = refusal(json);
        assertTrue(refused.contains("ae.xpt is listed twice, in the group A and in the group A"),
                refused);
    }


    /** A file that does not exist keeps the lexical key: absolute, normalized. */
    @Test
    void aMissingFileKeepsTheLexicalKey()
    {
        String lexical = java.nio.file.Path.of(URI.create("file:/studies/s1/ae.xpt"))
                .toAbsolutePath().toUri() + "#AE";
        assertEquals(lexical,
                DataBrowserLibraryFiles.identityKey(URI.create("file:/studies/s1/x/../ae.xpt#AE")));
    }


    /**
     * RV-UNCb LOW (perf): a listing resolves each folder's real path once, not once per member, and
     * keys each member as {@link DataBrowserLibraryFiles#identityKey(URI)} does - through a
     * symbolic link to the folder too. Red before (per member): five resolutions for two folders.
     */
    @Test
    void aListingResolvesEachFolderOnce(@org.junit.jupiter.api.io.TempDir java.nio.file.Path aDir)
        throws IOException
    {
        java.nio.file.Path sdtm = java.nio.file.Files.createDirectories(aDir.resolve("sdtm"));
        java.nio.file.Path adam = java.nio.file.Files.createDirectories(aDir.resolve("adam"));
        java.util.List<URI> members = new java.util.ArrayList<>();
        for (String name : java.util.List.of("ae.xpt", "dm.xpt", "lb.xpt"))
        {
            members.add(java.nio.file.Files.writeString(sdtm.resolve(name), "x").toUri());
        }
        members.add(java.nio.file.Files.writeString(adam.resolve("adsl.xpt"), "x").toUri());
        members.add(URI.create(sdtm.resolve("ae.xpt").toUri() + "#AE"));
        java.util.List<java.nio.file.Path> resolved = new java.util.ArrayList<>();
        DataBrowserLibraryFiles.ListingKeys keys = new DataBrowserLibraryFiles.ListingKeys(p ->
        {
            resolved.add(p);
            return DataBrowserLibraryFiles.realOrNormalized(p);
        });

        for (URI member : members)
        {
            assertEquals(DataBrowserLibraryFiles.identityKey(member), keys.keyOf(member),
                    member.toString());
        }
        assertEquals(java.util.List.of(sdtm.toAbsolutePath().normalize(),
                adam.toAbsolutePath().normalize()), resolved, "one resolution per folder");

        java.nio.file.Path link;
        try
        {
            link = java.nio.file.Files.createSymbolicLink(aDir.resolve("linked"), sdtm);
        }
        catch (UnsupportedOperationException | IOException ex)
        {
            org.junit.jupiter.api.Assumptions.abort("no symbolic links here: " + ex);
            return;
        }
        assertEquals(keys.keyOf(sdtm.resolve("dm.xpt").toUri()),
                keys.keyOf(link.resolve("dm.xpt").toUri()), "the folder's real path");
        assertEquals(3, resolved.size(), "the linked folder once more");
    }
}
