package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;
import net.cumba.cdisc.metadata.store.LoggerCapture;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreFixtures;
import net.cumba.cdisc.metadata.store.MetadataStoreWriter;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredCodelist;
import net.cumba.cdisc.metadata.store.StoredCtPackage;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredTerm;
import net.cumba.cdisc.metadata.store.StoredVariable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What {@link StandardsMetadata#bind} composes into the SDTM-family view and what it logs when it
 * cannot: a SENDIG variant reads its base IG's datasets (a WARNING names a base the store lacks),
 * an SDTMIG 3.2 – 3.4 run reads the Associated Persons guide's datasets (a DEBUG line names a guide
 * the store lacks), each refused family names itself at DEBUG, and a CT package other than the
 * bound one is loaded from the store on request.
 */
class StandardsMetadataCompositionTest
{

    private static final String LOGGER = StandardsMetadata.class.getName();

    @TempDir
    Path temp;

    /** A minimal SDTM-shaped product: one Special-Purpose class holding the given datasets. */
    private static StoredProduct product(String aKey, String... aDatasets)
    {
        StoredVariable studyid = StoredVariable.builder().name("STUDYID").ordinal("1").core("Req")
                .build();
        List<StoredDataset> datasets = new java.util.ArrayList<>();
        for (int i = 0; i < aDatasets.length; i++)
        {
            datasets.add(new StoredDataset(aDatasets[i], aDatasets[i], String.valueOf(i + 1), null,
                    List.of(studyid), null, null));
        }
        return StoredProduct.builder().key(aKey).name(aKey)
                .classes(List.of(new StoredClass("SpecialPurpose", "Special-Purpose", "1",
                        List.of(), datasets, null, List.of(), List.of(), List.of())))
                .build();
    }


    private MetadataStore store(String aName, StoredProduct... aProducts) throws IOException
    {
        MetadataStoreWriter writer = MetadataStoreFixtures.populatedWriter();
        for (StoredProduct p : aProducts)
        {
            writer.addProduct(p);
        }
        Path file = temp.resolve(aName);
        writer.write(file);
        return MetadataStore.open(file);
    }


    private static StoreStandardsView bindSdtm(MetadataStore aStore, String aStd, String aVer,
            List<String> aCt)
    {
        return StandardsMetadata.bind(aStore, StandardsRequest.sdtm(aStd, aVer, aCt)).orElseThrow()
                .view();
    }


    /**
     * Whether a record at {@code aLevel} reads, formatted with its parameters, {@code aFragment}.
     */
    private static boolean logged(LoggerCapture aLog, Level aLevel, String aFragment)
    {
        return aLog.records().stream().filter(r -> r.getLevel() == aLevel)
                .map(r -> java.text.MessageFormat.format(r.getMessage(), r.getParameters()))
                .anyMatch(m -> m.contains(aFragment));
    }


    @Test
    void aSendigVariantReadsItsBaseIgsDatasets() throws IOException
    {
        try (MetadataStore store = store("with-base.zip", product("standards/sendig/ar-1-0", "DM"),
                product("standards/sendig/3-1", "DM", "EX"));
                LoggerCapture log = LoggerCapture.attach(LOGGER))
        {
            StoreStandardsView view = bindSdtm(store, "sendig", "ar-1-0", List.of());

            assertTrue(view.igDefinesDomain("EX"), "EX comes from the base, SENDIG 3.1");
            assertTrue(logged(log, Level.FINE, "Base-IG view: standards/sendig/ar-1-0 reads 1"),
                    log.messages().toString());
        }
    }


    @Test
    void aSendigVariantWithoutItsBaseIsAWarningAndReadsItsOwnDatasetsOnly() throws IOException
    {
        try (MetadataStore store = store("without-base.zip",
                product("standards/sendig/ar-1-0", "DM"));
                LoggerCapture log = LoggerCapture.attach(LOGGER))
        {
            StoreStandardsView view = bindSdtm(store, "sendig", "ar-1-0", List.of());

            assertTrue(view.igDefinesDomain("DM"));
            assertFalse(view.igDefinesDomain("EX"));
            assertTrue(logged(log, Level.WARNING,
                    "does not hold standards/sendig/3-1, the base IG of standards/sendig/ar-1-0"),
                    log.messages().toString());
        }
    }


