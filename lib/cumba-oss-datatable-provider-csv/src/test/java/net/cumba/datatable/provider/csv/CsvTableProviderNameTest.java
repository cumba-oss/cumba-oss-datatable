package net.cumba.datatable.provider.csv;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * RB1 #3 (PACK J J-b): {@code getName()} and {@code getDescription()} are non-null by the
 * {@code IGenericProvider} contract, but this provider never set them (the base class's
 * {@code NullAway.Init} suppression hid it), so both answered null.
 */
class CsvTableProviderNameTest
{

    @Test
    void theProviderNamesAndDescribesItself()
    {
        CsvTableProvider provider = new CsvTableProvider();
        assertEquals("CsvTableProvider", provider.getName());
        assertEquals("Provides CSV files as data tables.", provider.getDescription());
    }
}
