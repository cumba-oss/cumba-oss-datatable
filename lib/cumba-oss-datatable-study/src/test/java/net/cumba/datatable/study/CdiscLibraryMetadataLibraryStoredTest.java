package net.cumba.datatable.study;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredCodelist;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredField;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredTerm;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import net.cumba.cdisc.metadata.store.standards.CdashDomain;
import net.cumba.datatable.metadata.ICodeList;
import net.cumba.datatable.metadata.ICodelistEntry;
import net.cumba.datatable.metadata.IColumnMetadata;
import net.cumba.datatable.metadata.IDataTableMetadata;
import net.cumba.datatable.values.DataValueType;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The libraries built from the metadata store's model: each table's class and structure meta keys
 * only when the store names them, the columns' indexes in served order, a codelist's and a term's
 * optional meta keys, the CDASH library's published packages, and the fixed answers of the served
 * metadata objects.
 */
class CdiscLibraryMetadataLibraryStoredTest
{

    /** A CT package without codelists: a library is built over at least one package. */
    private static List<StoredCtPackage> ct(String aId)
    {
        return List.of(new StoredCtPackage(aId, List.of()));
    }


    private static StoredVariable variable(String aName, String aOrdinal)
    {
        return StoredVariable.builder().name(aName).ordinal(aOrdinal).simpleDatatype("Char")
                .core("Req").build();
    }


    private static List<StoredVariable> variables()
    {
        // stored out of order: the served order and index follow the ordinal
        return List.of(variable("AETERM", "3"), variable("STUDYID", "1"), variable("USUBJID", "2"));
    }


    private static List<String> namesAndIndexes(IDataTableMetadata aTable)
    {
        return aTable.getColumns().stream().map(c -> c.getIndex() + ":" + c.getName()).toList();
    }


    private static CdiscLibraryMetadataLibrary sdtm(@Nullable String aClassName,
            @Nullable String aStructure, List<StoredCtPackage> aCt, List<String> aPublished)
    {
        StoredDataset ae = new StoredDataset("AE", "Adverse Events", "1", aStructure, variables(),
                null, null);
        StoredClass events = new StoredClass(aClassName, "Events", "1", List.of(), List.of(ae),
                null, List.of(), List.of(), List.of());
        StoredProduct product = StoredProduct.builder().key("sdtmig-3-4").name("SDTMIG")
                .version("3-4").classes(List.of(events)).datasets(List.of())
                .dataStructures(List.of()).build();
        return CdiscLibraryMetadataLibrary.fromStoredSdtm("sdtmig", "3-4", product, aCt,
                aPublished);
    }


    @Test
    void anSdtmTableNamesItsClassAndStructureAndIndexesItsColumnsInOrder()
    {
        IDataTableMetadata ae = sdtm("Events", "One record per event", ct("sdtmct-2025-03-28"),
                List.of()).getDataTable("AE").orElseThrow();
        assertEquals("Events", ae.getMetaValue(MetadataKeys.CLASS_NAME).orElseThrow());
        assertEquals("One record per event",
                ae.getMetaValue(MetadataKeys.DATASET_STRUCTURE).orElseThrow());
        assertEquals(List.of("0:STUDYID", "1:USUBJID", "2:AETERM"), namesAndIndexes(ae));
        assertTrue(
                ae.getMetaKeys().containsAll(Set.of(MetadataKeys.IS_CUSTOM_DOMAIN,
                        MetadataKeys.CLASS_NAME, MetadataKeys.DATASET_STRUCTURE)),
                ae.getMetaKeys().toString());
    }


    @Test
    void anSdtmTableWithoutClassOrStructureServesNeitherKey()
    {
        IDataTableMetadata ae = sdtm(null, null, ct("sdtmct-2025-03-28"), List.of())
                .getDataTable("AE").orElseThrow();
        assertTrue(ae.getMetaValue(MetadataKeys.CLASS_NAME).isEmpty());
        assertTrue(ae.getMetaValue(MetadataKeys.DATASET_STRUCTURE).isEmpty());
        assertFalse(ae.getMetaKeys().contains(MetadataKeys.CLASS_NAME));
    }


    @Test
    void anAdamTableNamesItsClassOnlyWhenTheStoreDoesAndIndexesItsColumns()
    {
        StoredDataStructure adsl = new StoredDataStructure("ADSL", "Subject-Level", "1",
                "SUBJECT LEVEL ANALYSIS DATASET", null, List.of(new StoredVariableSet("Identifiers",
                        "Identifiers", "1", variables(), null)),
                null);
        StoredDataStructure adxx = new StoredDataStructure("ADXX", "Other", "2", null, null, List
                .of(new StoredVariableSet("Identifiers", "Identifiers", "1", variables(), null)),
                null);
        StoredProduct product = StoredProduct.builder().key("adamig-1-3").name("ADaMIG")
                .version("1-3").classes(List.of()).datasets(List.of())
                .dataStructures(List.of(adsl, adxx)).build();
        CdiscLibraryMetadataLibrary lib = CdiscLibraryMetadataLibrary.fromStoredAdam("adamig",
                "1-3", product, ct("adamct-2025-03-28"), ct("sdtmct-2025-03-28"), List.of());
        IDataTableMetadata t = lib.getDataTable("ADSL").orElseThrow();
        assertEquals("SUBJECT LEVEL ANALYSIS DATASET",
                t.getMetaValue(MetadataKeys.CLASS_NAME).orElseThrow());
        assertEquals(List.of("0:STUDYID", "1:USUBJID", "2:AETERM"), namesAndIndexes(t));
        assertTrue(lib.getDataTable("ADXX").orElseThrow().getMetaValue(MetadataKeys.CLASS_NAME)
                .isEmpty());
    }


