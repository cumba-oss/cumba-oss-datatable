package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.databuffer.DataBufferFactory;
import net.cumba.datatable.impl.databuffer.IDataBufferNumeric;
import net.cumba.datatable.impl.view.DataTableViewBuffer;
import net.cumba.datatable.impl.view.ViewDataTable;
import net.cumba.datatable.manager.RelrecMergeSpec;
import net.cumba.datatable.merge.Cardinality;
import net.cumba.datatable.merge.CardinalityViolationException;
import net.cumba.datatable.merge.ChildMergeSpec;
import net.cumba.datatable.merge.JoinType;
import net.cumba.datatable.merge.KeyColumn;
import net.cumba.datatable.merge.KeyedMergeSpec;
import net.cumba.datatable.merge.MergeException;
import net.cumba.datatable.merge.MergeIssue;
import net.cumba.datatable.merge.MergeKind;
import net.cumba.datatable.merge.MergeMeta;
import net.cumba.datatable.merge.MergeNaming;
import net.cumba.datatable.merge.MergeRequest;
import net.cumba.datatable.merge.MergedPart;
import net.cumba.datatable.merge.RelrecLinks;
import net.cumba.datatable.merge.RelrecPartSpec;
import net.cumba.datatable.merge.SuppMergeSpec;
import net.cumba.datatable.merge.UnresolvedDataset;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.view.UnionDataTable;
import org.jspecify.annotations.Nullable;

/**
 * Builds a {@link MergedTableImpl} from a {@code MergeRequest}
 * ({@code PLAN-merged-evaluation-table} §3.1): each merge kind builds its own part through its own
 * matcher, and this class composes the row maps — every expanding merge contributes a factor, and a
 * primary record's merged rows are the cross product of its factors (several expansions compose as
 * maps, MQ11; the RELREC factor is itself the per-relationship cross product, OD-4) — then names
 * the columns through the request's {@code MergeNaming} and lays the parts side by side.
 *
 * <p>
 * Nothing is copied: a part is a {@link ViewDataTable} over its source through a compact
 * {@link DataTableViewBuffer} row map (a supplemental part its own {@link SuppPart}), the primary
 * is itself unless some merge dropped or expanded a row, in which case it is row-mapped too and
 * {@code getRealRowIndex} still answers its native row.
 * </p>
 */
final class MergeBuilder
{

    private static final Logger LOGGER = System.getLogger(MergeBuilder.class.getName());

    private final MergeRequest request;

    private final IDataTable primary;

    private final int primaryRows;

    private final String primaryName;

    private final String domain;

    private final MergeNaming naming;

    private final List<MergeIssue> issues = new ArrayList<>();

    private final List<UnresolvedDataset> unresolved = new ArrayList<>();

    private final Set<String> usedNames = new HashSet<>();

    /** The primary's own column names, the set a bare naming leaves partner columns out for. */
    private final Set<String> primaryNames = new HashSet<>();

    private final @Nullable Consumer<SuppQnamIndex> suppIndexObserver;

    /** One keyed partner that resolved. */
    private record KeyedUnit(KeyedMergeSpec spec, IDataTable partner, KeyedMatcher matcher)
    {
    }


    /**
     * The RELREC factor: the domains in part order and, per primary row, its tuples — compact (L7):
     * primary row {@code p}'s tuples are {@code tupleStart[p] .. tupleStart[p + 1] - 1}, tuple
     * {@code t} holding one related row (or {@code -1}) per domain at
     * {@code tuples[t * domains .. (t + 1) * domains - 1]}.
     */
    private static final class RelrecUnit
    {

        private final RelrecPartSpec spec;

        private final RelrecPairer.Pairing pairing;

        private final List<Integer> ordinals;

        private final int[] tupleStart;

        private final IntList tuples;

        RelrecUnit(RelrecPartSpec aSpec, RelrecPairer.Pairing aPairing, List<Integer> aOrdinals,
                int[] aTupleStart, IntList aTuples)
        {
            spec = aSpec;
            pairing = aPairing;
            ordinals = aOrdinals;
            tupleStart = aTupleStart;
            tuples = aTuples;
        }


        RelrecPartSpec spec()
        {
            return spec;
        }


        RelrecPairer.Pairing pairing()
        {
            return pairing;
        }


        List<Integer> ordinals()
        {
            return ordinals;
        }


        /** The first tuple of primary row {@code aRow}; {@code aRow + 1} gives its end. */
        int tupleStart(int aRow)
        {
            return tupleStart[aRow];
        }


        IntList tuples()
        {
            return tuples;
        }
    }

    MergeBuilder(MergeRequest aRequest, @Nullable Consumer<SuppQnamIndex> aSuppIndexObserver)
    {
        request = aRequest;
        primary = aRequest.getPrimary();
        primaryRows = Math.toIntExact(primary.getRowCount());
        primaryName = KeyedMatcher.nameOf(primary);
        naming = aRequest.getNaming();
        suppIndexObserver = aSuppIndexObserver;
        String d = aRequest.getPrimaryDomain();
        domain = d != null ? d : domainOf(primary);
        for (DataTableColumnMeta cm : primary.getMetaData().getColumns())
        {
            usedNames.add(MergeNaming.nameKey(cm.getName()));
            primaryNames.add(MergeNaming.nameKey(cm.getName()));
        }
    }


    /**
     * The domain of a dataset: its {@code DOMAIN} column's first value, else its name.
     *
     * @param aTable
     *            the table.
     * @return the domain.
     */
    static String domainOf(IDataTable aTable)
    {
        int col = aTable.getMetaData().getColumnIndex("DOMAIN");
        if (col >= 0 && aTable.getRowCount() > 0)
        {
            IDataValue dv = aTable.getDataValue(0, col);
            if (!dv.isMissingOrInvalid() && !dv.getValueAsString().isBlank())
            {
                return dv.getValueAsString().strip();
            }
        }
        return KeyedMatcher.nameOf(aTable);
    }


