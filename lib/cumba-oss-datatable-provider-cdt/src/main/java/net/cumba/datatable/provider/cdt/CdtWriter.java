package net.cumba.datatable.provider.cdt;

// OSS-IDENTITY datatable-column-meta: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Locale;
import java.util.Set;

import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.IDataTableColumnMeta;
import net.cumba.datatable.formats.DisplayFormatCategory;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import net.cumba.datatable.values.TemporalOrigin;

import org.jspecify.annotations.Nullable;

/**
 * Serialises an {@link IDataTable} (or several of them) back to the {@code .cdt} text format parsed
 * by {@link CdtParser}.
 *
 * <p>
 * Every dataset block written by this class is closed with its opening fence line so appending
 * another dataset only requires opening the file for append and calling
 * {@link #writeDataset(IDataTable, String, String, String, Writer)} again.
 * </p>
 */
public final class CdtWriter
{

    private static final System.Logger LOGGER = System.getLogger(CdtWriter.class.getName());

    /** The fence used to open and close every data block. */
    public static final String FENCE = CdtFence.DEFAULT;

    /**
     * The dataset-level identifiers that are carried whatever their capitalisation (owner ruling
     * Q31 ⓑ, 2026-10-12: <i>"agree to b, but might already be closed."</i>): the Dataset-JSON
     * document identifiers - {@code datasetJSONVersion} and the four OIDs - which the Dataset-JSON
     * loader puts on a table and which are data, not presentation. Lower case; matched ignoring
     * case (names match case-insensitively, owner 2026-09-28), written in the key's own spelling.
     */
    private static final Set<String> CARRIED_IDENTIFIERS = Set.of("datasetjsonversion", "fileoid",
            "studyoid", "metadataversionoid", "itemgroupoid");

    private CdtWriter()
    {
    }


    /**
     * Write the given table to {@code aPath}, overwriting any existing content. The dataset name is
     * taken from {@code aTable.getMetaData().getName()}.
     */
    public static void write(IDataTable aTable, Path aPath) throws IOException
    {
        write(aTable, null, null, null, aPath, false);
    }


    /**
     * Write or append the given table to {@code aPath}.
     *
     * @param aTable
     *            the table to serialise.
     * @param aDatasetName
     *            the dataset name; {@code null} falls back to the table's name.
     * @param aDatasetLabel
     *            the dataset label; {@code null} or blank falls back to the table's label (written
     *            {@code label=""} when it is itself blank).
     * @param aDatasetClass
     *            the dataset class attribute; {@code null} to omit.
     * @param aPath
     *            the target path.
     * @param aAppend
     *            when {@code true} and the file already exists, append as an additional dataset
     *            block instead of replacing the file.
     */
    public static void write(IDataTable aTable, @Nullable String aDatasetName,
            @Nullable String aDatasetLabel, @Nullable String aDatasetClass, Path aPath,
            boolean aAppend)
        throws IOException
    {
        StandardOpenOption[] opts;
        boolean appending = aAppend && Files.exists(aPath);
        if (appending)
        {
            opts = new StandardOpenOption[]
            {
                    StandardOpenOption.WRITE, StandardOpenOption.APPEND
            };
        }
        else
        {
            opts = new StandardOpenOption[]
            {
                    StandardOpenOption.WRITE, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING
            };
        }

        try (Writer w = Files.newBufferedWriter(aPath, StandardCharsets.UTF_8, opts))
        {
            if (appending)
            {
                // Separate the appended block from the previous one with a blank line
                // so the result is visually clean. The parser tolerates blank lines
                // between blocks.
                w.write('\n');
            }
            writeDataset(aTable, aDatasetName, aDatasetLabel, aDatasetClass, w);
        }
    }


