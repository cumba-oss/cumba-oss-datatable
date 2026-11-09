package net.cumba.datatable.provider.define.library;

// OSS-IDENTITY provider-define: byte-identical in cumba-datatable-cdisc and cumba-oss-datatable.
// Edit in cumba-datatable-cdisc, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.cumba.cdisc.define.DefineCache;
import net.cumba.cdisc.define.DefineSupport;
import net.cumba.cdisc.define.DocumentRef;
import net.cumba.cdisc.define.GlobalVariables;
import net.cumba.cdisc.define.ItemDef;
import net.cumba.cdisc.define.ItemGroupDef;
import net.cumba.cdisc.define.ItemRef;
import net.cumba.cdisc.define.Leaf;
import net.cumba.cdisc.define.MetaDataVersion;
import net.cumba.cdisc.define.ODM;
import net.cumba.cdisc.define.Standard;
import net.cumba.cdisc.define.Standards;
import net.cumba.cdisc.define.Study;
import net.cumba.cdisc.define.SupplementalDoc;
import net.cumba.datatable.impl.library.dblib.DataBrowserLibrary;
import net.cumba.datatable.io.Property;
import net.cumba.datatable.library.IDataTableLibrary;
import net.cumba.datatable.library.ILibraryProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Integration tests for {@link DefineXmlLibraryProvider}: covers {@code provide()}, the
 * default-library-name computation, validation-report URI discovery and the no-data filter via an
 * in-memory ODM tree and an injected {@link DefineCache.IDefineLoader}.
 */
class DefineXmlLibraryProviderIntegrationTest
{

    private DefineCache.IDefineLoader previousLoader;

    @BeforeEach
    void rememberLoader()
    {
        previousLoader = DefineCache.sharedInstance().getDefineLoader();
    }


    @AfterEach
    void restoreLoader()
    {
        DefineCache.sharedInstance().setDefineLoader(previousLoader);
    }

    // ==================== Builders ====================


    private static URI uniqueUri(String aSlug)
    {
        return URI.create("file:///study/" + aSlug + "-" + System.nanoTime() + "/define.xml");
    }


    private static MetaDataVersion mdvWith(List<ItemGroupDef> aGroups, List<ItemDef> aDefs)
    {
        return MetaDataVersion.builder().oid("M.1").name("V1").standardName("SDTM-IG")
                .standardVersion("3.4").defineVersion("2.1.0").itemGroupDefs(aGroups)
                .itemDefs(aDefs).build();
    }


    private static MetaDataVersion mdvWith(List<ItemGroupDef> aGroups, List<ItemDef> aDefs,
            SupplementalDoc aSupplementalDoc, List<Leaf> aLeaves)
    {
        return MetaDataVersion.builder().oid("M.1").name("V1").standardName("SDTM-IG")
                .standardVersion("3.4").defineVersion("2.1.0").itemGroupDefs(aGroups)
                .itemDefs(aDefs).supplementalDoc(aSupplementalDoc).leaves(aLeaves).build();
    }


    private static DefineSupport buildSupport(URI aUri, MetaDataVersion aMdv, GlobalVariables aGv)
    {
        Study study = Study.builder().oid("S.1").globalVariables(aGv)
                .metaDataVersions(List.of(aMdv)).build();
        ODM odm = ODM.builder().fileOID("f1").studies(List.of(study)).build();
        return new DefineSupport(aUri, odm);
    }


    private static ItemGroupDef dataset(String aOid, String aName, String aHref)
    {
        ItemGroupDef.ItemGroupDefBuilder b = ItemGroupDef.builder().oid(aOid).name(aName);
        if (aHref != null)
        {
            b.leaf(Leaf.builder().id("L." + aName).href(aHref).build());
        }
        return b.build();
    }


    private static ItemGroupDef noDataDataset(String aOid, String aName, String aHref)
    {
        return ItemGroupDef.builder().oid(aOid).name(aName).hasNoData("Yes")
                .leaf(Leaf.builder().id("L." + aName).href(aHref).build()).build();
    }

    // ==================== getProviderProperties ====================


    @Test
    void getProviderProperties_returnsLibraryNameDefault()
    {
        URI uri = uniqueUri("props");
        DefineSupport stub = buildSupport(uri, mdvWith(List.of(), List.of()),
                GlobalVariables.builder().studyName("STUDY-A").build());
        DefineCache.sharedInstance().setDefineLoader(_ -> stub);

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        List<Property> props = provider.getProviderProperties(uri, null);

        assertEquals(1, props.size());
        Property p = props.get(0);
        assertEquals(ILibraryProvider.LIBRARY_NAME_PROPERTY_NAME, p.name());
        // the family of the standard, without study name or version
        assertEquals("SDTM", p.defaultValue());
    }


