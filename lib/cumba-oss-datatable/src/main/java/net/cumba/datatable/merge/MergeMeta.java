package net.cumba.datatable.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.cumba.datatable.DataTableColumnMeta;

/**
 * The custom column-metadata keys a {@link MergedTable} publishes on every merged column
 * ({@code PLAN-merged-evaluation-table} §3.9, MET #7), readable through
 * {@link net.cumba.datatable.DataTableColumnMeta#getMetaData(String)}. A column of the primary
 * dataset carries none of them, which is what distinguishes an own column from a merged one.
 */
public final class MergeMeta
{

    /**
     * The name of the source dataset the column was merged from (the partner, parent, related or
     * supplemental dataset). The same key {@code MergeDataTable} has always written for every
     * non-primary part.
     */
    public static final String MERGED_FROM = "MERGED_FROM";

    /**
     * The column's unqualified name in its source dataset — the partner column for a keyed, child
     * or RELREC part, the {@code QNAM} for a supplemental qualifier.
     */
    public static final String MERGED_SOURCE_COLUMN = "MERGED_SOURCE_COLUMN";

    /** The {@link MergeKind#name()} of the part the column belongs to. */
    public static final String MERGE_KIND = "MERGE_KIND";

    /**
     * Present (a {@link String} message) on a column whose source could not serve every row
     * correctly — a supplemental qualifier with duplicate or conflicting rows, an {@code IDVAR} a
     * dataset lacks, a related domain lacking the column RELREC names (OD-7). The affected cells
     * read the not-supplied marker; the message names the offending source rows. A consumer that
     * errors on such a column (the engine: ERROR for every rule reading it, MET #15) and one that
     * warns (the data browser) read the same carrier.
     */
    public static final String MERGE_ERROR = "MERGE_ERROR";

    /**
     * The unqualified name of the synthetic boolean flag column a keyed, child or RELREC part
     * publishes under {@code <qualifier>._matched_}: {@code true} on a merged row that carries a
     * record of that part, {@code false} on a row whose part is not supplied.
     */
    public static final String MATCHED_FLAG = "_matched_";

    /**
     * <b>Table-level</b> (on the merged table's {@link net.cumba.datatable.DataTableMeta}, not a
     * column's): the {@code QNAM}s of the primary's supplemental dataset that became no column
     * because the primary already carries a column of that name — the base's own column wins (P-10,
     * {@code PLAN-merge-followups} M2). A {@link String}, the names joined by {@code ", "} in
     * first-seen order; absent when nothing was skipped. The case-collision qualifier (two
     * {@code QNAM}s differing in case alone, a {@link #MERGE_ERROR} on the column) is not in it. A
     * consumer re-merging a SUPP into a table merged before reads it to tell the user what the
     * partial re-merge left out instead of reporting a silent success.
     */
    public static final String SUPP_SKIPPED_QNAMS = "SUPP_SKIPPED_QNAMS";

    /**
     * The merge key a merged column's part was matched by ({@code PLAN-feature-finding-merge-view}
     * FMV-D9): the part's sided key components rendered by {@link #renderKeys} — a keyed partner's
     * {@code Keys}, a supplemental part's effective key, a {@code Child} parent's subject keys, the
     * user's by-columns of a key-table merge — and the empty string for a RELREC part, which pairs
     * through the relationships, not a key. A {@link String}. With {@link #MERGE_JOIN_AS_STRING}
     * and {@link #MERGED_SOURCE_URI} it lets a reader holding only the table tell whether a merge
     * pairs records as another merge did. Describes the merge as made in this session, so a writer
     * leaves it out of a file
     * ({@link net.cumba.datatable.IDataTableColumnMeta#isLoadTimeAnnotation}).
     */
    public static final String MERGE_KEYS = "MERGE_KEYS";

    /**
     * Whether the part's keys were compared as rendered text ({@code Join_As_String}, D4-R3):
     * {@code "true"} or {@code "false"} (a {@link String}); {@code "false"} for every part that is
     * not a keyed partner. Not written to a file, like {@link #MERGE_KEYS}.
     */
    public static final String MERGE_JOIN_AS_STRING = "MERGE_JOIN_AS_STRING";