    /**
     * Serialise the given table to a string in {@code .cdt} format.
     */
    public static String toString(IDataTable aTable)
    {
        StringBuilder sb = new StringBuilder(256);
        try
        {
            writeDataset(aTable, null, null, null, sb);
        }
        catch (IOException ex)
        {
            // NOT unreachable: StringBuilder.append itself never throws, but writeDataset also
            // raises IOException from its own validation (checkNoControlChars, the date range
            // checks, the header line-break check) independent of the Appendable. toString() has no
            // checked-exception outlet, so those deliberate export failures surface here as an
            // unchecked wrapper instead.
            throw new IllegalStateException(ex);
        }
        return sb.toString();
    }


    /**
     * Write one dataset block to the given {@link Appendable}. The block ends with a closing fence
     * line.
     */
    public static void writeDataset(IDataTable aTable, @Nullable String aDatasetName,
            @Nullable String aDatasetLabel, @Nullable String aDatasetClass, Appendable aOut)
        throws IOException
    {
        DataTableMeta meta = aTable.getMetaData();
        String name = firstNonBlank(aDatasetName, meta.getName(), "DATA");
        // G-208: a blank override means "no override" (CdtTableExporter passes nullIfBlank), but a
        // blank METADATA label is kept, so the header can write it label="".
        String label = aDatasetLabel != null && !aDatasetLabel.isBlank() ? aDatasetLabel
                : meta.getLabel();
        String klass = firstNonBlank(aDatasetClass, asString(meta.getMetaData("class")));

        CdtKind[] kinds = columnKinds(aTable, meta);
        writeDatasetHeader(aOut, name, label, klass, meta);
        writeColumns(aOut, meta, kinds);
        aOut.append(FENCE).append('\n');
        writeRows(aOut, aTable, meta, kinds);
        aOut.append(FENCE).append('\n');
    }

    // ---- header / columns / rows --------------------------------------------------


    private static void writeDatasetHeader(Appendable aOut, @Nullable String aName,
            @Nullable String aLabel, @Nullable String aClass, DataTableMeta aMeta)
        throws IOException
    {
        aOut.append("dataset ").append(safeIdent(aName));
        appendLabel(aOut, aLabel, aName);
        if (aClass != null && !aClass.isBlank())
        {
            aOut.append(" class=").append(quoteIfNeeded(aClass));
        }
        // Forward dataset-level metadata keys as key=value header attrs so they round-trip
        // through CdtLoader, per the README's "any other key=value pair is stored on the dataset
        // for round-trip". Skip built-ins already emitted above, column-qualified keys (contain
        // '.'), and the presentation keys the SAS / Dataset-JSON loaders introduce — the engine
        // does not read those and emitting them wastes ~10x the file size on large fixtures.
        //
        // Q31: presentation keys are recognised by a CAPITALISED FIRST character, not by
        // containing a capital anywhere. The old test dropped every key with an uppercase letter
        // in it, so a hand-authored `dataset DM studyOID=CDISC01` silently lost studyOID on
        // write-back, and so did fileOID, itemGroupOID, metaDataVersionOID and
        // datasetJSONVersion — Dataset-JSON document identifiers, not presentation. The first
        // character separates them from what the filter is actually aimed at: every presentation
        // key in the stack is PascalCase or spaced (Comment, Structure, Purpose, Standard, Class,
        // SASDatasetName, Compression, "Row Length"), and the engine-read keys are snake_case
        // (file_format, dataset_size, transport_version) or reach the engine under a snake-case
        // name (Encoding / EncodingSource as extract_metadata("encoding") / ("encoding_source")),
        // and the round-trip identifiers are camelCase - and, whatever their capitalisation,
        // carried when listed in CARRIED_IDENTIFIERS (Q31 ⓑ: StudyOID survives, Comment does
        // not; see isPresentationKey). The decode-charset pair MUST stay skipped:
        // CdtTableBuilder lets a declared Encoding attribute win, so writing it would make a
        // sas7bdat exported to CDT claim windows-1252 when read back (CdtWriterEncodingKeysTest).
        for (String key : aMeta.getMetaDataKeys())
        {
            if (key == null || "class".equals(key) || "label".equals(key)
                    || "dataset_class".equals(key) || key.indexOf('.') >= 0
                    || isPresentationKey(key))
            {
                continue;
            }
            Object val = aMeta.getMetaData(key);
            if (val == null)
            {
                continue;
            }
            aOut.append(' ').append(safeIdent(key)).append('=')
                    .append(quoteIfNeeded(val.toString()));
        }
        aOut.append('\n');
    }