    @Test
    void getProviderProperties_swallowsLoadFailure()
    {
        URI uri = uniqueUri("propfail");
        DefineCache.sharedInstance().setDefineLoader(_ ->
        {
            throw new IOException("simulated");
        });

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        List<Property> props = provider.getProviderProperties(uri, null);

        // even if load fails, the property is still returned; an unreadable define names no
        // standard, so it proposes DATA (SN-D3)
        assertEquals(1, props.size());
        assertEquals("DATA", props.get(0).defaultValue());
    }

    // ==================== provide() ====================


    @Test
    void provide_buildsLibraryWithSources_andDefaultName() throws IOException
    {
        URI uri = uniqueUri("provide");
        ItemDef name = ItemDef.builder().oid("I.NAME").name("USUBJID").dataType("text").build();
        ItemGroupDef dm = ItemGroupDef.builder().oid("IG.DM").name("DM")
                .leaf(Leaf.builder().id("L.DM").href("dm.xpt").build())
                .itemRefs(List.of(ItemRef.builder().itemOID("I.NAME").orderNumber(1).build()))
                .build();

        DefineSupport stub = buildSupport(uri, mdvWith(List.of(dm), List.of(name)),
                GlobalVariables.builder().studyName("STUDY-B").build());
        DefineCache.sharedInstance().setDefineLoader(_ -> stub);

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (IDataTableLibrary lib = provider.provide(uri, null))
        {
            assertNotNull(lib);
            // The same object as lib, which the enclosing try-with-resources closes.
            @SuppressWarnings("PMD.CloseResource")
            DataBrowserLibrary dbLib = assertInstanceOf(DataBrowserLibrary.class, lib);
            assertEquals("SDTM", dbLib.getName());
            assertEquals(1, dbLib.getBean().getSources().length);
            assertEquals("DM", dbLib.getBean().getSources()[0].getName());
            // no validation-report supplemental doc → no attribute
            assertNull(dbLib.getBean().getAttributes());
            // Kills a VoidMethodCallMutator removing lib.setMetadata(metadata): without it the
            // returned library's metadata (and therefore its codelist-driven format catalog)
            // would
            // silently be absent.
            assertNotNull(dbLib.getMetadata());
            assertEquals("STUDY-B", dbLib.getMetadata().getName());
        }
    }


    @Test
    void provide_skipsSourcesWithoutTableUri() throws IOException
    {
        URI uri = uniqueUri("skip-no-uri");
        ItemGroupDef good = dataset("IG.A", "A", "a.xpt");
        // no leaf → no tableURI → skipped
        ItemGroupDef bad = ItemGroupDef.builder().oid("IG.B").name("B").build();

        DefineSupport stub = buildSupport(uri, mdvWith(List.of(good, bad), List.of()),
                GlobalVariables.builder().studyName("S").build());
        DefineCache.sharedInstance().setDefineLoader(_ -> stub);

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (IDataTableLibrary lib = provider.provide(uri, null))
        {
            assertEquals(1, ((DataBrowserLibrary) lib).getBean().getSources().length);
            assertEquals("A", ((DataBrowserLibrary) lib).getBean().getSources()[0].getName());
        }
    }


    @Test
    void provide_skipsSourcesMarkedAsNoData() throws IOException
    {
        URI uri = uniqueUri("nodata");
        ItemGroupDef good = dataset("IG.A", "A", "a.xpt");
        ItemGroupDef empty = noDataDataset("IG.E", "E", "e.xpt");

        DefineSupport stub = buildSupport(uri, mdvWith(List.of(good, empty), List.of()),
                GlobalVariables.builder().studyName("S").build());
        DefineCache.sharedInstance().setDefineLoader(_ -> stub);

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (IDataTableLibrary lib = provider.provide(uri, null))
        {
            assertEquals(1, ((DataBrowserLibrary) lib).getBean().getSources().length);
            assertEquals("A", ((DataBrowserLibrary) lib).getBean().getSources()[0].getName());
        }
    }


    @Test
    void provide_honoursUserSuppliedLibraryName() throws IOException
    {
        URI uri = uniqueUri("user-name");
        DefineSupport stub = buildSupport(uri, mdvWith(List.of(), List.of()),
                GlobalVariables.builder().studyName("STUDY-X").build());
        DefineCache.sharedInstance().setDefineLoader(_ -> stub);

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        Property prop = provider.getProviderProperties(uri, null).get(0);
        try (IDataTableLibrary lib = provider.provide(uri, null, Map.of(prop, "MyOverride")))
        {
            assertEquals("MyOverride", lib.getName());
        }
    }