    @Test
    void anSdtmigRunReadsTheAssociatedPersonsGuidesDatasets() throws IOException
    {
        try (MetadataStore store = store("with-ap.zip", product("standards/sdtmig/ap-1-0", "APDM"));
                LoggerCapture log = LoggerCapture.attach(LOGGER))
        {
            StoreStandardsView view = bindSdtm(store, "sdtmig", "3-4", List.of());

            assertTrue(view.igDefinesDomain("APDM"));
            assertTrue(logged(log, Level.FINE, "Associated Persons view: standards/sdtmig/3-4"),
                    log.messages().toString());
        }
    }


    @Test
    void anSdtmigRunWithoutTheGuideSaysSoAtDebug() throws IOException
    {
        try (MetadataStore store = store("without-ap.zip");
                LoggerCapture log = LoggerCapture.attach(LOGGER))
        {
            StoreStandardsView view = bindSdtm(store, "sdtmig", "3-4", List.of());

            assertFalse(view.igDefinesDomain("APDM"));
            assertTrue(logged(log, Level.FINE,
                    "does not hold standards/sdtmig/ap-1-0; standards/sdtmig/3-4 reads no SDTMIG-AP"),
                    log.messages().toString());
        }
    }


    @Test
    void eachFamilyNamesTheKeyItRefusesAtDebug() throws IOException
    {
        try (MetadataStore store = store("refusals.zip");
                LoggerCapture log = LoggerCapture.attach(LOGGER))
        {
            assertTrue(StandardsMetadata
                    .bind(store, StandardsRequest.sdtm("cdashig", "2-3", List.of())).isEmpty());
            assertTrue(StandardsMetadata
                    .bind(store, StandardsRequest.cdash("sdtmig", "3-4", List.of(), List.of()))
                    .isEmpty());

            assertTrue(
                    logged(log, Level.FINE,
                            "standards/cdashig/2-3 is not an SDTM-family product key"),
                    log.messages().toString());
            assertTrue(
                    logged(log, Level.FINE,
                            "standards/sdtmig/3-4 is not a CDASH-family product key"),
                    log.messages().toString());
        }
    }


    /**
     * A CT package other than the bound one is loaded from the store on request; its attribute
     * lists are distinct and carry no empty value.
     */
    @Test
    void anotherCtPackageIsLoadedFromTheStore() throws IOException
    {
        StoredCtPackage withBlanks = new StoredCtPackage("sdtmct-2099-01-01",
                List.of(new StoredCodelist("X", "C1", "X", "X", null, null, Boolean.FALSE,
                        List.of(new StoredTerm("", "C2", "Blank", null, null),
                                new StoredTerm("A", "", "A", null, null),
                                new StoredTerm("A", "C3", "A again", null, null)))));
        MetadataStoreWriter writer = MetadataStoreFixtures.populatedWriter()
                .addCtPackage(withBlanks)
                .publishedCtPackages(java.util.stream.Stream
                        .concat(MetadataStoreFixtures.publishedCtPackages().stream(),
                                java.util.stream.Stream.of("sdtmct-2099-01-01"))
                        .toList());
        Path file = temp.resolve("ct.zip");
        writer.write(file);
        try (MetadataStore store = MetadataStore.open(file))
        {
            StoreStandardsView view = bindSdtm(store, "sdtmig", "3-4",
                    List.of(MetadataStoreFixtures.PKG_SDTM_1));

            List<String> terms = view.codelistAttribute(MetadataStoreFixtures.PKG_SDTM_2,
                    "Term CCODE");
            assertEquals(Set.of("C49487", "C17998", "C49488", "C48660"), Set.copyOf(terms));
            assertEquals(4, terms.size(), "distinct");
            assertEquals(List.of("A"), view.codelistAttribute("sdtmct-2099-01-01", "Term Value"));
            assertEquals(List.of("C2", "C3"),
                    view.codelistAttribute("sdtmct-2099-01-01", "Term CCODE"));
        }
    }
}
