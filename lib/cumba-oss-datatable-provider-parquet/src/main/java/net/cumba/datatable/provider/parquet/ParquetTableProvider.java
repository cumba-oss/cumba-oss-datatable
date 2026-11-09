package net.cumba.datatable.provider.parquet;

import com.fasterxml.jackson.databind.JsonNode;
import com.jerolba.carpet.CarpetReader;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.System.Logger.Level;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.function.Function;
import lombok.CustomLog;
import lombok.NonNull;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableColumnMeta.DataTableColumnMetaBuilder;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.help.CDT;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.impl.io.LocalFileUris;
import net.cumba.datatable.impl.provider.AbstractDataTableProvider;
import net.cumba.datatable.impl.provider.AbstractTableDataParser;
import net.cumba.datatable.impl.provider.DataTableMetaSupport;
import net.cumba.datatable.io.FileInfo;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.MissingValue;
import net.cumba.datatable.values.TemporalOrigin;
import org.apache.parquet.hadoop.ParquetFileReader;
import org.apache.parquet.hadoop.metadata.BlockMetaData;
import org.apache.parquet.hadoop.metadata.ParquetMetadata;
import org.apache.parquet.io.LocalInputFile;
import org.apache.parquet.schema.LogicalTypeAnnotation;
import org.apache.parquet.schema.MessageType;
import org.apache.parquet.schema.PrimitiveType;
import org.apache.parquet.schema.Type;
import org.jspecify.annotations.Nullable;

/**
 * Data table provider that reads Apache Parquet files using the Carpet library. Uses
 * {@link CarpetReader} with {@code Map.class} for schema-agnostic row-based reading, feeding rows
 * into an {@link AbstractTableDataParser} for parallel column population.
 *
 * <p>
 * Supports local files and remote URIs (which are downloaded to a temporary file first). Parses R
 * metadata from the Parquet schema to extract column labels when available.
 * </p>
 *
 * <p>
 * Every integer logical type is LONG, the unsigned ones included (owner ruling CX-D44): a
 * {@code UINT_64} value above {@link Long#MAX_VALUE} is {@code MIS_ERROR}, with
 * {@code mis_error_count} and one warning per column in {@code load_warnings}; the footer-only read
 * counts nothing (it reads no cell).
 * </p>
 */
@CustomLog
public class ParquetTableProvider extends AbstractDataTableProvider
{

    private static final double NANOS_PER_SECOND = 1_000_000_000.0;

    /**
     * The reason of a {@code UINT_64} cell above {@link Long#MAX_VALUE}, stored as
     * {@code MIS_ERROR} (owner ruling CX-D44; the Python reader's text, UL-D2).
     */
    private static final String WHY_UINT64 = "an unsigned integer above 2^63-1";

    /**
     * Column metadata key of the column's load warnings: the internal twin's
     * {@code SourceColumnRules.META_LOAD_WARNINGS}, a private constant here because this twin does
     * not ship that class (UL-D7).
     */
    private static final String META_LOAD_WARNINGS = "load_warnings";

    /**
     * Column metadata key of the column's {@code MIS_ERROR} count: the internal twin's
     * {@code SourceColumnRules.META_MIS_ERROR_COUNT} (UL-D7).
     */
    private static final String META_MIS_ERROR_COUNT = "mis_error_count";

    /** SAS display format attached to Parquet DATE columns (days since 1960-01-01). */
    static final String SAS_DATE_FORMAT = "E8601DA.";

    /** SAS display format attached to Parquet TIME columns (seconds since midnight). */
    static final String SAS_TIME_FORMAT = "E8601TM.";

    /** SAS display format attached to Parquet TIMESTAMP columns (seconds since 1960-01-01). */
    static final String SAS_DATETIME_FORMAT = "E8601DT.";

    /**
     * Maps a {@code file:} URI with a host to its path: {@code Path::of}, the UNC path on Windows
     * (it refuses every host elsewhere). A test injects one that accepts a host on any platform
     * (PLAN-file-uri-unc-access FU5).
     */
    Function<URI, Path> hostResolver = Path::of;

