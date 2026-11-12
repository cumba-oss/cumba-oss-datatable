package net.cumba.datatable.provider.cdt;

// OSS-IDENTITY datatable-cdt-attached-metadata: byte-identical in cumba-datatable and
// cumba-oss-datatable. Edit in cumba-datatable, then copy; check_oss_identity.py fails on any
// divergence.

import static net.cumba.datatable.impl.provider.DataTableMetaSupport.ENCODING_SOURCE_DECLARED;
import static net.cumba.datatable.impl.provider.DataTableMetaSupport.ENCODING_SOURCE_FORMAT;
import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_ENCODING;
import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_ENCODING_SOURCE;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableColumnMeta.DataTableColumnMetaBuilder;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.DataTableMeta.DataTableMetaBuilder;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.help.CDT;
import net.cumba.datatable.help.URIHelper;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.impl.provider.DataTableMetaSupport;
import net.cumba.datatable.metadata.IMetadataLibrary;
import net.cumba.datatable.values.DataValueType;
import org.jspecify.annotations.Nullable;

/**
 * Builds an {@link IDataTable} from a parsed {@link CdtDataset}. Shared by the provider, the
 * library provider, and any test-fixture loader that wants to produce a real table.
 *
 * <p>
 * <b>Attached metadata</b> (PLAN-bugfix-cdt-define-attached-metadata): given a metadata library (a
 * define opened as a library, a {@code .dblib}), the header is built through the
 * {@link DataTableMetaSupport} every other file provider uses, so a CDT member is filled as an XPT
 * or SAS7BDAT member is: the library's label and display format fill a <em>blank</em> one, flagged
 * as filled where the shared support flags a fill; its length stands in for a length the CDT does
 * not state; its keys are added. What the CDT states wins (data set &gt; define, R12): a non-blank
 * label or format, a stated length, and a {@code key=value} / {@code codelist} / data set attribute
 * — the library's entry under the same key is dropped, so the writer never writes the define's
 * value back into the file.
 * </p>
 * <p>
 * "Blank" is blank after the CDT format's own defaults: an omitted {@code label=} <em>is</em> the
 * name and is never filled, and so is an omitted {@code format=} on a {@code Date} / {@code Time} /
 * {@code DateTime} column, whose type's default ({@code DATE9.} / {@code TIME5.} /
 * {@code DATETIME20.}) is the CDT's own; {@code label=""}, an omitted {@code format=} on a
 * {@code Char} / {@code Num} column and an empty data set label are blank and filled, and stay as
 * the file states them when nothing fills them. The library's data set is found by the file's URI
 * (without the fragment) before the data set name, as for XPT: a library data set whose URI is the
 * file matches every data set of a multi-data-set file.
 * </p>
 * <p>
 * Without a library, or when two column names collide ignoring case (which the shared support
 * refuses and a CDT accepts), the header is built directly and nothing is filled.
 * </p>
 */
public final class CdtTableBuilder
{

    /**
     * Custom column metadata key used to carry the CDT {@code codelist=...} attribute through the
     * column's metadata table.
     */
    public static final String COLUMN_META_CODELIST = "codelist";

    private CdtTableBuilder()
    {
    }


    /**
     * Build an {@link IDataTable} from the given dataset. The table's URI is set to the given URI
     * so downstream consumers can report the source.
     */
    public static IDataTable build(CdtDataset aDataset, URI aUri)
    {
        return build(aDataset, aUri, null);
    }


    /**
     * Build an {@link IDataTable} from the given dataset with the header filled from attached
     * metadata (see the class description). The table's URI is set to the given URI so downstream
     * consumers can report the source.
     *
     * @param aDataset
     *            the parsed data set.
     * @param aUri
     *            the table's URI (the file with the data set name as its fragment).
     * @param aMetadata
     *            the attached metadata library, or {@code null} for none (nothing is filled).
     * @return the table.
     */
    public static IDataTable build(CdtDataset aDataset, URI aUri,
            @Nullable IMetadataLibrary aMetadata)
    {
        DataTableMeta meta = buildMeta(aDataset, aUri, aDataset.getDataRows().size(), aMetadata);
        CachedDataTableColumn[] columns = createColumns(meta);
        populate(columns, aDataset);
        completeColumns(columns);
        DataTableColumnMeta @Nullable [] reconciled = reconcileLengths(meta, columns);
        DataTableMeta finalMeta = reconciled != null
                ? DataTableMeta.builderFrom(meta).columns(reconciled).build()
                : meta;
        return new ColumnCachedDataTable(finalMeta, columns);
    }


