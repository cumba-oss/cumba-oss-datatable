package net.cumba.datatable.view;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import net.cumba.datatable.IDataTable;
import org.jspecify.annotations.Nullable;

/**
 * A table whose rows read rows of other tables — a view, a merge, a union, a row-transparent
 * wrapper ({@code PLAN-feature-merge-record-numbers} MRN-D2). Each such class answers its own step
 * one level down; {@link RowSources#of(IDataTable, long)} follows the steps to the loaded data
 * sets. A table that does not implement this interface is a <b>leaf</b>: its record is its own
 * {@link IDataTable#getRealRowIndex(long)}.
 */
public interface RowSourced
{

    /**
     * Hands {@code aSink} every table row {@code aRow} of this table reads, in column order, and
     * answers {@code true}; or answers {@code false}, handing the sink nothing, when {@code aRow}
     * is a leaf of this table (an editor-added row): the walker then records
     * {@link IDataTable#getRealRowIndex(long) getRealRowIndex(aRow)} of this table. A source row
     * below zero reads no record of that source: {@code -1} the part supplies none (no partner, no
     * SUPP row), {@code -2} a duplicate or conflicting SUPP match. A step that reads nothing (a
     * {@code _matched_} flag table) answers {@code true} without a sink call.
     *
     * @param aRow
     *            a row of this table.
     * @param aSink
     *            receives each source row.
     * @return {@code false} when the row is a leaf of this table, else {@code true}.
     * @throws IndexOutOfBoundsException
     *             for an invalid row.
     */
    boolean forEachSource(long aRow, RowSourceSink aSink);

    /** Receives one source row of a {@link RowSourced} step. */
    @FunctionalInterface
    interface RowSourceSink
    {

        /**
         * One row the stepped row reads.
         *
         * @param aSource
         *            the table read.
         * @param aSourceRow
         *            its row, or below zero for none ({@code -1} no record, {@code -2} a duplicate
         *            or conflicting SUPP match).
         * @param aLabel
         *            the name the source was merged under (a qualifier, a member name), or
         *            {@code null} for none.
         * @param aColumn
         *            the column the source row serves (a SUPP {@code QNAM}), or {@code null} when
         *            it serves the whole row.
         */
        void accept(IDataTable aSource, long aSourceRow, @Nullable String aLabel,
                @Nullable String aColumn);
    }
}
