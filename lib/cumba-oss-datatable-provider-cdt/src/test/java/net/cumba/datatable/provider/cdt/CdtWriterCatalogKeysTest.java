package net.cumba.datatable.provider.cdt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.IDataTableColumnMeta;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.values.DataValueType;
import org.junit.jupiter.api.Test;

/**
 * PLAN-feature-library-open-options R3b: a {@code .cdt} file does not carry the standard catalog's
 * {@code .catalog.*} keys — they describe the library as opened, not the data, and the parser would
 * hand them back as live values. The keys are spelled literally here on purpose: the test pins the
 * written text, not the constants.
 */
class CdtWriterCatalogKeysTest
{

    private static final String[] CATALOG_KEYS =
    {
            ".catalog.source", ".catalog.label", ".catalog.codelists", ".catalog.ct",
            ".catalog.labelSupplied", ".catalog.formatSupplied"
    };

    private static IDataTable sexTable()
    {
        DataTableColumnMeta.DataTableColumnMetaBuilder b = DataTableColumnMeta.builder().index(0)
                .name("SEX").type(DataValueType.STRING).label("Sex").displayFormat("$C66731F");
        for (String key : CATALOG_KEYS)
        {
            b.addMetaData(key, key.endsWith("Supplied") ? "true" : "SDTMIG 3.4");
        }
        b.addMetaData("origin", "CRF");
        DataTableMeta meta = DataTableMeta.builder().name("DM").setColumns(b.build()).rowCount(1)
                .totalRowCount(1).build();
        CachedDataTableColumn c0 = new CachedDataTableColumn(0, DataValueType.STRING);
        c0.addElement("M");
        c0.complete(1);
        return new ColumnCachedDataTable(meta, c0);
    }


    @Test
    void theColumnLineWritesTheUserKeyOnly()
    {
        String text = CdtWriter.toString(sexTable());
        assertFalse(text.contains(".catalog."), text);
        assertTrue(text.contains("origin=CRF"), "a user key survives: " + text);
        assertTrue(text.contains("$C66731F"),
                "the shown display format itself is written: " + text);
    }


    @Test
    void aRoundTripReadsNoCatalogKeyBack()
    {
        IDataTable back = CdtTableBuilder.build(
                CdtParser.parseFirst(CdtWriter.toString(sexTable()), "t"), URI.create("test:dm"));
        IDataTableColumnMeta col = back.getMetaData().getColumn(0);
        for (String key : col.getMetaDataKeys())
        {
            assertFalse(key.startsWith(".catalog."), key);
        }
        assertEquals("CRF", col.getMetaData("origin"));
    }
}