    /**
     * Creates the provider, which names and describes itself: {@code getName()} and
     * {@code getDescription()} are non-null by the {@code IGenericProvider} contract (RB1 #3).
     */
    // this-escape: the base's setters are final and only assign their field
    @SuppressWarnings("this-escape")
    public ParquetTableProvider()
    {
        setName("ParquetTableProvider");
        setDescription("Provides Apache Parquet files as data tables.");
    }


    /**
     * Converts an instant to SAS datetime seconds (seconds since 1960-01-01T00:00:00 UTC,
     * fractional), counted in SAS's calendar ({@link TemporalOrigin#toSasSecond}, FC1-Q3: from
     * 4000-03-01 on, plain epoch arithmetic is a day off per year divisible by 4000).
     *
     * <p>
     * Parquet declares DATE / TIME / TIMESTAMP structurally in its schema, so temporal values are
     * re-based onto the data table's temporal origin at load time (F-prov-08 / F-prov-09) — the
     * same convention the SAS, XPT, CDT and XLSX paths use — and the matching SAS display format is
     * attached to the column metadata.
     * </p>
     *
     * <p>
     * <b>Precision — this is NOT a lossless encoding, and it never was.</b> At today's magnitudes a
     * {@code double} holding SAS seconds has an ulp of &asymp; 477&nbsp;ns; the previous
     * epoch-nanos encoding had an ulp of &asymp; 256&nbsp;ns. Both round-trip <em>microsecond</em>
     * timestamps faithfully; <em>neither</em> preserves nanoseconds, so a Parquet
     * {@code TIMESTAMP(NANOS)} loses sub-microsecond precision either way. The SAS convention was
     * chosen for consistency across the stack (every other provider stores temporals as SAS-epoch
     * seconds/days), not for precision — do not "optimise" this back to epoch nanos in the belief
     * that it is more accurate.
     * </p>
     *
     * @param aInstant
     *            the instant to convert
     * @return fractional seconds since the SAS epoch, or {@link MissingValue#MIS_ERROR} for an
     *         instant on a date SAS cannot hold (29 February of a year divisible by 4000, D-FC1-f)
     *         or outside {@code LocalDateTime}'s range: that cell is an error, the load goes on
     */
    private static Object toSasSeconds(Instant aInstant)
    {
        try
        {
            // whole seconds in exact long arithmetic first, then the fraction once
            long wholeSeconds = TemporalOrigin.toSasSecond(
                    LocalDateTime.ofEpochSecond(aInstant.getEpochSecond(), 0, ZoneOffset.UTC));
            return wholeSeconds + aInstant.getNano() / NANOS_PER_SECOND;
        }
        catch (DateTimeException _)
        {
            return MissingValue.MIS_ERROR;
        }
    }


    /**
     * A Parquet {@code DATE} as SAS days since 1960-01-01, in SAS's calendar (FC1-Q3), or
     * {@link MissingValue#MIS_ERROR} for a date SAS cannot hold (4000-02-29, D-FC1-f): that cell is
     * an error, the load goes on.
     */
    private static Object toSasDays(LocalDate aDate)
    {
        try
        {
            return (double) TemporalOrigin.toSasDay(aDate);
        }
        catch (DateTimeException _)
        {
            return MissingValue.MIS_ERROR;
        }
    }


    /** {@inheritDoc} */
    @Override
    public List<FileInfo> getSupportedFileInfos()
    {
        return ParquetProviderSupplier.FIS;
    }