    /**
     * Build a {@link DataTableMeta} from the given dataset without reading any rows. The row count
     * is reported as the declared number of rows so metadata consumers can size tables up front.
     */
    public static DataTableMeta buildMeta(CdtDataset aDataset, URI aUri)
    {
        return buildMeta(aDataset, aUri, null);
    }


    /**
     * Build a {@link DataTableMeta} from the given dataset without reading any rows, filled from
     * attached metadata (see the class description). The row count is reported as the declared
     * number of rows. Unlike {@link #build(CdtDataset, URI, IMetadataLibrary)} no length is raised
     * to the observed width, so an omitted length reports the library's.
     *
     * @param aDataset
     *            the parsed data set.
     * @param aUri
     *            the table's URI (the file with the data set name as its fragment).
     * @param aMetadata
     *            the attached metadata library, or {@code null} for none (nothing is filled).
     * @return the header.
     */
    public static DataTableMeta buildMeta(CdtDataset aDataset, URI aUri,
            @Nullable IMetadataLibrary aMetadata)
    {
        return buildMeta(aDataset, aUri, aDataset.getDataRows().size(), aMetadata);
    }


    private static DataTableMeta buildMeta(CdtDataset aDataset, URI aUri, long aRowCount,
            @Nullable IMetadataLibrary aMetadata)
    {
        DataTableMeta stated = buildStatedMeta(aDataset, aUri, aRowCount);
        if (aMetadata == null || hasCollidingNames(aDataset))
        {
            return stated;
        }
        return filledFrom(aMetadata, aDataset, aUri, stated);
    }


    /**
     * Whether two column names are equal ignoring case — the key
     * {@link DataTableMetaSupport#addColumn(String, DataValueType)} refuses to repeat, which a CDT
     * data set may (review M1: such a data set keeps the direct path and is not filled).
     */
    private static boolean hasCollidingNames(CdtDataset aDataset)
    {
        Set<String> seen = new HashSet<>();
        for (CdtColumn c : aDataset.getColumns())
        {
            if (!seen.add(c.getName().toLowerCase(Locale.ROOT)))
            {
                return true;
            }
        }
        return false;
    }


    /**
     * The header {@code aStated} (what the CDT states, built directly) filled from the library
     * through {@link DataTableMetaSupport}, as the XPT / SAS providers fill theirs: every value the
     * CDT states is set after {@code addColumn} and wins — a label or format only when non-blank, a
     * length only when stated — and a key the CDT states replaces the library's under the same key.
     * A blank the library does not fill is given back as the CDT stated it, so a library that
     * describes nothing leaves the header exactly as without one.
     */
    private static DataTableMeta filledFrom(IMetadataLibrary aMetadata, CdtDataset aDataset,
            URI aTableUri, DataTableMeta aStated)
    {
        DataTableMetaSupport support = new DataTableMetaSupport(aMetadata);
        // the file's URI, without the fragment, so a library data set (a def:leaf) can match by
        // URI before name, as for XPT
        support.setTable(URIHelper.replaceFragment(aTableUri, null), aStated.getName());
        List<CdtColumn> cols = aDataset.getColumns();
        for (int i = 0; i < cols.size(); i++)
        {
            DataTableColumnMeta own = aStated.getColumn(i);
            DataTableColumnMetaBuilder cb = support.addColumn(own.getName(), own.getType())
                    .nativeType(own.getNativeType());
            String label = own.getLabel();
            if (!CDT.isBlankOrNull(label))
            {
                cb.label(label);
            }
            String format = own.getDisplayFormat();
            if (!CDT.isBlankOrNull(format))
            {
                cb.displayFormat(format);
            }
            Integer len = cols.get(i).getLength();
            if (len != null)
            {
                cb.length(len);
            }
            cb.metaTable(statedKeysWin(cb.build().getMetaTable(), own.getMetaTable()));
        }

        DataTableMetaBuilder tb = support.getTableMeta()//
                .tableURI(aTableUri)//
                .rowCount(aStated.getRowCount())//
                .totalRowCount(aStated.getTotalRowCount());
        String label = aStated.getLabel();
        if (!CDT.isBlankOrNull(label))
        {
            tb.label(label);
        }
        DataTableMeta filled = tb.build();

        DataTableColumnMeta[] columns = filled.getColumns().clone();
        for (int i = 0; i < columns.length; i++)
        {
            DataTableColumnMeta own = aStated.getColumn(i);
            DataTableColumnMeta c = columns[i];
            if (CDT.isBlankOrNull(c.getLabel()))
            {
                c = c.withLabel(own.getLabel());
            }
            if (CDT.isBlankOrNull(c.getDisplayFormat()))
            {
                c = c.withDisplayFormat(own.getDisplayFormat());
            }
            columns[i] = c;
        }
        DataTableMetaBuilder out = DataTableMeta.builderFrom(filled)//
                .columns(columns)//
                .metaTable(statedKeysWin(filled.getMetaTable(), aStated.getMetaTable()));
        if (CDT.isBlankOrNull(filled.getLabel()))
        {
            out.label(label);
        }
        return out.build();
    }


