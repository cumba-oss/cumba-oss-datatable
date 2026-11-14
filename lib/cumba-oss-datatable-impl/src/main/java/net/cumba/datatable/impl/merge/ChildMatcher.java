package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.merge.Cardinality;
import net.cumba.datatable.merge.CardinalityViolationException;
import net.cumba.datatable.merge.ChildMergeSpec;
import net.cumba.datatable.merge.DatasetResolver;
import net.cumba.datatable.merge.JoinToken;
import net.cumba.datatable.merge.RelrecLinks;
import org.jspecify.annotations.Nullable;

/**
 * The parent matching of a {@code Child: true} primary ({@code PLAN-merged-evaluation-table} §3.7,
 * MQ1): each primary row points at a parent record through {@code (RDOMAIN, IDVAR, IDVARVAL)}; the
 * parent rows whose subject key equals the primary row's and whose {@code IDVAR} column equals
 * {@code IDVARVAL} (as text, {@link JoinToken}) are its matches — every one of them, since a
 * grouping {@code IDVAR} may address many parent records (P-13). One part per parent domain, in
 * first-appearance order over the primary rows (or the one fixed parent).
 *
 * <p>
 * <b>SEND (OD-2 in the reverse direction, MET #19; T2 review M2):</b> read under SEND
 * ({@link net.cumba.datatable.merge.MergeStandard}; under {@code UNKNOWN} when the primary carries
 * {@code POOLID}) a primary row whose subject columns are all blank is <b>study-wide</b> — it
 * points at every parent record with that {@code IDVAR} = {@code IDVARVAL} (SENDIG 3.1.1 sec. 8.3)
 * — and {@code POOLID} joins the subject key when both sides carry it and the spec's
 * {@code subjectKeys} do not name it, so a pool's row finds its pool's record only. Under SDTM a
 * blank subject matches a blank subject only (the ruled IG shift, W4 record).
 * </p>
 *
 * <p>
 * An authored {@code Cardinality} is checked like a keyed partner's (P-16, W1 review M4): a parent
 * side declared {@code 1} is a pointer posting holding two parent records, a primary side declared
 * {@code 1} two primary rows carrying one pointer. The IG's {@code n:m} (P-13) checks nothing.
 * </p>
 *
 * <p>
 * <b>The parent index holds only the probed keys ({@code PLAN-corej-sdtm-big-hotspots} HS-1):</b> a
 * pointer column's index first collects the keys the primary rows probe for it, then walks the
 * parent once and keeps only the rows under such a key — O(primary) retention instead of O(parent)
 * (CDISC-CG0371 on SUPPEC over a 4.77 M-row EC held ~0.9 GB). {@link #matchesOf} reads only keys
 * some primary row probes, and for those the postings are the same rows in the same parent order,
 * so the answers are the full build's. An authored right-unique {@code Cardinality} needs every
 * parent duplicate and keeps the full build.
 * </p>
 */
final class ChildMatcher
{

    private static final Logger LOGGER = System.getLogger(ChildMatcher.class.getName());

    private static final String POOLID = "POOLID";

    /** A parent column the pointer names that the parent lacks. */
    record Issue(String parent, String message, List<Long> primaryRows)
    {
    }

    private final IDataTable primary;

    private final ChildMergeSpec spec;

    private final boolean send;

    private final int rdomainCol;

    private final int idvarCol;

    private final int idvarvalCol;

    private final List<String> parentNames = new ArrayList<>();

    private final List<IDataTable> parents = new ArrayList<>();

    private final List<String> unresolved = new ArrayList<>();

    private final Map<String, Integer> ordinalByDomain = new HashMap<>();

    private final List<ParentIndex> indexes = new ArrayList<>();

    private final Map<String, Issue> issues = new LinkedHashMap<>();

    private final int fixedOrdinal;

    /**
     * Whether every parent index is the full build over all parent rows — the oracle of
     * {@code ChildMatcherProbeIndexTest}'s differential.
     */
    private final boolean fullIndex;