    /**
     * Provides an {@link IDataTable} by reading the Parquet file at the given URI. For
     * {@code file://} URIs the file is read directly; for other schemes the content is first
     * downloaded to a temporary file.
     *
     * @param aURI
     *            the URI of the Parquet file to read
     * @param aFileInfo
     *            the file info describing the format
     * @return the loaded data table
     * @throws IOException
     *             if reading fails or the user aborts loading
     */
    @SuppressWarnings("PMD.EmptyCatchBlock")
    @Override
    public IDataTable provide(URI aURI, @Nullable FileInfo aFileInfo) throws IOException
    {
        if ("file".equalsIgnoreCase(aURI.getScheme()))
        {
            return getTable(LocalFileUris.asFile(aURI, hostResolver), aURI);
        }

        File f = downloadToFile(aURI);
        f.deleteOnExit();
        try
        {
            return getTable(f, aURI);
        }
        finally
        {
            try
            {
                Files.deleteIfExists(f.toPath());
            }
            catch (IOException _)
            {
                // best-effort cleanup
            }
        }
    }


    @SuppressWarnings("PMD.EmptyCatchBlock")
    @Override
    public DataTableMeta provideMetaData(URI aURI, @Nullable FileInfo aFileInfo) throws IOException
    {
        if ("file".equalsIgnoreCase(aURI.getScheme()))
        {
            return getTableMeta(LocalFileUris.asFile(aURI, hostResolver), aURI);
        }

        File f = downloadToFile(aURI);
        f.deleteOnExit();
        try
        {
            return getTableMeta(f, aURI);
        }
        finally
        {
            try
            {
                Files.deleteIfExists(f.toPath());
            }
            catch (IOException _)
            {
                // best-effort cleanup
            }
        }
    }


    /**
     * Reads only the Parquet footer of a file and returns the derived {@link DataTableMeta},
     * without streaming any row data. The row count is taken from the footer block statistics.
     */
    public DataTableMeta getTableMeta(File aFile, URI aURI) throws IOException
    {
        DataTableMetaSupport dtms = new DataTableMetaSupport(getMetadata());
        dtms.setTable(aURI);
        dtms.setFileFormat("PARQUET", null);
        // Parquet STRING is UTF-8 by the format (E8); a source's Encoding in the footer says
        // nothing about this file and is skipped below.
        dtms.setEncoding(StandardCharsets.UTF_8.name(),
                DataTableMetaSupport.ENCODING_SOURCE_FORMAT);
        dtms.setDatasetSize(aFile, aURI);

        LocalInputFile inputFile = new LocalInputFile(aFile.toPath());
        MessageType parquetSchema;
        Map<String, String> fileKeyValueMetadata;
        long expectedRowCount;
        try (ParquetFileReader reader = ParquetFileReader.open(inputFile))
        {
            ParquetMetadata footer = reader.getFooter();
            fileKeyValueMetadata = footer.getFileMetaData().getKeyValueMetaData();
            parquetSchema = footer.getFileMetaData().getSchema();
            expectedRowCount = footer.getBlocks().stream().mapToLong(BlockMetaData::getRowCount)
                    .sum();
        }

        JsonNode cumbaRoot = fileKeyValueMetadata != null
                ? ParquetMetadataCodec
                        .parse(fileKeyValueMetadata.get(ParquetMetadataCodec.META_KEY))
                : null;

        List<Type> fields = parquetSchema.getFields();
        for (int i = 0; i < fields.size(); i++)
        {
            addMetaColumn(fields.get(i), i, cumbaRoot, dtms);
        }

        if (fileKeyValueMetadata != null)
        {
            for (Entry<String, String> e : fileKeyValueMetadata.entrySet())
            {
                String key = e.getKey();
                if (CDT.isBlankOrNull(key))
                {
                    continue;
                }
                if (CDT.isIn(key.toLowerCase(Locale.ROOT), "r", "arrow:schema"))
                {
                    continue;
                }
                if (ParquetMetadataCodec.META_KEY.equals(key)
                        || ParquetMetadataCodec.isDecodeCharsetKey(key))
                {
                    continue;
                }
                dtms.getTableMeta().addMetaData(key, e.getValue());
            }
        }

        ParquetMetadataCodec.applyTable(cumbaRoot, dtms.getTableMeta());

        return dtms.getTableMeta()//
                .rowCount(expectedRowCount)//
                .totalRowCount(expectedRowCount)//
                .build();
    }