    /**
     * A meta table of the library's entries {@code aLibrary} (in their order) without those under a
     * key {@code aStated} has, followed by {@code aStated}: a key the CDT states wins, once, and
     * the library's other keys stay (F7: lookups are first-wins and the writer writes what they
     * find).
     */
    private static Object @Nullable [] statedKeysWin(Object @Nullable [] aLibrary,
            Object @Nullable [] aStated)
    {
        if (aLibrary == null || aLibrary.length == 0)
        {
            return aStated;
        }
        if (aStated == null || aStated.length == 0)
        {
            return aLibrary;
        }
        // a meta table holds [key, value] pairs; a trailing odd element is no entry
        Set<Object> statedKeys = new HashSet<>();
        int statedPairs = aStated.length / 2;
        for (int p = 0; p < statedPairs; p++)
        {
            statedKeys.add(aStated[2 * p]);
        }
        List<Object> out = new ArrayList<>();
        int libraryPairs = aLibrary.length / 2;
        for (int p = 0; p < libraryPairs; p++)
        {
            Object key = aLibrary[2 * p];
            if (!statedKeys.contains(key))
            {
                out.add(key);
                out.add(aLibrary[2 * p + 1]);
            }
        }
        out.addAll(Arrays.asList(aStated));
        return out.toArray();
    }


    /** The header as the CDT states it, with the CDT format's own defaults, filled from nothing. */
    private static DataTableMeta buildStatedMeta(CdtDataset aDataset, URI aUri, long aRowCount)
    {
        DataTableMetaBuilder b = DataTableMeta.builder()//
                .name(aDataset.getName())//
                .label(aDataset.getLabel() != null ? aDataset.getLabel() : aDataset.getName())//
                .rowCount(aRowCount)//
                .totalRowCount(aRowCount)//
                .tableURI(aUri);

        List<CdtColumn> cols = aDataset.getColumns();
        DataTableColumnMeta[] metaCols = new DataTableColumnMeta[cols.size()];
        for (int i = 0; i < cols.size(); i++)
        {
            CdtColumn c = cols.get(i);
            DataTableColumnMetaBuilder cb = DataTableColumnMeta.builder()//
                    .index(i)//
                    .name(c.getName())//
                    .type(CdtValues.toDataValueType(c.getType()))//
                    .nativeType(c.getType().token())//
                    .label(c.getLabel() != null ? c.getLabel() : c.getName())//
                    .displayFormat(c.getFormat());
            // Read once into a local: DataTableColumnMeta.length is a primitive int, so
            // calling getLength() a second time unboxes a value the null check never saw.
            Integer len = c.getLength();
            if (len != null)
            {
                cb.length(len);
            }
            if (c.getCodelist() != null)
            {
                cb.addMetaData(COLUMN_META_CODELIST, c.getCodelist());
            }
            applyGenericAttrs(cb, c);
            metaCols[i] = cb.build();
        }
        b.columns(metaCols);

        // The decode charset (PLAN-provider-encoding-metadata, E7). A .cdt file is UTF-8 by the
        // format, but a declared Encoding attribute wins: that is how a scenario simulates another
        // format's decode. The two keys are one unit, so a declared source without an encoding is
        // dropped. Added before the attribute copy, which then skips both keys (first-wins lookup
        // would otherwise show a duplicate row).
        Map<String, String> attrs = aDataset.getAttrs();
        String declaredEncoding = attrs.get(META_KEY_ENCODING);
        if (declaredEncoding != null)
        {
            String declaredSource = attrs.get(META_KEY_ENCODING_SOURCE);
            b.addMetaData(META_KEY_ENCODING, declaredEncoding);
            b.addMetaData(META_KEY_ENCODING_SOURCE,
                    declaredSource != null ? declaredSource : ENCODING_SOURCE_DECLARED);
        }
        else
        {
            b.addMetaData(META_KEY_ENCODING, StandardCharsets.UTF_8.name());
            b.addMetaData(META_KEY_ENCODING_SOURCE, ENCODING_SOURCE_FORMAT);
        }

        // Propagate extra dataset-level attributes (class, etc.) to table-level metadata.
        for (Map.Entry<String, String> e : attrs.entrySet())
        {
            if (META_KEY_ENCODING.equals(e.getKey()) || META_KEY_ENCODING_SOURCE.equals(e.getKey()))
            {
                continue;
            }
            b.addMetaData(e.getKey(), e.getValue());
        }

        return b.build();
    }