    /**
     * The {@code label=} attribute of a dataset or column header (G-208): an absent label and a
     * label equal to the name write nothing (the loader's default — the name — reproduces both); a
     * blank label writes {@code label=""} (left out, the loader would default it to the name, and a
     * whitespace-only label reads back as {@code ""} anyway); any other label is written quoted as
     * needed. A label made only of line breaks is blank too, but it is not the empty label — it is
     * text a {@code .cdt} line cannot carry (the parser splits on {@code \R}), so it meets
     * {@link #quoteIfNeeded}'s refusal (terminal review R-DT L1 / LOW-2 of
     * {@code PLAN-corej-landing-engine-gaps}).
     */
    private static void appendLabel(Appendable aOut, @Nullable String aLabel,
            @Nullable String aName)
        throws IOException
    {
        if (aLabel == null || aLabel.equals(aName))
        {
            return;
        }
        boolean emptyLabel = aLabel.isBlank() && aLabel.chars().noneMatch(CdtWriter::isLineBreak);
        aOut.append(" label=").append(emptyLabel ? "\"\"" : quoteIfNeeded(aLabel));
    }


    private static void writeColumns(Appendable aOut, DataTableMeta aMeta, CdtKind[] aKinds)
        throws IOException
    {
        DataTableColumnMeta[] cols = aMeta.getColumns();
        for (int i = 0; i < cols.length; i++)
        {
            DataTableColumnMeta c = cols[i];
            aOut.append("col ").append(safeIdent(c.getName()));

            CdtKind kind = aKinds[i];
            if (c.getType() != null)
            {
                aOut.append(" type=").append(kind.token());
            }

            appendLabel(aOut, c.getLabel(), c.getName());

            int length = c.getLength();
            if (length > 0)
            {
                aOut.append(" length=").append(Integer.toString(length));
            }

            String fmt = c.getDisplayFormat();
            if (fmt != null && !fmt.isBlank())
            {
                aOut.append(" format=").append(quoteIfNeeded(fmt));
            }

            String nativeType = c.getNativeType();
            if (nativeType != null && !nativeType.isBlank() && !nativeType.equals(kind.token()))
            {
                aOut.append(" nativeType=").append(quoteIfNeeded(nativeType));
            }

            // Emit every custom metadata entry as a generic key=value attribute.
            // Codelist (stored under COLUMN_META_CODELIST) comes out here too.
            // F-prov-cdt-04: route the key through safeIdent, matching writeDatasetHeader's own
            // hygiene - a key is data too, and one containing whitespace or '=' would otherwise
            // tokenize back into something other than the key it started as.
            // The load-time annotations are skipped: the two format flags describe the format
            // catalog of the table as loaded (PLAN-unavailable-display-format-highlight D5) and
            // the .catalog.* keys the standard catalog of the library as opened
            // (PLAN-feature-library-open-options R3b) - the written file carries neither, and a
            // reader would otherwise get them back as live values.
            for (String key : c.getMetaDataKeys())
            {
                Object val = c.getMetaData(key);
                if (val == null || IDataTableColumnMeta.isLoadTimeAnnotation(key))
                {
                    continue;
                }
                aOut.append(' ').append(safeIdent(key)).append('=')
                        .append(quoteIfNeeded(val.toString()));
            }

            aOut.append('\n');
        }
    }


