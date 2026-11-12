package net.cumba.datatable.view;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.cumba.datatable.IDataTable;
import org.jspecify.annotations.Nullable;

/**
 * The walk from a row to the records of the loaded data sets it reads
 * ({@code PLAN-feature-merge-record-numbers} MRN-D2): depth first through every {@link RowSourced}
 * step, so a merge of a merge lists every data set, primary first, in merge order. No per-row
 * storage: the walk reads the row maps the tables already hold.
 */
public final class RowSources
{

    /**
     * The deepest chain of steps a walk follows; deeper is a step that cycles (a table stepping to
     * itself), never a real nesting of views and merges.
     */
    static final int MAX_DEPTH = 256;

    private RowSources()
    {
    }


    /**
     * The records of the loaded data sets row {@code aRow} of {@code aTable} reads, primary first.
     * A table that is not {@link RowSourced}, or whose step answers {@code false} for the row, is a
     * leaf: its record is its {@link IDataTable#getRealRowIndex(long)}. A source row below zero is
     * recorded as is, named after the source, and not followed. Labels compose outer first down to
     * the step that hands on a column: a step's {@code null} column inherits the outer one and adds
     * no label, so every record of one SUPP part — a split SUPP's member record too — carries the
     * part's label and the {@code QNAM} of the column it serves (R-MRN-a M1).
     *
     * @param aTable
     *            the table.
     * @param aRow
     *            a row of the table.
     * @return the records, never empty.
     * @throws IndexOutOfBoundsException
     *             for an invalid row.
     * @throws IllegalStateException
     *             when the steps nest deeper than {@value #MAX_DEPTH} (a step that cycles).
     */
    public static List<SourceRecord> of(IDataTable aTable, long aRow)
    {
        List<SourceRecord> out = new ArrayList<>();
        walk(aTable, aRow, null, null, out, 0);
        return out;
    }


    private static void walk(IDataTable aTable, long aRow, @Nullable String aLabel,
            @Nullable String aColumn, List<SourceRecord> aOut, int aDepth)
    {
        if (aDepth > MAX_DEPTH)
        {
            throw new IllegalStateException("row source steps nest deeper than " + MAX_DEPTH
                    + " (a step cycles): " + aTable.getClass().getName());
        }
        if (aTable instanceof RowSourced sourced
                && sourced.forEachSource(aRow, (source, sourceRow, label, column) ->
                {
                    // below a step that handed on a column (a SUPP part) the label is fixed
                    String l = aColumn != null && column == null ? aLabel : compose(aLabel, label);
                    String c = column != null ? column : aColumn;
                    if (sourceRow < 0)
                    {
                        aOut.add(new SourceRecord(nameOf(source), l, sourceRow, c));
                    }
                    else
                    {
                        walk(source, sourceRow, l, c, aOut, aDepth + 1);
                    }
                }))
        {
            return;
        }
        aOut.add(new SourceRecord(nameOf(aTable), aLabel, aTable.getRealRowIndex(aRow), aColumn));
    }


    /** The outer label, then the inner one when it differs; either alone when the other is none. */
    private static @Nullable String compose(@Nullable String aOuter, @Nullable String aInner)
    {
        if (aOuter == null)
        {
            return aInner;
        }
        if (aInner == null || aInner.equals(aOuter))
        {
            return aOuter;
        }
        return aOuter + " / " + aInner;
    }


    private static String nameOf(IDataTable aTable)
    {
        return Objects.requireNonNullElse(aTable.getMetaData().getName(), "");
    }
}
