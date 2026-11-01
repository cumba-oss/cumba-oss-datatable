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
            IDataTableColumnMeta.META_KEY_CATALOG_CODELISTS,
            IDataTableColumnMeta.META_KEY_CATALOG_CT,
            IDataTableColumnMeta.META_KEY_CATALOG_LABEL_SUPPLIED,
            IDataTableColumnMeta.META_KEY_CATALOG_FORMAT_SUPPLIED);

    @Test
    void everyCatalogKeyIsADotKeyUnderThePrefix()
    {
        assertEquals(".catalog.", IDataTableColumnMeta.META_KEY_CATALOG_PREFIX);
        assertEquals(6, CATALOG_KEYS.stream().distinct().count());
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
