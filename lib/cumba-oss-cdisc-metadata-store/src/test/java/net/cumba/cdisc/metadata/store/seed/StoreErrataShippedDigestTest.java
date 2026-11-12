package net.cumba.cdisc.metadata.store.seed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import net.cumba.cdisc.metadata.store.MetadataStore;
import net.cumba.cdisc.metadata.store.MetadataStoreFixtures;
import net.cumba.cdisc.metadata.store.StoreProvenance;
import net.cumba.cdisc.metadata.store.pickle.LocalPickleSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The public errata-register accessors of {@link StoreErrata} (R-N19 N19-M1): the rule editor and
 * coreJ REST re-seed a store whose recorded register is not this build's, so the accessor must name
 * exactly what the seed records — else every start would re-seed, in a loop, or never.
 */
class StoreErrataShippedDigestTest
{

    @Test
    void theShippedDigestIsTheSha256OfTheRegisterResource()
        throws IOException, NoSuchAlgorithmException
    {
        byte[] bytes;
        try (InputStream in = StoreErrataShippedDigestTest.class
                .getResourceAsStream("/metadata/store/store-errata.json"))
        {
            assertNotNull(in);
            bytes = in.readAllBytes();
        }
        assertEquals(
                "sha256:" + HexFormat.of()
                        .formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)),
                StoreErrata.shippedDigest());
    }


    /** The drift guard: a store the REAL seeder wrote records the shipped digest and is current. */
    @Test
    void aStoreTheRealSeederWroteIsCurrent(@TempDir Path aDir) throws IOException
    {
        Path pickles = Files.createDirectories(aDir.resolve("pkl"));
        SeedFixtures.writePickleDir(pickles);
        Path target = aDir.resolve("metadata-store.zip");
        new PickleStoreSeeder(new LocalPickleSource(pickles)).seed(StoreSeedOptions.of(target));
        try (MetadataStore seeded = MetadataStore.open(target))
        {
            assertEquals(StoreErrata.shippedDigest(), StoreErrata.recordedDigest(seeded));
            assertTrue(StoreErrata.isCurrent(seeded));
        }
    }


    @Test
    void aStoreUnderAnotherRegisterIsNotCurrent(@TempDir Path aDir) throws IOException
    {
        Path target = aDir.resolve("other.zip");
        MetadataStoreFixtures.populatedWriter()
                .addProvenance(new StoreProvenance("errata-register", "sha256:other", ""))
                .write(target);
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertEquals("sha256:other", StoreErrata.recordedDigest(store));
            assertFalse(StoreErrata.isCurrent(store));
        }
    }


    @Test
    void aStoreRecordingNoRegisterIsNotCurrent(@TempDir Path aDir) throws IOException
    {
        Path target = aDir.resolve("none.zip");
        MetadataStoreFixtures.populatedWriter()
                .addProvenance(new StoreProvenance("fixture", StoreErrata.shippedDigest(), ""))
                .write(target);
        try (MetadataStore store = MetadataStore.open(target))
        {
            assertNull(StoreErrata.recordedDigest(store));
            assertFalse(StoreErrata.isCurrent(store),
                    "the digest under another source name is not the register line");
        }
    }
}
