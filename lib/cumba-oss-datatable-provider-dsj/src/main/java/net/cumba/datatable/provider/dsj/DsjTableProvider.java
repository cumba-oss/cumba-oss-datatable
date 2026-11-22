package net.cumba.datatable.provider.dsj;

import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_CREATED;
import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_ITEM_KEY_SEQUENCE;
import static net.cumba.datatable.impl.provider.DataTableMetaSupport.META_KEY_MODIFIED;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.System.Logger.Level;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import lombok.CustomLog;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import net.cumba.cdisc.dsj.ColumnDataType;
import net.cumba.cdisc.dsj.ColumnTargetDataType;
import net.cumba.cdisc.dsj.DataSetJsonTableParallelParser;
import net.cumba.cdisc.dsj.DataSetJsonTableParser;
import net.cumba.cdisc.dsj.DataTypeMapperFactory;
import net.cumba.cdisc.dsj.DsjTable;
import net.cumba.cdisc.dsj.DsjTableColumn;
import net.cumba.cdisc.dsj.IDataTypeMapper;
import net.cumba.cdisc.dsj.ThousandSeparators;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableColumnMeta.DataTableColumnMetaBuilder;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.DataTableMeta.DataTableMetaBuilder;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.IDataTableColumn;
import net.cumba.datatable.help.CDT;
import net.cumba.datatable.help.URIHelper;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.impl.provider.AbstractDataTableProvider;
import net.cumba.datatable.impl.provider.AbstractTableDataParser;
import net.cumba.datatable.impl.provider.DataTableMetaSupport;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import net.cumba.datatable.values.NumberText;
import org.jspecify.annotations.Nullable;

/**
 * Parses DataSet-JSON files (JSON, NDJSON, DSJC) and converts them into {@link IDataTable}
 * instances using row-based parsing via {@link AbstractTableDataParser}. Each row is received as an
 * {@code Object[]} from the {@link DataSetJsonTableParser}'s row handler callback and fed into the
 * parser framework for parallel column population.
 *
 * <p>
 * Row-based parsing built on the standard {@link AbstractTableDataParser} infrastructure.
 * </p>
 */
@CustomLog
public class DsjTableProvider extends AbstractDataTableProvider
{

    @Getter
    @Setter
    private volatile int rowSliceSize = 10000;

    /**
     * Number of parallel chunks for NDJSON loads. Defaults to whatever
     * {@link DataSetJsonTableParallelParser} chooses; setting this overrides per-provider. The
     * setting only affects local plain-NDJSON loads; compressed and remote inputs always run
     * single-threaded.
     */
    @Getter
    @Setter
    private @Nullable Integer parallelism;

    /**
     * Minimum byte size at which an NDJSON file is split into parallel chunks. Defaults to whatever
     * {@link DataSetJsonTableParallelParser} chooses ({@code 4 MB}). Tests typically override to
     * {@code 0} to force the parallel branch on small fixtures, and downstream callers can raise
     * this to suppress parallelism on memory-constrained hosts.
     */
    @Getter
    @Setter
    private @Nullable Long minBytesForParallel;

    /**
     * Creates the provider, which names and describes itself: {@code getName()} and
     * {@code getDescription()} are non-null by the {@code IGenericProvider} contract (RB1 #3).
     */
    // this-escape: the base's setters are final and only assign their field
    @SuppressWarnings("this-escape")
    public DsjTableProvider()
    {
        setName("DsjTableProvider");
        setDescription("Provides CDISC Dataset-JSON files as data tables.");
    }


    /** {@inheritDoc} */
    @Override
    public List<FileInfo> getSupportedFileInfos()
    {
        return DsjProviderSupplier.FIS;
    }


    /**
     * Parses a DataSet-JSON file from the given URI and returns the resulting data table.
     *
     * @param aURI
     *            the URI of the DataSet-JSON file to parse.
     * @param aFileInfo
     *            the file type information.
     * @return the parsed {@link IDataTable}.
     * @throws IOException
     *             if reading or parsing fails.
     */
    @Override
    public DataTableMeta provideMetaData(URI aURI, @Nullable FileInfo aFileInfo) throws IOException
    {
        DataTableMeta[] metaHolder = new DataTableMeta[1];

        DataSetJsonTableParser dsjtp = new DataSetJsonTableParser();
        dsjtp.setHandlerMetadata(table ->
        {
            metaHolder[0] = buildMeta(table, aURI);
            // abort parsing once the metadata is available — we do not want to stream rows.
            return 1;
        });

        try (InputStream stream = URIHelper.openStream(aURI))
        {
            dsjtp.parseDataSet(stream);
        }
        catch (IOException ex)
        {
            // handlerMetadata returning non-zero triggers a "User aborted!" IOException — treat
            // that as success as long as we captured the metadata.
            if (metaHolder[0] == null)
            {
                throw ex;
            }
        }

        if (metaHolder[0] == null)
        {
            throw new IOException("No metadata found in DataSet-JSON file: " + aURI);
        }
        return metaHolder[0];
    }


