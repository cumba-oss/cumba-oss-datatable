package net.cumba.datatable.provider.sas.sas7bdat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * RB1 #3 (PACK J J-b): {@code getName()} and {@code getDescription()} are non-null by the
 * {@code IGenericProvider} contract, but this provider never set them (the base class's
 * {@code NullAway.Init} suppression hid it), so both answered null.
 */
class BdatTableProviderNameTest
{

    @Test
    void theProviderNamesAndDescribesItself()
    {
        BdatTableProvider provider = new BdatTableProvider();
        assertEquals("BdatTableProvider", provider.getName());
        assertEquals("Provides SAS sas7bdat files as data tables (sas-utils reader).",
                provider.getDescription());
    }
}