    /**
     * Route generic {@code col}-line {@code key=value} attributes onto the column metadata. Keys
     * matching a {@link DataTableColumnMeta} typed field are passed to the matching setter;
     * everything else goes into the column's custom metadata table.
     *
     * <p>
     * F-prov-cdt-06: public (not the package-private a same-repo caller would suffice for) because
     * {@link net.cumba.datatable.provider.cdt.library.CdtLibraryProvider#provideLibraryMemberColumns}
     * builds its own, otherwise near-identical, column metadata and used to skip this step entirely
     * - a column's generic attributes were visible when a dataset was opened directly but silently
     * missing from the same file's library-member column listing.
     * </p>
     */
    public static void applyGenericAttrs(DataTableColumnMetaBuilder aBuilder, CdtColumn aCol)
    {
        for (Map.Entry<String, String> e : aCol.getAttrs().entrySet())
        {
            String key = e.getKey();
            String value = e.getValue();
            switch (key)
            {
            case "nativeType" -> aBuilder.nativeType(value);
            case "displayFormat" -> aBuilder.displayFormat(value);
            case "index", "name" ->
            {
                // derived / already set — silently ignore
            }
            default -> aBuilder.addMetaData(key, value);
            }
        }
    }


    private static CachedDataTableColumn[] createColumns(DataTableMeta aMeta)
    {
        CachedDataTableColumn[] cols = new CachedDataTableColumn[aMeta.getColumnCount()];
        for (int i = 0; i < cols.length; i++)
        {
            cols[i] = new CachedDataTableColumn(i, aMeta.getColumn(i).getType());
        }
        return cols;
    }


    private static void populate(CachedDataTableColumn[] aColumns, CdtDataset aDataset)
    {
        List<CdtColumn> cdtCols = aDataset.getColumns();
        List<List<String>> rows = aDataset.getDataRows();
        for (int r = 0; r < rows.size(); r++)
        {
            List<String> row = rows.get(r);
            if (row.size() != aColumns.length)
            {
                throw new CdtParseException(String.format("row %d has %d columns, expected %d", r,
                        row.size(), aColumns.length));
            }
            for (int c = 0; c < aColumns.length; c++)
            {
                // Never null: parseValue yields "" for a missing CHAR cell and MissingValue.MIS
                // for a missing numeric one, so no null ever reaches the data buffer.
                Object val = CdtValues.parseValue(row.get(c), cdtCols.get(c).getType());
                if (val instanceof String s)
                {
                    val = CDT.intern(s);
                }
                aColumns[c].addElement(val);
            }
        }
    }


    private static void completeColumns(CachedDataTableColumn[] aColumns)
    {
        CompletableFuture<?>[] fs = new CompletableFuture<?>[aColumns.length];
        for (int i = 0; i < aColumns.length; i++)
        {
            CachedDataTableColumn col = aColumns[i];
            fs[i] = CompletableFuture.runAsync(col::complete);
        }
        CompletableFuture.allOf(fs).join();
    }


    private static DataTableColumnMeta @Nullable [] reconcileLengths(DataTableMeta aMeta,
            CachedDataTableColumn[] aColumns)
    {
        int colCount = aMeta.getColumnCount();
        DataTableColumnMeta @Nullable [] out = null;
        for (int i = 0; i < colCount; i++)
        {
            DataTableColumnMeta cm = aMeta.getColumn(i);
            if (cm.getType() != DataValueType.STRING)
            {
                continue;
            }
            int declared = cm.getLength();
            int observed = aColumns[i].getMaxValueLength();
            if (observed <= declared)
            {
                continue;
            }
            if (out == null)
            {
                out = new DataTableColumnMeta[colCount];
                for (int j = 0; j < colCount; j++)
                {
                    out[j] = aMeta.getColumn(j);
                }
            }
            out[i] = cm.toBuilder().length(observed).build();
        }
        return out;
    }
}