    private DataTableMeta buildMeta(DsjTable aTable, URI aURI)
    {
        DataTableMetaSupport metaSup = new DataTableMetaSupport(getMetadata());
        metaSup.setTable(aURI, aTable.getName());
        metaSup.setFileFormat("DATASET-JSON", null);
        // Dataset-JSON mandates UTF-8 (E4), and a Dataset-JSON table always reports it, whatever
        // the physical file's charset (a UTF-16 / UTF-32 file the parser still reads): its byte
        // counts are meant in the format's interchange charset (owner ruling B2-Q3 ⓒ, 2026-10-16).
        metaSup.setEncoding(StandardCharsets.UTF_8.name(),
                DataTableMetaSupport.ENCODING_SOURCE_FORMAT);
        metaSup.setDatasetSize(aURI);
        aTable.getColumnsStream().forEachOrdered(tc -> addColumn(metaSup, tc));

        long rowCount = aTable.getRecords();

        DataTableMetaBuilder b = metaSup.getTableMeta();

        if (!CDT.isBlankOrNull(aTable.getLabel()))
        {
            b.label(aTable.getLabel());
        }

        b.addMetaData(META_KEY_CREATED, aTable.getDatasetJSONCreationDateTime())
                .addMetaData(META_KEY_MODIFIED, aTable.getDbLastModifiedDateTime())
                .addMetaData("datasetJSONVersion", aTable.getDatasetJSONVersion())
                .addMetaData("fileOID", aTable.getFileOID())
                .addMetaData("originator", aTable.getOriginator())
                .addMetaData("studyOID", aTable.getStudyOID())
                .addMetaData("metaDataVersionOID", aTable.getMetaDataVersionOID())
                .addMetaData("itemGroupOID", aTable.getItemGroupOID())
                .addMetaData("metaDataRef", aTable.getMetaDataRef());

        if (rowCount > 0)
        {
            b.rowCount(rowCount).totalRowCount(rowCount);
        }

        return b.build();
    }


    @Override
    public IDataTable provide(URI aURI, @Nullable FileInfo aFileInfo) throws IOException
    {
        DataSetJsonTableParallelParser dsjtp = createParallelParser();
        if (parallelism != null)
        {
            dsjtp.setParallelism(parallelism);
        }
        if (minBytesForParallel != null)
        {
            dsjtp.setMinBytesForParallel(minBytesForParallel);
        }

        // Lazily-populated state. The parallel parser fires `handlerChunkRows` when it can
        // split a plain NDJSON file into byte-range chunks; otherwise (compressed input,
        // small files, non-Path URIs, plain-JSON-with-rows-nested layouts) it delegates to
        // the single-threaded super-class which fires `handlerRow` instead. Both code paths
        // share the same metadata + mappers, captured once in `handlerMetadata`.
        //
        // The chunk-parser map is keyed by the parser's monotonic chunkIdx, capped at
        // {@code parallelism}. Each chunkIdx is owned by exactly one chunk worker at a time,
        // so a {@link ConcurrentHashMap}'s {@code computeIfAbsent} is the right shape for
        // lazy creation under concurrent first-batch arrivals.
        Map<Integer, DsjTableDataParser> chunkParsers = new ConcurrentHashMap<>();
        DsjTableDataParser[] singleParser = new DsjTableDataParser[1];
        DataTableMeta[] metaHolder = new DataTableMeta[1];
        IDataTypeMapper[][] mappersHolder = new IDataTypeMapper[1][];

        // Declared row count as captured PRE-parse from the document's "records" attribute
        // (-1 means the document does not declare one); see the row-accounting check below.
        long[] declaredRows =
        {
                -1L
        };

        dsjtp.setHandlerMetadata(table ->
        {
            declaredRows[0] = table.getRecords();
            handleMetadata(table, aURI, metaHolder, mappersHolder);
            return 0; // never abort: the rows are wanted
        });

        dsjtp.setHandlerChunkRows((chunkIdx, _, count, rows) ->
        {
            try
            {
                DsjTableDataParser cp = chunkParsers.computeIfAbsent(chunkIdx,
                        _ -> createChunkParser(metaHolder[0], mappersHolder[0]));
                for (int i = 0; i < count; i++)
                {
                    cp.addDataRow(rows[i]);
                }
                return 0;
            }
            catch (IOException ex)
            {
                throw new UncheckedIOException(ex);
            }
        });

        dsjtp.setHandlerRow((_, _, values) ->
        {
            try
            {
                DsjTableDataParser sp = singleParser[0];
                if (sp == null)
                {
                    sp = new DsjTableDataParser(metaHolder[0], mappersHolder[0]);
                    singleParser[0] = sp;
                }
                sp.addDataRow(values);
            }
            catch (IOException ex)
            {
                throw new UncheckedIOException(ex);
            }
            return 0;
        });

        // Prefer Path access so the parallel path can use FileChannel positional reads.
        // Non-file URIs (http://, jar:, etc.) and non-Path-resolvable URIs go through the
        // existing stream-based path which the parallel parser internally delegates to its
        // single-threaded super-class.
        Path path = pathFromUri(aURI);
        if (path != null)
        {
            dsjtp.parseDataSet(path);
        }
        else
        {
            try (InputStream stream = URIHelper.openStream(aURI))
            {
                dsjtp.parseDataSet(stream);
            }
        }

        IDataTable table = assembleResult(chunkParsers, singleParser[0], metaHolder[0]);

        // Delivery-vs-assembly consistency -- NOT the document-corruption guard this
        // once was.
        //
        // F-prov-01 (a declared-vs-parsed row-count mismatch must not be returned as a
        // successful load) is enforced one layer down since the Dataset-JSON parser gained
        // DataSetJsonTableParser.verifyRecordCount: every parseDataSet route -- the
        // single-threaded one, the rows-less one and the parallel NDJSON one -- ends in
        // that verification, reading the same declared "records" value handleMetadata
        // sees. No corrupt document can therefore reach this line.
        //
        // What remains is a cross-layer assertion the parser cannot make: rows it
        // delivered to our handlers versus rows this provider actually assembled. The
        // parallel path fans out into a chunk-parser map keyed by chunkIdx and
        // concatenates it in assembleResult; a chunk lost or double-counted there is
        // invisible to the parser's own tally. It is kept deliberately for that, and
        // covered by DsjTableProviderScriptedChunkTest through the createParallelParser()
        // seam.
        //
        // The declared count must be taken from the document's "records" attribute as
        // captured PRE-parse (declaredRows[0]; -1 means the document does not declare
        // one): completeTable() rebuilds the result table's metadata with the row count
        // actually parsed, so a comparison against table.getMetaData().getRowCount()
        // would compare the parsed count with itself and could never fire.
        long declaredRowCount = declaredRows[0];
        long parsedRowCount = table.getRowCount();
        if (declaredRowCount >= 0 && parsedRowCount != declaredRowCount)
        {
            throw new IOException("Can't read all rows. Expected=%d, found=%d"
                    .formatted(declaredRowCount, parsedRowCount));
        }

        debugCalcDataSize(table);

        return table;
    }


