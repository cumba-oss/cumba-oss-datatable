package net.cumba.datatable.provider.define.library;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.util.List;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.library.ILibraryProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DefineXmlLibrarySupplierTest
{

    private final DefineXmlLibrarySupplier supplier = new DefineXmlLibrarySupplier();

    // ==================== FileInfo Constant ====================

    @Test
    void testFIDefineXmlConstant()
    {
        FileInfo fi = DefineXmlLibrarySupplier.FI_DEFINE_XML;
        assertNotNull(fi);
        assertEquals("xml", fi.getFileExtension());
        assertNotNull(fi.getUuid());
    }


    @Test
    void testFIDefineXmlPattern()
    {
        FileInfo fi = DefineXmlLibrarySupplier.FI_DEFINE_XML;
        assertEquals("(?i)define.*\\.xml", fi.getFileNamePattern());
        assertEquals("Define XML (define*.xml)", fi.getDescription());
    }


    /**
     * DF1 (PLAN-explorer-view §10 VT-11, owner CX-D31): the format matches every
     * {@code define*.xml} by its whole name, ignoring case, and nothing else that ends in
     * {@code .xml}.
     */
    @ParameterizedTest
    @CsvSource(
    {
            "define.xml,true", "Define.XML,true", "define_sdtm.xml,true", "define-adam.xml,true",
            "define2.xml,true", "pom.xml,false", "mydefine.xml,false", "define.xml.bak,false",
            "define_sdtm.xsl,false", "a.xml,false"
    })
    void dF1theFormatMatchesDefineStarXml(String aName, boolean aExpected)
    {
        FileInfo found = FileInfo.findByFileName(aName,
                List.of(DefineXmlLibrarySupplier.FI_DEFINE_XML));
        assertEquals(aExpected, found != null, aName);
    }

    // ==================== getSupportedFileInfos ====================


    @Test
    void testGetSupportedFileInfos()
    {
        List<FileInfo> infos = supplier.getSupportedFileInfos();
        assertEquals(1, infos.size());
        assertSame(DefineXmlLibrarySupplier.FI_DEFINE_XML, infos.get(0));
    }

    // ==================== canProvideFor with FileInfo ====================


    @Test
    void testCanProvideForWithMatchingFileInfo()
    {
        URI uri = URI.create("file:///study/define.xml");
        assertTrue(supplier.canProvideFor(uri, DefineXmlLibrarySupplier.FI_DEFINE_XML));
    }


    @Test
    void testCanProvideForWithDifferentFileInfo()
    {
        URI uri = URI.create("file:///study/define.xml");
        FileInfo otherFi = FileInfo.createFor("csv", "CSV");

        assertFalse(supplier.canProvideFor(uri, otherFi));
    }

    // ==================== canProvideFor without FileInfo ====================


    /**
     * canProvideFor(uri, null) accepts URIs whose final path segment is "define.xml"
     * (case-insensitive, in any folder) and rejects everything else, including opaque URIs and
     * paths where "define.xml" is not the final segment.
     */
    @ParameterizedTest
    @CsvSource(
    {
            "file:///study/define.xml,true",
            // uses toLowerCase(), so this should match
            "file:///study/DEFINE.XML,true", "file:///study/data.csv,false",
            "file:///root/study/define.xml,true",
            // opaque URI has no path
            "mailto:test@example.com,false", "file:///study/define.xml/something,false",
            // DF1 (VT-11, CX-D31): the last path segment starts with "define" and ends in ".xml"
            "file:///a/define_sdtm.xml,true", "file:///a/Define-ADaM.XML,true",
            "file:///a/define2.xml,true", "file:///a/xdefine.xml,false",
            "file:///a/mydefine.xml,false", "file:///a/pom.xml,false",
            "file:///a/define.xml.bak,false", "file:///a/define_sdtm.xsl,false",
            "file:///define/data.xml,false", "file:///a/define.xml/,false"
    })
    void testCanProvideForByPath(String uriString, boolean expected)
    {
        URI uri = URI.create(uriString);
        assertEquals(expected, supplier.canProvideFor(uri, null));
    }

    // ==================== getProvider ====================


    @Test
    void testGetProviderForDefineXml()
    {
        URI uri = URI.create("file:///study/define.xml");
        ILibraryProvider provider = supplier.getProvider(uri, null);

        assertNotNull(provider);
        assertTrue(provider instanceof DefineXmlLibraryProvider);
    }


    @Test
    void testGetProviderForNonDefineXml()
    {
        URI uri = URI.create("file:///study/data.csv");
        ILibraryProvider provider = supplier.getProvider(uri, null);

        assertNull(provider);
    }


    @Test
    void testGetProviderWithMatchingFileInfo()
    {
        URI uri = URI.create("file:///study/something.xml");
        ILibraryProvider provider = supplier.getProvider(uri,
                DefineXmlLibrarySupplier.FI_DEFINE_XML);

        assertNotNull(provider);
    }

    // ==================== default method delegation ====================


    @Test
    void testCanProvideForDefaultDelegation()
    {
        URI uri = URI.create("file:///study/define.xml");
        assertEquals(supplier.canProvideFor(uri, null), supplier.canProvideFor(uri));
    }


    @Test
    void testGetProviderDefaultDelegation()
    {
        URI uri = URI.create("file:///study/define.xml");
        ILibraryProvider p1 = supplier.getProvider(uri, null);
        ILibraryProvider p2 = supplier.getProvider(uri);
        assertNotNull(p1);
        assertNotNull(p2);
    }
}
