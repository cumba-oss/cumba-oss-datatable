package net.cumba.datatable.provider.sas.xpt.library;

// OSS-IDENTITY datatable-host-route: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.cumba.datatable.library.IDataTableLibrary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A transport file opened as a library through a {@code file:} URI with a host
 * ({@code file://HOST/share/sdtm.xpt}, a Windows UNC path) lists its members through the host route
 * (PLAN-file-uri-unc-access FU5); before, {@code new File(URI)} refused the host. The route is
 * driven through the injected resolver, because {@code Path.of} refuses every host off Windows.
 */
class XptLibraryProviderHostRouteTest
{

    @Test
    void aUncTransportFileListsItsMembers(@TempDir Path aTmp) throws IOException
    {
        File src = new File(System.getProperty("repoRoot"), "testdata/xpt/05_multiple/sdtm.xpt");
        assertTrue(src.isFile(), () -> "expected fixture: " + src.getAbsolutePath());
        Path copy = Files.copy(src.toPath(), aTmp.resolve(src.getName()));
        XptLibraryProvider provider = new XptLibraryProvider();
        provider.hostResolver = u ->
        {
            assertEquals(URI.create("file://HOST/share/sdtm.xpt"), u);
            return copy;
        };

        try (IDataTableLibrary lib = provider.provide(URI.create("file://HOST/share/sdtm.xpt"),
                null, Map.of()))
        {
            List<XptLibraryMember> members = ((XptLibrary) lib).getMembers().toList();
            assertTrue(members.size() > 1, () -> "a multi-member file, got " + members.size());
        }
    }
}
