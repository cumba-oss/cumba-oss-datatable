package net.cumba.datatable.provider.dsj;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserColumnMetaBean;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserLibraryBean;
import net.cumba.datatable.impl.library.dblib.beans.DataBrowserMemberMetaBean;
import net.cumba.datatable.impl.metadata.dblib.DataBrowserMetadataLibrary;
import net.cumba.datatable.io.FileInfo;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * PLAN-bugfix-label-trimming-backlog LBT-1 (owner ruling LBT-D1, 2026-12-08): a Dataset-JSON label
 * is right-trimmed on load like every Dataset-JSON value ({@code CDT.trimRight}); leading blanks
 * are content and stay; a label with nothing left sets no label, so a library pre-fill still
 * applies. Every arm runs over JSON and NDJSON, through {@code provideMetaData} and {@code provide}
 * (two metadata paths that shared a copied prefix before this plan).
 */
class DsjLabelLoadTest
{

    /** A transport and a metadata path. */
    enum Route
    {

        JSON_META, JSON_PROVIDE, NDJSON_META, NDJSON_PROVIDE;

        boolean ndjson()
        {
            return this == NDJSON_META || this == NDJSON_PROVIDE;
        }


        boolean meta()
        {
            return this == JSON_META || this == NDJSON_META;
        }
    }

    @TempDir
    Path tmp;

    @ParameterizedTest
    @EnumSource(Route.class)
    void trailingBlanksAreRemoved(Route aRoute) throws IOException
    {
        DataTableMeta meta = load(aRoute, "Adverse Events  ", "Age ", null);
        assertEquals("Adverse Events", meta.getLabel(), "dataset label");
        assertEquals("Age", meta.getColumn("AGE").getLabel(), "column label");
    }


    @ParameterizedTest
    @EnumSource(Route.class)
    void leadingBlanksAreKept(Route aRoute) throws IOException
    {
        DataTableMeta meta = load(aRoute, "  Adverse Events ", "  Age", null);
        assertEquals("  Adverse Events", meta.getLabel(), "dataset label");
        assertEquals("  Age", meta.getColumn("AGE").getLabel(), "column label");
    }


    /** Blanks, NUL padding and a trailing no-break space leave nothing: no label is set. */
    @ParameterizedTest
    @EnumSource(Route.class)
    void aLabelOfPaddingOnlySetsNoLabel(Route aRoute) throws IOException
    {
        for (String padding : new String[]
        {
                "   ", "\\u0000\\u0000", " \\u00A0"
        })
        {
            DataTableMeta meta = load(aRoute, padding, padding, null);
            assertNull(meta.getLabel(), "dataset label of " + padding);
            assertNull(meta.getColumn("AGE").getLabel(), "column label of " + padding);
        }
    }


    /** A label of blanks sets nothing, so the library's label fills it (unchanged behaviour). */
    @ParameterizedTest
    @EnumSource(Route.class)
    void aBlankLabelLeavesTheLibraryPrefill(Route aRoute) throws IOException
    {
        DataTableMeta meta = load(aRoute, "   ", "  ",
                "lbl." + (aRoute.ndjson() ? "ndjson" : "json"));
        assertEquals("Library dataset label", meta.getLabel(), "dataset label");
        assertEquals("Library Age", meta.getColumn("AGE").getLabel(), "column label");
    }


    /**
     * @param aDatasetLabel
     *            the dataset label, as JSON string content (escapes allowed)
     * @param aColumnLabel
     *            the AGE column label, as JSON string content (escapes allowed)
     * @param aLibraryUri
     *            the file name a library pre-fill is keyed on, or {@code null} for no library
     */
    private DataTableMeta load(Route aRoute, String aDatasetLabel, String aColumnLabel,
            @Nullable String aLibraryUri)
        throws IOException
    {
        String metadata = "\"datasetJSONCreationDateTime\":\"2026-12-09T10:00:00\","
                + "\"datasetJSONVersion\":\"1.1.0\",\"itemGroupOID\":\"IG.LBL\",\"name\":\"LBL\","
                + "\"label\":\"" + aDatasetLabel + "\",\"records\":2,\"columns\":["
                + "{\"itemOID\":\"IT.USUBJID\",\"name\":\"USUBJID\",\"label\":\"Subject\","
                + "\"dataType\":\"string\"},"
                + "{\"itemOID\":\"IT.AGE\",\"name\":\"AGE\",\"label\":\"" + aColumnLabel
                + "\",\"dataType\":\"integer\"}]";
        String row1 = "[\"S1-001\",40]";
        String row2 = "[\"S1-002\",50]";
        String name = "lbl." + (aRoute.ndjson() ? "ndjson" : "json");
        Path file = tmp.resolve(name);
        String text = aRoute.ndjson() ? "{" + metadata + "}\n" + row1 + "\n" + row2 + "\n"
                : "{" + metadata + ",\"rows\":[" + row1 + "," + row2 + "]}";
        Files.writeString(file, text, StandardCharsets.UTF_8);

        DsjTableProvider provider = new DsjTableProvider();
        if (aLibraryUri != null)
        {
            DataBrowserLibraryBean bean = DataBrowserLibraryBean.builder().name("L")
                    .memberMeta(new DataBrowserMemberMetaBean[]
                    {
                            DataBrowserMemberMetaBean.builder().uri(aLibraryUri)
                                    .label("Library dataset label").attributes(Map.of()).build()
                    }).columnMeta(new DataBrowserColumnMetaBean[]
                    {
                            DataBrowserColumnMetaBean.builder().uri(aLibraryUri).name("AGE")
                                    .label("Library Age").type("DOUBLE").build()
                    }).build();
            provider.setMetadata(
                    DataBrowserMetadataLibrary.from(bean, tmp.resolve("lib.dblib").toUri()));
        }
        FileInfo fi = aRoute.ndjson() ? DsjProviderSupplier.FI_DSJ_NDJSON
                : DsjProviderSupplier.FI_DSJ_JSON;
        if (aRoute.meta())
        {
            return provider.provideMetaData(file.toUri(), fi);
        }
        IDataTable table = provider.provide(file.toUri(), fi);
        assertEquals(2L, table.getRowCount());
        return table.getMetaData();
    }
}