    private static void writeRows(Appendable aOut, IDataTable aTable, DataTableMeta aMeta,
            CdtKind[] aKinds)
        throws IOException
    {
        int colCount = aMeta.getColumnCount();
        long rowCount = aTable.getRowCount();
        // One warning per column whose NaN / infinity cells the format cannot spell (a date, time
        // or date-time column): set on the column's first such cell.
        boolean[] nonFiniteWarned = new boolean[colCount];
        for (long r = 0; r < rowCount; r++)
        {
            StringBuilder row = new StringBuilder(64);
            for (int c = 0; c < colCount; c++)
            {
                if (c > 0)
                {
                    row.append(" | ");
                }
                Object raw = extractRaw(aTable.getValue(r, c));
                if (!nonFiniteWarned[c] && raw instanceof MissingValue mv && isNonFiniteKind(mv)
                        && isTemporal(aKinds[c]))
                {
                    nonFiniteWarned[c] = true;
                    LOGGER.log(System.Logger.Level.WARNING,
                            "CDT export: column {0} holds NaN or infinity values, which a {1} "
                                    + "column cannot hold; they are written as the missing value "
                                    + "\".\" (first at row {2})",
                            aMeta.getColumn(c).getName(), aKinds[c], Long.toString(r));
                }
                String rendered = renderValue(raw, aKinds[c], r, aMeta.getColumn(c).getName());
                // A MissingValue renders as its bare sentinel (".", "._", ".A"...) and must NOT be
                // quoted - quoting it is exactly how it would read back as a literal dot. Every
                // other value goes through quoteFieldIfNeeded, which quotes a literal that happens
                // to be sentinel-shaped.
                row.append(raw instanceof MissingValue ? rendered : quoteFieldIfNeeded(rendered));
            }
            // F-prov-cdt-02: CdtParser.parseAll splits on line breaks and skips blank lines, so a
            // single-column row whose one field renders empty (whose rendered "row" text is "",
            // since there is no second field to add a " | " separator) would be written as an
            // indistinguishable blank line and silently vanish on read. A multi-column row always
            // contains at least one " | " separator, so it is never blank and needs no marker.
            //
            // The marker used to be the "." row sentinel. It cannot be, since 2026-09-17: "." now
            // means MissingValue.MIS in every column type, so writing it for an EMPTY STRING char
            // cell would turn "" into missing on read - a round-trip corruption. The quoted empty
            // field says "one field, empty" without claiming anything about missingness, and a
            // genuinely missing single-column cell needs no special case at all: it renders as its
            // own bare sentinel, which is already a non-blank line.
            if (colCount == 1 && row.length() == 0)
            {
                aOut.append("\"\"\n");
            }
            else
            {
                aOut.append(row).append('\n');
            }
        }
    }


    /**
     * Quote a rendered data field when needed so the parser can recover the exact characters: any
     * field that begins with whitespace, contains {@code |}, contains {@code "} or {@code \}, is
     * shaped like a missing sentinel ({@code .}, {@code ._}, {@code .A}..{@code .Z}), or is itself
     * a fence line (three or more dashes and nothing else) is wrapped in double quotes with
     * backslash escaping.
     *
     * <p>
     * F-prov-cdt-03: the fence check matters only for a single-column table, where the rendered
     * data line for that field IS the whole line with no {@code " | "} separator to disambiguate
     * it. Left unquoted, a literal {@code ---} (or any run of three-plus dashes) value would be
     * indistinguishable from - and read back as - the fence that closes the data block.
     * </p>
     */
    private static String quoteFieldIfNeeded(String aValue)
    {
        if (aValue.isEmpty())
        {
            return "";
        }
        boolean needQuote = CdtValues.isMissingSentinel(aValue) || CdtFence.isFence(aValue);
        if (!needQuote)
        {
            char first = aValue.charAt(0);
            // First-column line starts: `#` is a comment, `|` would split early.
            // Quoting any leading-`#` / leading-`|` value keeps round-trip safe
            // regardless of the column's position.
            if (Character.isWhitespace(first) || first == '#' || first == '|')
            {
                needQuote = true;
            }
        }
        if (!needQuote)
        {
            for (int i = 0; i < aValue.length(); i++)
            {
                char ch = aValue.charAt(i);
                if (ch == '|' || ch == '"' || ch == '\\')
                {
                    needQuote = true;
                    break;
                }
            }
        }
        if (!needQuote)
        {
            return aValue;
        }
        String esc = aValue.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + esc + "\"";
    }


