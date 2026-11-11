package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.List;
import java.util.Set;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.ExMsgs;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.view.MergeDataTable;
import net.cumba.datatable.impl.view.ViewDataTable;
import net.cumba.datatable.merge.MergeIssue;
import net.cumba.datatable.merge.MergeKind;
import net.cumba.datatable.merge.MergeMeta;
import net.cumba.datatable.merge.MergedPart;
import net.cumba.datatable.merge.MergedTable;
import net.cumba.datatable.merge.UnresolvedDataset;
import net.cumba.datatable.values.ListCellEncoding;
import org.jspecify.annotations.Nullable;

/**
 * The merged evaluation table: a {@link MergeDataTable} over the parts {@link MergeBuilder} built,
 * carrying the part descriptions, the issues and the unresolved datasets. Row provenance and the
 * supplied marker are the {@code MergeDataTable}'s: {@code getRealRowIndex} delegates to part 0
 * (the primary, row-mapped when some merge dropped or expanded a row), {@code isSupplied} to the
 * part holding the column.
 */
final class MergedTableImpl extends MergeDataTable implements MergedTable
{

    private final IDataTable primary;

    private final List<MergedPart> parts;

    private final List<MergeIssue> issues;

    private final List<UnresolvedDataset> unresolved;

    private final Set<String> suppQnams;

    private final boolean rowMapped;

    @SuppressWarnings("checkstyle:ParameterNumber")
    MergedTableImpl(IDataTable aPrimary, IDataTable[] aTables, List<MergedPart> aParts,
            List<MergeIssue> aIssues, List<UnresolvedDataset> aUnresolved, Set<String> aSuppQnams,
            Set<String> aSuppSkippedQnams, boolean aRowMapped)
    {
        super(null, aTables);
        primary = aPrimary;
        parts = List.copyOf(aParts);
        issues = List.copyOf(aIssues);
        unresolved = List.copyOf(aUnresolved);
        suppQnams = new java.util.LinkedHashSet<>(aSuppQnams);
        rowMapped = aRowMapped;
        if (!aSuppSkippedQnams.isEmpty())
        {
            // P-10's skipped qualifiers travel on the table's own metadata (M2): a consumer
            // holding only the IDataTable (the data browser behind a manager) still reads them
            setMetaData(DataTableMeta.builderFrom(getMetaData())
                    .addMetaData(MergeMeta.SUPP_SKIPPED_QNAMS,
                            ListCellEncoding.join(aSuppSkippedQnams))
                    .build());
        }
    }


    @Override
    public long primaryRowOf(long aRow) throws IndexOutOfBoundsException
    {
        ensureValidRow(aRow);
        if (!rowMapped)
        {
            return aRow;
        }
        if (part(0) instanceof ViewDataTable mapped)
        {
            return mapped.getBaseRowIndex(aRow);
        }
        throw new IllegalStateException("a row-mapped merged table whose primary part is not a"
                + " row map over its primary: " + part(0).getClass().getName());
    }


    /**
     * {@inheritDoc}
     *
     * <p>
     * A {@link SuppPart} (one row map per {@code QNAM} column, no single source row — FMV-R10) and
     * a {@code _matched_} flag table answer {@code -1}; the primary's table answers
     * {@link #primaryRowOf} (a position in {@link #primary()}, never a sorted or filtered primary's
     * own base row); every other part — a keyed, child or RELREC part's row map — its base row.
     * </p>
     */
    @Override
    public long partSourceRowOf(int aPart, long aRow) throws IndexOutOfBoundsException
    {
        IDataTable table = part(aPart);
        ensureValidRow(aRow);
        if (table instanceof SuppPart || table instanceof MatchedFlagTable)
        {
            return -1;
        }
        if (aPart == 0)
        {
            return primaryRowOf(aRow);
        }
        return super.partSourceRowOf(aPart, aRow);
    }


    /**
     * {@inheritDoc}
     *
     * <p>
     * The primary's table indexes {@link #primary()}, whether or not the merge row-mapped it.
     * </p>
     */
    @Override
    public IDataTable partSource(int aPart) throws IndexOutOfBoundsException
    {
        return aPart == 0 ? primary : super.partSource(aPart);
    }


    /**
     * {@inheritDoc}
     *
     * <p>
     * By {@link MergedPart}, in part order ({@code PLAN-feature-merge-record-numbers} MRN-D3): a
     * primary, keyed, child or RELREC part steps to {@code (partSource(tableIndex),
     * partRowOf(p, aRow))} — the primary unlabelled, a RELREC partner labelled {@code RELREC}, any
     * other part with its qualifier; a SUPP part steps into its {@link SuppPart}, which answers one
     * record per {@code QNAM} column (MRN-R2; its {@code partRowOf} is {@code -1}, FMV-R10); a
     * {@code _matched_} flag part steps into its flag table, which reads no record.
     * </p>
     */
    @Override
    public boolean forEachSource(long aRow, RowSourceSink aSink)
    {
        ensureValidRow(aRow);
        for (int p = 0; p < parts.size(); p++)
        {
            MergedPart part = parts.get(p);
            int t = part.tableIndex();
            IDataTable table = part(t);
            @Nullable
            String label = switch (part.kind())
            {
            case PRIMARY -> null;
            case RELREC -> MergeKind.RELREC.name();
            default -> part.qualifier();
            };
            if (table instanceof SuppPart || table instanceof MatchedFlagTable)
            {
                aSink.accept(table, aRow, label, null);
            }
            else
            {
                aSink.accept(partSource(t), partRowOf(p, aRow), label, null);
            }
        }
        return true;
    }


    @Override
    public long partRowOf(int aPart, long aRow) throws IndexOutOfBoundsException
    {
        if (aPart < 0 || aPart >= parts.size())
        {
            throw new IndexOutOfBoundsException(
                    ExMsgs.indexOutOfBounds("part", aPart, 0, parts.size()));
        }
        return partSourceRowOf(parts.get(aPart).tableIndex(), aRow);
    }


    @Override
    public IDataTable primary()
    {
        return primary;
    }


    @Override
    public List<MergedPart> parts()
    {
        return parts;
    }


    @Override
    public MergedPart partOf(int aColumn) throws IndexOutOfBoundsException
    {
        for (MergedPart p : parts)
        {
            if (p.contains(aColumn))
            {
                return p;
            }
        }
        throw new IndexOutOfBoundsException(
                ExMsgs.indexOutOfBounds("column", aColumn, 0, getColumnCount()));
    }


    @Override
    public boolean isRowMapped()
    {
        return rowMapped;
    }


    @Override
    public List<MergeIssue> issues()
    {
        return issues;
    }


    @Override
    public List<UnresolvedDataset> unresolvedDatasets()
    {
        return unresolved;
    }


    @Override
    public Set<String> suppQnams()
    {
        return java.util.Collections.unmodifiableSet(new java.util.LinkedHashSet<>(suppQnams));
    }
}
