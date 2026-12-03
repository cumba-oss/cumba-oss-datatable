package net.cumba.datatable;

// OSS-IDENTITY datatable-column-meta: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.Collection;

import lombok.NonNull;
import net.cumba.datatable.values.DataValueType;
import org.jspecify.annotations.Nullable;

/**
 * Metadata about a column in a {@link IDataTable}.
 */
public interface IDataTableColumnMeta
{

    /**
     * Metadata key carrying a {@link Boolean} flag set to {@link Boolean#TRUE} when the column
     * contains at least one value that is not present in the key set of its attached categorical
     * display format. Populated by the data-table manager on table load.
     */
    String META_KEY_HAS_UNMAPPED_FORMAT_VALUES = "hasUnmappedFormatValues";

    /**
     * Metadata key carrying a {@link String} reason code when the column names a display format
     * that is not available: neither a built-in format of the data browser nor a format of any
     * loaded format catalog, so its cells are shown unformatted. The value is
     * {@link #DISPLAY_FORMAT_NO_CATALOG} or {@link #DISPLAY_FORMAT_NOT_IN_CATALOG}. Populated by
     * the data-table manager on table load, like {@link #META_KEY_HAS_UNMAPPED_FORMAT_VALUES}, and
     * absent on a column whose display format is available or blank.
     */
    String META_KEY_DISPLAY_FORMAT_UNAVAILABLE = "displayFormatUnavailable";

    /**
     * Reason code of {@link #META_KEY_DISPLAY_FORMAT_UNAVAILABLE}: the table has no format
     * definitions loaded besides the built-in formats (no format catalog, or one without named
     * formats).
     */
    String DISPLAY_FORMAT_NO_CATALOG = "NO_CATALOG";

    /**
     * Reason code of {@link #META_KEY_DISPLAY_FORMAT_UNAVAILABLE}: format definitions are loaded
     * for the table, but none of them defines the column's display format.
     */
    String DISPLAY_FORMAT_NOT_IN_CATALOG = "NOT_IN_CATALOG";

    /**
     * Prefix of every metadata key a library's <b>standard catalog</b> writes on a column at
     * display time (PLAN-feature-library-open-options R3). It starts with {@code .}, so a tooltip
     * that skips {@code .}-keys does not list the raw keys, and {@link #isLoadTimeAnnotation} lets
     * every writer leave them out of a written file (the catalog describes the library as opened,
     * which the file does not carry).
     */
    String META_KEY_CATALOG_PREFIX = ".catalog.";

    /** Catalog key: the standard the catalog answered from, e.g. {@code "SDTMIG 3.4"}. */
    String META_KEY_CATALOG_SOURCE = META_KEY_CATALOG_PREFIX + "source";

    /** Catalog key: the standard's variable label. */
    String META_KEY_CATALOG_LABEL = META_KEY_CATALOG_PREFIX + "label";

    /**
     * Catalog key: where the catalog's label ({@link #META_KEY_CATALOG_LABEL}) came from when that
     * is not the standard {@link #META_KEY_CATALOG_SOURCE} names: an ADaM occurrence column
     * expanded from a {@code --} template takes the SDTM's label instead of the template's generic
     * one, e.g. {@code "SDTMIG 3.4 AE"}, {@code "derived from AESEV, SDTMIG 3.4 AE"} or
     * {@code "SDTM v2.0 Events"} (PLAN-feature-occds-sdtm-labels OSL-D7). Absent when the label is
     * the source standard's own.
     */
    String META_KEY_CATALOG_LABEL_SOURCE = META_KEY_CATALOG_PREFIX + "labelSource";

    /**
     * Catalog key: the variable's code list(s), {@code "; "}-joined, each as
     * {@code "NAME (C-code)"}, e.g. {@code "SEX (C66731)"}.
     */
    String META_KEY_CATALOG_CODELISTS = META_KEY_CATALOG_PREFIX + "codelists";

    /** Catalog key: the CT package(s) the code lists were decoded with, {@code ", "}-joined. */
    String META_KEY_CATALOG_CT = META_KEY_CATALOG_PREFIX + "ct";

    /**
     * Catalog flag {@code "true"}: the shown label was supplied by the catalog, not by the data set
     * or the define.
     */
    String META_KEY_CATALOG_LABEL_SUPPLIED = META_KEY_CATALOG_PREFIX + "labelSupplied";

    /**
     * Catalog flag {@code "true"}: the shown display format was supplied by the catalog, not by the
     * data set or the define.
     */
    String META_KEY_CATALOG_FORMAT_SUPPLIED = META_KEY_CATALOG_PREFIX + "formatSupplied";

