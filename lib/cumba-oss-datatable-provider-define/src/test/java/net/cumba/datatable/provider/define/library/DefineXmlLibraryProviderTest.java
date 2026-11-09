package net.cumba.datatable.provider.define.library;

// OSS-IDENTITY provider-define: byte-identical in cumba-datatable-cdisc and cumba-oss-datatable.
// Edit in cumba-datatable-cdisc, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Stream;
import net.cumba.cdisc.define.DefineCache;
import net.cumba.cdisc.define.DefineSupport;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.io.Property;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.library.ILibraryMember;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DefineXmlLibraryProviderTest
{

    // ==================== getSupportedFileInfos ====================

    @Test
    void testGetSupportedFileInfos()
    {
        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        List<FileInfo> infos = provider.getSupportedFileInfos();

        assertEquals(1, infos.size());
        assertSame(DefineXmlLibrarySupplier.FI_DEFINE_XML, infos.get(0));
    }

    // ==================== provideLibraryMembers ====================


    @Test
    void testProvideLibraryMembersAlwaysReturnsEmpty() throws IOException
    {
        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (IDataTableLibrary otherLib = stubLibrary("test", "label", URI.create("file:///test"));
                Stream<? extends ILibraryMember> result = provider.provideLibraryMembers(otherLib))
        {
            assertNotNull(result);
            assertEquals(0, result.count());
        }
    }

    // ==================== provideLibraryMemberColumns ====================


    @Test
    void testProvideLibraryMemberColumnsAlwaysReturnsEmpty() throws IOException
    {
        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        ILibraryMember otherMember = stubMember("m", "label", URI.create("file:///m"));

        Stream<? extends DataTableColumnMeta> result = provider
                .provideLibraryMemberColumns(otherMember);
        assertNotNull(result);
        assertEquals(0, result.count());
    }

    // ==================== getLibraryAttribute ====================


    @Test
    void testGetLibraryAttributeWithNonDataBrowserLibrary() throws IOException
    {
        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (IDataTableLibrary otherLib = stubLibrary("test", "label", URI.create("file:///test")))
        {
            assertNull(provider.getLibraryAttribute(otherLib, "any-key"));
        }
    }


    @Test
    void testGetLibraryAttributeUnknownKey() throws IOException
    {
        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (IDataTableLibrary otherLib = stubLibrary("test", "label", URI.create("file:///test")))
        {
            assertNull(provider.getLibraryAttribute(otherLib, "unknown-key"));
        }
    }

    // ==================== Name and Description ====================


    /**
     * {@code getName()} / {@code getDescription()} are non-null by the {@code ILibraryProvider}
     * contract; these tests used to pin the null the provider answered (RB1 #3 hand-over, PACK J
     * J-b).
     */
    @Test
    void theProviderNamesItself()
    {
        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();

        assertEquals("DefineXmlLibraryProvider", provider.getName());
    }


    @Test
    void theProviderDescribesItself()
    {
        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();

        assertEquals("Provides a Define-XML document as a library.", provider.getDescription());
    }

    // ==================== F-E7: the default-name probe of an unreadable define
    // ====================


    /**
     * F-E7: the default-name probe ({@code computeProposedName}) once swallowed {@code Exception}
     * broadly. The observable behaviour from
     * {@link DefineXmlLibraryProvider#getProviderProperties(URI, net.cumba.datatable.io.FileInfo)}
     * is that an unreachable local file returns the property list without throwing, proposing
     * {@code DATA} (SN-D3).
     */
    @Test
    void testGetProviderPropertiesReturnsPropertyListForMissingFile()
    {
        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        URI missing = URI.create("file:///definitely/does/not/exist.xml");
        List<Property> props = provider.getProviderProperties(missing, null);
        assertNotNull(props);
        assertEquals(1, props.size(), "expected a single library-name property");
        assertEquals("DATA", props.get(0).defaultValue(), "an unreadable define proposes DATA");
    }


    /**
     * F-dtcdisc-05: the default-name probe caught only {@link IOException}, while Define-XML
     * parsing and {@code DefineMetadataLibrary.from(...)} can raise unchecked failures, and those
     * escaped {@code getProviderProperties} entirely — the library would not open at all. A local
     * define that cannot be read, checked or unchecked, names no standard and so proposes
     * {@code DATA} (PLAN-feature-define-library-short-name SN-D3; it was the URI's file name
     * before).
     *
     * <p>
     * The shared {@link DefineCache} singleton is swapped for one whose loader throws unchecked,
     * and restored in the finally block so no other test in this JVM sees it.
     * </p>
     */
    @Test
    void getProviderPropertiesFallsBackWhenTheDefineLoadThrowsUnchecked() throws Exception
    {
        java.lang.reflect.Field field = DefineCache.class.getDeclaredField("sharedInstance");
        field.setAccessible(true);
        Object previous = field.get(null);
        field.set(null, new DefineCache()
        {

            @Override
            protected DefineSupport loadDefine(URI aUri)
            {
                throw new java.nio.file.InvalidPathException(aUri.toString(),
                        "structurally odd Define-XML");
            }
        });
        try
        {
            DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
            List<Property> props = provider
                    .getProviderProperties(URI.create("file:///no/such/define.xml"), null);

            assertEquals(1, props.size());
            assertEquals("DATA", props.get(0).defaultValue());
        }
        finally
        {
            field.set(null, previous);
        }
    }

    // ==================== F-E19: validation-report leaf id matcher ====================


    /**
     * F-E19: the relaxed predicate accepts all three real-world separator/casing variants the
     * previous regex was rejecting.
     */
    @ParameterizedTest
    @ValueSource(strings =
    {
            "validation_report-2025", //
            "ValidationReport_v1", //
            "validationreport-2025-04-15-rev2", //
            "VALIDATION_REPORT", //
            "validation-report", //
            "validationreport-x", //
            "Validation_Report_Final"
    })
    void validationReportLeafIdMatches(String leafId)
    {
        assertTrue(DefineXmlLibraryProvider.isValidationReportLeafId(leafId),
                "expected '" + leafId + "' to match the validation-report prefix");
    }


    @ParameterizedTest
    @ValueSource(strings =
    {
            "annotated-crf", //
            "study-protocol", //
            "validate_other", // starts with "validate" not "validation"
            "validation_summary", //
            "validations-report" // extra char between "validation" and the optional separator
    })
    void validationReportLeafIdRejectsUnrelated(String leafId)
    {
        assertFalse(DefineXmlLibraryProvider.isValidationReportLeafId(leafId),
                "did not expect '" + leafId + "' to match the validation-report prefix");
    }


    @Test
    void validationReportLeafIdRejectsNull()
    {
        assertFalse(DefineXmlLibraryProvider.isValidationReportLeafId(null));
    }

    // ==================== F-E26: null-filter on metadata data tables ====================


    /**
     * F-E26: a defensive {@code filter(Objects::nonNull)} sits in front of the
     * {@code dt.getTableURI() != null} predicate so a null entry in the metadata list — which the
     * contract forbids today but a future regression could introduce — does not surface as an NPE.
     */
    @Test
    void buildSourcesSkipsNullDataTableEntries()
    {
        net.cumba.datatable.metadata.IMetadataLibrary metadata = org.mockito.Mockito
                .mock(net.cumba.datatable.metadata.IMetadataLibrary.class);

        // Real entry: has a URI, is not no-data.
        net.cumba.datatable.metadata.IDataTableMetadata real = org.mockito.Mockito
                .mock(net.cumba.datatable.metadata.IDataTableMetadata.class);
        org.mockito.Mockito.when(real.getTableURI()).thenReturn(URI.create("file:///dm.xpt"));
        org.mockito.Mockito.when(real.getName()).thenReturn("DM");
        org.mockito.Mockito.when(real.getLabel()).thenReturn("Demographics");
        org.mockito.Mockito.when(real.getMetaValue(org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(java.util.Optional.empty());

        // Null entry — must be silently dropped, not NPE.
        List<net.cumba.datatable.metadata.IDataTableMetadata> list = new java.util.ArrayList<>();
        list.add(real);
        list.add(null);
        org.mockito.Mockito.when(metadata.getDataTables()).thenReturn(list);

        net.cumba.datatable.impl.library.dblib.beans.DataBrowserSourceBean[] sources = DefineXmlLibraryProvider
                .buildSources(metadata);
        assertEquals(1, sources.length);
        assertEquals("DM", sources[0].getName());
    }


    @Test
    void buildSourcesEmptyListReturnsEmptyArray()
    {
        net.cumba.datatable.metadata.IMetadataLibrary metadata = org.mockito.Mockito
                .mock(net.cumba.datatable.metadata.IMetadataLibrary.class);
        org.mockito.Mockito.when(metadata.getDataTables()).thenReturn(List.of());

        net.cumba.datatable.impl.library.dblib.beans.DataBrowserSourceBean[] sources = DefineXmlLibraryProvider
                .buildSources(metadata);
        assertEquals(0, sources.length);
    }

    // ==================== Helpers ====================


    private static IDataTableLibrary stubLibrary(String aName, String aLabel, URI aUri)
    {
        return new IDataTableLibrary()
        {

            @Override
            public String getName()
            {
                return aName;
            }


            @Override
            public String getLabel()
            {
                return aLabel;
            }


            @Override
            public URI getUri()
            {
                return aUri;
            }


            @Override
            public String getType()
            {
                return "stub";
            }
        };
    }


    private static ILibraryMember stubMember(String aName, String aLabel, URI aUri)
    {
        return new ILibraryMember()
        {

            @Override
            public String getName()
            {
                return aName;
            }


            @Override
            public String getLabel()
            {
                return aLabel;
            }


            @Override
            public URI getUri()
            {
                return aUri;
            }


            @Override
            public IDataTableLibrary getLibrary()
            {
                return null;
            }
        };
    }

    // ==================== buildSources(): dataset-level def:HasNoData ====================


    @Test
    void buildSourcesIncludesTableMarkedNoDataNo()
    {
        net.cumba.datatable.metadata.IMetadataLibrary metadata = org.mockito.Mockito
                .mock(net.cumba.datatable.metadata.IMetadataLibrary.class);

        net.cumba.datatable.metadata.IDataTableMetadata dt = org.mockito.Mockito
                .mock(net.cumba.datatable.metadata.IDataTableMetadata.class);
        org.mockito.Mockito.when(dt.getTableURI()).thenReturn(URI.create("file:///dm.xpt"));
        org.mockito.Mockito.when(dt.getName()).thenReturn("DM");
        org.mockito.Mockito.when(dt.getLabel()).thenReturn("Demographics");
        org.mockito.Mockito.when(dt.getMetaValue(
                net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_ITEM_NO_DATA))
                .thenReturn(java.util.Optional.of("No"));

        org.mockito.Mockito.when(metadata.getDataTables()).thenReturn(List.of(dt));

        net.cumba.datatable.impl.library.dblib.beans.DataBrowserSourceBean[] sources = DefineXmlLibraryProvider
                .buildSources(metadata);
        assertEquals(1, sources.length, "HasNoData=\"No\" must not exclude the table");
        assertEquals("DM", sources[0].getName());
    }


    @Test
    void buildSourcesExcludesTableMarkedNoDataYes()
    {
        net.cumba.datatable.metadata.IMetadataLibrary metadata = org.mockito.Mockito
                .mock(net.cumba.datatable.metadata.IMetadataLibrary.class);

        net.cumba.datatable.metadata.IDataTableMetadata dt = org.mockito.Mockito
                .mock(net.cumba.datatable.metadata.IDataTableMetadata.class);
        org.mockito.Mockito.when(dt.getTableURI()).thenReturn(URI.create("file:///dm.xpt"));
        org.mockito.Mockito.when(dt.getMetaValue(
                net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_ITEM_NO_DATA))
                .thenReturn(java.util.Optional.of("Yes"));

        org.mockito.Mockito.when(metadata.getDataTables()).thenReturn(List.of(dt));

        net.cumba.datatable.impl.library.dblib.beans.DataBrowserSourceBean[] sources = DefineXmlLibraryProvider
                .buildSources(metadata);
        assertEquals(0, sources.length, "HasNoData=\"Yes\" must exclude the table");
    }

    // ==================== PLAN-bugfix-define-cache-stamp P2: a fresh instance reads the define as
    // it is now ====================

    @TempDir
    Path tempDir;

    private static String defineXml(String aDescription)
    {
        return """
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
                """
                .formatted(aDescription);
    }


    private static String dmLabel(IDataTableLibrary aLibrary)
    {
        return java.util.Objects.requireNonNull(aLibrary.getMetadata(), "metadata")
                .getDataTable("DM").orElseThrow().getLabel();
    }


    /**
     * P-T1: the define rewritten (a new size, the modification time restored) and the library built
     * again inside the 2 s window — the shape of a Reload after the manager evicted the instance —
     * reads the new define: {@code provide} revalidates before it reads (DC-D3). The frozen clock
     * keeps every read inside the window, so only {@code revalidate} can look.
     */
    @Test
    void provide_afterTheDefineWasRewritten_readsTheNewDefine() throws Exception
    {
        Path define = Files.writeString(tempDir.resolve("define.xml"), defineXml("Demographics A"),
                StandardCharsets.UTF_8);
        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (FrozenDefineCache cache = FrozenDefineCache.install())
        {
            try (IDataTableLibrary first = provider.provide(define.toUri(), null))
            {
                assertEquals("Demographics A", dmLabel(first));
            }
            FileTime mtime = Files.getLastModifiedTime(define);
            Files.writeString(define, defineXml("Demographics (revised)"), StandardCharsets.UTF_8);
            Files.setLastModifiedTime(define, mtime);

            String label;
            try (IDataTableLibrary second = provider.provide(define.toUri(), null))
            {
                label = dmLabel(second);
            }
            assertEquals(2, cache.loads(), "the fresh instance read the define again");
            assertEquals("Demographics (revised)", label);
        }
    }


    /** P-T2 (guard): an unchanged define is parsed once for two fresh instances. */
    @Test
    void provide_anUnchangedDefine_isParsedOnce() throws Exception
    {
        Path define = Files.writeString(tempDir.resolve("define.xml"), defineXml("Demographics A"),
                StandardCharsets.UTF_8);
        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (FrozenDefineCache cache = FrozenDefineCache.install();
                IDataTableLibrary first = provider.provide(define.toUri(), null);
                IDataTableLibrary second = provider.provide(define.toUri(), null))
        {
            assertNotSame(first, second, "two fresh instances");
            assertSame(cache.getOrLoad(define.toUri()), cache.getOrLoad(define.toUri()));
            assertEquals("Demographics A", dmLabel(second));
            assertEquals(1, cache.loads(), "one parse behind both instances");
        }
    }
}