    private ChildMatcher(IDataTable aPrimary, ChildMergeSpec aSpec, DatasetResolver aResolver,
            boolean aSend, boolean aFullIndex)
    {
        primary = aPrimary;
        spec = aSpec;
        send = aSend;
        fullIndex = aFullIndex;
        DataTableMeta pm = aPrimary.getMetaData();
        rdomainCol = pm.getColumnIndex(aSpec.getRdomainColumn());
        idvarCol = pm.getColumnIndex(aSpec.getIdvarColumn());
        idvarvalCol = pm.getColumnIndex(aSpec.getIdvarvalColumn());
        String fixed = aSpec.getParentDataset();
        if (fixed != null)
        {
            fixedOrdinal = register(fixed, aResolver);
        }
        else
        {
            fixedOrdinal = -1;
            if (rdomainCol >= 0)
            {
                long rows = aPrimary.getRowCount();
                for (long r = 0; r < rows; r++)
                {
                    String d = RelrecLinks.cell(aPrimary, rdomainCol, r);
                    if (d != null && !d.isBlank() && !ordinalByDomain.containsKey(domainKey(d)))
                    {
                        register(d.strip(), aResolver);
                    }
                }
            }
        }
    }


    private static String domainKey(String aDomain)
    {
        return aDomain.strip().toUpperCase(Locale.ROOT);
    }


    private int register(String aDomain, DatasetResolver aResolver)
    {
        IDataTable parent = aResolver.resolve(aDomain);
        if (parent == null)
        {
            unresolved.add(aDomain);
            ordinalByDomain.put(domainKey(aDomain), -1);
            return -1;
        }
        int ordinal = parents.size();
        parentNames.add(aDomain);
        parents.add(parent);
        indexes.add(new ParentIndex(parent, ordinal));
        ordinalByDomain.put(domainKey(aDomain), ordinal);
        return ordinal;
    }


    /**
     * Builds the matcher: resolves the parent(s) and prepares the lazily built indexes.
     *
     * @param aPrimary
     *            the child primary.
     * @param aSpec
     *            the spec.
     * @param aResolver
     *            the resolver.
     * @param aSend
     *            whether the primary is read under SEND (a subject-less row is study-wide,
     *            {@code POOLID} joins the subject key) rather than SDTM.
     * @return the matcher.
     */
    static ChildMatcher of(IDataTable aPrimary, ChildMergeSpec aSpec, DatasetResolver aResolver,
            boolean aSend)
    {
        return new ChildMatcher(aPrimary, aSpec, aResolver, aSend, false);
    }


    /**
     * {@link #of} with every parent index built in full, over all parent rows — the oracle of
     * {@code ChildMatcherProbeIndexTest}'s differential ({@code PLAN-corej-sdtm-big-hotspots}
     * HS-1).
     *
     * @param aPrimary
     *            the child primary.
     * @param aSpec
     *            the spec.
     * @param aResolver
     *            the resolver.
     * @param aSend
     *            as {@link #of}.
     * @return the matcher.
     */
    static ChildMatcher ofFullIndex(IDataTable aPrimary, ChildMergeSpec aSpec,
            DatasetResolver aResolver, boolean aSend)
    {
        return new ChildMatcher(aPrimary, aSpec, aResolver, aSend, true);
    }


    /**
     * The keys the parent indexes built so far hold, over every parent and pointer column (full and
     * plain postings) — the retention measure of {@code PLAN-corej-sdtm-big-hotspots} HS-1.
     *
     * @return the number of index keys.
     */
    long indexedKeys()
    {
        long n = 0;
        for (ParentIndex index : indexes)
        {
            for (ParentIndex.ColumnIndex ci : index.built())
            {
                n += ci.rows().size() + ci.plainRows().size();
            }
        }
        return n;
    }


    /** The parent domains, by part ordinal. */
    List<String> parentNames()
    {
        return parentNames;
    }


    /** The parent tables, by part ordinal. */
    List<IDataTable> parents()
    {
        return parents;
    }


    /** The parent names the resolver did not supply. */
    List<String> unresolved()
    {
        return unresolved;
    }