    /**
     * Reads a Parquet file and returns it as an {@link IDataTable}. Uses Carpet's
     * {@link CarpetReader} for row-based reading and an {@link AbstractTableDataParser} for
     * parallel column population.
     *
     * @param aFile
     *            the local file to read
     * @param aURI
     *            the original URI (used for table naming and Define-XML lookup)
     * @return the loaded data table
     * @throws IOException
     *             if reading fails or the user aborts loading
     */
    @SuppressWarnings("unchecked")
    public IDataTable getTable(File aFile, URI aURI) throws IOException
    {
        try
        {
            DataTableMetaSupport dtms = new DataTableMetaSupport(getMetadata());
            dtms.setTable(aURI);
            dtms.setFileFormat("PARQUET", null);
            // Parquet STRING is UTF-8 by the format (E8); a source's Encoding in the footer says
            // nothing about this file and is skipped below.
            dtms.setEncoding(StandardCharsets.UTF_8.name(),
                    DataTableMetaSupport.ENCODING_SOURCE_FORMAT);
            dtms.setDatasetSize(aFile, aURI);

            // Read Parquet schema metadata
            LocalInputFile inputFile = new LocalInputFile(aFile.toPath());
            MessageType parquetSchema;
            Map<String, String> fileKeyValueMetadata;

            long expectedRowCount;
            try (ParquetFileReader reader = ParquetFileReader.open(inputFile))
            {
                ParquetMetadata footer = reader.getFooter();
                fileKeyValueMetadata = footer.getFileMetaData().getKeyValueMetaData();
                parquetSchema = footer.getFileMetaData().getSchema();
                expectedRowCount = footer.getBlocks().stream().mapToLong(BlockMetaData::getRowCount)
                        .sum();
            }

            JsonNode cumbaRoot = fileKeyValueMetadata != null
                    ? ParquetMetadataCodec
                            .parse(fileKeyValueMetadata.get(ParquetMetadataCodec.META_KEY))
                    : null;

            // Build column metadata from Parquet schema
            List<Type> fields = parquetSchema.getFields();
            for (int i = 0; i < fields.size(); i++)
            {
                addMetaColumn(fields.get(i), i, cumbaRoot, dtms);
            }

            // Add file-level metadata (excluding R metadata and the Cumba blob)
            if (fileKeyValueMetadata != null)
            {
                for (Entry<String, String> e : fileKeyValueMetadata.entrySet())
                {
                    String key = e.getKey();
                    if (CDT.isBlankOrNull(key))
                    {
                        continue;
                    }
                    if (CDT.isIn(key.toLowerCase(Locale.ROOT), "r", "arrow:schema"))
                    {
                        continue;
                    }
                    if (ParquetMetadataCodec.META_KEY.equals(key)
                            || ParquetMetadataCodec.isDecodeCharsetKey(key))
                    {
                        continue;
                    }
                    dtms.getTableMeta().addMetaData(key, e.getValue());
                }
            }

            ParquetMetadataCodec.applyTable(cumbaRoot, dtms.getTableMeta());

            DataTableMeta meta = dtms.getTableMeta().build();

            // Create table parser and read rows via Carpet
            ParquetTableDataParser tableParser = new ParquetTableDataParser(meta, fields);

            @SuppressWarnings("rawtypes")
            CarpetReader<Map> carpetReader = new CarpetReader<>(aFile, Map.class);
            for (Map<String, Object> row : carpetReader)
            {
                tableParser.addDataRow(row);
            }

            IDataTable table = tableParser.completeTable();
            long parsedRowCount = table.getRowCount();
            if (parsedRowCount != expectedRowCount)
            {
                throw new IOException("Invalid number of rows read. Expected %d but found %d!"
                        .formatted(expectedRowCount, parsedRowCount));
            }

            return table;
        }
        catch (RuntimeException | IOException ex)
        {
            throw ex;
        }
        catch (Exception ex)
        {
            throw new IOException(ex);
        }
    }