    @Test
    void provide_withoutStandard_isData() throws IOException
    {
        URI uri = uniqueUri("study-only");
        // MetaDataVersion without standardName
        MetaDataVersion bareMdv = MetaDataVersion.builder().oid("M.1").name("V1").build();
        DefineSupport stub = buildSupport(uri, bareMdv,
                GlobalVariables.builder().studyName("PLAIN-STUDY").build());
        DefineCache.sharedInstance().setDefineLoader(_ -> stub);

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (IDataTableLibrary lib = provider.provide(uri, null))
        {
            assertEquals("DATA", lib.getName());
        }
    }


    @Test
    void provide_withStandardNameButNoVersion_isTheFamily() throws IOException
    {
        URI uri = uniqueUri("std-no-ver");
        MetaDataVersion mdv = MetaDataVersion.builder().oid("M.1").name("V1")
                .standardName("SDTM-IG").build();
        DefineSupport stub = buildSupport(uri, mdv,
                GlobalVariables.builder().studyName("S").build());
        DefineCache.sharedInstance().setDefineLoader(_ -> stub);

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (IDataTableLibrary lib = provider.provide(uri, null))
        {
            assertEquals("SDTM", lib.getName());
        }
    }

    // ==================== The proposed family, end to end ====================


    private static Standard ig(String aName)
    {
        return Standard.builder().oid("STD." + aName).name(aName).type("IG").version("1.0").build();
    }


    /**
     * The property's default and {@code provide}'s name are the same proposal (SN-D4): a Define-XML
     * 2.1 with these standards, or a 2.0 {@code def:StandardName} when none.
     */
    @ParameterizedTest(name = "{0} -> {2}")
    @MethodSource("proposalCases")
    void proposal_isTheFamily_inThePropertyAndInProvide(String aCaseName,
            Supplier<MetaDataVersion> aMdv, String aExpected)
        throws IOException
    {
        URI uri = uniqueUri("family");
        DefineSupport stub = buildSupport(uri, aMdv.get(),
                GlobalVariables.builder().studyName("STUDY-F").build());
        DefineCache.sharedInstance().setDefineLoader(_ -> stub);

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        Property prop = provider.getProviderProperties(uri, null).get(0);
        assertEquals(aExpected, prop.defaultValue(), aCaseName);
        try (IDataTableLibrary lib = provider.provide(uri, null))
        {
            assertEquals(aExpected, lib.getName(), aCaseName);
        }
        // the property's default is what resolveLibraryName looks the user's value up by: an
        // explicit value under the property is taken as the name
        try (IDataTableLibrary lib = provider.provide(uri, null, Map.of(prop, "TYPED")))
        {
            assertEquals("TYPED", lib.getName(), aCaseName);
        }
    }


    private static Stream<Arguments> proposalCases()
    {
        return Stream.of(//
                Arguments.of("SDTMIG", mdv21(ig("SDTMIG")), "SDTM"),
                Arguments.of("ADaMIG", mdv21(ig("ADaMIG")), "ADAM"),
                Arguments.of("SENDIG-DART", mdv21(ig("SENDIG-DART")), "SEND"),
                Arguments.of("CDASHIG", mdv21(ig("CDASHIG")), "CDASH"),
                Arguments.of("two families, SDTM first", mdv21(ig("SDTMIG-MD"), ig("ADaMIG")),
                        "SDTM"),
                Arguments.of("two families, ADaM first", mdv21(ig("ADaMIG"), ig("SDTMIG")), "ADAM"),
                Arguments.of("an IG of no family skipped", mdv21(ig("TIG"), ig("SENDIG")), "SEND"),
                Arguments.of("only an IG of no family", mdv21(ig("TIG")), "DATA"),
                Arguments.of("only CT",
                        mdv21(Standard.builder().oid("STD.CT").name("SDTM").type("CT").build()),
                        "DATA"),
                Arguments.of("2.0 ADaM-IG",
                        (Supplier<MetaDataVersion>) () -> MetaDataVersion.builder().oid("M.1")
                                .name("V1").standardName("ADaM-IG").build(),
                        "ADAM"),
                Arguments.of("no standard", (Supplier<MetaDataVersion>) () -> MetaDataVersion
                        .builder().oid("M.1").name("V1").build(), "DATA"));
    }


    private static Supplier<MetaDataVersion> mdv21(Standard... aStandards)
    {
        return () -> MetaDataVersion.builder().oid("M.1").name("V1").defineVersion("2.1.0")
                .standards(Standards.builder().standards(List.of(aStandards)).build()).build();
    }