    MergedTableImpl build()
    {
        List<KeyedUnit> keyedUnits = resolveKeyed();
        ChildMergeSpec childSpec = request.getChild();
        ChildMatcher child = childSpec == null ? null
                : ChildMatcher.of(primary, childSpec, request.getResolver(), request.getStandard()
                        .isSend(primary.getMetaData().getColumnIndex("POOLID") >= 0));
        List<IDataTable> childParents = child == null ? List.of() : child.parents();
        List<String> childNames = child == null ? List.of() : child.parentNames();
        if (child != null)
        {
            for (String name : child.unresolved())
            {
                unresolved.add(new UnresolvedDataset(MergeKind.CHILD, name));
            }
            child.checkCardinality();
        }
        RelrecUnit relrec = resolveRelrec();

        // ---- the expansion pass: one factor per keyed partner, the child part, the RELREC part
        int nKeyed = keyedUnits.size();
        int nChild = childParents.size();
        int nRelrec = relrec == null ? 0 : relrec.ordinals().size();
        IDataBufferNumeric primaryMap = DataBufferFactory.get().createForRange(0,
                Math.max(0, primaryRows - 1L));
        IDataBufferNumeric[] keyedMaps = new IDataBufferNumeric[nKeyed];
        for (int k = 0; k < nKeyed; k++)
        {
            keyedMaps[k] = DataBufferFactory.get().createForRange(-1,
                    Math.max(0, keyedUnits.get(k).partner().getRowCount() - 1));
        }
        IDataBufferNumeric[] childMaps = new IDataBufferNumeric[nChild];
        for (int c = 0; c < nChild; c++)
        {
            childMaps[c] = DataBufferFactory.get().createForRange(-1,
                    Math.max(0, childParents.get(c).getRowCount() - 1));
        }
        IDataBufferNumeric[] relrecMaps = new IDataBufferNumeric[nRelrec];
        for (int d = 0; d < nRelrec && relrec != null; d++)
        {
            IDataTable related = relrec.pairing().relatedTables().get(relrec.ordinals().get(d));
            relrecMaps[d] = DataBufferFactory.get().createForRange(-1,
                    Math.max(0, related.getRowCount() - 1));
        }
        // Reused across the primary rows: nothing below allocates or boxes per row (L7).
        IntList[] keyedMatches = new IntList[nKeyed];
        for (int k = 0; k < nKeyed; k++)
        {
            keyedMatches[k] = new IntList();
        }
        IntList childMatches = new IntList();
        int[] counters = new int[nKeyed + 1];
        int size = 0;
        // H1 (W1 review): row-mapped is decided on IDENTITY — every primary row kept, each giving
        // exactly one row — never on the count, which an inner merge's dropped and expanded rows
        // can leave unchanged while every part but the primary follows the real sequence.
        boolean identity = true;
        for (int p = 0; p < primaryRows; p++)
        {
            boolean dropped = false;
            for (int k = 0; k < nKeyed && !dropped; k++)
            {
                KeyedUnit u = keyedUnits.get(k);
                u.matcher().matchesOf(p, keyedMatches[k]);
                dropped = unmatchedHandling(keyedMatches[k], u.spec().getJoinType());
            }
            int childOrdinal = -1;
            if (!dropped && child != null && childSpec != null)
            {
                child.matchesOf(p, childMatches);
                childOrdinal = child.ordinalOf(p);
                dropped = unmatchedHandling(childMatches, childSpec.getJoinType());
            }
            int tupleFrom = 0;
            int tupleCount = 1; // one row with every related domain not supplied
            boolean noTuple = true;
            if (!dropped && relrec != null)
            {
                tupleFrom = relrec.tupleStart(p);
                int to = relrec.tupleStart(p + 1);
                if (to == tupleFrom)
                {
                    // inner drops a record NO RELREC row addresses; one addressed by a link whose
                    // partner is not supplied, or dangling, is kept with every related domain
                    // not supplied (P-1, P-14; T2 review L3)
                    dropped = relrec.spec().getJoinType() == JoinType.INNER
                            && !relrec.pairing().addressed().get(p);
                }
                else
                {
                    noTuple = false;
                    tupleCount = to - tupleFrom;
                }
            }
            if (dropped)
            {
                identity = false;
                continue;
            }
            // The odometer over the factors: keyed lists, the child list, the RELREC tuples.
            java.util.Arrays.fill(counters, 0);
            int relrecCounter = 0;
            int emitted = 0;
            while (true)
            {
                primaryMap.addValue(p);
                for (int k = 0; k < nKeyed; k++)
                {
                    keyedMaps[k].addValue(keyedMatches[k].get(counters[k]));
                }
                if (child != null)
                {
                    int match = childMatches.get(counters[nKeyed]);
                    for (int c = 0; c < nChild; c++)
                    {
                        childMaps[c].addValue(c == childOrdinal ? match : -1);
                    }
                }
                for (int d = 0; d < nRelrec && relrec != null; d++)
                {
                    relrecMaps[d].addValue(noTuple ? -1
                            : relrec.tuples().get((tupleFrom + relrecCounter) * nRelrec + d));
                }
                size++;
                emitted++;
                // advance the odometer, RELREC fastest, then the child, then the keyed lists
                if (++relrecCounter < tupleCount)
                {
                    continue;
                }
                relrecCounter = 0;
                int i = nKeyed;
                while (i >= 0)
                {
                    int limit = i == nKeyed ? (child == null ? 1 : childMatches.size())
                            : keyedMatches[i].size();
                    if (++counters[i] < limit)
                    {
                        break;
                    }
                    counters[i] = 0;
                    i--;
                }
                if (i < 0)
                {
                    break;
                }
            }
            identity &= emitted == 1;
        }
        boolean rowMapped = !identity;

        // ---- the parts, named
        List<IDataTable> tables = new ArrayList<>();
        List<MergedPart> parts = new ArrayList<>();
        IDataTable primaryPart = rowMapped
                ? new ViewDataTable(primary, new DataTableViewBuffer(primaryMap), null)
                : primary;
        tables.add(primaryPart);
        parts.add(new MergedPart(MergeKind.PRIMARY, primaryName, primaryName, 0,
                primary.getColumnCount(), -1, 0));
        List<SuppPending> supps = new ArrayList<>();
        for (int k = 0; k < nKeyed; k++)
        {
            KeyedUnit u = keyedUnits.get(k);
            addMappedPart(tables, parts, MergeKind.KEYED, u.spec().getQualifier(), u.partner(),
                    keyedMaps[k], size, null, MergeMeta.renderKeys(u.spec().getKeys()),
                    u.spec().isJoinAsString());
            SuppMergeSpec partnerSupp = u.spec().getSupp();
            if (partnerSupp != null)
            {
                supps.add(new SuppPending(u.partner(), u.spec().getQualifier(), false, partnerSupp,
                        keyedMaps[k]));
            }
        }
        String childKeys = childSpec == null ? ""
                : MergeMeta.renderKeys(
                        childSpec.getSubjectKeys().stream().map(KeyColumn::of).toList());
        for (int c = 0; c < nChild && child != null; c++)
        {
            String parentName = childNames.get(c);
            addMappedPart(tables, parts, MergeKind.CHILD, domainOf(childParents.get(c)),
                    childParents.get(c), childMaps[c], size, childIssueOf(child, parentName),
                    childKeys, false);
        }
        if (relrec != null)
        {
            addRelrecParts(tables, parts, relrec, relrecMaps, primaryMap, size);
        }
        Set<String> suppQnams = new LinkedHashSet<>();
        Set<String> suppSkipped = new LinkedHashSet<>();
        if (request.getSupp() != null)
        {
            supps.add(0, new SuppPending(primary, primaryName, true, request.getSupp(),
                    rowMapped ? primaryMap : null));
        }
        for (SuppPending sp : supps)
        {
            SuppMatcher.Result served = addSuppPart(tables, parts, sp, size);
            if (sp.primaryBase() && served != null)
            {
                suppQnams.addAll(served.qnams());
                suppSkipped.addAll(served.skipped());
            }
        }
        return new MergedTableImpl(primary, tables.toArray(IDataTable[]::new), parts, issues,
                unresolved, suppQnams, suppSkipped, rowMapped);
    }


