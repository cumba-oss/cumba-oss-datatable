package net.cumba.datatable.provider.xlsx;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * RB1 #3 (PACK J J-b): {@code getName()} and {@code getDescription()} are non-null by the
 * {@code IGenericProvider} contract, but this provider never set them (the base class's
 * {@code NullAway.Init} suppression hid it), so both answered null.
 */
class ExcelTableProviderNameTest
{

    @Test
    void theProviderNamesAndDescribesItself()
    {
        ExcelTableProvider provider = new ExcelTableProvider();
        assertEquals("ExcelTableProvider", provider.getName());
        assertEquals("Provides an Excel workbook sheet as a data table.",
                provider.getDescription());
    }
}
