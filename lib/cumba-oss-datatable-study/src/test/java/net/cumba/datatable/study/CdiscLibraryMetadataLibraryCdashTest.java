package net.cumba.datatable.study;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreFixtures;
import net.cumba.cdisc.metadata.store.StoredCodelist;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredField;
import net.cumba.cdisc.metadata.store.StoredTerm;
import net.cumba.cdisc.metadata.store.standards.CdashDomain;
import net.cumba.cdisc.metadata.store.standards.StandardsMetadata;
import net.cumba.cdisc.metadata.store.standards.StandardsRequest;
import net.cumba.datatable.metadata.IColumnMetadata;
import net.cumba.datatable.metadata.IDataTableMetadata;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code PLAN-corej-engine-cdash-metadata} C-5 —
 * {@link CdiscLibraryMetadataLibrary#fromStoredCdash}: one table per CDASH domain, its columns the
 * domain-level fields in ordinal order with the core verbatim and the codelist by short name (2.3)
 * or by C-code resolved through the bound CT (2.1, CE-D13); a scenario-only domain is a standard
 * table with no column; {@code cdashct} precedes {@code sdtmct}. Over the store module's synthetic
 * CDASH products, bound as a run binds them.
 */
class CdiscLibraryMetadataLibraryCdashTest
{

    @TempDir
    Path temp;

    private CdiscLibraryMetadataLibrary library(String aVersion, List<String> aCdashCt,
            List<String> aSdtmCt)
        throws IOException
    {
        Path file = temp.resolve("store-" + aVersion + "-" + aSdtmCt.size() + ".zip");
        MetadataStoreFixtures.populatedWriterWithCdash().write(file);
        try (MetadataStore store = MetadataStore.open(file))
        {
            StandardsMetadata.Binding bound = StandardsMetadata
                    .bind(store, StandardsRequest.cdash("cdashig", aVersion, aCdashCt, aSdtmCt))
                    .orElseThrow();
            List<CdashDomain> domains = bound.view().cdashDomains();
            return CdiscLibraryMetadataLibrary.fromStoredCdash("cdashig", aVersion, domains,
                    bound.ctPackages(), bound.sdtmCtPackages(), bound.publishedCtPackages());
        }
    }


    @Test
    void aDomainIsATableOfItsFieldsInOrdinalOrder_coreVerbatim_codelistByShortName()
        throws IOException
    {
        IDataTableMetadata ae = library("2-3", List.of(), List.of()).getDataTable("ae")
                .orElseThrow();
        assertEquals("Events", ae.getClassName());
        List<IColumnMetadata> cols = ae.getColumns();
        assertEquals(List.of("STUDYID", "SITEID", "SUBJID", "AEYN", "AETERM", "AESEV"),
                cols.stream().map(IColumnMetadata::getName).toList());
        assertEquals(List.of(0, 1, 2, 3, 4, 5),
                cols.stream().map(IColumnMetadata::getIndex).toList());
        assertEquals(List.of("HR", "HR", "HR", "O", "HR", "R/C"),
                cols.stream().map(IColumnMetadata::getCore).toList());
        assertEquals("NY", cols.get(3).getCodelist(),
                "CDASHIG 2.3 prints the short name: no CT needed to name it");
        assertEquals("AESEV", cols.get(5).getCodelist());
        assertNull(cols.get(4).getCodelist());
    }


    @Test
    void aCcodeOnlyCodelistResolvesThroughTheBoundCt() throws IOException
    {
        IColumnMetadata aeyn = library("2-1", List.of(), List.of(MetadataStoreFixtures.PKG_SDTM_1))
                .getDataTable("AE").orElseThrow().getColumns().get(1);
        assertEquals("AEYN", aeyn.getName());
        assertEquals("NY", aeyn.getCodelist(), "C66742 is NY in the bound sdtmct package");
        IColumnMetadata unbound = library("2-1", List.of(), List.of()).getDataTable("AE")
                .orElseThrow().getColumns().get(1);
        assertEquals("C66742", unbound.getCodelist(),
                "no CT bound: the raw C-code, as the SDTM path answers");
    }


    @Test
    void aScenarioOnlyDomainIsAStandardTableWithNoColumn() throws IOException
    {
        IDataTableMetadata dm = library("2-3", List.of(), List.of()).getDataTable("DM")
                .orElseThrow();
        assertTrue(dm.getColumns().isEmpty());
        assertEquals(false, dm.getMetaValue(MetadataKeys.IS_CUSTOM_DOMAIN).orElseThrow(),
                "DM is a standard CDASH domain; its field table is the scenario's");
        assertTrue(dm.getMetaValue(MetadataKeys.MODEL_VARIABLES).isEmpty(),
                "a CDASH run reads no SDTM model (CE-D3)");
    }


    /**
     * {@code PLAN-corej-engine-cdash-scenarios} DS-D14 — each scenario's field table, the read a
     * dataset placed in it answers from: its fields in source order with their cores, a template
     * field ({@code [DMTESTCD]_DMORRES}) left out as no variable; never one of the IG's tables; an
     * unknown scenario (names compare exactly) and a non-CDASH library answer none.
     */
    @Test
    void eachScenarioHasItsOwnFieldTable_neverAmongTheTables() throws IOException
    {
        CdiscLibraryMetadataLibrary lib = library("2-3", List.of(), List.of());
        IDataTableMetadata single = lib
                .getCdashScenarioTable("dm", "Birth date collection using a single date field")
                .orElseThrow();
        assertEquals(List.of("STUDYID", "BRTHDAT"),
                single.getColumns().stream().map(IColumnMetadata::getName).toList());
        assertEquals(List.of("HR", "R/C"),
                single.getColumns().stream().map(IColumnMetadata::getCore).toList());
        assertEquals(List.of("STUDYID", "BRTHYY", "BRTHMO", "BRTHDD"),
                lib.getCdashScenarioTable("DM", "Birth date collection using three date fields")
                        .orElseThrow().getColumns().stream().map(IColumnMetadata::getName)
                        .toList());
        assertTrue(
                lib.getCdashScenarioTable("DM",
                        "birth date collection using a single date" + " field").isEmpty(),
                "exact, case-sensitive names");
        assertEquals(List.of("AE", "DM"),
                lib.getDataTables().stream().map(IDataTableMetadata::getName).toList(),
                "a scenario is no table of the IG");
    }


    @Test
    void cdashctPrecedesSdtmct_andBothRootsAreStated() throws IOException
    {
        CdiscLibraryMetadataLibrary lib = library("2-3", List.of(MetadataStoreFixtures.PKG_CDASH),
                List.of(MetadataStoreFixtures.PKG_SDTM_1));
        assertTrue(lib.getCodelist("CDASHONLY").isPresent());
        assertTrue(lib.getCodelist("NY").isPresent());
        assertEquals(List.of(MetadataStoreFixtures.PKG_CDASH, MetadataStoreFixtures.PKG_SDTM_1),
                lib.getMetaValue(MetadataKeys.CT_VERSION).orElseThrow());
        assertEquals("cdashig", lib.getMetaValue(MetadataKeys.STANDARD_NAME).orElseThrow());
    }


    @Test
    void noCtPackageAtAllIsRefused()
    {
        assertThrows(IllegalArgumentException.class,
                () -> CdiscLibraryMetadataLibrary.fromStoredCdash("cdashig", "2-3", List.of(),
                        List.<StoredCtPackage> of(), List.of(), List.of()));
    }


    /**
     * G-515 ({@code PLAN-corej-engine-cdash-multi-codelist-fields} D3, MC-D5) — a field whose
     * metadata row binds several codelists serves them all, in the row's order, as
     * {@link MetadataKeys#CODELISTS}; {@code getCodelist()} stays the head. By short name (2.3),
     * and by C-code resolved through the bound CT with an unresolved one kept raw (2.1 / 2.2); a
     * repeated reference is kept as published (the engine folds it). A one-codelist field serves no
     * meta key.
     */
    @Test
    void aFieldBoundToSeveralCodelistsServesThemAllInRowOrder()
    {
        CdiscLibraryMetadataLibrary lib = rsLibrary();
        IDataTableMetadata rs = lib.getDataTable("RS").orElseThrow();

        IColumnMetadata byName = rs.getColumn("RSCAT").orElseThrow();
        assertEquals("CCCAT", byName.getCodelist());
        assertEquals(List.of("CCCAT", "ONCRSCAT"),
                byName.getMetaValue(MetadataKeys.CODELISTS).orElseThrow());
        assertEquals(Set.of(MetadataKeys.CODELISTS), byName.getMetaKeys());

        IColumnMetadata byCode = rs.getColumn("RSCODE").orElseThrow();
        assertEquals("ONCRSCAT", byCode.getCodelist());
        assertEquals(List.of("ONCRSCAT", "C999999", "CCCAT"),
                byCode.getMetaValue(MetadataKeys.CODELISTS).orElseThrow(),
                "each C-code resolved through the bound CT, an unresolved one kept raw");

        IColumnMetadata repeated = rs.getColumn("RSREP").orElseThrow();
        assertEquals(List.of("NY", "NY"),
                repeated.getMetaValue(MetadataKeys.CODELISTS).orElseThrow(),
                "a repeated reference is served as published");

        IColumnMetadata one = rs.getColumn("RSONE").orElseThrow();
        assertEquals("NY", one.getCodelist());
        assertTrue(one.getMetaKeys().isEmpty(), "one codelist: no meta key");
        assertTrue(one.getMetaValue(MetadataKeys.CODELISTS).isEmpty());

        IColumnMetadata none = rs.getColumn("RSNONE").orElseThrow();
        assertNull(none.getCodelist());
        assertTrue(none.getMetaValue(MetadataKeys.CODELISTS).isEmpty());
    }


    /**
     * G-515 D3, review L4 — {@code getCodelist()} keeps today's head rule: a blank first short name
     * falls back to the first C-code (or to none). The list's head would then differ from
     * {@code getCodelist()}, so such a field serves no {@link MetadataKeys#CODELISTS} and stays
     * first-only, as today (measured: 0 blank entries in the store's products). A green pin.
     */
    @Test
    void aBlankFirstEntryKeepsTodaysHeadAndServesNoList()
    {
        IDataTableMetadata rs = rsLibrary().getDataTable("RS").orElseThrow();

        IColumnMetadata blankNoIds = rs.getColumn("RSBLANK").orElseThrow();
        assertNull(blankNoIds.getCodelist(), "today's helper: blank short name, no C-code");
        assertTrue(blankNoIds.getMetaValue(MetadataKeys.CODELISTS).isEmpty());
        assertFalse(blankNoIds.getMetaKeys().contains(MetadataKeys.CODELISTS));

        IColumnMetadata blankWithIds = rs.getColumn("RSBLANK2").orElseThrow();
        assertEquals("ONCRSCAT", blankWithIds.getCodelist(),
                "today's helper: the first C-code, resolved");
        assertTrue(blankWithIds.getMetaValue(MetadataKeys.CODELISTS).isEmpty());
    }


    private static CdiscLibraryMetadataLibrary rsLibrary()
    {
        StoredCtPackage sdtm = new StoredCtPackage("sdtmct-2025-03-28", List.of(
                codelist("C101", "CCCAT"), codelist("C102", "ONCRSCAT"), codelist("C66742", "NY")));
        List<StoredField> fields = List.of(
                field("RSCAT", List.of("CCCAT", "ONCRSCAT"), List.of("C101", "C102")),
                field("RSCODE", null, List.of("C102", "C999999", "C101")),
                field("RSREP", List.of("NY", "NY"), null),
                field("RSONE", List.of("NY"), List.of("C66742")), field("RSNONE", null, null),
                field("RSBLANK", List.of("", "CCCAT", "ONCRSCAT"), null),
                field("RSBLANK2", List.of(" ", "CCCAT", "ONCRSCAT"), List.of("C102", "C101")));
        CdashDomain rs = new CdashDomain("RS", "Disease Response", "Findings", fields, List.of());
        return CdiscLibraryMetadataLibrary.fromStoredCdash("cdashig", "2-3", List.of(rs), List.of(),
                List.of(sdtm), List.of());
    }


    private static StoredField field(String aName, @Nullable List<String> aShortNames,
            @Nullable List<String> aIds)
    {
        return StoredField.builder().name(aName).core("O").simpleDatatype("text")
                .codelistSubmissionValues(aShortNames).codelistIds(aIds).build();
    }


    private static StoredCodelist codelist(String aConceptId, String aSubmissionValue)
    {
        return new StoredCodelist(aSubmissionValue, aConceptId, aSubmissionValue, null, null, null,
                Boolean.TRUE, List.of(new StoredTerm("T-" + aSubmissionValue, "C1" + aConceptId,
                        null, null, null)));
    }
}