    /**
     * Adds column metadata from a Parquet schema field to the metadata support.
     */
    protected void addMetaColumn(Type aField, int aIndex, @Nullable JsonNode aCumbaRoot,
            DataTableMetaSupport aSupport)
    {
        String name = aField.getName();
        if (name == null)
        {
            name = "V" + (aIndex + 1);
            LOGGER.log(Level.WARNING,
                    "Parquet field %d has no name; using fallback '%s'".formatted(aIndex, name));
        }
        DataValueType dvt = getDataValueType(aField);

        DataTableColumnMetaBuilder b = aSupport.addColumn(name, dvt);

        if (aField.isPrimitive())
        {
            b.nativeType(aField.asPrimitiveType().getPrimitiveTypeName().toString());

            // F-prov-08 / F-prov-09: temporal columns are re-based onto the SAS epoch at load
            // time (see addData2Column), so attach the matching SAS display format. Set before
            // applyColumn so explicit Cumba per-column metadata still wins.
            LogicalTypeAnnotation lta = aField.asPrimitiveType().getLogicalTypeAnnotation();
            if (lta instanceof LogicalTypeAnnotation.DateLogicalTypeAnnotation)
            {
                b.displayFormat(SAS_DATE_FORMAT);
            }
            else if (lta instanceof LogicalTypeAnnotation.TimeLogicalTypeAnnotation)
            {
                b.displayFormat(SAS_TIME_FORMAT);
            }
            else if (lta instanceof LogicalTypeAnnotation.TimestampLogicalTypeAnnotation)
            {
                b.displayFormat(SAS_DATETIME_FORMAT);
            }
        }

        // Cumba per-column metadata wins over the Parquet nativeType fallback.
        ParquetMetadataCodec.applyColumn(aCumbaRoot, name, b);
    }


    /**
     * Maps a Parquet schema type to the internal {@link DataValueType}.
     *
     * @param aField
     *            the Parquet schema field
     * @return the corresponding {@link DataValueType}
     */
    protected DataValueType getDataValueType(Type aField)
    {
        if (!aField.isPrimitive())
        {
            return DataValueType.OTHER;
        }

        PrimitiveType pt = aField.asPrimitiveType();
        LogicalTypeAnnotation lta = pt.getLogicalTypeAnnotation();

        // Check logical type annotations first
        if (lta instanceof LogicalTypeAnnotation.UnknownLogicalTypeAnnotation)
        {
            // The UNKNOWN ("Null") logical type declares a column that can hold only nulls - what
            // pyarrow writes for an all-None pandas column, on a physical INT32. A column with no
            // value is Char (owner, 2026-10-16, ECT-Q4 (a) of PLAN-bugfix-empty-column-type: "agree
            // to Char as default type."); every cell is a Parquet null, so MIS. It used to fall
            // through to the physical type and load as LONG.
            return DataValueType.STRING;
        }
        if (lta instanceof LogicalTypeAnnotation.StringLogicalTypeAnnotation)
        {
            return DataValueType.STRING;
        }
        if (lta instanceof LogicalTypeAnnotation.EnumLogicalTypeAnnotation)
        {
            return DataValueType.STRING;
        }
        if (lta instanceof LogicalTypeAnnotation.DateLogicalTypeAnnotation
                || lta instanceof LogicalTypeAnnotation.TimeLogicalTypeAnnotation
                || lta instanceof LogicalTypeAnnotation.TimestampLogicalTypeAnnotation)
        {
            return DataValueType.DOUBLE;
        }
        if (lta instanceof LogicalTypeAnnotation.DecimalLogicalTypeAnnotation)
        {
            return DataValueType.DOUBLE;
        }
        if (lta instanceof LogicalTypeAnnotation.IntLogicalTypeAnnotation)
        {
            // F-prov-16 / CX-D44: UINT_64 is LONG; a value above Long.MAX_VALUE is MIS_ERROR
            // (addData2Column)
            return DataValueType.LONG;
        }

        // Fall back to primitive type
        return switch (pt.getPrimitiveTypeName())
        {
        case BOOLEAN -> DataValueType.BOOLEAN;
        case INT32, INT64 -> DataValueType.LONG;
        case FLOAT, DOUBLE -> DataValueType.DOUBLE;
        case BINARY, FIXED_LEN_BYTE_ARRAY -> DataValueType.STRING;
        case INT96 -> DataValueType.DOUBLE;
        };
    }