    private static @Nullable Object extractRaw(@Nullable Object aValue)
    {
        if (aValue == null)
        {
            return null;
        }
        if (aValue instanceof MissingValue)
        {
            // Kept, not flattened to null: which missing it is, is data. renderValue turns it into
            // the .cdt sentinel that reads back as the same constant.
            return aValue;
        }
        if (aValue instanceof IDataValue dv)
        {
            if (dv.isMissingOrInvalid())
            {
                Object wrapped = dv.getValue();
                return wrapped instanceof MissingValue ? wrapped : null;
            }
            return dv.getValue();
        }
        return aValue;
    }

    // ---- value rendering ----------------------------------------------------------


    private static String renderValue(@Nullable Object aValue, CdtKind aKind, long aRowIdx,
            String aColName)
        throws IOException
    {
        if (aValue == null)
        {
            return "";
        }
        if (aValue instanceof MissingValue mv)
        {
            return renderMissing(mv, aKind);
        }
        return switch (aKind)
        {
        case DATE -> renderDate(aValue, aRowIdx, aColName);
        case TIME -> renderTime(aValue, aRowIdx, aColName);
        case DATETIME -> renderDateTime(aValue, aRowIdx, aColName);
        case NUM -> renderNumber(aValue);
        case CHAR -> checkNoControlChars(aValue.toString(), aRowIdx, aColName);
        };
    }


    /**
     * Render a missing value as the {@code .cdt} text that reads back as the same constant: its own
     * display string for the 28 SAS forms ({@code .}, {@code ._}, {@code .A}..{@code .Z}), and
     * &mdash; in a <b>Num</b> column only &mdash; the unquoted token {@code NaN}, {@code -Inf} or
     * {@code Inf} for {@link MissingValue#NAN}, {@link MissingValue#NEG_INF} and
     * {@link MissingValue#POS_INF}, which the reader's Num arm reads back as the kind (owner
     * rulings IF-D4, 2026-11-15, and PLAN-feature-infinity-missing-values IF-C7).
     *
     * <p>
     * Everywhere else those three degrade to the generic {@code .}: in a <b>Char</b> column a token
     * would read back as text, and the <b>Date / Time / DateTime</b> arms read no token at all
     * &mdash; one there would fail the whole file on load (the writer warns once per such column,
     * {@code writeRows}).
     * </p>
     *
     * <p>
     * The format has no spelling for the other non-SAS constants {@link MissingValue#NA},
     * {@code None}, {@code pd.NA}, {@code pd.NaT}, {@code <UKN>} and {@code <ERR>}, and must not
     * borrow their display strings: {@code NA} is a legitimate CDISC null-flavour <em>value</em> in
     * character data, so writing it would turn a missing cell into a real one. They degrade to the
     * generic {@code .} — the flavour is lost, the missingness is not. Before this method existed
     * every one of them, SAS forms included, was written as a blank field, which on a character
     * column silently became the empty string.
     * </p>
     */
    private static String renderMissing(MissingValue aValue, CdtKind aKind)
    {
        String text = aValue.getDisplayString();
        if (aKind == CdtKind.NUM && isNonFiniteKind(aValue))
        {
            return text;
        }
        return CdtValues.isMissingSentinel(text) ? text : MissingValue.MIS.getDisplayString();
    }


    /** Whether the constant is one of the three kinds a Num column spells as a token. */
    private static boolean isNonFiniteKind(MissingValue aValue)
    {
        return aValue == MissingValue.NAN || aValue == MissingValue.NEG_INF
                || aValue == MissingValue.POS_INF;
    }


    private static boolean isTemporal(CdtKind aKind)
    {
        return aKind == CdtKind.DATE || aKind == CdtKind.TIME || aKind == CdtKind.DATETIME;
    }