    /**
     * Returns a {@link Path} for the given {@link URI} when it is a {@code file:} URI that resolves
     * to a local filesystem path; returns {@code null} otherwise. Used to gate the parallel path:
     * only local files have the random access required for byte-range chunking.
     */
    private static @Nullable Path pathFromUri(@Nullable URI aURI)
    {
        if (aURI == null || aURI.getScheme() == null || !"file".equalsIgnoreCase(aURI.getScheme()))
        {
            return null;
        }
        try
        {
            return Paths.get(aURI);
        }
        catch (IllegalArgumentException | FileSystemNotFoundException _)
        {
            return null;
        }
    }


    /**
     * Builds the final {@link IDataTable} from whichever of the two ingestion paths fired during
     * parsing. If any chunk parser was populated by {@code handlerChunkRows}, performs a
     * per-column-parallel concatenation. Otherwise returns the single parser's completion result.
     */
    private IDataTable assembleResult(Map<Integer, DsjTableDataParser> chunkParsers,
            @Nullable DsjTableDataParser singleParser, @Nullable DataTableMeta meta)
        throws IOException
    {
        if (!chunkParsers.isEmpty())
        {
            return mergeChunkParsers(chunkParsers, Objects.requireNonNull(meta,
                    "a populated chunk map implies handleMetadata " + "already ran"));
        }
        if (singleParser != null)
        {
            return singleParser.completeTable();
        }
        if (meta != null)
        {
            // Dataset-JSON top-level metadata attribute "records" has minimum 0, and "rows" is
            // an optional member: "records=0 allows for the transfer of metadata without
            // sending data." DataSetJsonTableParser already treats an absent or empty "rows" the
            // same way -- it fires the metadata handler and delivers zero rows -- so neither
            // ingestion handler above ever runs for a legitimate metadata-only document.
            // Metadata WAS found; this is not a load failure, it's a real (if unusual) empty
            // table.
            return emptyTable(meta);
        }
        throw new IOException("No metadata found in DataSet-JSON file.");
    }


    /**
     * Builds a zero-row {@link IDataTable} directly from already-captured metadata, for a
     * Dataset-JSON document that legitimately declares no rows (see {@link #assembleResult}).
     */
    private static IDataTable emptyTable(DataTableMeta aMeta)
    {
        int colCount = aMeta.getColumnCount();
        CachedDataTableColumn[] cols = new CachedDataTableColumn[colCount];
        for (int c = 0; c < colCount; c++)
        {
            CachedDataTableColumn col = new CachedDataTableColumn(c, aMeta.getColumn(c).getType());
            col.complete();
            cols[c] = col;
        }
        return new ColumnCachedDataTable(aMeta, cols);
    }


    /**
     * Completes each per-chunk {@link DsjTableDataParser} into its own {@link IDataTable}, then
     * concatenates them column-by-column in parallel into a single result. The merge is
     * single-threaded within a column but parallel across columns — at typical SDTM widths (20-30
     * columns) this saturates the available cores cleanly.
     *
     * <p>
     * Chunks are concatenated in increasing {@code chunkIdx} order, which by the parallel parser's
     * contract corresponds to file row order. String length reconciliation is rerun across the
     * merged columns: each chunk's {@code complete()} reconciles against its own
     * {@code maxValueLength}, so the merged value can exceed any per-chunk length and the
     * table-level metadata needs the cross-chunk maximum. Sort wrapping (if the table declares an
     * order) is reapplied at the end.
     * </p>
     */
    private IDataTable mergeChunkParsers(Map<Integer, DsjTableDataParser> chunkParsers,
            DataTableMeta meta)
        throws IOException
    {
        List<Integer> orderedIdx = new ArrayList<>(chunkParsers.keySet());
        orderedIdx.sort(Integer::compare);
        IDataTable[] chunkTables = new IDataTable[orderedIdx.size()];
        long totalRows = 0;
        for (int i = 0; i < orderedIdx.size(); i++)
        {
            // key originates from chunkParsers.keySet(), so the mapping is always present.
            DsjTableDataParser cp = Objects.requireNonNull(chunkParsers.get(orderedIdx.get(i)));
            chunkTables[i] = cp.completeTable();
            totalRows += chunkTables[i].getRowCount();
        }
        final long total = totalRows;
        if (total > Integer.MAX_VALUE)
        {
            LOGGER.log(Level.DEBUG, "Total row count " + total + " exceeds Integer.MAX_VALUE; "
                    + "clamping the expected-size hint.");
        }
        int colCount = meta.getColumnCount();
        CachedDataTableColumn[] outCols = new CachedDataTableColumn[colCount];

        IntStream.range(0, colCount).parallel().forEach(c ->
        {
            DataValueType type = meta.getColumn(c).getType();
            CachedDataTableColumn out = new CachedDataTableColumn(c, type);
            // setExpectedSize is a sizing hint only — the column still grows beyond it,
            // so clamping to Integer.MAX_VALUE does not lose any rows.
            out.setExpectedSize((int) Math.min(total, Integer.MAX_VALUE));
            for (IDataTable t : chunkTables)
            {
                if (t == null)
                {
                    continue;
                }
                IDataTableColumn src = t.getColumn(c);
                long rc = src.getRowCount();
                for (long r = 0; r < rc; r++)
                {
                    out.addElement(src.getValue(r));
                }
            }
            out.complete();
            outCols[c] = out;
        });

        DataTableColumnMeta[] reconciled = reconcileMergedLengths(meta, outCols);
        DataTableMetaBuilder mb = DataTableMeta.builderFrom(meta).rowCount(total)
                .totalRowCount(total);
        if (reconciled != null)
        {
            mb.columns(reconciled);
        }
        DataTableMeta finalMeta = mb.build();

        return new ColumnCachedDataTable(finalMeta, outCols);
    }


