package net.cumba.datatable.impl.library.dblib;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserLibraryBean;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserSourceBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A source naming one member of a multi-table file by its fragment ({@code lib.xpt#DM}, the leaf a
 * single-file define writes) is a member: the file is the URI without the fragment, the member
 * keeps the whole URI, and the format's provider picks the member by the fragment. Before,
 * {@code Path.of} refused the fragment and the member was dropped with a warning, so such a define
 * opened as an empty library.
 */
class DataBrowserLibraryFragmentMemberTest
{

    private static final URI LIB_URI = URI.create("file:///lib/define.xml");

    private static List<DataBrowserMember> members(DataBrowserSourceBean... aSources)
        throws IOException
    {
        DataBrowserLibraryBean bean = DataBrowserLibraryBean.builder().name("L").sources(aSources)
                .build();
        try (DataBrowserLibrary lib = new DataBrowserLibrary(LIB_URI, bean))
        {
            return lib.getMembers().toList();
        }
    }


    @Test
    void aFragmentSourceOfAnExistingFileIsAMemberWithTheWholeUri(@TempDir Path aDir)
        throws IOException
    {
        Path file = Files.write(aDir.resolve("SD07 lib.xpt"), new byte[]
        {
                1
        });
        URI dm = URI.create(file.toUri() + "#DM");
        URI ae = URI.create(file.toUri() + "#AE");

        List<DataBrowserMember> members = members(
                DataBrowserSourceBean.builder().uri(dm.toString()).name("DM").build(),
                DataBrowserSourceBean.builder().uri(ae.toString()).build());

        assertEquals(List.of("AE", "DM"), members.stream().map(DataBrowserMember::getName).toList(),
                "the source's name, else the fragment");
        assertEquals(List.of(ae, dm), members.stream().map(DataBrowserMember::getUri).toList());
    }


    @Test
    void aFragmentSourceOfAMissingFileIsIgnoredLikeAnyMissingFile(@TempDir Path aDir)
        throws IOException
    {
        URI missing = URI.create(aDir.resolve("absent.xpt").toUri() + "#DM");

        assertEquals(List.of(),
                members(DataBrowserSourceBean.builder().uri(missing.toString()).build()));
    }
}