    /** The pointer columns the parents lack, by parent. */
    List<Issue> issues()
    {
        return new ArrayList<>(issues.values());
    }


    /**
     * The part ordinal of a primary row's parent, or {@code -1} when the row names no resolvable
     * parent.
     *
     * @param aRow
     *            the primary row.
     * @return the ordinal or {@code -1}.
     */
    int ordinalOf(int aRow)
    {
        if (fixedOrdinal >= 0 || spec.getParentDataset() != null)
        {
            return fixedOrdinal;
        }
        String d = RelrecLinks.cell(primary, rdomainCol, aRow);
        if (d == null || d.isBlank())
        {
            return -1;
        }
        Integer ordinal = ordinalByDomain.get(domainKey(d));
        return ordinal == null ? -1 : ordinal;
    }

    /**
     * A primary row's complete pointer: its parent, pointer column and probe key — the full key, or
     * under SEND the plain key of a study-wide row (its subject columns all blank). A class, not a
     * record, because its key is an array.
     */
    private static final class Pointer
    {

        private final int ordinal;

        private final String idvar;

        private final ParentIndex.@Nullable ColumnIndex index;

        private final Object @Nullable [] key;

        private final boolean studyWide;

        Pointer(int aOrdinal, String aIdvar, ParentIndex.@Nullable ColumnIndex aIndex,
                Object @Nullable [] aKey, boolean aStudyWide)
        {
            ordinal = aOrdinal;
            idvar = aIdvar;
            index = aIndex;
            key = aKey;
            studyWide = aStudyWide;
        }


        boolean studyWide()
        {
            return studyWide;
        }


        int ordinal()
        {
            return ordinal;
        }


        String idvar()
        {
            return idvar;
        }


        ParentIndex.@Nullable ColumnIndex index()
        {
            return index;
        }


        Object @Nullable [] key()
        {
            return key;
        }
    }

    /**
     * The pointer of a primary row, or {@code null} when it names no resolvable parent or leaves
     * {@code IDVAR} / {@code IDVARVAL} blank. The column index is {@code null} when the parent
     * lacks the pointer column, the key then too.
     */
    private @Nullable Pointer pointerOf(int aRow)
    {
        PointerText text = pointerTextOf(aRow);
        if (text == null)
        {
            return null;
        }
        ParentIndex.ColumnIndex ci = indexes.get(text.ordinal()).forColumn(text.idvar());
        if (ci == null)
        {
            return new Pointer(text.ordinal(), text.idvar(), null, null, false);
        }
        return keyed(text, ci, aRow);
    }

    /**
     * A primary row's pointer as read: its parent ordinal, stripped {@code IDVAR},
     * {@code IDVARVAL}.
     */
    private record PointerText(int ordinal, String idvar, String idvarval)
    {
    }

    /**
     * The pointer text of a primary row, or {@code null} when it names no resolvable parent or
     * leaves {@code IDVAR} / {@code IDVARVAL} blank.
     */
    private @Nullable PointerText pointerTextOf(int aRow)
    {
        return pointerTextOf(aRow, ordinalOf(aRow));
    }


    /** {@link #pointerTextOf(int)} for a row whose part ordinal is already known. */
    private @Nullable PointerText pointerTextOf(int aRow, int aOrdinal)
    {
        if (aOrdinal < 0 || idvarCol < 0 || idvarvalCol < 0)
        {
            return null;
        }
        String idvar = RelrecLinks.cell(primary, idvarCol, aRow);
        String idvarval = RelrecLinks.cell(primary, idvarvalCol, aRow);
        if (idvar == null || idvar.isBlank() || idvarval == null || idvarval.isBlank())
        {
            return null;
        }
        return new PointerText(aOrdinal, idvar.strip(), idvarval);
    }


