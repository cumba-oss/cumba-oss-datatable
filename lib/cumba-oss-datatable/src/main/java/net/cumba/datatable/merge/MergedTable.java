package net.cumba.datatable.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.List;
import java.util.Set;
import net.cumba.datatable.IDataTable;

/**
 * One evaluation table built from a primary dataset and its declared merges
 * ({@code PLAN-merged-evaluation-table} §3.1, C0, MET #3, MET #8): the primary's columns followed
 * by one column range per part — keyed partners, {@code Child} parents, RELREC-related domains and
 * the {@code SUPP--} qualifiers — every one a <b>view</b> through a row map, never a copy.
 *
 * <ul>
 * <li>A merged column is just a column: {@link #getValue}, {@link #getDataValue},
 * {@link #getMetaData()} answer for it as for any other; its metadata carries the {@link MergeMeta}
 * keys.</li>
 * <li>{@link #isSupplied} is the marker beside the value: {@code false} where the row has no
 * partner record for that part (the value then reads the type default).</li>
 * <li>{@link #getRealRowIndex} answers the primary's native row for every merged row, so a finding
 * on an expanded row attributes to its real record.</li>
 * <li>Problems the sources carry that do not abort the merge are published as {@link #issues()}
 * and, per affected column, as {@link MergeMeta#MERGE_ERROR} (OD-7).</li>
 * <li>{@link #isRowMapped()} tells whether merged row {@code i} is primary row {@code i}.</li>
 * </ul>
 *
 * <p>
 * Built through {@link MergedTables#build(MergeRequest)}.
 * </p>
 */
public interface MergedTable extends IDataTable
{

    /**
     * The primary dataset the table was built on.
     *
     * @return the primary, as given to the request.
     */
    IDataTable primary();


    /**
     * The parts, part 0 being the primary.
     *
     * @return the parts, in column order.
     */
    List<MergedPart> parts();


    /**
     * The part the given merged column belongs to.
     *
     * @param aColumn
     *            a merged column index.
     * @return its part.
     * @throws IndexOutOfBoundsException
     *             for an invalid column.
     */
    MergedPart partOf(int aColumn) throws IndexOutOfBoundsException;


    /**
     * Whether the primary is <b>row-mapped</b>: some merge dropped a primary row (an inner join
     * with no partner) or gave one more than one row (an expansion), so merged row {@code i} is not
     * primary row {@code i}. Decided on identity, never on the row count — an inner merge whose
     * dropped and expanded rows cancel out keeps the count and is row-mapped (W1 review H1). On a
     * table that is not row-mapped every row {@code i} is primary row {@code i}.
     *
     * @return whether the merged rows map the primary's rows other than one to one, in order.
     */
    boolean isRowMapped();


    /**
     * The problems the sources carried that were reported through the {@code MERGE_ERROR} channel
     * instead of aborting the merge.
     *
     * @return the issues, in part order; empty when the merge is clean.
     */
    List<MergeIssue> issues();


    /**
     * The datasets the request named that the resolver did not supply — a partner, a parent, a
     * related domain, a supplemental dataset — each with the kind of part that asked
     * ({@link UnresolvedDataset}), so a caller can tell a declared partner the study lacks from "no
     * {@code SUPP--}" (W1 review L5). A dataset the merge never saw contributes no columns; the
     * caller decides what its absence means (P-1, P-11).
     *
     * @return the entries, in the order they were asked for; empty when every dataset resolved.
     */
    List<UnresolvedDataset> unresolvedDatasets();


    /**
     * Every {@code QNAM} the primary's supplemental dataset carries, in first-seen order, whether
     * or not it became a column (the existence half of the SUPP merge, kept for the bound schema
     * after the parse structure is released — M8, owner 2026-10-05). Empty when the primary has no
     * SUPP merge.
     *
     * @return the QNAM set.
     */
    Set<String> suppQnams();


    /**
     * The primary's <b>position</b> a merged row was built from — part 0's row map
     * ({@code PLAN-merge-followups} L3): on a {@linkplain #isRowMapped() row-mapped} table the base
     * row the primary part maps merged row {@code aRow} to; otherwise {@code aRow} itself. A
     * position, not {@link #getRealRowIndex}: that also maps through a non-positional primary's own
     * real rows (a sorted or filtered view), which a consumer chaining several merged tables must
     * not do twice.
     *
     * @param aRow
     *            a merged row index.
     * @return the primary's position the row reads.
     * @throws IndexOutOfBoundsException
     *             for an invalid row.
     */
    long primaryRowOf(long aRow) throws IndexOutOfBoundsException;


    /**
     * The source row a part reads for a merged row ({@code PLAN-feature-finding-merge-view} §2.1):
     * the <b>position</b> in the part's source dataset ({@link MergedPart#source()}) whose cells
     * the part's columns show on merged row {@code aRow}, or {@code -1} where the part is not
     * supplied on that row. A position, as {@link #primaryRowOf}: a consumer wanting the source's
     * own record maps it through the source's {@link IDataTable#getRealRowIndex}.
     *
     * <ul>
     * <li>On the primary part ({@code aPart} 0) it equals {@link #primaryRowOf}{@code (aRow)}.</li>
     * <li>A {@link MergeKind#SUPP SUPP} part answers {@code -1} on every row: it reads one row per
     * {@code QNAM} column, so it has no single source row (FMV-R10).</li>
     * <li>A part that consists of a {@code _matched_} flag only (the RELREC entry's own flag)
     * answers {@code -1}: it reads no source row.</li>
     * </ul>
     *
     * @param aPart
     *            an index into {@link #parts()}.
     * @param aRow
     *            a merged row index.
     * @return the part's source position for the row, or {@code -1}.
     * @throws IndexOutOfBoundsException
     *             for an invalid part or row.
     */
    long partRowOf(int aPart, long aRow) throws IndexOutOfBoundsException;
}