    /**
     * Walks each STRING column's actual {@link CachedDataTableColumn#getMaxValueLength()} against
     * the declared length on {@code aMeta} and produces an updated column array if any declared
     * length is short of the observed maximum. Returns {@code null} when no column needs
     * adjustment. Mirrors {@code AbstractTableDataParser.reconcileColumnLengths} but operates on
     * already-merged columns rather than on a single parser's columns.
     */
    private DataTableColumnMeta @Nullable [] reconcileMergedLengths(DataTableMeta aMeta,
            CachedDataTableColumn[] aCols)
    {
        int colCount = aMeta.getColumnCount();
        DataTableColumnMeta[] out = null;
        for (int i = 0; i < colCount; i++)
        {
            DataTableColumnMeta cm = aMeta.getColumn(i);
            if (cm.getType() != DataValueType.STRING)
            {
                continue;
            }
            int declared = cm.getLength();
            int observed = aCols[i].getMaxValueLength();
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
            out[i] = cm.toBuilder().length(observed)._build();
        }
        return out;
    }


    /**
     * Constructs a per-chunk {@link DsjTableDataParser}.
     */
    private DsjTableDataParser createChunkParser(DataTableMeta meta, IDataTypeMapper[] mappers)
    {
        return new DsjTableDataParser(meta, mappers);
    }


    /**
     * Creates the {@link DataSetJsonTableParallelParser} used by {@link #provide(URI, FileInfo)}.
     * Protected as a deliberate test seam (owner ruling, Q35/G8): the real parser splits an NDJSON
     * file into byte-range chunks whose row alignment depends on file layout and thread timing, so
     * chunk-boundary behaviour (merge order, the delivery-vs-assembly check) is not
     * deterministically testable through real files. A test may override this to supply a parser
     * that replays a scripted, fixed sequence of chunk batches through the same handlers the real
     * parser drives.
     */
    protected DataSetJsonTableParallelParser createParallelParser()
    {
        return new DataSetJsonTableParallelParser();
    }


    private void handleMetadata(DsjTable aTable, URI aURI, DataTableMeta[] aMetaHolder,
            IDataTypeMapper[][] aMappersHolder)
    {
        DataTableMetaSupport metaSup = new DataTableMetaSupport(getMetadata());
        metaSup.setTable(aURI, aTable.getName());
        metaSup.setFileFormat("DATASET-JSON", null);
        // Dataset-JSON mandates UTF-8 (E4), and a Dataset-JSON table always reports it, whatever
        // the physical file's charset (a UTF-16 / UTF-32 file the parser still reads): its byte
        // counts are meant in the format's interchange charset (owner ruling B2-Q3 ⓒ, 2026-10-16).
        metaSup.setEncoding(StandardCharsets.UTF_8.name(),
                DataTableMetaSupport.ENCODING_SOURCE_FORMAT);
        metaSup.setDatasetSize(aURI);
        aTable.getColumnsStream().forEachOrdered(tc -> addColumn(metaSup, tc));

        DataTableMetaBuilder b = metaSup.getTableMeta();

        if (!CDT.isBlankOrNull(aTable.getLabel()))
        {
            b.label(aTable.getLabel());
        }

        b.addMetaData(META_KEY_CREATED, aTable.getDatasetJSONCreationDateTime())
                .addMetaData(META_KEY_MODIFIED, aTable.getDbLastModifiedDateTime())
                .addMetaData("datasetJSONVersion", aTable.getDatasetJSONVersion())
                .addMetaData("fileOID", aTable.getFileOID())
                .addMetaData("originator", aTable.getOriginator())
                .addMetaData("studyOID", aTable.getStudyOID())
                .addMetaData("metaDataVersionOID", aTable.getMetaDataVersionOID())
                .addMetaData("itemGroupOID", aTable.getItemGroupOID())
                .addMetaData("metaDataRef", aTable.getMetaDataRef());

        DataTableMeta meta = b.build();
        aMetaHolder[0] = meta;

        IDataTypeMapper[] typeMappers = Arrays.stream(meta.getColumns())
                .map(this::createDataTypeMapper).toArray(IDataTypeMapper[]::new);
        aMappersHolder[0] = typeMappers;
    }