    // ==================== Validation report discovery ====================


    @Test
    void provide_discoversValidationReportUri() throws IOException
    {
        URI uri = uniqueUri("val");
        DocumentRef docRef = DocumentRef.builder().leafID("validationreport-sdtm34-r1").build();
        SupplementalDoc sd = SupplementalDoc.builder().documentRefs(List.of(docRef)).build();
        Leaf leaf = Leaf.builder().id("validationreport-sdtm34-r1").href("p21-report.xlsx").build();

        DefineSupport stub = buildSupport(uri, mdvWith(List.of(), List.of(), sd, List.of(leaf)),
                GlobalVariables.builder().studyName("S").build());
        DefineCache.sharedInstance().setDefineLoader(_ -> stub);

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (IDataTableLibrary lib = provider.provide(uri, null))
        {
            Map<String, String> attrs = ((DataBrowserLibrary) lib).getBean().getAttributes();
            assertNotNull(attrs);
            String reportUri = attrs.get(ILibraryProvider.ATTRIBUTE_VALIDATION_REPORT);
            assertNotNull(reportUri);
            assertTrue(reportUri.endsWith("p21-report.xlsx"), reportUri);

            // and exposed via getLibraryAttribute as well
            Object lookup = provider.getLibraryAttribute(lib,
                    ILibraryProvider.ATTRIBUTE_VALIDATION_REPORT);
            assertEquals(reportUri, lookup);
        }
    }


    @ParameterizedTest(name = "{0}")
    @MethodSource("provide_attributesNullCases")
    void provide_doesNotPopulateAttributes(String aCaseName, String aUriToken,
            Supplier<SupplementalDoc> aSdSupplier)
        throws IOException
    {
        // Cases where the validation-report attribute should NOT be populated on the
        // resulting library, either because the supplemental doc is missing, its docRefs are
        // empty, or its docRef leafIDs don't resolve to a validation leaf.
        URI uri = uniqueUri(aUriToken);
        SupplementalDoc sd = aSdSupplier.get();
        MetaDataVersion mdv = sd == null ? mdvWith(List.of(), List.of())
                : mdvWith(List.of(), List.of(), sd, List.of());
        DefineSupport stub = buildSupport(uri, mdv,
                GlobalVariables.builder().studyName("S").build());
        DefineCache.sharedInstance().setDefineLoader(_ -> stub);

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (IDataTableLibrary lib = provider.provide(uri, null))
        {
            assertNull(((DataBrowserLibrary) lib).getBean().getAttributes());
        }
    }


    private static Stream<Arguments> provide_attributesNullCases()
    {
        return Stream.of(//
                Arguments.of("ignoresDocRefsWithNonValidationLeafId", "non-val",
                        sdSupplier(() -> SupplementalDoc.builder()
                                .documentRefs(List
                                        .of(DocumentRef.builder().leafID("annotated-crf").build()))
                                .build())),
                Arguments.of("ignoresValidationLeafIdWithoutMatchingLeaf", "val-no-leaf",
                        sdSupplier(() -> SupplementalDoc.builder()
                                .documentRefs(List.of(DocumentRef.builder()
                                        .leafID("validationreport-sdtm34-r1").build()))
                                .build())),
                Arguments.of("handlesNullLeafId", "null-leafid",
                        sdSupplier(() -> SupplementalDoc.builder()
                                .documentRefs(List.of(DocumentRef.builder().leafID(null).build()))
                                .build())),
                Arguments.of("handlesNullSupplementalDoc", "null-sd", sdSupplier(() -> null)),
                Arguments.of("supplementalDocWithEmptyDocRefList", "empty-docrefs", sdSupplier(
                        () -> SupplementalDoc.builder().documentRefs(List.of()).build())));
    }


    private static Supplier<SupplementalDoc> sdSupplier(Supplier<SupplementalDoc> aSupplier)
    {
        return aSupplier;
    }

    // ==================== getLibraryAttribute behaviour ====================


    @Test
    void getLibraryAttribute_attributesMapNull_returnsNull() throws IOException
    {
        URI uri = uniqueUri("attrnull");
        DefineSupport stub = buildSupport(uri, mdvWith(List.of(), List.of()),
                GlobalVariables.builder().studyName("S").build());
        DefineCache.sharedInstance().setDefineLoader(_ -> stub);

        DefineXmlLibraryProvider provider = new DefineXmlLibraryProvider();
        try (IDataTableLibrary lib = provider.provide(uri, null))
        {
            assertNull(provider.getLibraryAttribute(lib, "any-key"));
        }
    }
}