    /**
     * Adds the RELREC parts — one per related domain in part order, each carrying its domain's
     * issue — and the {@code RELREC._matched_} flag: "the record has a relationship" (P-14), i.e.
     * some RELREC row addresses it, whether or not the partner is supplied (T2 review L3). An issue
     * whose domain has no part is still published (M2: the browser's setting used to drop it with
     * the part). The flag is published whenever the request wants flags — also with no related part
     * at all (no related domain resolved, or nothing paired): "not addressed" is a value, never an
     * absent column (DL9 / DL-Q3 (a), {@code PLAN-corej-engine-followups-0e}; the never-null
     * doctrine), and a record a link addresses is matched although its partner is unsupplied.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    private void addRelrecParts(List<IDataTable> aTables, List<MergedPart> aParts,
            RelrecUnit aRelrec, IDataBufferNumeric[] aRelrecMaps, IDataBufferNumeric aPrimaryMap,
            int aSize)
    {
        int nRelrec = aRelrec.ordinals().size();
        Map<String, RelrecPairer.DomainIssue> issueByDomain = new LinkedHashMap<>();
        for (RelrecPairer.DomainIssue di : aRelrec.pairing().issues())
        {
            issueByDomain.merge(di.rdomain(), di,
                    (a, b) -> new RelrecPairer.DomainIssue(a.rdomain(),
                            a.message() + "; " + b.message(),
                            concat(a.relrecRows(), b.relrecRows())));
        }
        String relrecName = aRelrec.spec().getRelrecDataset();
        for (int d = 0; d < nRelrec; d++)
        {
            int ordinal = aRelrec.ordinals().get(d);
            String rdomain = aRelrec.pairing().rdomains().get(ordinal);
            RelrecPairer.DomainIssue di = issueByDomain.remove(rdomain);
            addMappedPart(aTables, aParts, MergeKind.RELREC, rdomain,
                    aRelrec.pairing().relatedTables().get(ordinal), aRelrecMaps[d], aSize,
                    di == null ? null
                            : new MergeIssue(MergeKind.RELREC, relrecName, rdomain, di.message(),
                                    di.relrecRows()),
                    "", false);
        }
        for (RelrecPairer.DomainIssue di : issueByDomain.values())
        {
            issues.add(new MergeIssue(MergeKind.RELREC, relrecName, di.rdomain(), di.message(),
                    di.relrecRows()));
        }
        if (request.isMatchedFlags())
        {
            IDataBufferNumeric any = DataBufferFactory.get().createForRange(-1, 0);
            any.setExpectedSize(aSize);
            java.util.BitSet addressed = aRelrec.pairing().addressed();
            for (int i = 0; i < aSize; i++)
            {
                int p = Math.toIntExact(aPrimaryMap.getValueAsLong(i));
                any.addValue(addressed.get(p) ? 0 : -1);
            }
            String name = claim(MergeKind.RELREC, "RELREC", naming.matchedFlagName("RELREC"));
            aTables.add(new MatchedFlagTable(relrecName, name, "RELREC", MergeKind.RELREC, aSize,
                    any, new Identity("", false, null)));
            aParts.add(new MergedPart(MergeKind.RELREC, "RELREC", relrecName,
                    columnsSoFar(aTables) - 1, 1, columnsSoFar(aTables) - 1, aTables.size() - 1));
        }
    }

    /** A supplemental merge still to be added, over its base and the base's row map. */
    private record SuppPending(IDataTable base, String qualifier, boolean primaryBase,
            SuppMergeSpec spec, @Nullable IDataBufferNumeric baseMap)
    {
    }

    /**
     * Applies the join type to an empty match list: {@code left} binds the unsupplied row,
     * {@code inner} drops the primary row.
     *
     * @return whether the primary row is dropped.
     */
    private static boolean unmatchedHandling(IntList aMatches, JoinType aJoinType)
    {
        if (aMatches.isEmpty())
        {
            if (aJoinType == JoinType.INNER)
            {
                return true;
            }
            aMatches.add(-1);
        }
        return false;
    }


    private static List<Long> concat(List<Long> aA, List<Long> aB)
    {
        List<Long> out = new ArrayList<>(aA);
        out.addAll(aB);
        return out;
    }


    private static int columnsSoFar(List<IDataTable> aTables)
    {
        int n = 0;
        for (IDataTable t : aTables)
        {
            n += t.getColumnCount();
        }
        return n;
    }


    /**
     * The one issue of a child parent: every issue the matcher found for it (one per pointer column
     * the parent lacks), joined with {@code "; "} and the rows concatenated, like
     * {@link #addRelrecParts} (T2 review L1: only the first was published).
     */
    private @Nullable MergeIssue childIssueOf(ChildMatcher aChild, String aParent)
    {
        MergeIssue out = null;
        for (ChildMatcher.Issue i : aChild.issues())
        {
            if (i.parent().equals(aParent))
            {
                out = out == null
                        ? new MergeIssue(MergeKind.CHILD, aParent, aParent, i.message(),
                                i.primaryRows())
                        : new MergeIssue(MergeKind.CHILD, aParent, aParent,
                                out.message() + "; " + i.message(),
                                concat(out.sourceRows(), i.primaryRows()));
            }
        }
        return out;
    }

    // ---- keyed


    private List<KeyedUnit> resolveKeyed()
    {
        List<KeyedUnit> units = new ArrayList<>();
        for (KeyedMergeSpec spec : request.getKeyed())
        {
            IDataTable partner = request.getResolver().resolve(spec.datasetName());
            if (partner == null)
            {
                unresolved.add(new UnresolvedDataset(MergeKind.KEYED, spec.datasetName()));
                continue;
            }
            KeyedMatcher matcher = KeyedMatcher.of(primary, partner, spec);
            matcher.checkCardinality(spec.getCardinality());
            units.add(new KeyedUnit(spec, partner, matcher));
        }
        return units;
    }

