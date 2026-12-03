package net.cumba.datatable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.cumba.datatable.values.DataValueType;
import org.junit.jupiter.api.Test;

/**
 * PLAN-feature-library-open-options R3: the standard catalog's column meta keys, their readers, and
 * the one predicate every writer skips them by.
 */
class IDataTableColumnMetaCatalogTest
{

    private static final List<String> CATALOG_KEYS = List.of(
            IDataTableColumnMeta.META_KEY_CATALOG_SOURCE,
            IDataTableColumnMeta.META_KEY_CATALOG_LABEL,
            IDataTableColumnMeta.META_KEY_CATALOG_LABEL_SOURCE,
            IDataTableColumnMeta.META_KEY_CATALOG_CODELISTS,
            IDataTableColumnMeta.META_KEY_CATALOG_CT,
            IDataTableColumnMeta.META_KEY_CATALOG_LABEL_SUPPLIED,
            IDataTableColumnMeta.META_KEY_CATALOG_FORMAT_SUPPLIED);

    @Test
    void everyCatalogKeyIsADotKeyUnderThePrefix()
    {
        assertEquals(".catalog.", IDataTableColumnMeta.META_KEY_CATALOG_PREFIX);
        assertEquals(7, CATALOG_KEYS.stream().distinct().count());
        for (String key : CATALOG_KEYS)
        {
            assertTrue(key.startsWith("."), "the tooltip skips .-keys: " + key);
            assertTrue(key.startsWith(IDataTableColumnMeta.META_KEY_CATALOG_PREFIX), key);
            assertTrue(IDataTableColumnMeta.isLoadTimeAnnotation(key), key);
        }
    }


    @Test
    void theLoadTimeAnnotationsAreTheTwoFormatFlagsAndTheCatalogKeys()
    {
        assertTrue(IDataTableColumnMeta
                .isLoadTimeAnnotation(IDataTableColumnMeta.META_KEY_HAS_UNMAPPED_FORMAT_VALUES));
        assertTrue(IDataTableColumnMeta
                .isLoadTimeAnnotation(IDataTableColumnMeta.META_KEY_DISPLAY_FORMAT_UNAVAILABLE));
        for (String userKey : List.of("origin", "Codelist", "catalog.label", ".catalogue", ""))
        {
            assertFalse(IDataTableColumnMeta.isLoadTimeAnnotation(userKey), userKey);
        }
    }


    /**
     * PLAN-bugfix-uint64-as-long T2 review L2: a reader's MIS_ERROR count and its load warnings
     * describe the load, so a writer skips them (an exported file reloaded would otherwise repeat
     * "2 values are not representable" over cells that are now plain missing values). The literals
     * are the keys the readers write.
     */
    @Test
    void theLoadCountAndTheLoadWarningsAreLoadTimeAnnotations()
    {
        assertEquals("mis_error_count", IDataTableColumnMeta.META_KEY_MIS_ERROR_COUNT);
        assertEquals("load_warnings", IDataTableColumnMeta.META_KEY_LOAD_WARNINGS);
        assertTrue(IDataTableColumnMeta.isLoadTimeAnnotation("mis_error_count"));
        assertTrue(IDataTableColumnMeta.isLoadTimeAnnotation("load_warnings"));
        for (String userKey : List.of("mis_error", "warnings", "load_warning", "Load_Warnings"))
        {
            assertFalse(IDataTableColumnMeta.isLoadTimeAnnotation(userKey), userKey);
        }
    }


    /**
     * PLAN-feature-finding-merge-view FMV-D24: the merge identity a merge records on its columns
     * describes the merge as made in this session; a writer skips it (FMV-C22 drops one).
     */
    @Test
    void theMergeIdentityKeysAreLoadTimeAnnotations()
    {
        for (String key : List.of(net.cumba.datatable.merge.MergeMeta.MERGE_KEYS,
                net.cumba.datatable.merge.MergeMeta.MERGE_JOIN_AS_STRING,
                net.cumba.datatable.merge.MergeMeta.MERGED_SOURCE_URI))
        {
            assertTrue(IDataTableColumnMeta.isLoadTimeAnnotation(key), key);
        }
        for (String kept : List.of(net.cumba.datatable.merge.MergeMeta.MERGED_FROM,
                net.cumba.datatable.merge.MergeMeta.MERGED_SOURCE_COLUMN,
                net.cumba.datatable.merge.MergeMeta.MERGE_KIND, "merge_keys"))
        {
            assertFalse(IDataTableColumnMeta.isLoadTimeAnnotation(kept), kept);
        }
    }


    @Test
    void theReadersAnswerTheSuppliedFlags()
    {
        DataTableColumnMeta none = DataTableColumnMeta.builder().index(0).name("SEX")
                .type(DataValueType.STRING).build();
        assertFalse(none.isCatalogLabelSupplied());
        assertFalse(none.isCatalogFormatSupplied());

        DataTableColumnMeta both = DataTableColumnMeta.builder().index(0).name("SEX")
                .type(DataValueType.STRING)
                .addMetaData(IDataTableColumnMeta.META_KEY_CATALOG_LABEL_SUPPLIED, "true")
                .addMetaData(IDataTableColumnMeta.META_KEY_CATALOG_FORMAT_SUPPLIED, true).build();
        assertTrue(both.isCatalogLabelSupplied());
        assertTrue(both.isCatalogFormatSupplied());

        DataTableColumnMeta info = DataTableColumnMeta.builder().index(0).name("SEX")
                .type(DataValueType.STRING)
                .addMetaData(IDataTableColumnMeta.META_KEY_CATALOG_LABEL, "Sex")
                .addMetaData(IDataTableColumnMeta.META_KEY_CATALOG_LABEL_SUPPLIED, "false").build();
        assertFalse(info.isCatalogLabelSupplied(), "info keys alone are no supplied flag");
    }
}