    /**
     * The probe key of a primary row under a column index: the full key, or under SEND the plain
     * key of a study-wide row (its subject columns all blank). The one routine that composes a
     * probe key — {@link #pointerOf} and the index's probe pass both call it, so the key a lookup
     * uses and the key the filtered build keeps cannot drift (HS-1).
     */
    private Pointer keyed(PointerText aText, ParentIndex.ColumnIndex aIndex, int aRow)
    {
        Object[] key = new Object[aIndex.subjectCols().length + 1];
        boolean subjectBlank = aIndex.subjectComponents() > 0;
        for (int i = 0; i < aIndex.subjectCols().length; i++)
        {
            key[i] = RelrecLinks.keyCell(primary, aIndex.primarySubjectCols()[i], aRow);
            subjectBlank &= !aIndex.subjectComponent()[i] || isBlank(key[i]);
        }
        String token = java.util.Objects
                .requireNonNull(JoinToken.normalize(aText.idvarval(), aIndex.numeric()));
        if (send && subjectBlank)
        {
            Object[] plain = aIndex.plainOf(key);
            plain[plain.length - 1] = token;
            return new Pointer(aText.ordinal(), aText.idvar(), aIndex, plain, true);
        }
        key[key.length - 1] = token;
        return new Pointer(aText.ordinal(), aText.idvar(), aIndex, key, false);
    }


    /** Whether a key identity is blank: {@code ""} or a missing value (never a non-empty text). */
    private static boolean isBlank(Object aIdentity)
    {
        return !(aIdentity instanceof String s && !s.isEmpty());
    }


    /**
     * The parent rows a primary row points at, ascending.
     *
     * @param aRow
     *            the primary row.
     * @param aOut
     *            the list to fill (cleared first); empty when the row points at nothing.
     */
    void matchesOf(int aRow, IntList aOut)
    {
        aOut.clear();
        Pointer ptr = pointerOf(aRow);
        if (ptr == null)
        {
            return;
        }
        ParentIndex.ColumnIndex ci = ptr.index();
        Object[] key = ptr.key();
        if (ci == null || key == null)
        {
            int ordinal = ptr.ordinal();
            issues.computeIfAbsent(parentNames.get(ordinal) + "\0" + ptr.idvar(),
                    _ -> new Issue(parentNames.get(ordinal),
                            "pointer column " + ptr.idvar() + " is not a column of parent "
                                    + parentNames.get(ordinal),
                            new ArrayList<>()))
                    .primaryRows().add((long) aRow);
            return;
        }
        IntList rows = (ptr.studyWide() ? ci.plainRows() : ci.rows()).get(new ObjKey(key));
        if (rows != null)
        {
            for (int i = 0; i < rows.size(); i++)
            {
                aOut.add(rows.get(i));
            }
        }
    }


    /**
     * Checks the authored cardinality (W1 review M4); the IG's {@code n:m} (unauthored, P-13)
     * checks nothing. An authored value other than {@code n:m} wins and is logged as disagreeing
     * with the IG (MET #12 (c)).
     *
     * @throws CardinalityViolationException
     *             naming the dataset, the pointer and the first two rows sharing it.
     */
    void checkCardinality()
    {
        Cardinality authored = spec.getCardinality();
        if (authored == null || authored == Cardinality.MANY_TO_MANY)
        {
            return;
        }
        LOGGER.log(Level.WARNING,
                "{0}: the authored Cardinality {1} of its Child entry disagrees with the IG''s n:m"
                        + " (a pointer may address a group of parent records); it is checked",
                KeyedMatcher.nameOf(primary), authored.text());
        Map<ObjKey, Integer> firstPrimary = new HashMap<>();
        int rows = Math.toIntExact(primary.getRowCount());
        for (int r = 0; r < rows; r++)
        {
            Pointer ptr = pointerOf(r);
            if (ptr == null || ptr.key() == null || !authored.leftUnique())
            {
                continue;
            }
            Object[] key = java.util.Arrays.copyOf(ptr.key(), ptr.key().length + 2);
            key[key.length - 2] = ptr.ordinal();
            key[key.length - 1] = ptr.idvar().toUpperCase(Locale.ROOT);
            Integer first = firstPrimary.putIfAbsent(new ObjKey(key), r);
            if (first != null)
            {
                throw new CardinalityViolationException(
                        authored, KeyedMatcher.nameOf(primary), "(" + parentNames.get(ptr.ordinal())
                                + "." + ptr.idvar() + "=" + ptr.key()[ptr.key().length - 1] + ")",
                        first, r);
            }
        }
        if (!authored.rightUnique())
        {
            return;
        }
        for (int ordinal = 0; ordinal < indexes.size(); ordinal++)
        {
            for (ParentIndex.ColumnIndex ci : indexes.get(ordinal).built())
            {
                int[] dup = ci.firstDuplicate();
                if (dup != null)
                {
                    throw new CardinalityViolationException(authored,
                            KeyedMatcher.nameOf(parents.get(ordinal)),
                            "(" + ci.column() + "=" + ci.firstDuplicateToken() + ")", dup[0],
                            dup[1]);
                }
            }
        }
    }