    private void addColumn(DataTableMetaSupport aSupport, DsjTableColumn aColumn)
    {
        ColumnDataType dt = getColumnDataTypeFor(aColumn.getDataType());
        ColumnTargetDataType tdt = getColumnTargetDataTypeFor(aColumn.getTargetDataType());

        DataValueType type = getTypeFor(dt, tdt);
        int len = aColumn.getLength();

        DataTableColumnMetaBuilder b = aSupport.addColumn(aColumn.getName(), type);

        if (!CDT.isBlankOrNull(aColumn.getLabel()))
        {
            b.label(aColumn.getLabel());
        }

        if (!CDT.isBlankOrNull(aColumn.getDisplayFormat()))
        {
            b.displayFormat(aColumn.getDisplayFormat());
        }

        // A data-browser library's column metadata may already carry the key sequence (copied by
        // DataTableMetaSupport.addColumn): the metadata overrides the file, so the file's own
        // keySequence is not appended as a second entry.
        boolean keyFromMetadata = b.build().getMetaData(META_KEY_ITEM_KEY_SEQUENCE) != null;
        b.length(len)//
                .nativeType(dt.toString().toLowerCase(Locale.ROOT))//
                .addMetaData("dataType", dt)//
                .addMetaData("targetDataType", tdt)//
        ;
        if (!keyFromMetadata)
        {
            b.addMetaData(META_KEY_ITEM_KEY_SEQUENCE, aColumn.getKeySequence());
        }
        b.addMetaData("itemOID", aColumn.getItemOID());
    }


    /**
     * Map a String representation of the columns dataType property to the {@link ColumnDataType}.
     *
     * @param aTypeName
     *            the string value of the dataType property.
     * @return the ColumnDataType.
     */
    protected ColumnDataType getColumnDataTypeFor(String aTypeName)
    {
        if (aTypeName == null)
        {
            return ColumnDataType.OTHER;
        }

        try
        {
            return ColumnDataType.valueOf(aTypeName.toUpperCase(Locale.ROOT));
        }
        catch (IllegalArgumentException _)
        {
            LOGGER.log(Level.WARNING, "Found unexpected data type: " + aTypeName);
            return ColumnDataType.OTHER;
        }
    }


    /**
     * Map a String representation of the columns targetDataType property to the
     * {@link ColumnTargetDataType}.
     *
     * @param aTypeName
     *            the string value of the targetDataType property.
     * @return the ColumnTargetDataType.
     */
    protected ColumnTargetDataType getColumnTargetDataTypeFor(@Nullable String aTypeName)
    {
        if (aTypeName == null)
        {
            return ColumnTargetDataType.UNKNOWN;
        }
        try
        {
            return ColumnTargetDataType.valueOf(aTypeName.toUpperCase(Locale.ROOT));
        }
        catch (IllegalArgumentException _)
        {
            LOGGER.log(Level.WARNING, "Found unexpected target data type: " + aTypeName);
            return ColumnTargetDataType.OTHER;
        }
    }


    /**
     * Creates an {@link IDataTypeMapper} for the given column based on its dataType and
     * targetDataType metadata.
     *
     * @param aMeta
     *            the column metadata containing dataType and targetDataType.
     * @return a type mapper for value conversion.
     */
    protected IDataTypeMapper createDataTypeMapper(DataTableColumnMeta aMeta)
    {
        // "dataType" / "targetDataType" are always populated by addColumn(...) for every column
        // this provider builds, so the typed entries are guaranteed present here. A data-browser
        // library may carry a String attribute under the same key, copied in FIRST
        // (DataTableMetaSupport.addColumn), so a plain getMetaData(key) can answer the library's
        // String: read the provider's own typed entry instead (B2-C9 / U16; it used to throw a
        // ClassCastException and fail the load).
        ColumnDataType dt = Objects.requireNonNull(
                ownTypedMeta(aMeta, "dataType", ColumnDataType.class),
                "missing 'dataType' column meta");
        ColumnTargetDataType tdt = Objects.requireNonNull(
                ownTypedMeta(aMeta, "targetDataType", ColumnTargetDataType.class),
                "missing 'targetDataType' column meta");
        return new DataTypeMapperFactory().getMapper(dt, tdt);
    }


    /**
     * The last custom-metadata entry under {@code aKey} whose value is an {@code aType} &mdash; the
     * one this provider appended &mdash; or {@code null}. A library attribute under the same key is
     * a {@link String} and is skipped.
     *
     * @param <T>
     *            the expected value type.
     * @param aMeta
     *            the column metadata.
     * @param aKey
     *            the custom-metadata key.
     * @param aType
     *            the value type the provider stores under the key.
     * @return the provider's own value, or {@code null} if none is present.
     */
    private static <T> @Nullable T ownTypedMeta(DataTableColumnMeta aMeta, String aKey,
            Class<T> aType)
    {
        Object[] table = aMeta.getMetaTable();
        T found = null;
        if (table != null)
        {
            for (int i = 0; i < table.length - 1; i += 2)
            {
                if (aKey.equals(table[i]) && aType.isInstance(table[i + 1]))
                {
                    found = aType.cast(table[i + 1]);
                }
            }
        }
        return found;
    }


    /**
     * Whether a column is a Dataset-JSON decimal column: its {@code dataType} or its
     * {@code targetDataType} is {@code decimal}. Both declare decimals carried as JSON strings, so
     * a blank string there is a missing value, not a number that failed to parse (owner ruling
     * CX-D48, 2026-11-10).
     *
     * @param aMeta
     *            the column metadata built by {@link #addColumn}.
     * @return true for a decimal column.
     */
    private static boolean isDecimalColumn(DataTableColumnMeta aMeta)
    {
        return ownTypedMeta(aMeta, "dataType", ColumnDataType.class) == ColumnDataType.DECIMAL
                || ownTypedMeta(aMeta, "targetDataType",
                        ColumnTargetDataType.class) == ColumnTargetDataType.DECIMAL;
    }


