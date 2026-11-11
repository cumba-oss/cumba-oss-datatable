package net.cumba.cdisc.metadata.store.standards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreFixtures;
import net.cumba.cdisc.metadata.store.StoredClass;
import net.cumba.cdisc.metadata.store.StoredDataset;
import net.cumba.cdisc.metadata.store.StoredProduct;
import net.cumba.cdisc.metadata.store.StoredVariable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code PLAN-corej-engine-cdash-metadata} C-3b — the SDTM / SEND binding binds <b>only an
 * SDTM-family key</b>: one for which {@code MetadataProductKeys.sdtmLoaderOf} answers. Until this
 * the binding took <em>any</em> {@code standards/<std>/<ver>} key the store holds, so a CDASH IG
 * (and a TIG CDASH leg) was served as if it were an SDTM IG — the route by which catalog probe
 * 9907-ref fired. Every key a production caller passes stays bound: the SDTM and SEND IGs, a SEND
 * variant, the TIG SDTM leg ({@code ("tig", "1-0/sdtm")}, which {@code tryStoreProvider}, the ADaM
 * companion and the Define enrichment pass) and, since {@code PLAN-engine-tig-standard-runs} X-1,
 * the TIG SEND leg ({@code ("tig", "1-0/send")}, SDTM-family exactly as a SENDIG). The TIG CDASH
 * and ADaM legs stay refused.
 */
class StandardsMetadataSdtmRefusalTest
{

    @TempDir
    Path temp;

    private MetadataStore store;

    @BeforeEach
    void openStore() throws IOException
    {
        Path file = temp.resolve("store.zip");
        MetadataStoreFixtures.populatedWriterWithCdash().addProduct(ig("standards/tig/1-0/sdtm"))
                .addProduct(ig("standards/tig/1-0/send")).addProduct(ig("standards/tig/1-0/cdash"))
                .addProduct(ig("standards/tig/1-0/adam"))
                .addProduct(ig("standards/sendig/dart-1-2")).write(file);
        store = MetadataStore.open(file);
    }


    @AfterEach
    void closeStore() throws IOException
    {
        store.close();
    }


    /** A minimal SDTM-shaped product under {@code aKey}: one dataset, one variable. */
    private static StoredProduct ig(String aKey)
    {
        StoredVariable studyid = StoredVariable.builder().name("STUDYID").ordinal("1").core("Req")
                .build();
        return StoredProduct.builder().key(aKey).name(aKey)
                .classes(List.of(new StoredClass("SpecialPurpose", "Special-Purpose", "1",
                        List.of(), List.of(new StoredDataset("DM", "Demographics", "1", null,
                                List.of(studyid), null, null)),
                        null, List.of(), List.of(), List.of())))
                .build();
    }


    private boolean bindsAsSdtm(String aStandard, String aVersion)
    {
        return StandardsMetadata.bind(store, StandardsRequest.sdtm(aStandard, aVersion, List.of()))
                .isPresent();
    }


    @Test
    void aCdashIgIsNeverBoundAsAnSdtmIg()
    {
        // the store holds the product (the refusal is not a lookup miss) …
        assertTrue(store.product(MetadataStoreFixtures.CDASH_KEY).isPresent());
        // … and the SDTM binding refuses it: before C-3b it bound, hasSdtmProduct() was true
        assertFalse(bindsAsSdtm("cdashig", "2-3"), "cdashig/2-3 is not an SDTM-family key");
        assertFalse(bindsAsSdtm("cdashig", "2.1"), "cdashig/2-1 is not an SDTM-family key");
    }


    @Test
    void theTigCdashAndAdamLegsAreNeverBoundAsAnSdtmIg()
    {
        assertTrue(store.product("standards/tig/1-0/cdash").isPresent());
        assertFalse(bindsAsSdtm("tig", "1-0/cdash"), "the TIG CDASH leg is not SDTM-family");
        assertFalse(bindsAsSdtm("tig", "1-0/adam"), "the TIG ADaM leg is not SDTM-family");
    }


    @Test
    void everySdtmFamilyKeyAProductionCallerPassesStaysBound()
    {
        assertTrue(bindsAsSdtm("sdtmig", "3-4"), "the SDTM IG");
        assertTrue(bindsAsSdtm("sdtmig", "3.4"), "the SDTM IG, dotted version");
        assertTrue(bindsAsSdtm("sendig", "dart-1-2"), "a SEND variant");
        assertTrue(bindsAsSdtm("tig", "1-0/sdtm"), "the TIG SDTM leg (tryStoreProvider, the "
                + "ADaM companion and StoreDefineEnrichment pass it)");
        assertTrue(bindsAsSdtm("tig", "1-0/send"), "the TIG SEND leg (X-1)");
        assertEquals("sdtmig",
                StandardsMetadata.bind(store, StandardsRequest.sdtm("sdtmig", "3-4", List.of()))
                        .orElseThrow().view().standard());
    }
}