    /** The lazily built per-pointer-column indexes of one parent. */
    private final class ParentIndex
    {

        /**
         * One pointer column's index: the parent rows per (subject key, token). A class, not a
         * record, because its components are arrays.
         */
        private static final class ColumnIndex
        {

            /** The parent's subject-key columns used (present on both sides). */
            private final int[] subjectCols;

            /** The primary's, index-aligned. */
            private final int[] primarySubjectCols;

            /**
             * Per used column, whether it identifies the subject (or pool) — as opposed to
             * {@code STUDYID} — index-aligned with {@link #subjectCols}.
             */
            private final boolean[] subjectComponent;

            /** Whether the pointer column is numeric. */
            private final boolean numeric;

            /** (subject identities..., token) → parent rows, ascending. */
            private final Map<ObjKey, IntList> rows;

            /**
             * Under SEND: (non-subject identities..., token) → parent rows, ascending — the
             * postings a study-wide row probes; empty under SDTM.
             */
            private final Map<ObjKey, IntList> plainRows;

            /** The pointer column's name on the parent. */
            private final String column;

            /** The first two parent rows sharing a posting, in parent order, or {@code null}. */
            private final int @Nullable [] firstDuplicate;

            /** That posting's token. */
            private final @Nullable String firstDuplicateToken;

            @SuppressWarnings("checkstyle:ParameterNumber")
            ColumnIndex(int[] aSubjectCols, int[] aPrimarySubjectCols, boolean[] aSubjectComponent,
                    boolean aNumeric, Map<ObjKey, IntList> aRows, Map<ObjKey, IntList> aPlainRows,
                    String aColumn, int @Nullable [] aFirstDuplicate,
                    @Nullable String aFirstDuplicateToken)
            {
                subjectCols = aSubjectCols;
                primarySubjectCols = aPrimarySubjectCols;
                subjectComponent = aSubjectComponent;
                numeric = aNumeric;
                rows = aRows;
                plainRows = aPlainRows;
                column = aColumn;
                firstDuplicate = aFirstDuplicate;
                firstDuplicateToken = aFirstDuplicateToken;
            }


            boolean[] subjectComponent()
            {
                return subjectComponent;
            }


            /** The number of used columns that identify the subject. */
            int subjectComponents()
            {
                return subjectComponents(subjectComponent);
            }


            static int subjectComponents(boolean[] aSubjectComponent)
            {
                int n = 0;
                for (boolean s : aSubjectComponent)
                {
                    n += s ? 1 : 0;
                }
                return n;
            }


            /**
             * The plain key of a full key: its non-subject components followed by one free slot for
             * the token.
             */
            Object[] plainOf(Object[] aKey)
            {
                return plainOf(subjectComponent, aKey);
            }


            static Object[] plainOf(boolean[] aSubjectComponent, Object[] aKey)
            {
                Object[] out = new Object[aSubjectComponent.length
                        - subjectComponents(aSubjectComponent) + 1];
                int p = 0;
                for (int i = 0; i < aSubjectComponent.length; i++)
                {
                    if (!aSubjectComponent[i])
                    {
                        out[p++] = aKey[i];
                    }
                }
                return out;
            }


            Map<ObjKey, IntList> plainRows()
            {
                return plainRows;
            }


            String column()
            {
                return column;
            }