    /**
     * CDT is a line-oriented format: row terminators are line breaks, and the parser splits the
     * file on {@code \R} (CR, LF, VT, FF, NEL, LS, PS — {@link CdtDocument#isLineBreak}). A CHAR
     * field holding any of them cannot round-trip — a single-column cell would read back as two
     * rows, silently — so the writer rejects it rather than producing corrupt output (fold 3 LOW-A
     * of {@code PLAN-corej-landing-engine-gaps}: CR / LF only before).
     */
    private static String checkNoControlChars(String aValue, long aRowIdx, String aColName)
        throws IOException
    {
        for (int i = 0; i < aValue.length(); i++)
        {
            char ch = aValue.charAt(i);
            if (isLineBreak(ch))
            {
                throw new IOException(
                        "CDT export: row %d column %s contains a line break (U+%04X). CDT format does not support multiline cells."
                                .formatted(aRowIdx, aColName, (int) ch));
            }
        }
        return aValue;
    }


    private static String renderDate(Object aValue, long aRowIdx, String aColName)
        throws IOException
    {
        if (aValue instanceof Number n)
        {
            // F-prov-cdt-05: mirrors F-prov-04 (renderTime) - an out-of-range value (e.g. a
            // corrupt or type-confused source feeding a value far outside any real SAS date) must
            // not escape as an unchecked DateTimeException. LocalDate's representable range is
            // roughly +/-365 million years; nothing legitimate reaches it.
            try
            {
                LocalDate d = TemporalOrigin.toLocalDate(n.longValue());
                return d.format(CdtValues.DATE_FMT);
            }
            catch (DateTimeException ex)
            {
                throw new IOException(("CDT export: row %d column %s holds the DATE value %s "
                        + "which is outside the representable date range: %s").formatted(aRowIdx,
                                aColName, aValue, ex.getMessage()),
                        ex);
            }
        }
        return aValue.toString();
    }


    private static String renderTime(Object aValue, long aRowIdx, String aColName)
        throws IOException
    {
        if (aValue instanceof Number n)
        {
            long seconds = n.longValue();
            // F-prov-04: a SAS TIME value is not constrained to [0, 86400) - elapsed times
            // beyond 24 h and negative durations are legal in SAS, but the CDT Time field
            // (HH:mm:ss) cannot represent them. The old "h % 24" silently discarded whole
            // days, and a negative value escaped as an unchecked DateTimeException; both
            // cases are refused explicitly instead, the same way checkNoControlChars
            // refuses a CR/LF.
            if (seconds < 0 || seconds >= 86400)
            {
                throw new IOException(
                        "CDT export: row %d column %s holds the TIME value %s which is outside the representable range [0, 86400) seconds. CDT Time fields cannot represent negative times or times of 24 hours and more."
                                .formatted(aRowIdx, aColName, aValue));
            }
            int h = (int) (seconds / 3600);
            int rem = (int) (seconds - h * 3600L);
            int m = rem / 60;
            int s = rem - m * 60;
            return LocalTime.of(h, m, s).format(CdtValues.TIME_FMT);
        }
        return aValue.toString();
    }


    private static String renderDateTime(Object aValue, long aRowIdx, String aColName)
        throws IOException
    {
        if (aValue instanceof Number n)
        {
            long seconds = n.longValue();
            try
            {
                LocalDateTime dt = TemporalOrigin.toLocalDateTime(seconds);
                return dt.format(CdtValues.DATETIME_FMT);
            }
            catch (DateTimeException ex)
            {
                throw new IOException(("CDT export: row %d column %s holds the DATETIME value %s "
                        + "which is outside the representable date range: %s").formatted(aRowIdx,
                                aColName, aValue, ex.getMessage()),
                        ex);
            }
        }
        return aValue.toString();
    }


    private static String renderNumber(Object aValue)
    {
        if (aValue instanceof Double d)
        {
            if (Double.isNaN(d))
            {
                return "";
            }
            // F-prov-03: the integral-value shortcut may only take the long path when the
            // value is genuinely representable as a long - Java's double->long narrowing
            // SATURATES, so e.g. 1.0E30 would silently be written as Long.MAX_VALUE. 0x1p63
            // is 2^63: every integral double d with -2^63 <= d < 2^63 fits a long exactly
            // (the largest double below 2^63 is 2^63 - 1024).
            if (d == Math.floor(d) && !Double.isInfinite(d) && d >= -0x1p63 && d < 0x1p63)
            {
                return Long.toString(d.longValue());
            }
            return d.toString();
        }
        if (aValue instanceof Number n)
        {
            return n.toString();
        }
        return aValue.toString();
    }