    // ---- RELREC


    private @Nullable RelrecUnit resolveRelrec()
    {
        RelrecPartSpec spec = request.getRelrec();
        if (spec == null)
        {
            return null;
        }
        IDataTable relrecTable = request.getResolver().resolve(spec.getRelrecDataset());
        if (relrecTable == null)
        {
            unresolved.add(new UnresolvedDataset(MergeKind.RELREC, spec.getRelrecDataset()));
            return null;
        }
        RelrecMergeSpec selection = spec.getSelection();
        // The primary answers to its domain and to its dataset name (a split FA dataset's
        // dataset-level relationship names the dataset, SDTMIG 3.4 sec. 4.1.7 rule 8; T2 review
        // M1). The selection is applied to the LINKS, before pairing, so a record whose only
        // relationship is unselected neither pairs nor counts as addressed (T2 review L3).
        RelrecLinks.Links links = filterToSelection(
                RelrecLinks.collect(relrecTable, domain, primary.getMetaData().getName(),
                        selectedRdomains(selection), request.getStandard()),
                selection);
        RelrecPairer.Pairing pairing = RelrecPairer.resolve(links, primary, request.getResolver());
        for (String rdomain : pairing.unresolvedDomains())
        {
            unresolved.add(new UnresolvedDataset(MergeKind.RELREC, rdomain));
        }
        List<RelrecPairer.Pair> pairs = pairing.pairs();
        checkRelrecCardinality(spec.getCardinality(), links, pairing, pairs);
        List<Integer> ordinals;
        if (spec.isIncludeUnmatchedDomains())
        {
            ordinals = new ArrayList<>();
            for (int i = 0; i < pairing.relatedTables().size(); i++)
            {
                ordinals.add(i);
            }
        }
        else
        {
            ordinals = RelrecPairer.usedOrdinalsInPairOrder(new RelrecPairer.Pairing(
                    pairing.rdomains(), pairing.relatedTables(), pairs, pairing.unresolvedDomains(),
                    pairing.issues(), pairing.mixedSkipped(), pairing.addressed()));
            // M2 (W1 review): a domain with an issue keeps its part even when nothing pairs, so
            // its MERGE_ERROR reaches a consumer that reads the column metadata (the browser)
            Set<String> withIssue = new HashSet<>();
            for (RelrecPairer.DomainIssue di : pairing.issues())
            {
                withIssue.add(di.rdomain());
            }
            for (int i = 0; i < pairing.rdomains().size(); i++)
            {
                if (withIssue.contains(pairing.rdomains().get(i)) && !ordinals.contains(i))
                {
                    ordinals.add(i);
                }
            }
        }
        int[] positionOfOrdinal = new int[pairing.relatedTables().size()];
        java.util.Arrays.fill(positionOfOrdinal, -1);
        for (int d = 0; d < ordinals.size(); d++)
        {
            positionOfOrdinal[ordinals.get(d)] = d;
        }
        int[] tupleStart = new int[primaryRows + 1];
        Send30Scope scope = request.getStandard().relatesWithinSubject()
                ? Send30Scope.of(primary, ordinals, pairing.relatedTables())
                : null;
        IntList tuples = crossProductPerRelationship(pairs, positionOfOrdinal, ordinals.size(),
                tupleStart, scope);
        return new RelrecUnit(spec, pairing, ordinals, tupleStart, tuples);
    }

    /** One tuple of the flat tuple list, hashed and compared by value (the de-duplication). */
    private record TupleKey(IntList list, int offset, int width, int hash)
    {

        @Override
        public boolean equals(Object aOther)
        {
            return aOther instanceof TupleKey o && o.width == width
                    && list.sliceEquals(offset, o.offset, width);
        }


        @Override
        public int hashCode()
        {
            return hash;
        }
    }

    /**
     * The merged rows of every primary record with at least one pair: per relationship (in the
     * order the relationships appear in RELREC) the cross product over the related domains of
     * {@code max(1, n)} factors — a domain the relationship does not name, or a dangling link,
     * gives one row with that domain not supplied (P-17); the rows of a record's relationships are
     * summed (OD-4); a row identical in every domain to one already produced for the same record is
     * produced once (a pair shared by two relationships is one row).
     *
     * <p>
     * Under SENDIG 3.0 ({@code aScope} given; EG-CG-W5R-1, CL-RELREC MED-1) a row combines only
     * records that relate pairwise: no two different {@code USUBJID}s and no two different
     * {@code POOLID}s, the primary's included — a pool's record related to two animals' LB and MI
     * records gives each animal its own rows, never one row holding both animals. A relationship's
     * rows are then its maximal such combinations ({@link Send30Scope#tuples}); a domain none of an
     * animal's records reaches reads not supplied on that animal's row. When the primary and every
     * record of the relationship name at most one {@code USUBJID} and one {@code POOLID} every
     * record relates to every other, and the rows are the plain cross product below, exactly as
     * under SENDIG 3.1.1 (RV-P43 MED-1: the maximal-combination search costs more than the
     * product).
     * </p>
     *
     * @param aTupleStart
     *            filled: per primary row the index of its first tuple, plus the end.
     * @param aScope
     *            the SENDIG 3.0 identities, or {@code null} under every other standard.
     * @return the tuples, {@code aDomains} values each.
     */
    private static IntList crossProductPerRelationship(List<RelrecPairer.Pair> aPairs,
            int[] aPositionOfOrdinal, int aDomains, int[] aTupleStart, @Nullable Send30Scope aScope)
    {
        IntList tuples = new IntList(Math.max(1, aPairs.size() * Math.max(1, aDomains)));
        IntList none = new IntList(1);
        none.add(-1);
        IntList[] factors = new IntList[aDomains];
        int[] counters = new int[aDomains];
        int count = 0;
        int nextRow = 0;
        int i = 0;
        while (i < aPairs.size())
        {
            int p = aPairs.get(i).primaryRow();
            for (; nextRow <= p; nextRow++)
            {
                aTupleStart[nextRow] = count;
            }
            // relationship -> position -> related rows (ascending, as the pairs are sorted)
            Map<Integer, Map<Integer, IntList>> byRelationship = new java.util.TreeMap<>();
            while (i < aPairs.size() && aPairs.get(i).primaryRow() == p)
            {
                RelrecPairer.Pair pair = aPairs.get(i);
                int pos = aPositionOfOrdinal[pair.ordinal()];
                if (pos >= 0)
                {
                    byRelationship
                            .computeIfAbsent(pair.relationship(), _ -> new java.util.TreeMap<>())
                            .computeIfAbsent(pos, _ -> new IntList(2)).add(pair.relatedRow());
                }
                i++;
            }
            // one relationship cannot repeat a tuple (its pairs are distinct); only a record in
            // several relationships needs the de-duplication
            Set<TupleKey> seen = byRelationship.size() > 1 ? new HashSet<>() : null;
            for (Map<Integer, IntList> perDomain : byRelationship.values())
            {
                for (int d = 0; d < aDomains; d++)
                {
                    IntList f = perDomain.get(d);
                    factors[d] = f == null ? none : f;
                }
                List<int[]> scoped = aScope == null ? null : aScope.tuples(p, factors, aDomains);
                if (scoped != null)
                {
                    for (int[] t : scoped)
                    {
                        int offset = count * aDomains;
                        for (int v : t)
                        {
                            tuples.add(v);
                        }
                        if (seen == null || seen.add(new TupleKey(tuples, offset, aDomains,
                                tuples.sliceHash(offset, aDomains))))
                        {
                            count++;
                        }
                        else
                        {
                            tuples.truncate(offset);
                        }
                    }
                    continue;
                }
                java.util.Arrays.fill(counters, 0);
                while (true)
                {
                    int offset = count * aDomains;
                    for (int d = 0; d < aDomains; d++)
                    {
                        tuples.add(factors[d].get(counters[d]));
                    }
                    if (seen == null || seen.add(new TupleKey(tuples, offset, aDomains,
                            tuples.sliceHash(offset, aDomains))))
                    {
                        count++;
                    }
                    else
                    {
                        tuples.truncate(offset);
                    }
                    int d = aDomains - 1;
                    while (d >= 0 && ++counters[d] == factors[d].size())
                    {
                        counters[d] = 0;
                        d--;
                    }
                    if (d < 0)
                    {
                        break;
                    }
                }
            }
        }
        for (; nextRow < aTupleStart.length; nextRow++)
        {
            aTupleStart[nextRow] = count;
        }
        return tuples;
    }

