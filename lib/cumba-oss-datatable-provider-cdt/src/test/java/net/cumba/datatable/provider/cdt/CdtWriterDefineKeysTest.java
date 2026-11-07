package net.cumba.datatable.provider.cdt;

// OSS-IDENTITY datatable-column-meta: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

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
 * PLAN-feature-metadata-view R-P0-1: a {@code .cdt} file does not carry the display fill's
 * {@code .define.*} column keys (what the define says about the library as opened, not the data);
 * without the predicate the parser would hand them back as live values. Keys spelled literally on
 * purpose: the test pins the written text, not the constants.
 */
class CdtWriterDefineKeysTest
{

    private static final String[] DEFINE_KEYS =
    {
            ".define.label", ".define.dataType", ".define.length", ".define.format",
            ".define.source", ".define.labelFilled", ".define.formatFilled"
    };

    private static IDataTable ageTable()
    {
        DataTableColumnMeta.DataTableColumnMetaBuilder b = DataTableColumnMeta.builder().index(0)
                .name("AGE").type(DataValueType.LONG).label("Age").displayFormat("3.");
        for (String key : DEFINE_KEYS)
        {
            b.addMetaData(key, "Age (years)");
        }
        b.addMetaData("Origin", "CRF");
        DataTableMeta meta = DataTableMeta.builder().name("DM").setColumns(b.build()).rowCount(1)
                .totalRowCount(1).build();
        CachedDataTableColumn c0 = new CachedDataTableColumn(0, DataValueType.LONG);
        c0.addElement(42L);
        c0.complete(1);
        return new ColumnCachedDataTable(meta, c0);
    }


    @Test
    void theColumnLineWritesNoDefineKey()
    {
        String text = CdtWriter.toString(ageTable());
        assertFalse(text.contains(".define."), text);
        assertTrue(text.contains("Origin=CRF"), "an undotted user key survives: " + text);
    }


    @Test
    void aRoundTripReadsNoDefineKeyBack()
    {
        IDataTable back = CdtTableBuilder.build(
                CdtParser.parseFirst(CdtWriter.toString(ageTable()), "t"), URI.create("test:dm"));
        IDataTableColumnMeta col = back.getMetaData().getColumn(0);
        for (String key : col.getMetaDataKeys())
        {
            assertFalse(key.startsWith(".define."), key);
        }
        assertEquals("CRF", col.getMetaData("Origin"));
        assertEquals("Age", col.getLabel(), "the shown label itself is written");
    }
}