    private enum CdtKind
    {

        CHAR, NUM, DATE, TIME, DATETIME;

        boolean isTemporal()
        {
            return this == DATE || this == TIME || this == DATETIME;
        }


        String token()
        {
            return switch (this)
            {
            case CHAR -> "Char";
            case NUM -> "Num";
            case DATE -> "Date";
            case TIME -> "Time";
            case DATETIME -> "DateTime";
            };
        }
    }

    /**
     * The kind of every column, decided once per column and used for the header and for every
     * value, so the two agree: the shared classifier
     * ({@link DisplayFormatCategory#classify(DataTableColumnMeta)}, the SAS 9.4 roster, a preserved
     * Dataset-JSON {@code dataType} first) names a numeric column's date / time / datetime kind; an
     * R {@code Date} / {@code POSIXct} column (Unix epoch) is written {@code Num}, since CDT's date
     * rendering counts from the SAS epoch and would shift it by 3653 days. Then the SC11 pre-scan:
     * a date, time or datetime column holding any value CDT cannot write exactly — a fraction (the
     * renderers take {@code longValue()}) or a time outside [0, 86400) (the {@code Time} field has
     * no spelling for a duration) — is written {@code Num} instead, the format kept, so no value is
     * lost (PLAN-date-format-classifier-agreement SC11).
     */
    private static CdtKind[] columnKinds(IDataTable aTable, DataTableMeta aMeta)
    {
        DataTableColumnMeta[] cols = aMeta.getColumns();
        CdtKind[] kinds = new CdtKind[cols.length];
        boolean scan = false;
        for (int i = 0; i < cols.length; i++)
        {
            kinds[i] = classifyKind(cols[i]);
            scan |= kinds[i].isTemporal();
        }
        if (!scan)
        {
            return kinds;
        }
        long rowCount = aTable.getRowCount();
        for (long r = 0; r < rowCount && scan; r++)
        {
            scan = false;
            for (int c = 0; c < cols.length; c++)
            {
                if (kinds[c].isTemporal())
                {
                    if (!isRenderable(kinds[c], extractRaw(aTable.getValue(r, c))))
                    {
                        kinds[c] = CdtKind.NUM;
                    }
                    else
                    {
                        scan = true;
                    }
                }
            }
        }
        return kinds;
    }


    private static CdtKind classifyKind(DataTableColumnMeta aColumn)
    {
        DataValueType type = aColumn.getType();
        if (type == DataValueType.STRING)
        {
            return CdtKind.CHAR;
        }
        if (type == DataValueType.LONG || type == DataValueType.DOUBLE)
        {
            return switch (DisplayFormatCategory.classify(aColumn))
            {
            case DATE_SAS -> CdtKind.DATE;
            case TIME_SAS -> CdtKind.TIME;
            case DATETIME_SAS -> CdtKind.DATETIME;
            default -> CdtKind.NUM;
            };
        }
        return CdtKind.CHAR;
    }


    /**
     * Whether the renderer of {@code aKind} writes {@code aValue} exactly: a non-number (a missing
     * value is its own enum, not a number) is not the renderer's concern (it is written as text or
     * as its sentinel); a number must be finite and whole, and a time must lie in [0, 86400). A
     * {@code NaN} is not renderable (PACK G 21 review): the temporal renderers read
     * {@code longValue()}, which is 0 for a NaN, so a NaN in a date column was written
     * {@code 1960-01-01}; as a Num column it is written {@code ""}, as {@link #renderNumber} writes
     * every NaN. A whole value outside the representable date range still reaches the renderer,
     * which refuses it with a descriptive {@link IOException} as before.
     */
    private static boolean isRenderable(CdtKind aKind, @Nullable Object aValue)
    {
        if (!(aValue instanceof Number n))
        {
            return true;
        }
        double d = n.doubleValue();
        if (!Double.isFinite(d))
        {
            return false;
        }
        if (Double.compare(d, Math.rint(d)) != 0)
        {
            return false;
        }
        return aKind != CdtKind.TIME || (d >= 0 && d < 86400);
    }