    /**
     * Inner table data parser that processes rows from Carpet's {@code Map<String, Object>} output.
     * Each row is a map of column name to value. Values are dispatched to columns based on column
     * index, with type conversion matching the Parquet schema. A {@code UINT_64} value above
     * {@link Long#MAX_VALUE} is stored as {@code MIS_ERROR} and counted per column; the count is
     * written to the column metadata after the last row ({@link #reconcileColumnLengths}).
     */
    private class ParquetTableDataParser extends AbstractTableDataParser<Map<String, Object>>
    {

        private final String[] columnNames;

        /**
         * Unsigned bit width (8, 16, 32 or 64) for a column whose Parquet logical type is an
         * unsigned {@code IntLogicalTypeAnnotation}, or 0 for every other column. Carpet/parquet-mr
         * hand back such a value as the raw two's-complement bit pattern reinterpreted as the
         * matching signed Java type, so {@code addData2Column} uses this to undo that
         * reinterpretation (F-prov-16) instead of trusting {@link Number#longValue()} /
         * {@link Number#doubleValue()} directly.
         */
        private final int[] unsignedBitWidth;

        /**
         * Per column, how many {@code UINT_64} cells were above {@link Long#MAX_VALUE} and stored
         * as {@code MIS_ERROR} (CX-D44, UL-D3). Needs no lock: an element is written only by its
         * column's task within a row slice, and slices are joined one after another
         * ({@code completeCurrentFuture}) before {@link #reconcileColumnLengths} reads it.
         */
        private final long[] uint64Overflow;

        ParquetTableDataParser(@NonNull DataTableMeta aMeta, List<Type> aFields)
        {
            super(ParquetTableProvider.this, aMeta);
            columnNames = new String[aFields.size()];
            unsignedBitWidth = new int[aFields.size()];
            uint64Overflow = new long[aFields.size()];
            for (int i = 0; i < aFields.size(); i++)
            {
                // F-E24: null-named Parquet fields are rare but possible. Match the metadata-side
                // fallback in addMetaColumn so the column name used to look up row values lines up
                // with the synthesized metadata column name. Without this the lookup at row time
                // (aRowSlice.get(ridx).get(colName)) would always miss for the null-named column
                // and the column would still be silently all-missing — and worse, would mis-index
                // if the column order in the Carpet row map happened not to be null-keyed.
                Type field = aFields.get(i);
                String name = field.getName();
                columnNames[i] = (name != null) ? name : "V" + (i + 1);

                if (field.isPrimitive() && field.asPrimitiveType()
                        .getLogicalTypeAnnotation() instanceof LogicalTypeAnnotation.IntLogicalTypeAnnotation intType
                        && !intType.isSigned())
                {
                    unsignedBitWidth[i] = intType.getBitWidth();
                }
            }
        }


