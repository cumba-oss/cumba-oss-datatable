package net.cumba.datatable.impl.library.dblib;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * RB1 #3 (PACK J J-b): {@code getName()} and {@code getDescription()} are non-null by the
 * {@code IGenericProvider} contract, but this provider never set them (the base class's
 * {@code NullAway.Init} suppression hid it), so both answered null.
 */
class DataBrowserLibraryProviderNameTest
{

    @Test
    void theProviderNamesAndDescribesItself()
    {
        DataBrowserLibraryProvider provider = new DataBrowserLibraryProvider();
        assertEquals("DataBrowserLibraryProvider", provider.getName());
        assertEquals("Provides a data browser library (.dblib) file as a library.",
                provider.getDescription());
    }
}