    /**
     * Metadata key carrying the column's {@code MIS_ERROR} count as a {@link Long}: how many cells
     * the reader could not represent and stored as {@code MIS_ERROR} (written by the RDS and
     * Parquet readers and the R / Python environments' copy). It describes the load, not the data:
     * a written file holds the cells themselves, so {@link #isLoadTimeAnnotation} lets every writer
     * leave it out (PLAN-bugfix-uint64-as-long T2 review L2).
     */
    String META_KEY_MIS_ERROR_COUNT = "mis_error_count";

    /**
     * Metadata key carrying the column's load warnings, a list of texts (the same readers as
     * {@link #META_KEY_MIS_ERROR_COUNT}). A load-time annotation: a reader of a written file would
     * otherwise repeat a warning about cells it never saw.
     */
    String META_KEY_LOAD_WARNINGS = "load_warnings";

    /**
     * Metadata key marking a STRING column as an <b>ISO 8601 partial date-time</b> column
     * (PLAN-feature-iso-date-to-r-temporal PD-C1, owner ruling PD-Q1 (b): a column kind on STRING
     * storage, as a DATE column is a kind on DOUBLE storage). With the value
     * {@link #ISO_DATETIME_PARTIAL} every present cell is a canonical ISO 8601 text (SDTMIG v3.4
     * &sect;4.4.1&ndash;&sect;4.4.2, no zone suffix) whose components year, month, day, hour,
     * minute and second may each be missing &mdash; R's {@code POSIXlt} model; the parser and
     * renderer is {@code net.cumba.datatable.values.IsoPartialDateTime}. Set only by a reader whose
     * format declares it (the RDS reader and the live R read, for a {@code POSIXlt}), never from a
     * column's content (owner PX-R1). It describes the data, not the load, so it is not a
     * {@link #isLoadTimeAnnotation load-time annotation}: a written {@code .cdt} or Parquet file
     * carries it back.
     */
    String META_KEY_ISO_DATETIME = "isoDateTime";

    /** The value of {@link #META_KEY_ISO_DATETIME} that marks a partial date-time column. */
    String ISO_DATETIME_PARTIAL = "partial";

    /**
     * Whether a metadata key annotates the column as <b>loaded or displayed</b> rather than
     * describing the data: the two load-time format flags
     * ({@link #META_KEY_HAS_UNMAPPED_FORMAT_VALUES}, {@link #META_KEY_DISPLAY_FORMAT_UNAVAILABLE}),
     * every {@link #META_KEY_CATALOG_PREFIX catalog} key, and every key the display fill writes
     * from the library's define, prefix {@code .define.} (PLAN-feature-metadata-view: what the
     * define says about the library as opened, not the data), the load's own count and warnings
     * ({@link #META_KEY_MIS_ERROR_COUNT}, {@link #META_KEY_LOAD_WARNINGS}), and the merge identity
     * a merge made in this session records on its columns
     * ({@link net.cumba.datatable.merge.MergeMeta#MERGE_KEYS},
     * {@link net.cumba.datatable.merge.MergeMeta#MERGE_JOIN_AS_STRING},
     * {@link net.cumba.datatable.merge.MergeMeta#MERGED_SOURCE_URI} —
     * {@code PLAN-feature-finding-merge-view} FMV-D24: read back from a file they would claim a
     * merge that no longer exists). A writer skips these keys, so a file never carries them back as
     * live values.
     *
     * @param aKey
     *            the metadata key.
     * @return {@code true} for a load-time or display-time annotation.
     */
    static boolean isLoadTimeAnnotation(String aKey)
    {
        return META_KEY_HAS_UNMAPPED_FORMAT_VALUES.equals(aKey)
                || META_KEY_DISPLAY_FORMAT_UNAVAILABLE.equals(aKey)
                || META_KEY_MIS_ERROR_COUNT.equals(aKey) || META_KEY_LOAD_WARNINGS.equals(aKey)
                || aKey.startsWith(META_KEY_CATALOG_PREFIX) || aKey.startsWith(".define.")
                || net.cumba.datatable.merge.MergeMeta.MERGE_KEYS.equals(aKey)
                || net.cumba.datatable.merge.MergeMeta.MERGE_JOIN_AS_STRING.equals(aKey)
                || net.cumba.datatable.merge.MergeMeta.MERGED_SOURCE_URI.equals(aKey);
    }


    /**
     * Returns the index of the column in the data table.
     *
     * @return the index of the column in the data table.<br/>
     *         <b>This must be <code>&gt;=0</code>!</b>
     */
    int getIndex();


    /**
     * Returns the name of the column.
     *
     * @return the name of the column.<br/>
     *         <b>This must not be <code>null</code>!</b>
     */
    String getName();