    /**
     * The record identities a SENDIG 3.0 RELREC row may combine (EG-CG-W5R-1, CL-RELREC MED-1):
     * each record's own {@code USUBJID} (a subject's record, a record carrying both counting as the
     * subject's) or else its {@code POOLID} (a pool's record), read from the primary and the
     * related tables. SENDIG 3.0's {@code RELID} is unique within {@code USUBJID} (sec. 8.3.1), so
     * one merged row never holds two animals' records, nor two pools' records; a pool's record
     * relates to the subjects' records (sec. 8.3.2 Example 3).
     */
    private static final class Send30Scope
    {

        /** A record's identity slot: its {@code USUBJID}. */
        private static final int SUBJECT = 0;

        /** A record's identity slot: its {@code POOLID}. */
        private static final int POOL = 1;

        /** A record naming neither: no identity to clash. */
        private static final int NEITHER = -1;

        private final IDataTable primary;

        private final int primarySubject;

        private final int primaryPool;

        private final IDataTable[] tables;

        private final int[] subject;

        private final int[] pool;

        private Send30Scope(IDataTable aPrimary, IDataTable[] aTables)
        {
            primary = aPrimary;
            primarySubject = aPrimary.getMetaData().getColumnIndex("USUBJID");
            primaryPool = aPrimary.getMetaData().getColumnIndex("POOLID");
            tables = aTables;
            subject = new int[aTables.length];
            pool = new int[aTables.length];
            for (int d = 0; d < aTables.length; d++)
            {
                subject[d] = aTables[d].getMetaData().getColumnIndex("USUBJID");
                pool[d] = aTables[d].getMetaData().getColumnIndex("POOLID");
            }
        }


        /** The scope over the related tables at the merge's positions. */
        static Send30Scope of(IDataTable aPrimary, List<Integer> aOrdinals,
                List<IDataTable> aRelatedTables)
        {
            IDataTable[] tables = new IDataTable[aOrdinals.size()];
            for (int d = 0; d < tables.length; d++)
            {
                tables[d] = aRelatedTables.get(aOrdinals.get(d));
            }
            return new Send30Scope(aPrimary, tables);
        }


        /**
         * The rows of one relationship of primary row {@code aPrimaryRow}, or {@code null} when the
         * primary and every record name at most one {@code USUBJID} and at most one {@code POOLID}:
         * then every record relates to every other and the rows are the plain cross product, which
         * the caller forms exactly as under SENDIG 3.1.1 (RV-P43 MED-1). Otherwise every
         * combination of one record (or none, {@code -1}) per domain whose records — the primary's
         * included — name at most one {@code USUBJID} and at most one {@code POOLID}, keeping only
         * the maximal ones: a combination is dropped when a record of a domain it leaves empty
         * would still fit it (that record's combination extends it; a fitting set's every subset
         * fits, so one record suffices), so no row is empty where a record was available. Each
         * record's identity is read once per relationship.
         */
        @Nullable
        List<int[]> tuples(int aPrimaryRow, IntList[] aFactors, int aDomains)
        {
            Object[] primarySeen = new Object[2];
            int[] one = new int[1];
            Object[] oneKey = new Object[1];
            identity(primary, primarySubject, primaryPool, aPrimaryRow, one, oneKey, 0);
            admit(one[0], oneKey[0], primarySeen);
            int[][] slots = new int[aDomains][];
            Object[][] keys = new Object[aDomains][];
            Object[] all = primarySeen.clone();
            boolean allRelate = true;
            for (int d = 0; d < aDomains; d++)
            {
                IntList f = aFactors[d];
                slots[d] = new int[f.size()];
                keys[d] = new Object[f.size()];
                for (int k = 0; k < f.size(); k++)
                {
                    if (f.get(k) >= 0)
                    {
                        identity(tables[d], subject[d], pool[d], f.get(k), slots[d], keys[d], k);
                        if (!admit(slots[d][k], keys[d][k], all))
                        {
                            allRelate = false;
                        }
                    }
                }
            }
            if (allRelate)
            {
                return null;
            }
            int[] sizes = new int[aDomains];
            for (int d = 0; d < aDomains; d++)
            {
                IntList f = aFactors[d];
                // a domain with records may also be left empty (-1, tried last); one without
                // records is the single -1 already
                sizes[d] = f.size() == 1 && f.get(0) < 0 ? 1 : f.size() + 1;
            }
            List<int[]> out = new ArrayList<>();
            int[] counters = new int[aDomains];
            Object[] seen = new Object[2];
            while (true)
            {
                if (fits(counters, aFactors, slots, keys, primarySeen, seen)
                        && !extendable(counters, aFactors, slots, keys, seen))
                {
                    int[] t = new int[aDomains];
                    for (int d = 0; d < aDomains; d++)
                    {
                        t[d] = counters[d] < aFactors[d].size() ? aFactors[d].get(counters[d]) : -1;
                    }
                    out.add(t);
                }
                int d = aDomains - 1;
                while (d >= 0 && ++counters[d] == sizes[d])
                {
                    counters[d] = 0;
                    d--;
                }
                if (d < 0)
                {
                    break;
                }
            }
            return out;
        }