    /**
     * Determines the {@link DataValueType} for a column based on its data type and target data
     * type. The target data type takes precedence when available; otherwise the general data type
     * is used. It never answers {@link DataValueType#LONG} (J2: integers are held as floating
     * point), which is why {@link DsjTableDataParser} has no {@code LONG} arm.
     *
     * @param aType
     *            the column data type from DataSet-JSON.
     * @param aTargetType
     *            the target data type from DataSet-JSON, or {@link ColumnTargetDataType#UNKNOWN}.
     * @return the mapped data value type.
     */
    private DataValueType getTypeFor(ColumnDataType aType, ColumnTargetDataType aTargetType)
    {
        // prefer target data type
        switch (aTargetType)
        {
        // J2: store integer-declared columns as floating point internally so a declared-integer
        // cell holding a decimal (non-conformant data) is not truncated.
        case INTEGER, DECIMAL ->
        {
            return DataValueType.DOUBLE;
        }
        case UNKNOWN ->
        {
            // not given
        }
        case OTHER -> LOGGER.log(Level.WARNING,
                "Found unexpected target data type: " + aTargetType);
        }

        // no target data type --> use general data type
        return switch (aType)
        {
        case STRING -> DataValueType.STRING;
        case INTEGER -> DataValueType.DOUBLE; // J2: floating point internally (see target-type
                                              // case)
        case DECIMAL, FLOAT, DOUBLE -> DataValueType.DOUBLE;
        case BOOLEAN -> DataValueType.BOOLEAN;
        case DATE, DATETIME, TIME, URI -> DataValueType.STRING;
        default -> DataValueType.STRING;
        };
    }

    /**
     * Inner table data parser that processes rows from the DataSet-JSON parser's row handler. Each
     * row is an {@code Object[]} with one element per column, containing values as their natural
     * JSON types (String, Long, Double, Boolean, null).
     */
    private class DsjTableDataParser extends AbstractTableDataParser<@Nullable Object[]>
    {

        private final IDataTypeMapper[] typeMappers;

        /** Per column: whether it is a Dataset-JSON decimal column ({@link #isDecimalColumn}). */
        private final boolean[] decimalColumns;

        /**
         * The letters of a signed NaN ({@code +NaN}, {@code -NaN}) after its sign, in the one
         * spelling {@link Double#parseDouble(String)} reads.
         */
        private static final String SIGNED_NAN = "NaN";

        DsjTableDataParser(@NonNull DataTableMeta aMeta, IDataTypeMapper[] aTypeMappers)
        {
            super(DsjTableProvider.this, aMeta);
            this.typeMappers = aTypeMappers;
            this.decimalColumns = new boolean[aMeta.getColumnCount()];
            for (int c = 0; c < decimalColumns.length; c++)
            {
                decimalColumns[c] = isDecimalColumn(aMeta.getColumn(c));
            }
        }