        /**
         * Does two jobs after the last row slice has joined: {@code super}'s declared-length
         * reconciliation of STRING columns, and then, for every column with {@code UINT_64} cells
         * above {@link Long#MAX_VALUE}, its {@code mis_error_count} and one warning in
         * {@code load_warnings} (the internal twin's {@code SourceColumnRules} keys and text,
         * UL-D7), each warning also logged (CX-D44, UL-D3). The column metas exist before the first
         * row, so the count can only be added here.
         *
         * <p>
         * Named gap (UL-D4): the footer-only read ({@code provideMetaData} &rarr;
         * {@code getTableMeta}) reads no cell, so it declares such a column LONG and counts
         * nothing.
         * </p>
         */
        @Override
        protected DataTableColumnMeta @Nullable [] reconcileColumnLengths(DataTableMeta aMeta)
        {
            DataTableColumnMeta[] out = super.reconcileColumnLengths(aMeta);
            for (int i = 0; i < uint64Overflow.length; i++)
            {
                long count = uint64Overflow[i];
                if (count == 0)
                {
                    continue;
                }
                if (out == null)
                {
                    out = new DataTableColumnMeta[aMeta.getColumnCount()];
                    for (int j = 0; j < out.length; j++)
                    {
                        out[j] = aMeta.getColumn(j);
                    }
                }
                DataTableColumnMeta cm = out[i];
                List<String> warnings = new ArrayList<>();
                if (cm.getMetaData(META_LOAD_WARNINGS) instanceof List<?> known)
                {
                    known.forEach(w -> warnings.add(String.valueOf(w)));
                }
                String warning = count + (count == 1 ? " value is" : " values are")
                        + " not representable (MIS_ERROR): " + WHY_UINT64;
                warnings.add(warning);
                DataTableColumnMetaBuilder b = cm.toBuilder();
                b.addMetaData(META_MIS_ERROR_COUNT, count);
                b.addMetaData(META_LOAD_WARNINGS, List.copyOf(warnings));
                LOGGER.log(Level.WARNING, "Parquet column '%s': %s (uri=%s)".formatted(cm.getName(),
                        warning, aMeta.getTableURI()));
                out[i] = b._build();
            }
            return out;
        }


