package net.cumba.cdisc.metadata.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link MetadataStoreLocation}: explicit first, then {@code CDISC_METADATA_STORE}, then
 * {@code cdisc.metadata.store}; only an existing regular file resolves. The environment tier is not
 * settable from a test: every case here runs only where the variable is unset.
 */
class MetadataStoreLocationTest
{

    @TempDir
    Path tmp;

    private String saved;

    @BeforeEach
    void setUp()
    {
        assumeTrue(System.getenv(MetadataStoreLocation.STORE_ENV) == null,
                "CDISC_METADATA_STORE is set in this environment");
        saved = System.getProperty(MetadataStoreLocation.STORE_PROPERTY);
        System.clearProperty(MetadataStoreLocation.STORE_PROPERTY);
    }


    @AfterEach
    void tearDown()
    {
        if (saved == null)
        {
            System.clearProperty(MetadataStoreLocation.STORE_PROPERTY);
        }
        else
        {
            System.setProperty(MetadataStoreLocation.STORE_PROPERTY, saved);
        }
    }


    @Test
    void theNamesAreTheConfiguredOnes()
    {
        assertEquals("CDISC_METADATA_STORE", MetadataStoreLocation.STORE_ENV);
        assertEquals("cdisc.metadata.store", MetadataStoreLocation.STORE_PROPERTY);
    }


    @Test
    void nothingConfiguredResolvesNothing()
    {
        assertNull(MetadataStoreLocation.resolveConfiguredFile(null));
        assertNull(MetadataStoreLocation.resolveConfiguredFile(" "));
    }


    @Test
    void thePropertyResolvesAnExistingFile() throws IOException
    {
        Path file = Files.writeString(tmp.resolve("store.zip"), "x");
        System.setProperty(MetadataStoreLocation.STORE_PROPERTY, file.toString());
        assertEquals(file, MetadataStoreLocation.resolveConfiguredFile(null));
        assertEquals(file, MetadataStoreLocation.resolveConfiguredFile(""));
    }


    @Test
    void theExplicitFileOutranksTheProperty() throws IOException
    {
        Path ambient = Files.writeString(tmp.resolve("ambient.zip"), "x");
        Path named = Files.writeString(tmp.resolve("named.zip"), "x");
        System.setProperty(MetadataStoreLocation.STORE_PROPERTY, ambient.toString());
        assertEquals(named, MetadataStoreLocation.resolveConfiguredFile(named.toString()));
    }


    @Test
    void aMissingFileOrADirectoryResolvesNothing() throws IOException
    {
        assertNull(
                MetadataStoreLocation.resolveConfiguredFile(tmp.resolve("absent.zip").toString()));
        assertNull(MetadataStoreLocation.resolveConfiguredFile(tmp.toString()));
        System.setProperty(MetadataStoreLocation.STORE_PROPERTY, "  ");
        assertNull(MetadataStoreLocation.resolveConfiguredFile(null));
    }
}