        @Override
        protected void addData2Column(List<@Nullable Object[]> aRowSlice, int aColumnIndex,
                DataTableColumnMeta aMetaColumn, CachedDataTableColumn aDataColumn)
        {
            DataValueType dvt = aMetaColumn.getType();
            IDataTypeMapper mapper = typeMappers[aColumnIndex];
            boolean isNumeric = dvt == DataValueType.DOUBLE;
            boolean isDecimal = decimalColumns[aColumnIndex];

            int rowCount = aRowSlice.size();
            for (int ridx = 0; ridx < rowCount; ridx++)
            {
                @Nullable
                Object raw = aRowSlice.get(ridx)[aColumnIndex];

                // ⭐ A decimal column carries its values as JSON strings, and Dataset-JSON has no
                // other way to say "missing" there than "" or null: a blank string in a decimal
                // column is the NORMAL missing, exactly as a null is (owner ruling CX-D48,
                // 2026-11-10). It used to reach DecimalMapper, whose NaN for "" the numeric arm
                // read as MIS_ERROR: CDISC's own cdiscpilot01 ADLBH showed thousands of <ERR>.
                // ⚠ Only a DECIMAL column: "" where a JSON NUMBER is expected (integer, float,
                // double) is a real data error and stays MIS_ERROR (same ruling, its edge case).
                boolean missing = raw == null
                        || (isDecimal && raw instanceof String rs && rs.isBlank());

                // ⭐ A decimal column's STRING may also spell a missing kind (owner ruling IF-D7,
                // 2026-11-15: "a decimal column with a string of Inf, +Inf, -Inf or NaN is allowed
                // and any other missing value as well"): asked BEFORE the mapper, whose Double
                // parse reads "Infinity" exactly as it reads an overflowing "1e400".
                // ⚠ Only a STRING in a DECIMAL column. A string where a JSON NUMBER belongs
                // (integer, float, double) stays MIS_ERROR, and so does a bare JSON NaN / Infinity
                // token, which the lenient parser hands over as a Number (CX-D48 O6, kept there).
                MissingValue kind = !missing && isDecimal && raw instanceof String rs
                        ? decimalMissingKind(rs)
                        : null;
                if (kind != null)
                {
                    aDataColumn.addElement(kind);
                    continue;
                }

                // Apply data type mapper (e.g., date/time string to SAS epoch). ⭐ A missing value
                // never goes through it: DecimalMapper answers NaN for null and for "", and the
                // numeric arm below turns that NaN into MIS_ERROR -- a genuine missing read as an
                // error (PLAN-oss-dsj-malformed-boolean-cell, CX-D48).
                @Nullable
                Object val = missing ? null : mapper.mapValueToTargetType(raw);

                try
                {
                    if (missing)
                    {
                        // A JSON `null` is an explicit "no value" that Dataset-JSON can express in
                        // a column of ANY type, character included, so it is loaded as
                        // MissingValue.MIS in every column type; so is a blank string in a decimal
                        // column (above). An empty string the file genuinely contains in a
                        // CHARACTER column arrives as "" through the `instanceof String` arm below
                        // and stays "" — the two are distinct in the model.
                        //
                        // Finding-equivalence is guaranteed at CONSUMPTION instead: blankness
                        // consumers ask IDataTable/IDataTableColumn.isEmptyOrMissing(), for which
                        // a MissingValue and a "" are both blank. Where they stay apart is
                        // RAW-VALUE identity — anything that compares raw values (merge/join keys,
                        // hash indexes) treats the two forms as distinct keys with a shared
                        // disposition. (The engine's own grouping does NOT keep them apart: it
                        // folds a missing cell to "" via its string-keyed path, deliberately.)
                        aDataColumn.addElement(MissingValue.MIS);
                    }
                    else if (val == null)
                    {
                        // The mapper could not map a present value (DateMapper & co. answer null
                        // for "2025-13-45" or a number in a date column): a format violation, so
                        // MIS_ERROR (owner ruling 2026-09-25) -- except a blank string, which is
                        // the missing it always read as.
                        aDataColumn.addElement(
                                raw instanceof String rs && rs.isBlank() ? MissingValue.MIS
                                        : MissingValue.MIS_ERROR);
                    }
                    else if (val instanceof String str)
                    {
                        if (isNumeric)
                        {
                            addParsedDoubleOrError(aDataColumn, str);
                        }
                        else if (dvt == DataValueType.BOOLEAN)
                        {
                            // "The boolean data type in JSON only supports true and false" -- a
                            // "Y"/"N" flag belongs in a string column. A type violation in one
                            // cell is MIS_ERROR in that cell, never a failed load (owner ruling
                            // 2026-09-25, PLAN-oss-dsj-malformed-boolean-cell). No leniency.
                            aDataColumn.addElement(MissingValue.MIS_ERROR);
                        }
                        else
                        {
                            // tri() is poly-null: a non-null argument yields a non-null result,
                            // which NullAway cannot express, so assert it for the @NonNull
                            // addElement.
                            aDataColumn.addElement(Objects.requireNonNull(tri(str)));
                        }
                    }
                    else if (val instanceof Number num)
                    {
                        if (dvt == DataValueType.BOOLEAN)
                        {
                            // A number is not a JSON boolean: same ruling as a string above.
                            aDataColumn.addElement(MissingValue.MIS_ERROR);
                        }
                        else if (dvt == DataValueType.STRING)
                        {
                            // A raw JSON number in a nominally STRING column (a non-conformant
                            // document -- the spec's row-data JSON type for a "string" dataType
                            // is "string", never "number") must be normalised to its text form.
                            // Storing the raw Number here would give two RAW-VALUE-unequal cells
                            // for what looks like the same value depending on whether it arrived
                            // quoted or bare, silently splitting merge/join keys and by-group
                            // buckets -- the exact raw-identity hazard the null-vs-"" note above
                            // already documents for this column.
                            aDataColumn.addElement(num.toString());
                        }
                        else
                        {
                            double dbl = num.doubleValue();
                            // Exactness is judged against the PARSED number when there is one:
                            // DecimalMapper hands back num.doubleValue(), already rounded. ⚠ Sound
                            // only because no read-side mapper rescales a number (the date/time
                            // mappers parse text; DecimalMapper keeps the value) -- a mapper that
                            // did would be judged against the unscaled raw value.
                            Number parsed = raw instanceof Number rn ? rn : num;
                            if (!Double.isFinite(dbl) || !isExactAsDouble(parsed, dbl))
                            {
                                // NaN and +-Infinity can both reach here: NaN is the sentinel
                                // several IDataTypeMapper implementations return for "could not
                                // map this value" (a genuine data ERROR, not the JSON `null` the
                                // spec defines as missing -- that case is caught above, before
                                // the mapper even runs), and Infinity is what Jackson silently
                                // produces for a syntactically valid but out-of-range JSON number
                                // token (e.g. "1e400"). Neither represents real data, so neither
                                // may be stored as though it were -- MIS_ERROR ("value present,
                                // could not be interpreted"), not MIS ("declared missing"), is
                                // the correct sentinel for both.
                                aDataColumn.addElement(MissingValue.MIS_ERROR);
                            }
                            else
                            {
                                aDataColumn.addElement(num);
                            }
                        }
                    }
                    else if (val instanceof Boolean boolVal)
                    {
                        if (isNumeric)
                        {
                            // A JSON boolean is not a number: a type violation, MIS_ERROR in this
                            // cell (the column buffer would refuse it and fail the whole load).
                            aDataColumn.addElement(MissingValue.MIS_ERROR);
                        }
                        else
                        {
                            aDataColumn.addElement(boolVal);
                        }
                    }
                    else
                    {
                        aDataColumn.addElement(MissingValue.MIS_UNKNOWN);

                        LOGGER.log(Level.WARNING,
                                "Unexpected value for row={0} column={1} type={2} value=\"{3}\".",
                                ridx, aColumnIndex, val.getClass(), val);
                    }
                }
                catch (RuntimeException ex)
                {
                    // Only a column buffer breaking its contract gets here: every value a document
                    // can carry is handled above. The cell is passed as text so the log does not
                    // depend on the host locale (MessageFormat renders a Double 1.5 as "1,5" on a
                    // German JVM).
                    String msg = MessageFormat.format(
                            "Error while handling value {0} [row={1}, column={2}]: {3}",
                            String.valueOf(val), ridx, aColumnIndex, ex.getMessage());
                    LOGGER.log(Level.WARNING, msg, ex);
                    throw new IllegalStateException(msg, ex);
                }
            }
        }