    /**
     * Returns an optional column label.
     *
     * @return an optional column label.
     */
    @Nullable
    String getLabel();


    /**
     * Returns the length of the column. If no length is specified 0 should be returned.
     *
     * @return the length of the column. If no length is specified 0 should be returned.
     */
    int getLength();


    /**
     * Returns a String that represents the native type of the column.
     *
     * @return a String that represents the native type of the column.
     */
    String getNativeType();


    /**
     * Returns the mapped type of the column.
     *
     * @return the mapped type of the column.
     */
    DataValueType getType();


    /**
     * Returns the optional name of an assigned display format.
     *
     * @return the optional name of an assigned display format.
     */
    @Nullable
    String getDisplayFormat();


    /**
     * Retrieve custom metadata by a key.
     *
     * @param aKey
     *            the key to retrieve metadata for.
     * @return the value for the given key or null if no value is available for the given key.
     */
    @Nullable
    Object getMetaData(@NonNull String aKey) throws NullPointerException;


    /**
     * Retrieve custom metadata by a key.
     *
     * @param aKey
     *            the key to retrieve metadata for.
     * @param aDefault
     *            the default value to be returned if the key is not found.
     * @return the value for the given key or aDefault if no value is available for the given key.
     */
    @Nullable
    Object getMetaData(@NonNull String aKey, @Nullable Object aDefault) throws NullPointerException;


    /**
     * Returns a collection of all available custom metadata keys.
     *
     * @return a collection of all available custom metadata keys.
     */
    Collection<String> getMetaDataKeys();


    /**
     * Convenience accessor for the {@link #META_KEY_HAS_UNMAPPED_FORMAT_VALUES} flag.
     *
     * @return true if this column has been flagged as containing at least one value that is not
     *         covered by its attached categorical display format's key set; false otherwise.
     */
    default boolean hasUnmappedFormatValues()
    {
        return Boolean.TRUE.equals(getMetaData(META_KEY_HAS_UNMAPPED_FORMAT_VALUES, false));
    }


    /**
     * Convenience accessor for the {@link #META_KEY_DISPLAY_FORMAT_UNAVAILABLE} flag.
     *
     * @return true if this column has been flagged as naming a display format that is not available
     *         (its cells are shown unformatted); false otherwise.
     */
    default boolean isDisplayFormatUnavailable()
    {
        return getDisplayFormatUnavailableReason() != null;
    }


    /**
     * Returns the reason code of the {@link #META_KEY_DISPLAY_FORMAT_UNAVAILABLE} flag.
     *
     * @return {@link #DISPLAY_FORMAT_NO_CATALOG}, {@link #DISPLAY_FORMAT_NOT_IN_CATALOG}, or
     *         {@code null} if the column is not flagged (a value that is not a {@link String} does
     *         not count as a flag).
     */
    default @Nullable String getDisplayFormatUnavailableReason()
    {
        return getMetaData(META_KEY_DISPLAY_FORMAT_UNAVAILABLE) instanceof String reason ? reason
                : null;
    }


    /**
     * Whether the shown label was supplied by the library's standard catalog
     * ({@link #META_KEY_CATALOG_LABEL_SUPPLIED} is {@code "true"} or {@link Boolean#TRUE}).
     *
     * @return {@code true} for a catalog-supplied label.
     */
    default boolean isCatalogLabelSupplied()
    {
        return isTrueFlag(getMetaData(META_KEY_CATALOG_LABEL_SUPPLIED));
    }


    /**
     * Whether the shown display format was supplied by the library's standard catalog
     * ({@link #META_KEY_CATALOG_FORMAT_SUPPLIED} is {@code "true"} or {@link Boolean#TRUE}).
     *
     * @return {@code true} for a catalog-supplied display format.
     */
    default boolean isCatalogFormatSupplied()
    {
        return isTrueFlag(getMetaData(META_KEY_CATALOG_FORMAT_SUPPLIED));
    }


    /**
     * Whether the column is an ISO 8601 partial date-time column: {@link #META_KEY_ISO_DATETIME} is
     * {@link #ISO_DATETIME_PARTIAL} <b>and</b> the column is {@link DataValueType#STRING} (a
     * hand-written file that marks a column of another type does not make it one).
     *
     * @return {@code true} for a partial date-time column.
     */
    default boolean isIsoPartialDateTime()
    {
        return getType() == DataValueType.STRING
                && ISO_DATETIME_PARTIAL.equals(getMetaData(META_KEY_ISO_DATETIME));
    }


    private static boolean isTrueFlag(@Nullable Object aValue)
    {
        return Boolean.TRUE.equals(aValue) || "true".equals(aValue);
    }
}
