package net.cumba.datatable.testkit;

// OSS-IDENTITY datatable-testkit: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import net.cumba.datatable.AbstractDataTableColumn;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.ExMsgs;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.IDataTableColumn;
import net.cumba.datatable.values.DataValueDouble;
import net.cumba.datatable.values.DataValueLong;
import net.cumba.datatable.values.DataValueMissing;
import net.cumba.datatable.values.DataValueString;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * Builds a test {@link IDataTable} from a fluent column spec. Column data is String-based by
 * default. ⭐ Everything it hands back is <b>real</b> — no Mockito anywhere (owner 2026-09-28,
 * {@code PLAN-feature-mockito-free-mocktable}):
 *
 * <ul>
 * <li>the metadata is a {@link DataTableMeta} of {@link DataTableColumnMeta}s, exactly what a
 * loaded table carries ({@code PLAN-merged-evaluation-table} T1), so the table can be copied,
 * merged and resolved by name like any table;</li>
 * <li>the cells are the production cell classes — {@link DataValueString}, {@link DataValueLong},
 * {@link DataValueDouble}, {@link DataValueMissing} — so {@code getType()}, the text rendering, the
 * missing semantics and {@code equals} are the product's, not a stub's;</li>
 * <li>the table and its columns are a small immutable in-memory {@link IDataTable} /
 * {@link IDataTableColumn} that override <b>only the abstract methods</b> (plus the two views that
 * must serve one cell store, see {@link RealTable}); every other accessor is the interface default,
 * i.e. the same code a {@code ColumnCachedDataTable} runs. {@code MockTableBufferParityTest} in
 * {@code cumba-datatable-impl} pins that both answer alike, accessor by accessor.</li>
 * </ul>
 *
 * <p>
 * The name is kept for its 300+ call sites; "mock" is meant in the testing-vocabulary sense of a
 * hand-built fixture. The javadoc on the column methods records the traps the earlier,
 * Mockito-backed version fell into — each one was a stub answering something no real table answers,
 * which is exactly the class of defect a real table cannot have.
 * </p>
 *
 * <p>
 * Numeric columns can be added via {@link #colLong(String, Long...)} and
 * {@link #colDouble(String, Double...)}; the resulting cells return {@link DataValueType#LONG} /
 * {@link DataValueType#DOUBLE} from {@code getType()} and the boxed numeric from
 * {@code getValue()}. Used by Fix #19's polymorphic date comparison tests so the LHS dispatch sees
 * numeric SAS dates as numeric.
 * </p>
 */
public final class MockTable
{

    private final Map<String, String[]> columns = new LinkedHashMap<>();

    private final Map<String, Long[]> longColumns = new LinkedHashMap<>();

    private final Map<String, Double[]> doubleColumns = new LinkedHashMap<>();

    private final Map<String, String[]> sasMissingColumns = new LinkedHashMap<>();

    private final Map<String, String> colLabels = new LinkedHashMap<>();

    private final Map<String, Integer> colLengths = new LinkedHashMap<>();

    private final Map<String, String> colFormats = new LinkedHashMap<>();

    private @Nullable String tableName;

    private boolean caseInsensitiveColumns;

    private @Nullable String tableLabel;

    private @Nullable String tableUri;

    private final Map<String, Object> metaValues = new LinkedHashMap<>();

    /**
     * Starts an empty builder. At least one column must be added before {@code build()}, which
     * otherwise throws {@link IllegalStateException}.
     *
     * @return a new, empty builder
     */
    public static MockTable of()
    {
        return new MockTable();
    }


    /**
     * Creates an IDataTable with the given column names, each with a single empty-string row.
     * Useful for tests that only need column metadata.
     */
    public static IDataTable withColumns(String... columnNames)
    {
        MockTable mt = new MockTable();
        for (String name : columnNames)
        {
            mt.col(name, "");
        }
        return mt.build();
    }


    /**
     * Adds a character column. Its cells are {@link DataValueString}s: {@link DataValueType#STRING}
     * from {@code getType()}, the {@code String} verbatim from both {@code getValue()} and
     * {@code getValueAsString()}, and {@code getValueAsDouble()} always {@code NaN}, because
     * {@code DataValueString} — the cell every real character column hands back — overrides it with
     * a hard {@code return Double.NaN}.
     *
     * <p>
     * ⭐ A {@code null} entry models a <b>missing character cell</b>, which under the owner's
     * 2026-09-18 ruling is that cell's own {@link MissingValue}: a {@link DataValueMissing} of
     * {@link MissingValue#MIS}, so {@code isMissingOrInvalid() == true}, {@code getValue()} answers
     * {@code MIS}, {@code getValueAsString()} renders {@code "."} and {@code getType()} is
     * {@link DataValueType#MISSING} — the same cell {@link #colLong} and {@link #colSasMissing}
     * give for a {@code null}, and the same one
     * {@code DataValueSupport.getAsDataValue(null, STRING)} mints.
     * </p>
     *
     * <p>
     * ⛔ It is <b>not</b> the empty string. {@code ""} is a <em>present</em> value — a character
     * cell the source genuinely contained as blank — and stays {@code DataValueType#STRING},
     * non-missing. Write {@code ""} for that case and {@code null} for a missing one; the two are
     * distinguishable here precisely because they are distinguishable in the product.
     * </p>
     */
    public MockTable col(String name, String... values)
    {
        columns.put(name, values);
        return this;
    }


    /**
     * Adds a typed numeric column whose cells are {@link DataValueLong}s
     * ({@link DataValueType#LONG} from {@code getType()}). Fix #19 polymorphic-date tests use this
     * to trigger the numeric branch on the LHS.
     *
     * <p>
     * A {@code null} entry models a <b>missing numeric</b> exactly as a real buffer does:
     * {@code isMissingOrInvalid() == true}, {@code getValue()} answers {@link MissingValue#MIS},
     * {@code getValueAsString()} renders {@code "."} and {@code getValueAsDouble()} is {@code NaN}.
     * There is no separate "null but not missing" state, because a real typed buffer cannot
     * represent one &mdash; {@code DataBufferLong} stores a {@code MISSING_SENTINEL} and answers
     * {@code MissingValue.MIS}.
     * </p>
     */
    public MockTable colLong(String name, Long... values)
    {
        longColumns.put(name, values);
        return this;
    }


    /**
     * Adds a typed numeric column whose cells are {@link DataValueDouble}s
     * ({@link DataValueType#DOUBLE} from {@code getType()}). A {@code null} entry is a missing
     * numeric, with the same shape {@link #colLong} documents.
     *
     * <p>
     * ⚠ The value is <b>normalised exactly as a real double buffer stores it</b>
     * ({@link DataValueDouble#normalizeForStore(double)}): {@code -0.0} is stored as {@code 0.0},
     * and a bare {@code NaN} is a <em>missing</em> cell ({@code MissingValue.MIS}), never a present
     * {@code NaN}. The text rendering is the product's canonical one
     * ({@code DataValueSupport.toCleanText}): {@code 30.0} renders {@code "30"}, not
     * {@code "30.0"}.
     * </p>
     */
    public MockTable colDouble(String name, Double... values)
    {
        doubleColumns.put(name, values);
        return this;
    }


    /**
     * Adds a column whose {@code null} entries model a <b>real SAS missing marker</b>: they report
     * {@code isMissingOrInvalid() == true} <em>and</em> render as {@code "."} from
     * {@code getValueAsString()}, exactly as {@code DataValueMissing(MissingValue.MIS)} does.
     *
     * <p>
     * ⚑ <b>The hazard this method used to exist to route around is fixed at the root
     * (2026-09-01).</b> {@link #colLong}'s missing cell used to render {@code ""} &mdash; which is
     * also what a <em>fold</em> produces, so a fold and a non-fold were indistinguishable through
     * it and any such assertion was <b>vacuous</b>. That was not hypothetical: the grouped-key
     * lockstep test passed against deliberately broken code until it was moved onto this column
     * type. {@code colLong} / {@link #colDouble} now render {@code "."} and answer
     * {@code MissingValue.MIS} like a real numeric buffer, so <b>either</b> column type is safe for
     * fold detection. Kept, and the history kept with it, because a passing test is not evidence
     * the trap is gone.
     * </p>
     *
     * <p>
     * What still distinguishes this method is its <em>input</em>: it takes {@code String} values,
     * whereas {@link #colLong} takes boxed {@code Long}s. For a <b>missing</b> cell the two are
     * observationally identical.
     * </p>
     *
     * <p>
     * ⚑ <b>The column's TYPE follows its DATA (fixed 2026-09-02).</b> If every present value parses
     * as a {@code long} the column is {@link DataValueType#LONG} and present cells are
     * {@link DataValueLong}s; otherwise it is {@link DataValueType#STRING} and they are
     * {@link DataValueString}s. That is how a real table decides at load: a buffer is numeric or
     * character, never a {@code LONG} column handing back {@code String}s. It used to be exactly
     * that, and the consequence was a silent join failure &mdash; {@code KeyHashing.KeyMatcher}
     * compares keys with {@code Objects.equals}, and a {@code STRING} {@code "5"} does not equal a
     * {@code LONG} {@code 5L}. Pinned by
     * {@code MockTableTest.sasMissingNumericColumnJoinsAgainstAColLongColumn}.
     * </p>
     *
     * <p>
     * ⚠ A {@code LONG} column renders the <b>canonical</b> form of its value, as a real numeric
     * buffer does: {@code colSasMissing("K", "007")} answers {@code 7L} from {@code getValue()} and
     * {@code "7"} &mdash; not {@code "007"} &mdash; from {@code getValueAsString()}. Two rows
     * spelled {@code "007"} and {@code "7"} are one cell to an index, so they must not render
     * differently. A {@code STRING} column keeps the raw text verbatim.
     * </p>
     *
     * <p>
     * ⚠ A <b>missing</b> cell stays {@code MissingValue.MIS} rendering {@code "."} in BOTH cases,
     * numeric and character. That is deliberate and is the whole point of this column kind: it is
     * what makes a missing key distinguishable from a folded one. A character column in a real SAS
     * extract would carry {@code ""} there, and using that here would re-open the vacuous
     * fold-detection hazard described above.
     * </p>
     */
    public MockTable colSasMissing(String name, String... values)
    {
        sasMissingColumns.put(name, values);
        return this;
    }


    /**
     * Sets optional column metadata — declared label, length, and display format — for an existing
     * column. Used by the metadata-accessor ({@code var_*}) tests. A {@code null} label/format or a
     * non-positive length leaves the corresponding meta getter at its default (null / 0).
     */
    public MockTable colMeta(String name, String label, int length, String format)
    {
        if (label != null)
        {
            colLabels.put(name, label);
        }
        if (length > 0)
        {
            colLengths.put(name, length);
        }
        if (format != null)
        {
            colFormats.put(name, format);
        }
        return this;
    }


    /**
     * Sets the table name the built table's metadata reports; without it the name is {@code null}.
     *
     * @param name
     *            the table name
     * @return this builder
     */
    public MockTable name(String name)
    {
        this.tableName = name;
        return this;
    }


    /**
     * Makes the table's column names resolve case-insensitively — the real meta's
     * {@code columnNameCaseSensitive} flag {@code false}, which is what a loaded table carries by
     * default. Opt-in, so every existing test keeps the stricter exact-match lookup (the meta is
     * then built {@code columnNameCaseSensitive(true)}).
     */
    public MockTable caseInsensitiveColumnNames()
    {
        this.caseInsensitiveColumns = true;
        return this;
    }


    /**
     * Sets the table label the built table's metadata reports; without it the label is
     * {@code null}.
     *
     * @param label
     *            the table label
     * @return this builder
     */
    public MockTable label(String label)
    {
        this.tableLabel = label;
        return this;
    }


    /** Sets the dataset's source-file URI, backing {@code getMetaData().getTableURI()}. */
    public MockTable uri(String uri)
    {
        this.tableUri = uri;
        return this;
    }


    /** Sets a generic dataset-metadata value, backing {@code getMetaData().getMetaData(key)}. */
    public MockTable metaValue(String key, Object value)
    {
        this.metaValues.put(key, value);
        return this;
    }


    /**
     * Builds the table. ⚠ Columns are indexed by <b>KIND</b>, not by declaration order:
     * {@link #col} columns first, then {@link #colSasMissing}, {@link #colLong}, {@link #colDouble}
     * (insertion order within each kind) &mdash; pinned by
     * {@code MockTableTest.mixedColumnKindsAreIndexedByKIND_notByDeclarationOrder}. Everything the
     * builder holds is captured here, so a builder mutated after {@code build()} changes nothing in
     * an already-built table.
     *
     * @return an immutable in-memory table over real cells.
     * @throws IllegalStateException
     *             if no column was declared, or the columns are ragged (see
     *             {@link #adoptRowCount}).
     */
    public IDataTable build()
    {
        LinkedHashSet<String> colOrder = new LinkedHashSet<>();
        LinkedHashMap<String, IDataValue[]> dvByName = new LinkedHashMap<>();
        LinkedHashMap<String, DataValueType> colTypeByName = new LinkedHashMap<>();
        int rowCount = -1;

        for (Map.Entry<String, String[]> e : columns.entrySet())
        {
            String[] data = e.getValue();
            rowCount = adoptRowCount(rowCount, e.getKey(), data.length);
            IDataValue[] dvs = new IDataValue[data.length];
            for (int r = 0; r < data.length; r++)
            {
                dvs[r] = stringCell(data[r]);
            }
            colOrder.add(e.getKey());
            dvByName.put(e.getKey(), dvs);
            colTypeByName.put(e.getKey(), DataValueType.STRING);
        }
        for (Map.Entry<String, String[]> e : sasMissingColumns.entrySet())
        {
            String[] data = e.getValue();
            rowCount = adoptRowCount(rowCount, e.getKey(), data.length);
            // The column's TYPE follows its DATA, exactly as a real table decides at load: a
            // buffer is numeric or character, never a LONG column handing back Strings.
            DataValueType colType = allParseAsLong(data) ? DataValueType.LONG
                    : DataValueType.STRING;
            IDataValue[] dvs = new IDataValue[data.length];
            for (int r = 0; r < data.length; r++)
            {
                dvs[r] = sasMissingCell(data[r], colType);
            }
            colOrder.add(e.getKey());
            dvByName.put(e.getKey(), dvs);
            colTypeByName.put(e.getKey(), colType);
        }
        for (Map.Entry<String, Long[]> e : longColumns.entrySet())
        {
            Long[] data = e.getValue();
            rowCount = adoptRowCount(rowCount, e.getKey(), data.length);
            IDataValue[] dvs = new IDataValue[data.length];
            for (int r = 0; r < data.length; r++)
            {
                dvs[r] = numericCell(data[r], DataValueType.LONG);
            }
            colOrder.add(e.getKey());
            dvByName.put(e.getKey(), dvs);
            colTypeByName.put(e.getKey(), DataValueType.LONG);
        }
        for (Map.Entry<String, Double[]> e : doubleColumns.entrySet())
        {
            Double[] data = e.getValue();
            rowCount = adoptRowCount(rowCount, e.getKey(), data.length);
            IDataValue[] dvs = new IDataValue[data.length];
            for (int r = 0; r < data.length; r++)
            {
                dvs[r] = numericCell(data[r], DataValueType.DOUBLE);
            }
            colOrder.add(e.getKey());
            dvByName.put(e.getKey(), dvs);
            colTypeByName.put(e.getKey(), DataValueType.DOUBLE);
        }

        if (colOrder.isEmpty())
        {
            throw new IllegalStateException("Need at least one column");
        }
        String[] colNames = colOrder.toArray(String[]::new);

        // ⭐ REAL metadata (PLAN-merged-evaluation-table T1). The column and table metas are the
        // datatable's own DataTableColumnMeta / DataTableMeta, so the whole by-name family
        // (getColumnIndex, getOptionalColumn, the contains*Column defaults, getAllColumns,
        // getColumns(...)) answers by construction exactly as for a loaded table, and a merged
        // view can COPY them. Name lookup keeps this builder's contract: exact unless
        // caseInsensitiveColumnNames() (the real meta's columnNameCaseSensitive flag).
        DataTableColumnMeta[] colMetaArr = new DataTableColumnMeta[colNames.length];
        RealColumn[] cols = new RealColumn[colNames.length];
        for (int c = 0; c < colNames.length; c++)
        {
            String colName = colNames[c];
            Integer declaredLen = colLengths.get(colName);
            colMetaArr[c] = DataTableColumnMeta.builder().index(c).name(colName)
                    .label(colLabels.get(colName))
                    .type(java.util.Objects.requireNonNull(colTypeByName.get(colName)))
                    .length(declaredLen != null ? declaredLen : 0)
                    .displayFormat(colFormats.get(colName)).build();
            cols[c] = new RealColumn(c, java.util.Objects.requireNonNull(dvByName.get(colName)));
        }
        DataTableMeta.DataTableMetaBuilder metaBuilder = DataTableMeta.builder().name(tableName)
                .label(tableLabel).columns(colMetaArr).rowCount(rowCount).totalRowCount(rowCount)
                .columnNameCaseSensitive(!caseInsensitiveColumns)
                .tableURI(tableUri == null ? null : java.net.URI.create(tableUri));
        metaValues.forEach(metaBuilder::addMetaData);
        DataTableMeta meta = metaBuilder.build();

        return new RealTable(meta, rowCount, cols);
    }

    // ---- the cells: the production classes, nothing else ------------------------------------


    /** A character cell: {@link DataValueString}, or the {@code MIS} missing for a {@code null}. */
    private static IDataValue stringCell(@Nullable String aRaw)
    {
        return aRaw == null ? new DataValueMissing(MissingValue.MIS) : new DataValueString(aRaw);
    }


    /**
     * A numeric cell. A {@code null} is the {@code MIS} missing. A LONG is a {@link DataValueLong}.
     * A DOUBLE is normalised exactly as {@code DataBufferDouble} stores it
     * ({@link DataValueDouble#normalizeForStore}): {@code -0.0} becomes {@code 0.0}; a bare
     * {@code NaN} is {@code MIS}; a NaN whose payload names a missing code is that
     * {@link DataValueMissing}. ⛔ A NaN whose payload names <em>no</em> missing code is
     * <b>rejected</b>: measured 2026-10-22 (review round 1, L2), a production double column answers
     * the raw {@code NaN} from {@code getValue} but a {@code MISSING}-typed cell from
     * {@code getDataValue} for it, and no single cell object can model two answers &mdash; a
     * fixture that picked one would silently pin half of the product. Pass {@code Double.NaN}
     * (bare, i.e. {@code MIS}) or a {@code MissingValue}'s own payload ({@code mv.asDouble()}).
     */
    private static IDataValue numericCell(@Nullable Number aRaw, DataValueType aType)
    {
        if (aRaw == null)
        {
            return new DataValueMissing(MissingValue.MIS);
        }
        if (aType == DataValueType.LONG)
        {
            return new DataValueLong(aRaw.longValue());
        }
        double d = DataValueDouble.normalizeForStore(aRaw.doubleValue());
        if (!Double.isNaN(d))
        {
            return new DataValueDouble(d);
        }
        MissingValue mv = MissingValue.forValue(d, null);
        if (mv == null)
        {
            throw new IllegalArgumentException("colDouble: the NaN with payload bits 0x"
                    + Long.toHexString(Double.doubleToRawLongBits(d))
                    + " names no MissingValue code and is not accepted: a production double"
                    + " column answers the raw NaN from getValue but a missing cell from"
                    + " getDataValue for it, so no single cell can model it. Pass Double.NaN"
                    + " (bare, = MIS) or a MissingValue's own payload (mv.asDouble()).");
        }
        return new DataValueMissing(mv);
    }


    /**
     * A {@link #colSasMissing} cell: the {@code MIS} missing for a {@code null}; a
     * {@link DataValueLong} (canonical rendering) in a LONG column, the verbatim
     * {@link DataValueString} in a STRING one. {@code allParseAsLong} classified the column, so the
     * parse cannot fail here.
     */
    private static IDataValue sasMissingCell(@Nullable String aRaw, DataValueType aColType)
    {
        if (aRaw == null)
        {
            return new DataValueMissing(MissingValue.MIS);
        }
        return aColType == DataValueType.LONG ? new DataValueLong(Long.parseLong(aRaw))
                : new DataValueString(aRaw);
    }


    /**
     * Adopts the row count of the first column declared, and <b>rejects a ragged table</b>: every
     * column must carry the same number of values.
     *
     * <p>
     * ⚠⚠ <b>Not because a real table cannot be ragged &mdash; it can.</b>
     * {@code ColumnCachedDataTable}'s constructor does no length validation, its
     * {@code getRowCount()} answers <em>column 0's</em> count, and
     * {@code CachedDataTableColumn.setTableRowCount(long)} exists precisely to raise a short
     * column, after which its short-buffer arms serve {@code MissingValue.MIS_ERROR}. So
     * production's answer to ragged input is <b>pad and serve MIS_ERROR</b>. A <em>fixture</em>
     * must not do that: the rows come from a literal the test author wrote, so quietly dropping one
     * makes the test assert over data it did not declare. Until 2026-09-11 exactly that happened: a
     * <em>longer</em> later column was silently <b>truncated</b>, and it hid a stray second value
     * in a downstream rule test for as long as that test existed.
     * </p>
     *
     * @param aRowCount
     *            the count adopted so far, or {@code -1} before any column has been seen.
     * @param aColumnName
     *            the column being added, named in the failure message.
     * @param aLength
     *            that column's number of values.
     * @return the table's row count.
     * @throws IllegalStateException
     *             if this column's length disagrees with the count already adopted.
     */
    private static int adoptRowCount(int aRowCount, String aColumnName, int aLength)
    {
        if (aRowCount < 0)
        {
            return aLength;
        }
        if (aLength != aRowCount)
        {
            throw new IllegalStateException("Ragged MockTable: column '" + aColumnName + "' has "
                    + aLength + " values but the table already has " + aRowCount
                    + " rows. Every column of a FIXTURE must carry the same number of values:"
                    + " a real table pads a short column and serves MissingValue.MIS_ERROR, but"
                    + " here the values are a literal the test wrote, and silently dropping one"
                    + " makes the test assert over data it did not declare.");
        }
        return aRowCount;
    }


    /**
     * True when every <em>present</em> value of a {@link #colSasMissing} column parses as a
     * {@code long}, i.e. the column is numeric. An all-missing column counts as numeric, matching
     * the SAS {@code .} marker this column kind exists to model.
     */
    private static boolean allParseAsLong(String[] aValues)
    {
        for (String v : aValues)
        {
            if (v == null)
            {
                continue;
            }
            try
            {
                Long.parseLong(v);
            }
            catch (NumberFormatException _)
            {
                return false;
            }
        }
        return true;
    }

    // ---- the table: the abstract methods, every default inherited --------------------------

    /**
     * One column over its real cells. Exactly the three abstract methods of
     * {@link IDataTableColumn}; {@code hashCodeAt}, {@code isMissingOrNull},
     * {@code isEmptyOrMissing}, the stream and list views are the interface defaults over
     * {@link #getValue}, i.e. the code a production column runs. An out-of-range row throws with
     * the production message ({@link ExMsgs#indexOutOfBounds}), as
     * {@code CachedDataTableColumn.ensureValidRow} does.
     */
    private static final class RealColumn extends AbstractDataTableColumn
    {

        private final IDataValue[] cells;

        RealColumn(int aIndex, IDataValue[] aCells)
        {
            super(aIndex);
            cells = aCells;
        }


        private IDataValue cell(long aRow)
        {
            if (aRow < 0 || aRow >= cells.length)
            {
                throw new IndexOutOfBoundsException(
                        ExMsgs.indexOutOfBounds("row", aRow, 0, cells.length));
            }
            return cells[(int) aRow];
        }


        @Override
        public long getRowCount()
        {
            return cells.length;
        }


        /** The raw stored object: the {@code MissingValue} enum for a missing cell, as a buffer. */
        @Override
        public @Nullable Object getValue(long aRow)
        {
            return cell(aRow).getValue();
        }


        @Override
        public IDataValue getDataValue(long aRow)
        {
            return cell(aRow);
        }
    }


    /**
     * The table. The three abstract methods of {@link IDataTable} plus two overrides that keep
     * <b>both views on one cell store</b>: {@link #getDataValue(long, int)} hands back the column's
     * stored cell (the interface default would re-wrap the raw value through
     * {@code DataValueSupport.getAsDataValue}, an equal but different object), and
     * {@link #getColumn(int)} hands back the one {@link RealColumn} built for that index (the
     * default would mint a fresh delegating view per call). Everything else &mdash; the by-name
     * family through the real meta, {@code hashCodeAt}, the blankness fast paths,
     * {@code isSupplied}, {@code getColumnContent}, {@code getRealRowIndex}, the rows and streams
     * &mdash; is the interface default.
     *
     * <p>
     * Bounds follow {@code ColumnCachedDataTable} to the letter: the table view checks the <b>row
     * first</b> against the table's row count, then the column, each with the production message
     * ({@link ExMsgs#indexOutOfBounds}); {@code getColumn(int)} checks the column. Immutable after
     * {@code build()}, so concurrent readers share nothing mutable.
     * </p>
     */
    private static final class RealTable implements IDataTable
    {

        private final DataTableMeta meta;

        private final long rowCount;

        private final RealColumn[] columns;

        RealTable(DataTableMeta aMeta, long aRowCount, RealColumn[] aColumns)
        {
            meta = aMeta;
            rowCount = aRowCount;
            columns = aColumns;
        }


        private RealColumn column(int aColumn)
        {
            if (aColumn < 0 || aColumn >= columns.length)
            {
                throw new IndexOutOfBoundsException(
                        ExMsgs.indexOutOfBounds("column", aColumn, 0, columns.length));
            }
            return columns[aColumn];
        }


        private void checkRow(long aRow)
        {
            if (aRow < 0 || aRow >= rowCount)
            {
                throw new IndexOutOfBoundsException(
                        ExMsgs.indexOutOfBounds("row", aRow, 0, rowCount));
            }
        }


        @Override
        public DataTableMeta getMetaData()
        {
            return meta;
        }


        @Override
        public long getRowCount()
        {
            return rowCount;
        }


        @Override
        public @Nullable Object getValue(long aRow, int aColumn)
        {
            checkRow(aRow);
            return column(aColumn).getValue(aRow);
        }


        @Override
        public IDataValue getDataValue(long aRow, int aColumn)
        {
            checkRow(aRow);
            return column(aColumn).getDataValue(aRow);
        }


        @Override
        public IDataTableColumn getColumn(int aColumn)
        {
            return column(aColumn);
        }
    }

}