        /**
         * Whether a parsed number survives the conversion to {@code double} exactly. A JSON integer
         * arrives as a {@link Long}, or a {@link BigInteger} beyond long range; beyond 2^53 a
         * double cannot hold every one, and the rounded value would be a present number that is not
         * the file's -- a value that cannot be represented, the same outcome as an overflowing
         * {@code 1e400}. A {@code Double}/{@code Float} is the file's own floating-point value, and
         * {@code Integer}/{@code Short}/{@code Byte} always convert exactly.
         *
         * <p>
         * ⚠ Only an INTEGER token is held to exactness. A decimal -- a float token, or a decimal
         * string such as {@code "9007199254740993"} in a {@code targetDataType=decimal} column --
         * is a decimal representation and is stored as the nearest double, exactly as {@code "0.1"}
         * is.
         * </p>
         *
         * @param aNum
         *            the parsed number.
         * @param aDbl
         *            the value that would be stored; finite.
         * @return false only for an integral number the double does not hold exactly.
         */
        // new BigDecimal(double) is the EXACT binary value, which is the point here: valueOf goes
        // through Double.toString's shortest representation and would call 2^70 inexact.
        @SuppressWarnings("PMD.AvoidDecimalLiteralsInBigDecimalConstructor")
        private static boolean isExactAsDouble(Number aNum, double aDbl)
        {
            if (aNum instanceof Long)
            {
                // (long) saturates at 2^63, which is exactly (double) Long.MAX_VALUE: exclude it,
                // or MAX_VALUE would read back as its own rounded neighbour.
                return aDbl != 0x1p63 && (long) aDbl == aNum.longValue();
            }
            if (aNum instanceof BigInteger || aNum instanceof BigDecimal)
            {
                return new BigDecimal(aNum.toString()).compareTo(new BigDecimal(aDbl)) == 0;
            }
            return true;
        }


        /**
         * The missing kind a decimal column's string spells, or {@code null} when it spells none
         * (then it is a number, or an error): a constant's display string or one of its aliases,
         * exactly ({@code "."}, {@code ".A"}, {@code "NA"}, {@code "<ERR>"}, {@code "NaN"},
         * {@code "Inf"}, {@code "+Inf"}, {@code "-Inf"}, ...;
         * {@link MissingValue#forValue(String, MissingValue)}), a NaN / infinity token in any case
         * and with white space around it, as another tool writes it ({@code "nan"}, {@code "-inf"},
         * {@code " Infinity"}; {@link MissingValue#forNumberToken(CharSequence)}), or a signed NaN
         * as the number parse reads it ({@code "+NaN"}, {@code "-NaN"}), which carries no other
         * meaning.
         */
        static @Nullable MissingValue decimalMissingKind(String aText)
        {
            MissingValue notation = MissingValue.forValue(aText, null);
            if (notation != null)
            {
                return notation;
            }
            MissingValue token = MissingValue.forNumberToken(aText);
            if (token != null)
            {
                return token;
            }
            String trimmed = aText.trim();
            boolean signedNaN = trimmed.length() == SIGNED_NAN.length() + 1
                    && (trimmed.charAt(0) == '+' || trimmed.charAt(0) == '-')
                    && trimmed.startsWith(SIGNED_NAN, 1);
            return signedNaN ? MissingValue.NAN : null;
        }


        private static void addParsedDoubleOrError(CachedDataTableColumn aColumn, String aStr)
        {
            // Dataset-JSON's "dataType" note: "When a thousand separator is used in a decimal
            // represented as string, the comma is used." This is the lenient no-targetDataType
            // parsing path (a mapped targetDataType=decimal column never reaches here --
            // DataTypeMapperFactory's DecimalMapper converts the string before this method is
            // called).
            //
            // ⛔⛔ UNTIL 2026-09-21 THIS LINE READ `Double.parseDouble(aStr.replace(",", ""))` --
            // an UNCONDITIONAL strip. "1,234.5" was right, but "1,5" became 15.0: a TEN-FOLD
            // error in a clinical value, with no failure signal whatever. Not a MissingValue, not
            // an exception -- a plausible number nothing downstream could detect.
            //
            // ⚠ And this is precisely the path where the spec's guarantee does NOT hold: it is
            // reached only for a column with no targetDataType, i.e. a non-conformant file. The
            // one code path that assumed "a comma means thousands" was the one path where nothing
            // guaranteed it.
            //
            // A misplaced comma is a FORMAT VIOLATION and is treated as one (owner, 2026-09-21),
            // taking the same MIS_ERROR outcome as an unparseable string. ⭐ The scanner judges
            // the comma context only, so every form parseDouble accepts today -- surrounding
            // whitespace, a `d`/`f` suffix, a hex literal -- still parses.
            String withoutSeparators = ThousandSeparators.strip(aStr);
            if (withoutSeparators == null)
            {
                // ⚠ DELIBERATELY SILENT, unlike DecimalMapper's TRACE on the same rejection
                // (review round 1 asked for a decision rather than an accident). This path is
                // per-cell over whole columns and its existing NumberFormatException arm below is
                // silent too, so logging only the comma case would make ONE unreadable value
                // noisier than every other unreadable value on the same path. Consistency within
                // the path beats symmetry across the two paths; the outcome is identical either
                // way, and that is what the corpus sees.
                aColumn.addElement(MissingValue.MIS_ERROR);
                return;
            }
            if (NumberText.cannotBeJavaDouble(withoutSeparators))
            {
                aColumn.addElement(MissingValue.MIS_ERROR);
                return;
            }
            try
            {
                double val = Double.parseDouble(withoutSeparators);
                if (!Double.isFinite(val))
                {
                    // "NaN" / "Infinity" / "-Infinity" (and any string whose magnitude overflows
                    // double, e.g. "1e400") parse successfully but do not represent a real
                    // numeric value -- treat them the same as an unparseable string rather than
                    // storing a literal non-finite value as though it were real data.
                    aColumn.addElement(MissingValue.MIS_ERROR);
                }
                else
                {
                    aColumn.addElement(val);
                }
            }
            catch (NumberFormatException _)
            {
                aColumn.addElement(MissingValue.MIS_ERROR);
            }
        }
    }

}
