package net.cumba.datatable.impl.library.dblib.beans;

// OSS-IDENTITY datatable-dblib: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.Map;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;
import org.jspecify.annotations.Nullable;

/**
 * One group of a version 2 Data Browser Library (PLAN-library-groups-dblib-jdbc-databricks LGX-C1):
 * a named level of the library's member tree with its own sources, its own sub-groups (any depth),
 * the settings the file states for it and its own format catalog. A group has no label.
 */
@Value
@Builder
@EqualsAndHashCode
@Jacksonized
public class DataBrowserGroupBean
{

    /**
     * The group's name, as the library's group path spells it. Required; unique among its siblings.
     */
    private final @Nullable String name;

    /**
     * The group's sources, resolved as the library's top-level sources are; their members carry the
     * group's path.
     */
    private final DataBrowserSourceBean @Nullable [] sources;

    /**
     * The group's sub-groups, nested to any depth.
     */
    private final DataBrowserGroupBean @Nullable [] groups;

    /**
     * The settings the file states for exactly this group, by setting name: {@code Define-XML},
     * {@code Standard}, {@code CT Packages}, {@code Use Standard Catalog}. A relative
     * {@code Define-XML} is resolved against the library file. Any other name refuses the file.
     */
    private final @Nullable Map<String, String> settings;

    /**
     * URIs of the group's own format catalogs, as the library's {@code formatCatalogUris}; relative
     * ones are resolved against the library file.
     */
    private final String @Nullable [] formatCatalogUris;

    /**
     * The group's own inline value formats; they rank above its {@link #formatCatalogUris}.
     */
    private final DataBrowserValueFormatBean @Nullable [] formats;

}
