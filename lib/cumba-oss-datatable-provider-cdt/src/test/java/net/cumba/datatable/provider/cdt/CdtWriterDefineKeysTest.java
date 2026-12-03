package net.cumba.datatable.provider.cdt;

// OSS-IDENTITY datatable-column-meta: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.List;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.IDataTableColumnMeta;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import org.junit.jupiter.api.Test;

/**
 * PLAN-feature-metadata-view R-P0-1: a {@code .cdt} file does not carry the display fill's
 * {@code .define.*} column keys (what the define says about the library as opened, not the data);
 * without the predicate the parser would hand them back as live values. Keys spelled literally on
 * purpose: the test pins the written text, not the constants. The same holds for a reader's own
 * load count and load warnings (PLAN-bugfix-uint64-as-long T2 review L2): an exported table that is
 * read back carries neither.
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


    @Test
    void aRoundTripReadsNoLoadCountOrLoadWarningBack()
    {
        DataTableColumnMeta.DataTableColumnMetaBuilder b = DataTableColumnMeta.builder().index(0)
                .name("U").type(DataValueType.LONG);
        b.addMetaData("mis_error_count", 1L);
        b.addMetaData("load_warnings", List.of(
                "1 value is not representable (MIS_ERROR): an unsigned integer above " + "2^63-1"));
        b.addMetaData("Origin", "CRF");
        DataTableMeta meta = DataTableMeta.builder().name("U").setColumns(b.build()).rowCount(1)
                .totalRowCount(1).build();
        CachedDataTableColumn c0 = new CachedDataTableColumn(0, DataValueType.LONG);
        c0.addElement(MissingValue.MIS_ERROR);
        c0.complete(1);
        String text = CdtWriter.toString(new ColumnCachedDataTable(meta, c0));
        assertFalse(text.contains("mis_error_count"), text);
        assertFalse(text.contains("load_warnings"), text);
        IDataTableColumnMeta col = CdtTableBuilder
                .build(CdtParser.parseFirst(text, "t"), URI.create("test:u")).getMetaData()
                .getColumn(0);
        assertNull(col.getMetaData("mis_error_count"));
        assertNull(col.getMetaData("load_warnings"));
        assertEquals("CRF", col.getMetaData("Origin"), "an undotted user key survives");
    }


    /**
     * PLAN-feature-iso-date-to-r-temporal PD-C3 / RV-Q38-Q41 M6: the partial date-time column kind
     * describes the data, so a {@code .cdt} carries it and reads it back &mdash; with no change in
     * the writer or the reader; its cells round-trip as the same text and missing kinds.
     */
    @Test
    void aPartialDateTimeColumnRoundTripsWithItsKind()
    {
        DataTableColumnMeta.DataTableColumnMetaBuilder b = DataTableColumnMeta.builder().index(0)
                .name("LBDTC").type(DataValueType.STRING);
        b.addMetaData("isoDateTime", "partial");
        DataTableMeta meta = DataTableMeta.builder().name("LB").setColumns(b.build()).rowCount(3)
                .totalRowCount(3).build();
        CachedDataTableColumn c0 = new CachedDataTableColumn(0, DataValueType.STRING);
        c0.addElement("2003---15");
        c0.addElement(MissingValue.MIS);
        c0.addElement("-----T07:15");
        c0.complete(3);
        String text = CdtWriter.toString(new ColumnCachedDataTable(meta, c0));
        assertTrue(text.contains("isoDateTime=partial"), text);
        IDataTable back = CdtTableBuilder.build(CdtParser.parseFirst(text, "t"),
                URI.create("test:lb"));
        IDataTableColumnMeta col = back.getMetaData().getColumn(0);
        assertEquals("partial", col.getMetaData("isoDateTime"));
        assertTrue(col.isIsoPartialDateTime());
        assertEquals("2003---15", back.getValue(0, 0));
        assertEquals(MissingValue.MIS, back.getValue(1, 0));
        assertEquals("-----T07:15", back.getValue(2, 0));
    }
}