        /**
         * Whether the combination {@code aCounters} picks fits — at most one {@code USUBJID} and
         * one {@code POOLID} among the primary and its records; {@code aSeen} = {subject, pool}
         * then holds its identities.
         */
        private static boolean fits(int[] aCounters, IntList[] aFactors, int[][] aSlots,
                Object[][] aKeys, Object[] aPrimarySeen, Object[] aSeen)
        {
            aSeen[0] = aPrimarySeen[0];
            aSeen[1] = aPrimarySeen[1];
            for (int d = 0; d < aCounters.length; d++)
            {
                int c = aCounters[d];
                if (c < aFactors[d].size() && aFactors[d].get(c) >= 0
                        && !admit(aSlots[d][c], aKeys[d][c], aSeen))
                {
                    return false;
                }
            }
            return true;
        }


        /**
         * Whether a record of a domain the combination leaves empty (its counter past the domain's
         * records) fits the combination's identities {@code aSeen}.
         */
        private static boolean extendable(int[] aCounters, IntList[] aFactors, int[][] aSlots,
                Object[][] aKeys, Object[] aSeen)
        {
            for (int d = 0; d < aCounters.length; d++)
            {
                if (aCounters[d] < aFactors[d].size())
                {
                    continue;
                }
                for (int k = 0; k < aSlots[d].length; k++)
                {
                    int slot = aSlots[d][k];
                    if (slot == NEITHER || aSeen[slot] == null || aSeen[slot].equals(aKeys[d][k]))
                    {
                        return true;
                    }
                }
            }
            return false;
        }


        /**
         * Reads one record's identity into {@code aSlots[aAt]} / {@code aKeys[aAt]}: its
         * {@code USUBJID} ({@link #SUBJECT}; a record carrying both counts as the subject's), else
         * its {@code POOLID} ({@link #POOL}), else {@link #NEITHER}.
         */
        private static void identity(IDataTable aTable, int aSubject, int aPool, long aRow,
                int[] aSlots, Object[] aKeys, int aAt)
        {
            if (RelrecLinks.isNonBlank(RelrecLinks.cell(aTable, aSubject, aRow)))
            {
                aSlots[aAt] = SUBJECT;
                aKeys[aAt] = RelrecLinks.keyCell(aTable, aSubject, aRow);
            }
            else if (RelrecLinks.isNonBlank(RelrecLinks.cell(aTable, aPool, aRow)))
            {
                aSlots[aAt] = POOL;
                aKeys[aAt] = RelrecLinks.keyCell(aTable, aPool, aRow);
            }
            else
            {
                aSlots[aAt] = NEITHER;
            }
        }


        /** Admits one identity into {@code aSeen} = {subject, pool}; false on a clash. */
        private static boolean admit(int aSlot, Object aKey, Object[] aSeen)
        {
            if (aSlot == NEITHER)
            {
                return true; // names neither: no identity to clash
            }
            if (aSeen[aSlot] == null)
            {
                aSeen[aSlot] = aKey;
                return true;
            }
            return aSeen[aSlot].equals(aKey);
        }
    }


    /** A side of a RELREC pair for the cardinality check: (relationship or -1, domain, row). */
    private record PairSide(int relationship, int ordinal, int row)
    {
    }


    /** A dataset-level relationship's link to one related domain, for the IG default (OD-5). */
    private record RelationshipDomain(int relationship, String rdomain)
    {
    }

    /**
     * The RELREC cardinality check. Authored ({@code aAuthored} non-null): over the distinct
     * (primary record, related record) pairs of each related domain across every relationship (W1),
     * overriding each relationship's IG default (OD-9) with a log WARNING per relationship whose
     * {@code RELTYPE} states a different one (MET #12 (c)). Unauthored: each dataset-level
     * relationship's {@code RELTYPE} default (OD-5), checked within that relationship; a
     * record-level relationship is {@code n:m}.
     */
    private void checkRelrecCardinality(@Nullable Cardinality aAuthored, RelrecLinks.Links aLinks,
            RelrecPairer.Pairing aPairing, List<RelrecPairer.Pair> aPairs)
    {
        Map<RelationshipDomain, Cardinality> stated = new LinkedHashMap<>();
        Map<RelationshipDomain, String> relidOf = new HashMap<>();
        for (RelrecLinks.DomainLinks dl : aLinks.domains())
        {
            for (RelrecLinks.Link link : dl.links())
            {
                if (!link.recordLevel() && (link.srcReltype() != null || link.tgtReltype() != null))
                {
                    RelationshipDomain key = new RelationshipDomain(link.relationship(),
                            upper(link.rdomain()));
                    stated.putIfAbsent(key, link.igCardinality());
                    relidOf.putIfAbsent(key, link.relid());
                }
            }
        }
        if (aAuthored != null)
        {
            for (Map.Entry<RelationshipDomain, Cardinality> e : stated.entrySet())
            {
                if (e.getValue() != aAuthored)
                {
                    LOGGER.log(Level.WARNING,
                            "{0}: the authored RELREC Cardinality {1} disagrees with the {2} that"
                                    + " RELTYPE states for relationship {3} with {4}; the authored"
                                    + " value is checked",
                            primaryName, aAuthored.text(), e.getValue().text(),
                            relidOf.get(e.getKey()), e.getKey().rdomain());
                }
            }
            checkPairs(aPairing, aPairs, _ -> aAuthored, false);
            return;
        }
        if (stated.isEmpty())
        {
            return;
        }
        checkPairs(aPairing, aPairs,
                pair -> stated.getOrDefault(
                        new RelationshipDomain(pair.relationship(), upper(pair.rdomain())),
                        Cardinality.MANY_TO_MANY),
                true);
    }