            int @Nullable [] firstDuplicate()
            {
                return firstDuplicate;
            }


            @Nullable
            String firstDuplicateToken()
            {
                return firstDuplicateToken;
            }


            int[] subjectCols()
            {
                return subjectCols;
            }


            int[] primarySubjectCols()
            {
                return primarySubjectCols;
            }


            boolean numeric()
            {
                return numeric;
            }


            Map<ObjKey, IntList> rows()
            {
                return rows;
            }
        }

        private final IDataTable parent;

        /** This parent's part ordinal. */
        private final int ordinal;

        private final Map<String, java.util.Optional<ColumnIndex>> byColumn = new HashMap<>();

        ParentIndex(IDataTable aParent, int aOrdinal)
        {
            parent = aParent;
            ordinal = aOrdinal;
        }


        @Nullable
        ColumnIndex forColumn(String aColumn)
        {
            return byColumn.computeIfAbsent(aColumn.toUpperCase(Locale.ROOT),
                    _ -> java.util.Optional.ofNullable(build(aColumn))).orElse(null);
        }


        /** The column indexes built so far (the pointer columns some primary row names). */
        List<ColumnIndex> built()
        {
            List<ColumnIndex> out = new ArrayList<>();
            for (java.util.Optional<ColumnIndex> ci : byColumn.values())
            {
                ci.ifPresent(out::add);
            }
            out.sort(java.util.Comparator.comparing(ColumnIndex::column));
            return out;
        }


        private @Nullable ColumnIndex build(String aColumn)
        {
            DataTableMeta pm = parent.getMetaData();
            DataTableMeta cm = primary.getMetaData();
            int col = pm.getColumnIndex(aColumn);
            if (col < 0)
            {
                return null;
            }
            List<Integer> parentSubject = new ArrayList<>();
            List<Integer> primarySubject = new ArrayList<>();
            List<Boolean> subjectComponent = new ArrayList<>();
            boolean namesPoolid = false;
            for (String name : spec.getSubjectKeys())
            {
                namesPoolid |= POOLID.equalsIgnoreCase(name);
                int pc = pm.getColumnIndex(name);
                int cc = cm.getColumnIndex(name);
                if (pc >= 0 && cc >= 0)
                {
                    parentSubject.add(pc);
                    primarySubject.add(cc);
                    subjectComponent.add(
                            SuppKeyShape.SUBJECT_NAMES.contains(name.toUpperCase(Locale.ROOT)));
                }
            }
            if (send && !namesPoolid && pm.getColumnIndex(POOLID) >= 0
                    && cm.getColumnIndex(POOLID) >= 0)
            {
                // SEND: POOLID joins the subject key when both sides carry it (MET #19)
                parentSubject.add(pm.getColumnIndex(POOLID));
                primarySubject.add(cm.getColumnIndex(POOLID));
                subjectComponent.add(true);
            }
            boolean numeric = ColumnKind.isNumeric(pm.getColumn(col).getType());
            Map<ObjKey, IntList> rows = new HashMap<>();
            Map<ObjKey, IntList> plainRows = new HashMap<>();
            int n = parentSubject.size();
            boolean[] subject = new boolean[n];
            for (int i = 0; i < n; i++)
            {
                subject[i] = subjectComponent.get(i);
            }
            int[] subjectCols = parentSubject.stream().mapToInt(Integer::intValue).toArray();
            int[] primarySubjectCols = primarySubject.stream().mapToInt(Integer::intValue)
                    .toArray();
            String name = pm.getColumn(col).getName();
            Probes probes = fullBuild() ? null
                    : probes(
                            new ColumnIndex(subjectCols, primarySubjectCols, subject, numeric,
                                    Map.of(), Map.of(), name, null, null),
                            aColumn.toUpperCase(Locale.ROOT));
            boolean studyWide = send && ColumnIndex.subjectComponents(subject) > 0;
            // the columns' readers, resolved once (merged-table P1b): no data value per STRING cell
            IColumnReader pointer = parent.reader(col);
            IColumnReader[] subjectReaders = new IColumnReader[n];
            for (int i = 0; i < n; i++)
            {
                subjectReaders[i] = parent.reader(subjectCols[i]);
            }
            long rowCount = parent.getRowCount();
            int[] firstDuplicate = null;
            String firstDuplicateToken = null;
            for (long r = 0; r < rowCount; r++)
            {
                String cell = RelrecLinks.cell(pointer, r);
                if (cell == null)
                {
                    continue;
                }
                String token = java.util.Objects.requireNonNull(JoinToken.normalize(cell, numeric));
                if (probes != null && !probes.tokens().contains(token))
                {
                    continue; // no primary row probes this pointer value
                }
                Object[] key = new Object[n + 1];
                for (int i = 0; i < n; i++)
                {
                    key[i] = RelrecLinks.keyCell(subjectReaders[i], r);
                }
                key[n] = token;
                if (studyWide)
                {
                    Object[] plain = ColumnIndex.plainOf(subject, key);
                    plain[plain.length - 1] = token;
                    ObjKey plainKey = new ObjKey(plain);
                    if (probes == null || probes.plain().contains(plainKey))
                    {
                        plainRows.computeIfAbsent(plainKey, _ -> new IntList(1)).add((int) r);
                    }
                }
                ObjKey fullKey = new ObjKey(key);
                if (probes != null && !probes.full().contains(fullKey))
                {
                    continue;
                }
                IntList posting = rows.computeIfAbsent(fullKey, _ -> new IntList(1));
                posting.add((int) r);
                if (probes == null && firstDuplicate == null && posting.size() == 2)
                {
                    // only the full build sees every duplicate; the right-unique check reads it
                    firstDuplicate = new int[]
                    {
                            posting.get(0), posting.get(1)
                    };
                    firstDuplicateToken = token;
                }
            }
            return new ColumnIndex(subjectCols, primarySubjectCols, subject, numeric, rows,
                    plainRows, name, firstDuplicate, firstDuplicateToken);
        }