        @Override
        protected void addData2Column(List<Map<String, Object>> aRowSlice, int aColumnIndex,
                DataTableColumnMeta aMetaColumn, CachedDataTableColumn aDataColumn)
        {
            String colName = columnNames[aColumnIndex];
            DataValueType type = aMetaColumn.getType();

            int rowCount = aRowSlice.size();
            for (int ridx = 0; ridx < rowCount; ridx++)
            {
                Object val = aRowSlice.get(ridx).get(colName);

                if (val == null)
                {
                    // F-prov-15 (owner ruling: MIS is correct). A Parquet null carries no
                    // missing-value semantics of its own — the format has exactly one kind of
                    // null — so it maps to MissingValue.MIS, the stack-wide default for any
                    // source without its own flavours of missing. CSV, XLSX and DSJ do the same.
                    // The documented exception is R: RData/RDS distinguish NA, and the RDS
                    // provider maps that to MissingValue.NA (F-prov-13). Do not "improve" this
                    // into NA here — that would claim a distinction the Parquet file never made.
                    aDataColumn.addElement(MissingValue.MIS);
                }
                else if (val instanceof String str)
                {
                    // tri(non-null) never returns null (only tri(null) does); str is non-null
                    // here.
                    aDataColumn.addElement(Objects.requireNonNull(tri(str)));
                }
                else if (val instanceof Boolean boolVal)
                {
                    aDataColumn.addElement(boolVal);
                }
                else if (val instanceof BigDecimal bd)
                {
                    // F-E15: Parquet DECIMAL columns can carry values that exceed double
                    // precision. Lossy conversion silently corrupts identifiers / financial
                    // numbers. Verify round-trip and fail explicitly so the user knows to
                    // re-export as STRING.
                    //
                    // ⚠ This branch MUST come before the `instanceof Number` branch below:
                    // BigDecimal is itself a Number, so with the branches in the other order the
                    // `Number` arm silently swallows every BigDecimal and this guard never runs —
                    // measured 2026-09-12 against a real 29-integer-digit DECIMAL(38,9) fixture,
                    // which loaded as 1.2345678901234567E19 with no exception at all.
                    double d = bd.doubleValue();
                    if (BigDecimal.valueOf(d).compareTo(bd) != 0)
                    {
                        throw new UncheckedIOException(new IOException("DECIMAL column value " + bd
                                + " (column " + colName + " row " + ridx
                                + ") exceeds double precision and cannot be represented "
                                + "without loss. Convert column to STRING in source if precision "
                                + "must be preserved."));
                    }
                    aDataColumn.addElement(d);
                }
                else if (val instanceof Number num)
                {
                    if (type == DataValueType.LONG)
                    {
                        if (unsignedBitWidth[aColumnIndex] == 64 && num instanceof Long u64
                                && u64 < 0)
                        {
                            // F-prov-16 / CX-D44: Carpet hands a UINT_64 back as the raw bits in
                            // a signed Long, so a value above Long.MAX_VALUE arrives negative. No
                            // long holds it: MIS_ERROR, counted for the column's one warning
                            // (reconcileColumnLengths).
                            aDataColumn.addElement(MissingValue.MIS_ERROR);
                            uint64Overflow[aColumnIndex]++;
                        }
                        else
                        {
                            // F-prov-16 / PLAN-bugfix-uint64-as-long T2 review H1: Carpet hands a
                            // Parquet UINT_8 / UINT_16 / UINT_32 back as the raw two's-complement
                            // bits in a signed Byte / Short / Integer, so a value above the signed
                            // maximum reads back negative (uint8 200 read -56). Masking the
                            // sign-extended long to the column's width undoes that, as
                            // Byte / Short / Integer.toUnsignedLong would, whichever boxed type
                            // arrives; every such value fits a signed long, so this is lossless.
                            int bits = unsignedBitWidth[aColumnIndex];
                            long lv = bits > 0 && bits < 64 ? num.longValue() & ((1L << bits) - 1)
                                    : num.longValue();
                            aDataColumn.addElement(lv);
                        }
                    }
                    else
                    {
                        double dbl = num.doubleValue();
                        if (Double.isNaN(dbl))
                        {
                            // ⭐ A pandas / pyarrow NaN is a bare NaN, and a bare NaN is MIS
                            // (owner ruling E5, "NaN should get mis"; it read MIS_UNKNOWN until
                            // then). A NaN carrying a marker keeps it, any other payload is
                            // MIS_UNKNOWN (MissingValue.forNaN).
                            aDataColumn.addElement(MissingValue.forNaN(dbl));
                        }
                        else if (Double.isInfinite(dbl))
                        {
                            // Owner ruling B2-Q1 (2026-10-16, "yes MIS_ERROR"): an infinity is no
                            // real value, so it is stored as an error, never as a number (the
                            // CSV / XLSX / OSB / Dataset-JSON rule for a text infinity).
                            aDataColumn.addElement(MissingValue.MIS_ERROR);
                        }
                        else
                        {
                            aDataColumn.addElement(dbl);
                        }
                    }
                }
                else if (val instanceof LocalDate ld)
                {
                    // F-prov-08: SAS days since 1960-01-01 (not Unix epoch days), matching the
                    // SAS/XPT/CDT/XLSX providers; addMetaColumn attaches the SAS DATE format.
                    aDataColumn.addElement(toSasDays(ld));
                }
                else if (val instanceof LocalTime lt)
                {
                    // F-prov-08: SAS time — (fractional) seconds since midnight, not nanos;
                    // addMetaColumn attaches the SAS TIME format.
                    aDataColumn.addElement(lt.toNanoOfDay() / NANOS_PER_SECOND);
                }
                else if (val instanceof LocalDateTime ldt)
                {
                    // F-prov-09: SAS datetime — seconds since 1960-01-01 (UTC), matching the
                    // Instant branch so the two paths stay consistent. History: the original
                    // expression mixed microseconds-per-day with nanoseconds-of-day, producing
                    // meaningless numbers and overflowing for dates past ~2261; an interim fix
                    // encoded epoch nanos, which no format in the stack could render. See
                    // toSasSeconds for the precision trade-off.
                    aDataColumn.addElement(toSasSeconds(ldt.toInstant(ZoneOffset.UTC)));
                }
                else if (val instanceof Instant inst)
                {
                    // F-prov-09: SAS datetime seconds (previously epoch nanos); see toSasSeconds
                    // for the precision trade-off.
                    aDataColumn.addElement(toSasSeconds(inst));
                }
                else
                {
                    // Anything else as its text. (No Java enum gets here: the Map reader hands a
                    // Parquet ENUM column over as a String, read by the String arm above.)
                    // tri(non-null) never returns null; val.toString() is non-null.
                    aDataColumn.addElement(Objects.requireNonNull(tri(val.toString())));
                }
            }
        }
    }

}