    @Test
    void aCdashLibraryNamesItsPublishedPackagesAndItsDomainsClassOnlyWhenKnown()
    {
        List<StoredField> fields = List.of(StoredField.builder().name("AETERM").ordinal("1")
                .core("HR").simpleDatatype("text").build());
        CdiscLibraryMetadataLibrary lib = CdiscLibraryMetadataLibrary.fromStoredCdash("cdashig",
                "2-3",
                List.of(new CdashDomain("AE", "Adverse Events", "Events", fields, List.of()),
                        new CdashDomain("XX", "Other", null, fields, List.of())),
                ct("cdashct-2025-03-28"), ct("sdtmct-2025-03-28"), List.of("cdashct-2025-03-28"));
        assertEquals(List.of("cdashct-2025-03-28"),
                lib.getMetaValue(MetadataKeys.PUBLISHED_CT_PACKAGES).orElseThrow());
        assertEquals("Events", lib.getDataTable("AE").orElseThrow()
                .getMetaValue(MetadataKeys.CLASS_NAME).orElseThrow());
        assertTrue(lib.getDataTable("XX").orElseThrow().getMetaValue(MetadataKeys.CLASS_NAME)
                .isEmpty());
        CdiscLibraryMetadataLibrary none = CdiscLibraryMetadataLibrary.fromStoredCdash("cdashig",
                "2-3",
                List.of(new CdashDomain("AE", "Adverse Events", "Events", fields, List.of())),
                ct("cdashct-2025-03-28"), ct("sdtmct-2025-03-28"), List.of());
        assertTrue(none.getMetaValue(MetadataKeys.PUBLISHED_CT_PACKAGES).isEmpty());
    }


    @Test
    void aCodelistAndItsTermsServeTheirOptionalMetaOnlyWhenStored()
    {
        StoredCodelist full = new StoredCodelist("AESEV", "C66769", "Severity", "Severity Scale",
                null, List.of("Intensity"), Boolean.FALSE,
                List.of(new StoredTerm("MILD", "C41338", "Mild", null, List.of("Grade 1")),
                        new StoredTerm("SEVERE", "C41340", "Severe", null, null)));
        StoredCodelist bare = new StoredCodelist("NY", "C66742", null, null, null, null, null,
                List.of(new StoredTerm("N", "C49487", "No", null, null)));
        CdiscLibraryMetadataLibrary lib = sdtm("Events", null,
                List.of(new StoredCtPackage("sdtmct-2025-03-28", List.of(full, bare))), List.of());

        ICodeList sev = lib.getCodelist("AESEV").orElseThrow();
        assertEquals(DataValueType.STRING, sev.getValueType());
        assertEquals("Severity Scale",
                sev.getMetaValue(MetadataKeys.CODELIST_PREFERRED_TERM).orElseThrow());
        assertEquals(List.of("Intensity"),
                sev.getMetaValue(MetadataKeys.CODELIST_SYNONYMS).orElseThrow());
        assertTrue(
                sev.getMetaKeys().containsAll(Set.of(MetadataKeys.CODELIST_CONCEPT_ID,
                        MetadataKeys.CODELIST_PREFERRED_TERM, MetadataKeys.CODELIST_SYNONYMS)),
                sev.getMetaKeys().toString());
        ICodelistEntry mild = sev.getEntries().get(0);
        assertEquals("C41338", mild.getConceptId());
        assertEquals(Set.of(MetadataKeys.TERM_SYNONYMS), mild.getMetaKeys());
        assertEquals(List.of("Grade 1"),
                mild.getMetaValue(MetadataKeys.TERM_SYNONYMS).orElseThrow());
        assertTrue(mild.getMetaValue(MetadataKeys.CODELIST_SYNONYMS).isEmpty());
        ICodelistEntry severe = sev.getEntries().get(1);
        assertEquals(Set.of(), severe.getMetaKeys());
        assertTrue(severe.getMetaValue(MetadataKeys.TERM_SYNONYMS).isEmpty());

        ICodeList ny = lib.getCodelist("NY").orElseThrow();
        assertTrue(ny.getMetaValue(MetadataKeys.CODELIST_PREFERRED_TERM).isEmpty());
        assertTrue(ny.getMetaValue(MetadataKeys.CODELIST_SYNONYMS).isEmpty());
    }


    @Test
    void theServedObjectsAnswerTheirFixedValues()
    {
        CdiscLibraryMetadataLibrary lib = sdtm("Events", null, ct("sdtmct-2025-03-28"),
                List.of("sdtmct-x"));
        assertFalse(lib.isColumnNameCaseSensitive());
        assertTrue(
                lib.getMetaKeys().containsAll(
                        Set.of(MetadataKeys.STANDARD_NAME, MetadataKeys.PUBLISHED_CT_PACKAGES)),
                lib.getMetaKeys().toString());
        IColumnMetadata col = lib.getDataTable("AE").orElseThrow().getColumn("STUDYID")
                .orElseThrow();
        assertNull(col.getDisplayFormat());
        assertNull(col.getNativeType());
        assertFalse(col.isByGroup());
    }
}
