package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreWriter;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredDataStructure;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import net.cumba.cdisc.metadata.store.StoredVariableSet;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link StoreCatalogue#datasets}: the datasets an IG files (class datasets and a top-level one,
 * first occurrence wins, the data structure a dataset names), their declared variable names with
 * the model's class variables and the General Observations ones, and an ADaM IG's structures.
 */
class CatalogueDatasetTest
{

    private static List<@Nullable String> names(List<StoredVariable> aVariables)
    {
        return aVariables.stream().map(StoredVariable::name).toList();
    }

    @TempDir
    Path tempDir;

    private static StoredVariable v(@Nullable String aName)
    {
        return StoredVariable.builder().name(aName).build();
    }


    private static StoredClass cls(@Nullable String aName, List<StoredVariable> aVars,
            List<StoredDataset> aDatasets)
    {
        return new StoredClass(aName, aName, "1", aVars, aDatasets, null, List.of(), List.of(),
                List.of());
    }


    private static StoredDataset ds(@Nullable String aName, @Nullable String aStructure,
            StoredVariable... aVars)
    {
        return new StoredDataset(aName, aName, "1", aStructure, List.of(aVars), null, null);
    }


    private static StoredDataStructure structure(String aName, @Nullable String aClass,
            @Nullable String aSubClass, StoredVariable... aVars)
    {
        return new StoredDataStructure(aName, aName, "1", aClass, aSubClass,
                List.of(new StoredVariableSet("S", "S", "1", List.of(aVars), null)), null);
    }


    private MetadataStore store() throws IOException
    {
        StoredProduct ig = StoredProduct.builder().key("standards/sdtmig/3-4").version("3-4")
                .modelHref("/mdr/sdtm/2-0")
                .datasets(List.of(ds("TS", "TSSTRUCT", v("TSPARMCD")), ds(" ", null),
                        ds("AE", null, v("AETOP"))))
                .classes(List.of(
                        cls("Events", List.of(v("AECLS")),
                                List.of(ds("AE", null, v("AETERM")), ds("MH", null, v("MHTERM")))),
                        cls(null, List.of(), List.of(ds("XX", null, v("XXVAR"), v(" "))))))
                .dataStructures(
                        List.of(structure("TSSTRUCT", "Trial Design", "Sub", v("TSSEQ"), v(null))))
                .build();
        StoredProduct model = StoredProduct.builder().key("models/sdtm/2-0").version("2-0")
                .classes(List.of(cls("EVENTS", List.of(v("--TERM"), v("AETERM")), List.of()),
                        cls("General Observations", List.of(v("--SEQ")), List.of()),
                        cls(null, List.of(v("--NULL")), List.of()),
                        cls("Trial Design", List.of(v("--TD")), List.of())))
                .build();
        StoredProduct adam = StoredProduct.builder().key("standards/adam/adamig-1-3").version("1-3")
                .dataStructures(List.of(
                        structure("ADSL", AdamDataStructureDetector.ADSL, null, v("USUBJID")),
                        structure("ADXX", "No Such Class", "Sub", v("ADVAR")),
                        structure(" ", null, null)))
                .build();
        Path file = tempDir.resolve("store.zip");
        new MetadataStoreWriter().addProduct(ig).addProduct(model).addProduct(adam)
                .productCatalogue(List.of(ig.key(), model.key(), adam.key()))
                .publishedCtPackages(List.of()).write(file);
        return MetadataStore.open(file);
    }


    @Test
    void anIgsDatasetsCarryTheirClassStructureAndDeclaredNames() throws IOException
    {
        try (MetadataStore store = store())
        {
            StoreCatalogue catalogue = new StoreCatalogue(store);
            List<CatalogueDataset> all = catalogue
                    .datasets(store.product("standards/sdtmig/3-4").orElseThrow());
            assertEquals(List.of("TS", "AE", "MH", "XX"),
                    all.stream().map(CatalogueDataset::name).toList());
            CatalogueDataset ts = all.get(0);
            assertEquals("standards/sdtmig/3-4", ts.productKey());
            assertEquals("Trial Design", ts.className(), "the structure's class, no owner");
            assertEquals("TSSTRUCT", ts.structureName());
            assertEquals(List.of("Sub"), ts.subclasses());
            assertEquals(List.of("TSPARMCD", "TSSEQ"), List.copyOf(ts.variableNames()));
            // AE: the top-level record wins, the class still owns it; model class + GO variables
            CatalogueDataset ae = all.get(1);
            assertEquals("Events", ae.className());
            assertNull(ae.structureName());
            assertEquals(List.of(), ae.subclasses());
            assertEquals(List.of("AETOP", "AECLS", "--TERM", "AETERM", "--SEQ"),
                    List.copyOf(ae.variableNames()));
            // a nameless class: no class, no model read
            CatalogueDataset xx = all.get(3);
            assertNull(xx.className());
            assertEquals(List.of("XXVAR"), List.copyOf(xx.variableNames()));
        }
    }