    /**
     * A side declared {@code 1} pairs each of its records with at most one record of the other side
     * — over the distinct pairs of each related domain, within each relationship when
     * {@code aPerRelationship}.
     */
    private static void checkPairs(RelrecPairer.Pairing aPairing, List<RelrecPairer.Pair> aPairs,
            java.util.function.Function<RelrecPairer.Pair, Cardinality> aCardinalityOf,
            boolean aPerRelationship)
    {
        Map<PairSide, Integer> firstRelated = new HashMap<>();
        Map<PairSide, Integer> firstPrimary = new HashMap<>();
        for (RelrecPairer.Pair pair : aPairs)
        {
            Cardinality c = aCardinalityOf.apply(pair);
            if (!c.leftUnique() && !c.rightUnique())
            {
                continue;
            }
            int rel = aPerRelationship ? pair.relationship() : -1;
            String within = aPerRelationship ? " in relationship " + pair.relid() : "";
            String related = KeyedMatcher.nameOf(aPairing.relatedTables().get(pair.ordinal()));
            if (c.rightUnique())
            {
                Integer first = firstRelated.putIfAbsent(
                        new PairSide(rel, pair.ordinal(), pair.primaryRow()), pair.relatedRow());
                if (first != null && first != pair.relatedRow())
                {
                    throw new CardinalityViolationException(c, related,
                            "(" + pair.rdomain() + " records related to primary record "
                                    + (pair.primaryRow() + 1) + within + ")",
                            first, pair.relatedRow());
                }
            }
            if (c.leftUnique())
            {
                Integer first = firstPrimary.putIfAbsent(
                        new PairSide(rel, pair.ordinal(), pair.relatedRow()), pair.primaryRow());
                if (first != null && first != pair.primaryRow())
                {
                    throw new CardinalityViolationException(c, "the primary dataset",
                            "(primary records related to " + related + " record "
                                    + (pair.relatedRow() + 1) + within + ")",
                            first, pair.primaryRow());
                }
            }
        }
    }


    private static @Nullable Set<String> selectedRdomains(@Nullable RelrecMergeSpec aSpec)
    {
        if (aSpec == null || aSpec.getRelationships().isEmpty())
        {
            return null;
        }
        Set<String> out = new HashSet<>();
        for (RelrecMergeSpec.Item it : aSpec.getRelationships())
        {
            out.add(upper(it.getRdomain()));
        }
        return out;
    }


    /**
     * The links the selection keeps: every link of a domain selected whole, and the links of the
     * named {@code RELID} for a domain selected by relationship. A domain is kept (with no links)
     * when the selection empties it, so it still resolves and publishes its part under
     * {@code includeUnmatchedDomains}.
     */
    private static RelrecLinks.Links filterToSelection(RelrecLinks.Links aLinks,
            @Nullable RelrecMergeSpec aSpec)
    {
        if (aSpec == null || aSpec.getRelationships().isEmpty())
        {
            return aLinks;
        }
        Set<String> exact = new HashSet<>();
        Set<String> wholeDomains = new HashSet<>();
        for (RelrecMergeSpec.Item it : aSpec.getRelationships())
        {
            if (it.getRelid() == null || it.getRelid().isBlank())
            {
                wholeDomains.add(upper(it.getRdomain()));
            }
            else
            {
                exact.add(upper(it.getRdomain()) + '\0' + it.getRelid());
            }
        }
        List<RelrecLinks.DomainLinks> domains = new ArrayList<>();
        for (RelrecLinks.DomainLinks dl : aLinks.domains())
        {
            domains.add(new RelrecLinks.DomainLinks(dl.rdomain(),
                    dl.links().stream()
                            .filter(l -> wholeDomains.contains(upper(l.rdomain()))
                                    || exact.contains(upper(l.rdomain()) + '\0' + l.relid()))
                            .toList()));
        }
        return new RelrecLinks.Links(aLinks.send(), domains, aLinks.mixedDomains(),
                aLinks.relationshipCount());
    }


    private static String upper(@Nullable String aValue)
    {
        return aValue == null ? "" : aValue.toUpperCase(Locale.ROOT);
    }

    // ---- parts


    /** Claims a merged column name, resolving a clash through the naming. */
    private String claim(MergeKind aKind, String aQualifier, String aName)
    {
        String name = aName;
        if (usedNames.contains(MergeNaming.nameKey(name)))
        {
            name = naming.onClash(aKind, aQualifier, name,
                    n -> usedNames.contains(MergeNaming.nameKey(n)));
        }
        usedNames.add(MergeNaming.nameKey(name));
        return name;
    }