    /**
     * The URI of the table the column's part was built from ({@code DataTableMeta.getTableURI()} of
     * the source the merge read; for a key-table merge the key table's reference URI), as text;
     * several sources (a stacked {@code SUPP--}) joined by {@code ", "}. Absent when the source
     * carries no URI. Identifies the source beyond its name: a same-named table from another folder
     * is another source (FMV-D9). Not written to a file, like {@link #MERGE_KEYS}.
     */
    public static final String MERGED_SOURCE_URI = "MERGED_SOURCE_URI";

    /**
     * The keys {@link #withoutMergeAnnotations} drops: what makes a column read as a merged one to
     * the row header's tooltip gate and to the finding merge view.
     */
    private static final Set<String> DERIVED_DROPS = Set.of(MERGE_KEYS, MERGED_SOURCE_URI,
            MERGE_JOIN_AS_STRING, MERGED_SOURCE_COLUMN);

    /** The keys {@link #withoutMergeIdentity} drops: the merge identity a part records. */
    private static final Set<String> IDENTITY_DROPS = Set.of(MERGE_KEYS, MERGED_SOURCE_URI,
            MERGE_JOIN_AS_STRING);

    private MergeMeta()
    {
    }


    /**
     * The column without the merge annotations {@link #MERGE_KEYS}, {@link #MERGED_SOURCE_URI},
     * {@link #MERGE_JOIN_AS_STRING} and {@link #MERGED_SOURCE_COLUMN}
     * ({@code PLAN-feature-merge-record-numbers} MRN-D14): a <b>derived</b> table — a frequency,
     * statistics, compare, SQL or transposed table — copies a merged column's metadata but is a new
     * table, not a merge, so it drops them where it copies the column. A view or a merge of a
     * merged table keeps them (a filtered merged tab is still a merge). Every other key stays, in
     * its order.
     *
     * @param aColumn
     *            the column a derived table copies.
     * @return the column itself when it carries none of the keys, else a copy without them.
     */
    public static DataTableColumnMeta withoutMergeAnnotations(DataTableColumnMeta aColumn)
    {
        return without(aColumn, DERIVED_DROPS);
    }


    /**
     * The column without the merge identity {@link #MERGE_KEYS}, {@link #MERGE_JOIN_AS_STRING} and
     * {@link #MERGED_SOURCE_URI} ({@code PLAN-feature-finding-merge-view} FMV-D9, R-FMV-a L2): a
     * merge part that copies a column of an already merged table records its own identity, and a
     * reader takes a key's first value, so the inner merge's identity is dropped before the part
     * tags the column. Every other key stays, in its order.
     *
     * @param aColumn
     *            the column a merge part copies.
     * @return the column itself when it carries none of the keys, else a copy without them.
     */
    public static DataTableColumnMeta withoutMergeIdentity(DataTableColumnMeta aColumn)
    {
        return without(aColumn, IDENTITY_DROPS);
    }


    private static DataTableColumnMeta without(DataTableColumnMeta aColumn, Set<String> aDrops)
    {
        Object[] table = aColumn.getMetaTable();
        if (table == null)
        {
            return aColumn;
        }
        List<Object> kept = new ArrayList<>(table.length);
        int pairs = table.length / 2;
        for (int p = 0; p < pairs; p++)
        {
            Object key = table[2 * p];
            if (!aDrops.contains(key))
            {
                kept.add(key);
                kept.add(table[2 * p + 1]);
            }
        }
        if (kept.size() == 2 * pairs)
        {
            return aColumn;
        }
        return aColumn.toBuilder().metaTable(kept.toArray()).build();
    }


    /**
     * The text {@link #MERGE_KEYS} carries for a key: every component as {@code left=right}, a bare
     * key's too, joined by {@code ", "} in key order ({@code STUDYID=STUDYID, USUBJID=USUBJID}).
     * One rendering for every writer and reader of the key, so equal keys compare equal as text.
     *
     * @param aKeys
     *            the key components, in key order.
     * @return the rendered key; empty for no component.
     */
    public static String renderKeys(List<KeyColumn> aKeys)
    {
        StringBuilder sb = new StringBuilder();
        for (KeyColumn k : aKeys)
        {
            if (sb.length() > 0)
            {
                sb.append(", ");
            }
            sb.append(k.left()).append('=').append(k.right());
        }
        return sb.toString();
    }
}
