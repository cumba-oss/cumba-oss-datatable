package net.cumba.datatable.manager.local;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.mock;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.library.ILibraryMember;
import net.cumba.datatable.library.folder.FolderLibrary;
import net.cumba.datatable.manager.local.testsupport.FrozenDefineCache;
import net.cumba.datatable.metadata.IMetadataLibrary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests for {@link LibraryLoadSupport}. Uses a real on-disk folder (resolved via the
 * {@link FolderLibrary} supplier registered through the ServiceLoader) to drive library loading,
 * caching, member enumeration, and metadata fallback. Error paths use non-directory / unsupported
 * URIs.
 */
class LibraryLoadSupportTest
{

    @TempDir
    File tempDir;

    private LocalCacheSupport cache;

    private LibraryLoadSupport support;

    @BeforeEach
    void setUp()
    {
        cache = new LocalCacheSupport();
        support = new LibraryLoadSupport(cache);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------


    private File writeCsv(String aName, String aContent) throws IOException
    {
        File f = new File(tempDir, aName);
        Files.writeString(f.toPath(), aContent, StandardCharsets.UTF_8);
        return f;
    }

    // ------------------------------------------------------------------
    // Discovery
    // ------------------------------------------------------------------


    @Test
    void getSupportedDataLibraryInfos_includesFolder()
    {
        List<FileInfo> infos = support.getSupportedDataLibraryInfos();
        assertNotNull(infos);
        assertTrue(
                infos.contains(net.cumba.datatable.library.folder.FolderLibrarySupplier.FI_FOLDER),
                "the folder library supplier must contribute its FI_FOLDER FileInfo");
    }


    @Test
    void isSupportedAsLibrary_directory_isTrue()
    {
        assertTrue(support.isSupportedAsLibrary(tempDir.toURI(), null));
    }


    @Test
    void isSupportedAsLibrary_aUncDirectory_isTrue()
    {
        // A folder on a share (file://HOST/share/study) is a library; new File(URI) refused the
        // host, so the check fell through to the providers. The host route is injected: Path.of
        // refuses every host off Windows.
        LibraryLoadSupport unc = new LibraryLoadSupport(
                new LocalCacheSupport(u -> tempDir.toPath()));
        assertTrue(unc.isSupportedAsLibrary(URI.create("file://HOST/share/study"), null));
    }


    @Test
    void isSupportedAsLibrary_uriWithFragment_isFalse()
    {
        // A fragment short-circuits to false regardless of the path.
        URI withFragment = URI.create(tempDir.toURI().toString() + "#frag");
        assertFalse(support.isSupportedAsLibrary(withFragment, null));
    }


    @Test
    void isSupportedAsLibrary_nonExistentFile_isFalse()
    {
        URI missing = new File(tempDir, "does-not-exist").toURI();
        // Not a directory and not matched by any library provider extension.
        assertFalse(support.isSupportedAsLibrary(missing, null));
    }


    @Test
    void isSupportedAsLibrary_nonFileScheme_delegatesToProviderFactory()
    {
        // No registered library provider claims an http URI → false.
        assertFalse(support.isSupportedAsLibrary(URI.create("http://example.com/lib"), null));
    }

    // ------------------------------------------------------------------
    // getURI
    // ------------------------------------------------------------------


    @Test
    void getURI_library_returnsLibraryUri() throws IOException
    {
        try (FolderLibrary lib = new FolderLibrary(tempDir))
        {
            assertEquals(tempDir.toURI(), support.getURI(lib));
        }
    }


    @Test
    void getURI_member_returnsMemberUri() throws IOException
    {
        File csv = writeCsv("dm.csv", "ID\n1\n");
        try (FolderLibrary lib = new FolderLibrary(tempDir))
        {
            ILibraryMember member = lib.getMembers().findFirst().orElseThrow();
            assertEquals(csv.toURI(), support.getURI(member));
        }
        catch (Exception ex)
        {
            fail(ex);
        }
    }

    // ------------------------------------------------------------------
    // getLibrary
    // ------------------------------------------------------------------


    @Test
    // The library is cached by LibraryLoadSupport; the manager's last release closes it.
    @SuppressWarnings("PMD.CloseResource")
    void getLibrary_directory_loadsFolderLibrary() throws IOException
    {
        IDataTableLibrary lib = support.getLibrary(tempDir.toURI(), null);
        assertNotNull(lib);
        assertTrue(lib instanceof FolderLibrary, "a directory must resolve to a FolderLibrary");
        assertEquals(tempDir.toURI(), lib.getUri());
    }


    @Test
    // The library is cached by LibraryLoadSupport; the manager's last release closes it.
    @SuppressWarnings("PMD.CloseResource")
    void getLibrary_secondCall_returnsCachedInstance() throws IOException
    {
        IDataTableLibrary first = support.getLibrary(tempDir.toURI(), null);
        IDataTableLibrary second = support.getLibrary(tempDir.toURI(), null);
        assertSame(first, second, "an unchanged folder must be served from cache");
    }


    @Test
    void getLibrary_unsupportedUri_throwsIOExceptionWithUri()
    {
        // A regular file is not a directory and has no matching library provider.
        URI fileUri;
        try
        {
            fileUri = writeCsv("plain.unknownext", "x").toURI();
        }
        catch (IOException ex)
        {
            throw new AssertionError(ex);
        }
        IOException ex = assertThrows(IOException.class, () -> support.getLibrary(fileUri, null));
        assertTrue(ex.getMessage().contains(fileUri.toString()), ex.getMessage());
        assertTrue(ex.getMessage().startsWith("Can not open"), ex.getMessage());
    }

    // ------------------------------------------------------------------
    // getLibraryMembers
    // ------------------------------------------------------------------


    @Test
    void getLibraryMembers_folder_listsCsvFiles() throws IOException
    {
        writeCsv("dm.csv", "ID\n1\n");
        writeCsv("ae.csv", "ID\n2\n");
        try (FolderLibrary lib = new FolderLibrary(tempDir))
        {
            List<String> names = support.getLibraryMembers(lib).map(ILibraryMember::getName)
                    .collect(Collectors.toList());
            assertTrue(names.contains("DM"), names.toString());
            assertTrue(names.contains("AE"), names.toString());
            assertEquals(2, names.size());
        }
    }


    @Test
    void getLibraryMembers_nonFolderLibrary_isEmpty() throws IOException
    {
        try (IDataTableLibrary foreign = new StubLibrary(tempDir.toURI()))
        {
            // No folder provider matches a non-FolderLibrary instance whose URI is a directory:
            // the FolderLibraryProvider returns an empty stream for foreign library types.
            assertEquals(0L, support.getLibraryMembers(foreign).count());
        }
    }

    // ------------------------------------------------------------------
    // getMetadataLibrary
    // ------------------------------------------------------------------


    @Test
    // The library is cached by LibraryLoadSupport; the manager's last release closes it.
    @SuppressWarnings("PMD.CloseResource")
    void getMetadataLibrary_cachedMetadataWins() throws IOException
    {
        IDataTableLibrary lib = support.getLibrary(tempDir.toURI(), null);
        IMetadataLibrary cachedMeta = mock(IMetadataLibrary.class);
        cache.updateMetadata(lib, cachedMeta);
        assertSame(cachedMeta, support.getMetadataLibrary(lib),
                "cached metadata takes precedence over attached/derived metadata");
    }


    @Test
    // The library is cached by LibraryLoadSupport; the manager's last release closes it.
    @SuppressWarnings("PMD.CloseResource")
    void getMetadataLibrary_fallsBackToAdapterWhenNothingAttached() throws IOException
    {
        IDataTableLibrary lib = support.getLibrary(tempDir.toURI(), null);
        // No metadata cached or attached → a derived adapter is returned (never null).
        IMetadataLibrary md = support.getMetadataLibrary(lib);
        assertNotNull(md, "a derived metadata adapter must be returned as the last fallback");
    }

    // ------------------------------------------------------------------
    // PLAN-bugfix-define-cache-stamp P4 (DC-D5): a fresh build reads the define as it is now.
    // Both arms run under a frozen-clock DefineCache with a counting loader (review M1), so the
    // second read is inside the cache's 2 s window by construction and a red is a load count.
    // ------------------------------------------------------------------

    /** A Define-XML 2.1 document describing DM (dm.csv beside it), labelled {@code %s}. */
    private static final String DEFINE_LABELLED = """
            <?xml version="1.0" encoding="UTF-8"?>
            <ODM xmlns="http://www.cdisc.org/ns/odm/v1.3" xmlns:def="http://www.cdisc.org/ns/def/v2.1"
                 xmlns:xlink="http://www.w3.org/1999/xlink" FileOID="F" FileType="Snapshot"
                 ODMVersion="1.3.2" CreationDateTime="2026-11-06T00:00:00">
              <Study OID="S"><GlobalVariables><StudyName>S</StudyName>
                <StudyDescription>S</StudyDescription><ProtocolName>S</ProtocolName></GlobalVariables>
                <MetaDataVersion OID="MDV" Name="MDV" def:DefineVersion="2.1.0">
                  <ItemGroupDef OID="IG.DM" Name="DM" Repeating="No" SASDatasetName="DM"
                      def:Structure="One record per subject" def:ArchiveLocationID="LF.DM">
                    <Description><TranslatedText xml:lang="en">%s</TranslatedText></Description>
                    <ItemRef ItemOID="IT.DM.USUBJID" Mandatory="Yes" OrderNumber="1"/>
                    <def:leaf ID="LF.DM" xlink:href="dm.csv"><def:title>dm.csv</def:title></def:leaf>
                  </ItemGroupDef>
                  <ItemDef OID="IT.DM.USUBJID" Name="USUBJID" DataType="text" Length="2"/>
                </MetaDataVersion>
              </Study>
            </ODM>
            """;

    private static String dmLabel(IMetadataLibrary aMetadata)
    {
        return aMetadata.getDataTable("DM").orElseThrow().getLabel();
    }


    /** A folder {@code aSub} holding dm.csv and a define labelled {@code aLabel}. */
    private Path labelledDefine(String aSub, String aLabel) throws IOException
    {
        File dir = new File(tempDir, aSub);
        assertTrue(dir.mkdirs());
        Files.writeString(dir.toPath().resolve("dm.csv"), "USUBJID\nU1\n", StandardCharsets.UTF_8);
        Path define = dir.toPath().resolve("define.xml");
        Files.writeString(define, DEFINE_LABELLED.formatted(aLabel), StandardCharsets.UTF_8);
        return define;
    }


    /**
     * O-T1: a Define-XML library whose define is rewritten (the mtime moved) and Reloaded at once
     * reads the new define: the library cache evicts on the moved ms stamp, and the provider
     * revalidates the define before the fresh build reads it.
     */
    // the libraries are the cache's, which owns and closes them
    @SuppressWarnings("PMD.CloseResource")
    @Test
    void aDefineLibraryRewritten_aReloadAtOnceReadsTheNewDefine() throws Exception
    {
        Path define = labelledDefine("ot1", "Demographics A");
        try (FrozenDefineCache defines = FrozenDefineCache.install())
        {
            IDataTableLibrary first = support.getLibrary(define.toUri(), null);
            assertEquals("Demographics A",
                    dmLabel(Objects.requireNonNull(first.getMetadata(), "metadata")));

            Files.writeString(define, DEFINE_LABELLED.formatted("Demographics B"),
                    StandardCharsets.UTF_8);
            FileTime moved = FileTime
                    .fromMillis(Files.getLastModifiedTime(define).toMillis() + 5_000L);
            Files.setLastModifiedTime(define, moved);

            IDataTableLibrary second = support.getLibrary(define.toUri(), null);
            assertNotSame(first, second, "precondition: rebuilt");
            String label = dmLabel(Objects.requireNonNull(second.getMetadata(), "metadata"));
            assertEquals(2, defines.loads(), "the fresh build read the define again");
            assertEquals("Demographics B", label);
        }
    }


    /**
     * O-T2 (review L4): a define attached, resized (mtime restored), attached again at once: the
     * metadata library holds the revised label.
     */
    // the libraries are the cache's, which owns and closes them
    @SuppressWarnings("PMD.CloseResource")
    @Test
    void aDefineAttachedAgainAfterARewrite_theMetadataIsTheNewDefine() throws Exception
    {
        File dir = new File(tempDir, "ot2");
        assertTrue(dir.mkdirs());
        Files.writeString(dir.toPath().resolve("dm.csv"), "USUBJID\nU1\n", StandardCharsets.UTF_8);
        Path define = labelledDefine("ot2-define", "Demographics A");
        try (FrozenDefineCache defines = FrozenDefineCache.install())
        {
            IDataTableLibrary lib = support.getLibrary(dir.toURI(), null);
            support.attachMetadata(lib, define.toUri());
            assertEquals("Demographics A", dmLabel(support.getMetadataLibrary(lib)));

            FileTime mtime = Files.getLastModifiedTime(define);
            Files.writeString(define, DEFINE_LABELLED.formatted("Demographics (revised)"),
                    StandardCharsets.UTF_8);
            Files.setLastModifiedTime(define, mtime);
            support.attachMetadata(lib, define.toUri());

            assertEquals(2, defines.loads(), "the second attach read the define again");
            assertEquals("Demographics (revised)", dmLabel(support.getMetadataLibrary(lib)));
        }
    }

    // ------------------------------------------------------------------
    // Stubs
    // ------------------------------------------------------------------

    /** Minimal {@link IDataTableLibrary} that is NOT a FolderLibrary. */
    static final class StubLibrary implements IDataTableLibrary
    {

        private final URI uri;

        StubLibrary(URI aUri)
        {
            uri = aUri;
        }


        @Override
        public String getName()
        {
            return "stub-lib";
        }


        @Override
        public String getLabel()
        {
            return "stub-lib";
        }


        @Override
        public URI getUri()
        {
            return uri;
        }


        @Override
        public String getType()
        {
            return "stub";
        }
    }
}