    // ---- quoting / identifiers ----------------------------------------------------


    /**
     * {@link CdtDocument#isLineBreak}, for an {@code int} code unit (an {@code IntStream} of
     * chars).
     */
    private static boolean isLineBreak(int aCh)
    {
        return CdtDocument.isLineBreak((char) aCh);
    }


    private static String quoteIfNeeded(String aValue) throws IOException
    {
        if (aValue.isEmpty())
        {
            return "\"\"";
        }
        boolean needQuote = false;
        for (int i = 0; i < aValue.length(); i++)
        {
            char ch = aValue.charAt(i);
            // CDT header attributes are line-oriented; a line break of any kind the parser
            // splits on (\R: CR, LF, VT, FF, NEL, LS, PS — CdtDocument.isLineBreak) would break
            // out of the line and produce an unparseable file. Reject rather than silently corrupt.
            if (isLineBreak(ch))
            {
                throw new IOException("CDT export: header attribute value contains a line break (U+"
                        + String.format(Locale.ROOT, "%04X", (int) ch)
                        + "). CDT format does not support multiline labels, formats, or metadata.");
            }
            if (Character.isWhitespace(ch) || ch == '=' || ch == '"' || ch == '\'')
            {
                needQuote = true;
            }
        }
        if (!needQuote)
        {
            return aValue;
        }
        String esc = aValue.replace("\\", "\\\\").replace("\"", "\\\"");
        return "\"" + esc + "\"";
    }


    private static String safeIdent(@Nullable String aName) throws IOException
    {
        if (aName == null || aName.isEmpty())
        {
            return "_";
        }
        return quoteIfNeeded(aName);
    }


    /**
     * Whether a dataset-level metadata key is a presentation key rather than one to carry (Q31):
     * its first character is upper case, and it is not one of the {@link #CARRIED_IDENTIFIERS}.
     *
     * <p>
     * The capitalisation rule is what keeps the dataset header small: every presentation key in the
     * stack is PascalCase or spaced, while the engine-read keys are snake_case and the round-trip
     * identifiers camelCase. It cannot tell a hand-authored PascalCase identifier -
     * {@code StudyOID} rather than {@code studyOID} - from {@code Comment} or {@code Class}, so the
     * identifiers are named explicitly (owner ruling Q31 ⓑ, 2026-10-12): a listed identifier
     * survives whatever its capitalisation. The list fails CLOSED: a key nobody added to it keeps
     * the capitalisation rule, so a new presentation key never costs the ~10x file growth this
     * filter exists to avoid; a new identifier that is not camelCase is dropped until it is listed.
     * </p>
     *
     * <p>
     * ⭐ Note this filter is dataset-level ONLY. {@code writeColumns} emits every column metadata
     * entry unfiltered, so column attributes already round-trip absolutely — including the
     * PascalCase presentation ones. The asymmetry is deliberate: it is the dataset header that a
     * SAS or Dataset-JSON load fills with bulky presentation entries.
     * </p>
     *
     * @param aName
     *            the metadata key.
     * @return true when the key should be suppressed as presentation metadata.
     */
    private static boolean isPresentationKey(String aName)
    {
        return !aName.isEmpty() && Character.isUpperCase(aName.charAt(0))
                && !CARRIED_IDENTIFIERS.contains(aName.toLowerCase(Locale.ROOT));
    }

    // ---- meta helpers -------------------------------------------------------------


    private static @Nullable String asString(@Nullable Object aValue)
    {
        return aValue instanceof String s ? s : null;
    }


    private static @Nullable String firstNonBlank(@Nullable String... aValues)
    {
        for (String v : aValues)
        {
            if (v != null && !v.isBlank())
            {
                return v;
            }
        }
        return null;
    }
}
