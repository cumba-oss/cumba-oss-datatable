package net.cumba.datatable.view;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import org.jspecify.annotations.Nullable;

/**
 * One loaded data set's record behind a row ({@code PLAN-feature-merge-record-numbers} MRN-D4), as
 * {@link RowSources#of(net.cumba.datatable.IDataTable, long)} lists them.
 *
 * @param dataset
 *            the data set's name as its metadata spells it ({@code ""} when it has none); a loaded
 *            data set, never a split SUPP's stack of members ({@code "SUPPQS36+SUPPQS"}): a split
 *            part's supplied record names its member, a code ({@code -1} / {@code -2}) is listed
 *            once per member, in member order (R-MRN-a M1).
 * @param label
 *            the name it was merged under, outer merges first ({@code "DM"}, {@code "RELREC"}), or
 *            {@code null} for the primary. A SUPP record ({@code column} set) carries its SUPP
 *            part's label — the same on every record of the part, split or not ({@code "QS36"}) —
 *            so a reader groups one part's records by it; the member is the {@code dataset}.
 * @param record
 *            the 0-based real record of the data set as loaded; below zero none: {@code -1} the
 *            part supplied no record, {@code -2} a duplicate or conflicting SUPP match. An
 *            editor-added row keeps its synthetic id.
 * @param column
 *            the column the record serves (a SUPP {@code QNAM}), or {@code null} for the whole row.
 */
public record SourceRecord(String dataset, @Nullable String label, long record,
        @Nullable String column)
{
}