    /**
     * Adds a keyed, child or RELREC part: a {@link ViewDataTable} over the source through the row
     * map, its columns named and tagged, plus its {@code _matched_} flag when the request wants
     * flags.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    private void addMappedPart(List<IDataTable> aTables, List<MergedPart> aParts, MergeKind aKind,
            String aQualifier, IDataTable aSource, IDataBufferNumeric aMap, int aRows,
            @Nullable MergeIssue aIssue, String aKeys, boolean aJoinAsString)
    {
        DataTableMeta sm = aSource.getMetaData();
        Identity identity = new Identity(aKeys, aJoinAsString, uriOf(aSource));
        List<DataTableColumnMeta> columns = new ArrayList<>();
        for (DataTableColumnMeta cm : sm.getColumns())
        {
            String proposed = naming.columnName(aKind, aQualifier, cm.getName(),
                    n -> primaryNames.contains(MergeNaming.nameKey(n)));
            if (proposed == null)
            {
                continue;
            }
            String name = claim(aKind, aQualifier, proposed);
            // the part's own identity replaces a merged source's (R-FMV-a L2)
            DataTableColumnMeta.DataTableColumnMetaBuilder b = DataTableColumnMeta
                    .builderFrom(MergeMeta.withoutMergeIdentity(cm)).name(name)
                    .addMetaData(MergeMeta.MERGE_KIND, aKind.name())
                    .addMetaData(MergeMeta.MERGED_SOURCE_COLUMN, cm.getName());
            identity.tag(b);
            if (aIssue != null)
            {
                b.addMetaData(MergeMeta.MERGE_ERROR, aIssue.message());
            }
            columns.add(b.build());
        }
        if (aIssue != null)
        {
            issues.add(aIssue);
        }
        int first = columnsSoFar(aTables);
        int tableIndex = aTables.size();
        aTables.add(new ViewDataTable(aSource, new DataTableViewBuffer(aMap), columns.stream()));
        int flagColumn = -1;
        int count = columns.size();
        if (request.isMatchedFlags())
        {
            String flagName = claim(aKind, aQualifier, naming.matchedFlagName(aQualifier));
            flagColumn = first + count;
            aTables.add(new MatchedFlagTable(KeyedMatcher.nameOf(aSource), flagName, aQualifier,
                    aKind, aRows, aMap, identity));
            count++;
        }
        aParts.add(new MergedPart(aKind, aQualifier, KeyedMatcher.nameOf(aSource), first, count,
                flagColumn, tableIndex));
    }


    /**
     * Adds a supplemental part; returns the matching over the base — its {@code QNAM} set and the
     * P-10 skipped names — or {@code null} when no source resolved. Every source that resolves is
     * fed (P-7: a split dataset's own {@code SUPP} and its domain's, both); several are stacked
     * into one table, so a record two of them qualify for one {@code QNAM} is a duplicate.
     */
    private SuppMatcher.@Nullable Result addSuppPart(List<IDataTable> aTables,
            List<MergedPart> aParts, SuppPending aPending, int aRows)
    {
        IDataTable base = aPending.base();
        // the primary's domain is the request's (T2 review L2: a split dataset without a DOMAIN
        // column compared RDOMAIN against its name); a partner's is read off the partner
        String baseDomain = aPending.primaryBase() ? domain : domainOf(base);
        List<String> authored = aPending.spec().getSuppDatasets();
        List<String> names = authored.isEmpty()
                ? SuppMergeSpec.defaultSuppNames(KeyedMatcher.nameOf(base), baseDomain)
                : authored;
        List<IDataTable> sources = new ArrayList<>();
        List<String> sourceNames = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String name : names)
        {
            IDataTable t = request.getResolver().resolve(name);
            if (t == null)
            {
                missing.add(name);
            }
            else
            {
                sources.add(t);
                sourceNames.add(name);
            }
        }
        if (sources.isEmpty() || !authored.isEmpty())
        {
            // an authored source is declared; of the IG's names only the most specific is listed
            // when none exists — a split dataset without its own SUPP is the ordinary case
            for (String name : authored.isEmpty() ? missing.subList(0, 1) : missing)
            {
                unresolved.add(new UnresolvedDataset(MergeKind.SUPP, name));
            }
        }
        if (sources.isEmpty())
        {
            return null;
        }
        String suppName = String.join("+", sourceNames);
        // the part's name is what MergeDataTable publishes as MERGED_FROM: the dataset's own name
        StringBuilder partName = new StringBuilder();
        for (IDataTable source : sources)
        {
            partName.append(partName.length() > 0 ? "+" : "").append(KeyedMatcher.nameOf(source));
        }
        IDataTable supp;
        if (sources.size() == 1)
        {
            supp = sources.get(0);
        }
        else
        {
            try
            {
                supp = new UnionDataTable(suppName, sources.toArray(IDataTable[]::new));
            }
            catch (IllegalArgumentException e)
            {
                throw new MergeException(suppName
                        + ": the supplemental datasets cannot be read as one: " + e.getMessage(),
                        e);
            }
        }
        boolean send = request.getStandard()
                .isSend(supp.getMetaData().getColumnIndex("POOLID") >= 0);
        SuppMatcher.Result result = SuppMatcher.match(base, baseDomain, supp, suppName,
                aPending.spec().effectiveKeys(), send, suppIndexObserver);
        DataTableColumnMeta qval = result.qvalIdx() < 0 ? null
                : supp.getMetaData().getColumn(result.qvalIdx());
        List<String> uris = new ArrayList<>(sources.size());
        for (IDataTable source : sources)
        {
            String uri = uriOf(source);
            if (uri != null)
            {
                uris.add(uri);
            }
        }
        // several stacked sources record every URI; one without a URI leaves the key out
        Identity identity = new Identity(MergeMeta.renderKeys(aPending.spec().effectiveKeys()),
                false, uris.size() < sources.size() ? null : String.join(", ", uris));
        List<DataTableColumnMeta> columns = new ArrayList<>();
        @Nullable
        IDataBufferNumeric[] maps = new IDataBufferNumeric[result.columns().size()];
        List<Map<Integer, int[]>> heldBy = new ArrayList<>(maps.length);
        int i = 0;
        for (SuppMatcher.QnamColumn qc : result.columns())
        {
            String name = claim(MergeKind.SUPP, aPending.qualifier(),
                    naming.suppColumnName(aPending.qualifier(), aPending.primaryBase(), qc.qnam()));
            DataTableColumnMeta.DataTableColumnMetaBuilder b = qval == null
                    ? DataTableColumnMeta.builder()
                            .type(net.cumba.datatable.values.DataValueType.STRING)
                    : DataTableColumnMeta.builderFrom(MergeMeta.withoutMergeIdentity(qval));
            b.index(i).name(name).label(qc.label())
                    .addMetaData(MergeMeta.MERGE_KIND, MergeKind.SUPP.name())
                    .addMetaData(MergeMeta.MERGED_SOURCE_COLUMN, qc.qnam());
            identity.tag(b);
            if (qc.error() != null)
            {
                b.addMetaData(MergeMeta.MERGE_ERROR, qc.error());
                issues.add(
                        new MergeIssue(MergeKind.SUPP, suppName, name, qc.error(), qc.errorRows()));
            }
            columns.add(b.build());
            maps[i] = qc.map();
            heldBy.add(qc.heldBy());
            i++;
        }
        int first = columnsSoFar(aTables);
        int tableIndex = aTables.size();
        aTables.add(new SuppPart(partName.toString(), aRows, supp, result.qvalIdx(),
                aPending.baseMap(), columns, maps, heldBy));
        aParts.add(new MergedPart(MergeKind.SUPP, aPending.qualifier(), partName.toString(), first,
                columns.size(), -1, tableIndex));
        return result;
    }


    /** The source table's URI as text, {@code null} when it carries none. */
    private static @Nullable String uriOf(IDataTable aTable)
    {
        java.net.URI uri = aTable.getMetaData().getTableURI();
        return uri == null ? null : uri.toString();
    }

    /**
     * The merge identity a part records on each of its columns ({@code PLAN-feature-finding-merge-
     * view} FMV-D9): {@link MergeMeta#MERGE_KEYS}, {@link MergeMeta#MERGE_JOIN_AS_STRING} and, when
     * the source carries a URI, {@link MergeMeta#MERGED_SOURCE_URI}.
     */
    record Identity(String keys, boolean joinAsString, @Nullable String sourceUri)
    {

        /** Adds the three keys to a column under construction. */
        void tag(DataTableColumnMeta.DataTableColumnMetaBuilder aColumn)
        {
            aColumn.addMetaData(MergeMeta.MERGE_KEYS, keys)
                    .addMetaData(MergeMeta.MERGE_JOIN_AS_STRING, Boolean.toString(joinAsString))
                    .addMetaData(MergeMeta.MERGED_SOURCE_URI, sourceUri);
        }
    }
}
