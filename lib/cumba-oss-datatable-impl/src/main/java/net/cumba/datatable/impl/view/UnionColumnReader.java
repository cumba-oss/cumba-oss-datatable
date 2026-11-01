package net.cumba.datatable.impl.view;

// OSS-IDENTITY datatable-union: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * The {@link IColumnReader} of one column of a split-domain {@link UnionDataTable}
 * ({@code PLAN-feature-merged-table-performance} P1b, design 4.1.2 item 6): each row is read
 * through the reader of the member that holds it, {@code member(m).reader(mc)}, resolved once per
 * member when this reader is built.
 *
 * <p>
 * A row of a member that lacks or defers the column ({@code memberColumnOf < 0}) reads the union's
 * own {@code getDataValue(row, c)} — the shared absent-column default ({@code ""}, present, for
 * STRING; {@code MIS} for every other type), which allocates nothing.
 * </p>
 *
 * <p>
 * {@link #kind()} is {@link IColumnReader.Kind#SLOW} when every member that holds the column reads
 * {@code SLOW} (or no member holds it) — {@code KeyColumns.isSlow}'s rule — and
 * {@link IColumnReader.Kind#UNION} otherwise. {@link #type()} is the union column's type: a member
 * column of another type is rejected when the union is built.
 * </p>
 *
 * <p>
 * Eager, with only {@code final} fields (no lazy per-member fill, unlike
 * {@code KeyCellReader.Union}): as thread-safe as the members.
 * </p>
 */
final class UnionColumnReader implements IColumnReader
{

    private final UnionDataTable union;

    private final int column;

    private final DataValueType type;

    /** {@code [member]} → that member's reader of the column, {@code null} where it lacks it. */
    private final @Nullable IColumnReader[] perMember;

    /** {@code [member]} → the union row the member's first row is. */
    private final long[] rowStart;

    private final Kind kind;

    UnionColumnReader(UnionDataTable aUnion, int aColumn)
    {
        union = aUnion;
        column = aColumn;
        type = aUnion.getMetaData().getColumn(aColumn).getType();
        int members = aUnion.memberCount();
        perMember = new IColumnReader[members];
        rowStart = new long[members];
        boolean fast = false;
        for (int m = 0; m < members; m++)
        {
            rowStart[m] = aUnion.memberRowStart(m);
            int memberColumn = aUnion.memberColumnOf(m, aColumn);
            if (memberColumn >= 0)
            {
                IColumnReader r = aUnion.member(m).reader(memberColumn);
                perMember[m] = r;
                fast |= r.kind() != Kind.SLOW;
            }
        }
        kind = fast ? Kind.UNION : Kind.SLOW;
    }


    /** The member reader for a member's row, or {@code null} where the member lacks the column. */
    private @Nullable IColumnReader readerOf(int aMember)
    {
        return perMember[aMember];
    }


    @Override
    public DataValueType type()
    {
        return type;
    }


    @Override
    public boolean isMissing(long aRow)
    {
        int m = union.memberOf(aRow); // throws exactly as getDataValue does for a bad row
        IColumnReader r = readerOf(m);
        return r == null ? union.getDataValue(aRow, column).isMissingOrInvalid()
                : r.isMissing(aRow - rowStart[m]);
    }


    @Override
    public MissingValue missingValue(long aRow)
    {
        int m = union.memberOf(aRow);
        IColumnReader r = readerOf(m);
        if (r != null)
        {
            return r.missingValue(aRow - rowStart[m]);
        }
        IDataValue absent = union.getDataValue(aRow, column);
        if (absent.getValue() instanceof MissingValue mv)
        {
            return mv;
        }
        throw new IllegalStateException("row " + aRow + " is present: ask isMissing first");
    }


    @Override
    public double doubleValue(long aRow)
    {
        int m = union.memberOf(aRow);
        IColumnReader r = readerOf(m);
        if (r != null)
        {
            return r.doubleValue(aRow - rowStart[m]);
        }
        throw absent(aRow, DataValueType.DOUBLE);
    }


    @Override
    public long longValue(long aRow)
    {
        int m = union.memberOf(aRow);
        IColumnReader r = readerOf(m);
        if (r != null)
        {
            return r.longValue(aRow - rowStart[m]);
        }
        throw absent(aRow, DataValueType.LONG);
    }


    @Override
    public String stringValue(long aRow)
    {
        int m = union.memberOf(aRow);
        IColumnReader r = readerOf(m);
        if (r != null)
        {
            return r.stringValue(aRow - rowStart[m]);
        }
        if (type != DataValueType.STRING)
        {
            throw new IllegalStateException("a STRING read on a " + type + " reader");
        }
        if (union.getDataValue(aRow, column).getValue() instanceof String s)
        {
            return s;
        }
        throw new IllegalStateException("row " + aRow + " is missing: ask isMissing first");
    }


    /**
     * A typed numeric read of a row whose member lacks the column: the absent default of a numeric
     * column is {@code MIS} (a missing cell), of any other type a type mismatch.
     */
    private IllegalStateException absent(long aRow, DataValueType aAsked)
    {
        return type != aAsked
                ? new IllegalStateException("a " + aAsked + " read on a " + type + " reader")
                : new IllegalStateException("row " + aRow + " is missing: ask isMissing first");
    }


    @Override
    public IDataValue value(long aRow)
    {
        int m = union.memberOf(aRow);
        IColumnReader r = readerOf(m);
        return r == null ? union.getDataValue(aRow, column) : r.value(aRow - rowStart[m]);
    }


    @Override
    public Kind kind()
    {
        return kind;
    }
}
