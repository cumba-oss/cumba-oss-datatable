package net.cumba.datatable.testkit;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.values.DataValueSupport;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * The reader contract for a format that holds a NaN and the two infinities (owner rulings IF-D4 /
 * IF-D6, 2026-11-15): a source NaN reads {@link MissingValue#NAN}, a source {@code +Infinity} /
 * {@code -Infinity} reads {@link MissingValue#POS_INF} / {@link MissingValue#NEG_INF}, the format's
 * own missing reads the kind the reader gives it, and every other cell is its number &mdash;
 * checked <b>cell by cell against what an external tool says the file holds</b>.
 *
 * <p>
 * ⚠ <b>Why the positions come from an oracle and not from the table.</b> The mapping is the
 * reader's, before the value reaches a store (PLAN-feature-infinity-missing-values IF-C3). A reader
 * that forgets it stores a bare NaN, which every double buffer turns into {@link MissingValue#MIS},
 * and an infinity, which stays a number: the loaded table then holds no trace of the mistake, so a
 * check that asks the table "is every non-finite cell a kind?" passes on exactly the defect. The
 * oracle file names, per cell, what the <b>writing tool</b> reads back from the fixture (pyarrow's
 * {@code is_nan} / {@code is_inf}, R's {@code is.nan} / {@code is.infinite}); a cell that reads
 * {@code MIS} where the oracle says {@code nan} is a difference.
 * </p>
 *
 * <p>
 * The oracle is a tab-separated text file written by the fixture's generator, one line per cell
 * after the header ({@link #HEADER}: the four names {@code column}, {@code row}, {@code kind},
 * {@code value}): the column name, the 0-based row, one of {@code number}, {@code nan},
 * {@code inf}, {@code -inf}, {@code missing}, and the number's shortest round-trip decimal text
 * ({@code -} for the other kinds). Lines starting with {@code #} are comments. {@link #compare}
 * answers the differences as text, so this module needs no test framework; a caller asserts that
 * the list is empty.
 * </p>
 */
public final class NonFiniteReadContract
{

    /** The header line of an oracle file. */
    public static final String HEADER = "column\trow\tkind\tvalue";

    private static final int FIELDS = 4;

    /** What the external tool says one cell of the fixture holds. */
    public enum Kind
    {

        /** A finite number. */
        NUMBER("number"),
        /** A NaN (R {@code is.nan}, pyarrow {@code is_nan}). */
        NAN("nan"),
        /** Positive infinity. */
        POS_INF("inf"),
        /** Negative infinity. */
        NEG_INF("-inf"),
        /** The format's own missing (a Parquet null, R's {@code NA}). */
        MISSING("missing");

        private final String token;

        Kind(String aToken)
        {
            token = aToken;
        }


        static Kind forToken(String aToken)
        {
            for (Kind k : values())
            {
                if (k.token.equals(aToken))
                {
                    return k;
                }
            }
            throw new IllegalArgumentException("unknown oracle kind '" + aToken + "'");
        }
    }


    /**
     * One cell of the oracle.
     *
     * @param column
     *            the column name
     * @param row
     *            the 0-based row
     * @param kind
     *            what the cell holds
     * @param number
     *            the number of a {@link Kind#NUMBER} cell, {@code 0} otherwise
     */
    public record Cell(String column, long row, Kind kind, double number)
    {
    }

    private NonFiniteReadContract()
    {
    }


    /**
     * Read an oracle file.
     *
     * @param aOracle
     *            the oracle's bytes (UTF-8); closed by the caller.
     * @return its cells, in file order.
     * @throws IOException
     *             when the stream fails, the header is not {@link #HEADER} or a line is malformed.
     */
    public static List<Cell> load(InputStream aOracle) throws IOException
    {
        List<Cell> cells = new ArrayList<>();
        BufferedReader in = new BufferedReader(
                new InputStreamReader(aOracle, StandardCharsets.UTF_8));
        boolean header = false;
        int lineNo = 0;
        for (String line = in.readLine(); line != null; line = in.readLine())
        {
            lineNo++;
            if (line.isEmpty() || line.charAt(0) == '#')
            {
                continue;
            }
            if (!header)
            {
                if (!HEADER.equals(line))
                {
                    throw new IOException("line " + lineNo + ": expected the header '" + HEADER
                            + "' but found '" + line + "'");
                }
                header = true;
                continue;
            }
            String[] f = line.split("\t", -1);
            if (f.length != FIELDS)
            {
                throw new IOException(
                        "line " + lineNo + ": expected " + FIELDS + " fields: '" + line + "'");
            }
            try
            {
                Kind kind = Kind.forToken(f[2]);
                double number = kind == Kind.NUMBER ? Double.parseDouble(f[3]) : 0;
                if (kind == Kind.NUMBER && !Double.isFinite(number))
                {
                    throw new IOException(
                            "line " + lineNo + ": a number cell must be finite: '" + line + "'");
                }
                cells.add(new Cell(f[0], Long.parseLong(f[1]), kind, number));
            }
            catch (IllegalArgumentException ex)
            {
                throw new IOException("line " + lineNo + ": " + ex.getMessage(), ex);
            }
        }
        if (!header)
        {
            throw new IOException("the oracle holds no header line '" + HEADER + "'");
        }
        return cells;
    }


    /**
     * Compare a loaded table with the oracle of its fixture.
     *
     * <p>
     * Besides the cells, the comparison refuses to be vacuous: the oracle must name at least one
     * {@code nan}, one {@code inf} and one {@code -inf} cell, every column it names must exist, and
     * it must name <b>every</b> row of each of those columns exactly once.
     * </p>
     *
     * @param aTable
     *            the table a reader loaded from the fixture.
     * @param aOracle
     *            the fixture's oracle ({@link #load}).
     * @param aFormatMissing
     *            the kind the reader gives the format's own missing ({@link Kind#MISSING}):
     *            {@link MissingValue#MIS} for a Parquet null, {@link MissingValue#NA} for R's
     *            {@code NA}.
     * @return every difference, empty when the table is as the oracle says.
     */
    public static List<String> compare(IDataTable aTable, List<Cell> aOracle,
            MissingValue aFormatMissing)
    {
        List<String> diffs = new ArrayList<>();
        Set<Kind> seen = EnumSet.noneOf(Kind.class);
        Map<String, boolean[]> covered = new LinkedHashMap<>();
        long rowCount = aTable.getRowCount();
        for (Cell cell : aOracle)
        {
            seen.add(cell.kind());
            int col = aTable.getMetaData().getColumnIndex(cell.column());
            String where = cell.column() + " row " + cell.row();
            if (col < 0)
            {
                diffs.add(where + ": the table has no such column");
                continue;
            }
            if (cell.row() < 0 || cell.row() >= rowCount)
            {
                diffs.add(where + ": the table has " + rowCount + " rows");
                continue;
            }
            boolean[] rows = covered.computeIfAbsent(cell.column(),
                    _ -> new boolean[(int) rowCount]);
            if (rows[(int) cell.row()])
            {
                diffs.add(where + ": named twice by the oracle");
            }
            rows[(int) cell.row()] = true;
            compareCell(aTable, cell, col, aFormatMissing, where, diffs);
        }
        for (Kind required : List.of(Kind.NAN, Kind.POS_INF, Kind.NEG_INF))
        {
            if (!seen.contains(required))
            {
                diffs.add("the oracle names no '" + required.token
                        + "' cell: the comparison would be vacuous");
            }
        }
        for (Map.Entry<String, boolean[]> e : covered.entrySet())
        {
            boolean[] rows = e.getValue();
            for (int r = 0; r < rows.length; r++)
            {
                if (!rows[r])
                {
                    diffs.add(e.getKey() + " row " + r + ": not named by the oracle");
                }
            }
        }
        return diffs;
    }


    private static void compareCell(IDataTable aTable, Cell aCell, int aColumn,
            MissingValue aFormatMissing, String aWhere, List<String> aDiffs)
    {
        @Nullable
        Object raw = aTable.getValue(aCell.row(), aColumn);
        MissingValue wrapped = DataValueSupport
                .getMissingValue(aTable.getDataValue(aCell.row(), aColumn));
        if (aCell.kind() == Kind.NUMBER)
        {
            if (!(raw instanceof Number n) || Double.compare(n.doubleValue(), aCell.number()) != 0)
            {
                aDiffs.add(aWhere + ": expected the number " + aCell.number() + " but read "
                        + describe(raw));
            }
            if (wrapped != null)
            {
                aDiffs.add(aWhere + ": expected a number but the data value is the missing "
                        + wrapped.name());
            }
            return;
        }
        MissingValue expected = switch (aCell.kind())
        {
        case NAN -> MissingValue.NAN;
        case POS_INF -> MissingValue.POS_INF;
        case NEG_INF -> MissingValue.NEG_INF;
        default -> aFormatMissing;
        };
        if (raw != expected)
        {
            aDiffs.add(aWhere + ": the source holds '" + aCell.kind().token + "', expected "
                    + expected.name() + " but read " + describe(raw));
        }
        if (wrapped != expected)
        {
            aDiffs.add(aWhere + ": the source holds '" + aCell.kind().token + "', expected "
                    + expected.name() + " but the data value is "
                    + (wrapped == null ? "no missing value" : wrapped.name()));
        }
    }


    private static String describe(@Nullable Object aRaw)
    {
        if (aRaw instanceof MissingValue mv)
        {
            return "the missing " + mv.name();
        }
        return aRaw == null ? "null" : aRaw.getClass().getSimpleName() + " " + aRaw;
    }
}