        /**
         * Whether this index is built over every parent row: under an authored right-unique
         * {@code Cardinality}, whose check needs every parent duplicate, or for the test oracle.
         */
        private boolean fullBuild()
        {
            Cardinality authored = spec.getCardinality();
            return fullIndex || (authored != null && authored.rightUnique());
        }


        /**
         * The keys the primary rows probe in this parent's index of one pointer column: the rows
         * whose parent is this one and whose stripped {@code IDVAR} names the column, each keyed by
         * {@link ChildMatcher#keyed} exactly as {@link ChildMatcher#pointerOf} keys it.
         *
         * @param aShape
         *            the index's key shape (its postings unused).
         * @param aColumnKey
         *            the pointer column's upper-cased name, as {@code byColumn} keys it.
         */
        private Probes probes(ColumnIndex aShape, String aColumnKey)
        {
            Set<ObjKey> full = new HashSet<>();
            Set<ObjKey> plain = new HashSet<>();
            Set<String> tokens = new HashSet<>();
            int rows = Math.toIntExact(primary.getRowCount());
            for (int r = 0; r < rows; r++)
            {
                // another parent's row is skipped before its pointer cells are read (T2 review A,
                // LOW-1: the probe pass runs once per built index)
                if (ordinalOf(r) != ordinal)
                {
                    continue;
                }
                PointerText text = pointerTextOf(r, ordinal);
                if (text == null || !text.idvar().toUpperCase(Locale.ROOT).equals(aColumnKey))
                {
                    continue;
                }
                Pointer ptr = keyed(text, aShape, r);
                Object[] key = java.util.Objects.requireNonNull(ptr.key());
                (ptr.studyWide() ? plain : full).add(new ObjKey(key));
                tokens.add((String) key[key.length - 1]);
            }
            return new Probes(full, plain, tokens);
        }
    }


    /**
     * The keys the primary rows probe in one pointer column's index: full keys, plain keys (SEND
     * study-wide rows) and every probed token (a cheap prefilter of the parent walk).
     */
    private record Probes(Set<ObjKey> full, Set<ObjKey> plain, Set<String> tokens)
    {
    }
}