    @Test
    void anAdamIgsStructuresAreTheUnits() throws IOException
    {
        try (MetadataStore store = store())
        {
            List<CatalogueDataset> all = new StoreCatalogue(store)
                    .datasets(store.product("standards/adam/adamig-1-3").orElseThrow());
            assertEquals(List.of("ADSL", "ADXX"),
                    all.stream().map(CatalogueDataset::name).toList());
            assertEquals(AdamDataStructureDetector.ADSL, all.get(0).className());
            assertEquals(AdamDataStructureDetector.ADSL, all.get(0).structureName());
            assertEquals(List.of("USUBJID"), List.copyOf(all.get(0).variableNames()));
            assertEquals("No Such Class", all.get(1).className(), "no token: the published class");
            assertEquals(List.of("SUB"), all.get(1).subclasses(), "the canonical subclass");
        }
    }


    @Test
    void theStoredRecordsAreServedPartByPart() throws IOException
    {
        try (MetadataStore store = store())
        {
            StoredProduct ig = store.product("standards/sdtmig/3-4").orElseThrow();
            List<CatalogueDataset> all = new StoreCatalogue(store).datasets(ig);
            // AE: the top-level record (its own variables), the class that files it, the model
            CatalogueDataset ae = all.get(1);
            assertSame(ig.datasets().get(2), ae.dataset(), "the first occurrence: top level");
            assertSame(ig.classes().get(0), ae.owner());
            assertEquals("models/sdtm/2-0", ae.model().key());
            assertNull(ae.structure());
            assertEquals(List.of("AETOP"), names(ae.variables()));
            assertEquals(List.of("AECLS"), names(ae.classVariables()));
            // the model class of the owner's name, ignoring case; never General Observations
            assertEquals(List.of("--TERM", "AETERM"), names(ae.modelClassVariables()));
            assertEquals(List.of(), ae.structureVariables());
            // TS: no owner (no class, no model class), its structure's variable sets in order
            CatalogueDataset ts = all.get(0);
            assertNull(ts.owner());
            assertEquals(List.of(), ts.classVariables());
            assertEquals(List.of(), ts.modelClassVariables(), "no owner");
            assertEquals("TSSTRUCT", ts.structure().name());
            assertEquals(Arrays.asList("TSSEQ", null), names(ts.structureVariables()));
            // XX: a nameless class owns it, so no model class is read
            CatalogueDataset xx = all.get(3);
            assertEquals(List.of(), xx.modelClassVariables(), "no owner name");
            assertEquals(Arrays.asList("XXVAR", " "), names(xx.variables()));
        }
    }


    @Test
    void anAdamStructureHasNoDatasetOwnerOrModel() throws IOException
    {
        try (MetadataStore store = store())
        {
            CatalogueDataset adsl = new StoreCatalogue(store)
                    .datasets(store.product("standards/adam/adamig-1-3").orElseThrow()).get(0);
            assertNull(adsl.dataset());
            assertNull(adsl.owner());
            assertNull(adsl.model());
            assertEquals(List.of(), adsl.variables());
            assertEquals(List.of(), adsl.classVariables());
            assertEquals(List.of(), adsl.modelClassVariables());
            assertEquals("ADSL", adsl.structure().name());
            assertEquals(List.of("USUBJID"), names(adsl.structureVariables()));
        }
    }


    @Test
    void anOwnerWithoutAModelReadsNoModelClass() throws IOException
    {
        StoredProduct ig = StoredProduct.builder().key("standards/sdtmig/3-2").version("3-2")
                .classes(List.of(
                        cls("Events", List.of(v("AECLS")), List.of(ds("AE", null, v("AETERM"))))))
                .build();
        Path file = tempDir.resolve("nomodel.zip");
        new MetadataStoreWriter().addProduct(ig).productCatalogue(List.of(ig.key()))
                .publishedCtPackages(List.of()).write(file);
        try (MetadataStore store = MetadataStore.open(file))
        {
            CatalogueDataset ae = new StoreCatalogue(store)
                    .datasets(store.product(ig.key()).orElseThrow()).get(0);
            assertNull(ae.model());
            assertEquals(List.of(), ae.modelClassVariables(), "no model");
            assertEquals(List.of("AECLS"), names(ae.classVariables()));
        }
    }
}
