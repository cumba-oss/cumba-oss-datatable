package net.cumba.datatable.view;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import net.cumba.datatable.AbstractDataTable;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.DataTableMetaEncodings;
import net.cumba.datatable.ExMsgs;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.help.CDT;
import net.cumba.datatable.values.DataValueSupport;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * A read-only {@link IDataTable} that presents several member tables as one, rows stacked in member
 * order. Columns are the ordered, first-seen union of the members' columns; a cell whose member
 * lacks the column reads as the column type's absent-column default (owner ruling {@code SVY OQ8}
 * ⓑ, register {@code D34 #3/#4}): {@link #getDataValue(long, int)} returns the present empty string
 * {@code ""} for a STRING column and a shared MISSING {@link IDataValue} for every other type,
 * {@link #getValue(long, int)} its raw form ({@code ""} / {@link MissingValue#MIS}) — never
 * {@code null}, register {@code D46}. Built for split CDISC domains
 * ({@code lbch}/{@code lbhe}/{@code lbur} → {@code LB}); copies nothing.
 *
 * <p>
 * {@code getRealRowIndex} is <em>member-local</em> (it forwards to the owning member), so
 * {@link IDataTable#getRowName(long)} and {@link IDataTable#getDisplayRowIndex(long)} are
 * degenerate on a union — two union rows from different members can report the same real row index,
 * and {@code getDisplayRowIndex} returns the first such row. A union is only ever used as a
 * <em>joined</em> table, whose real row index no production consumer reads; consumers needing
 * provenance use {@link #memberOf(long)}. Note also that a downstream {@code RowFindingSlab} built
 * from member-local real row indexes would violate its documented "sorted ascending, distinct"
 * invariant — another reason the union must never become a primary/eval table.
 * </p>
 *
 * <p>
 * Encoding: the union carries the members' <b>agreed</b> {@code Encoding} / {@code EncodingSource}
 * pair (owner ruling B2-Q4 ⓐ, 2026-10-16;
 * {@link DataTableMetaEncodings#putAgreedEncoding(DataTableMeta.DataTableMetaBuilder, DataTableMeta...)}):
 * the common charset, {@code MIXED} when the members differ, neither key when any member has none;
 * the source agreed, else the least certain present. The rule engine evaluates sub-contexts over a
 * split domain and counts bytes in the evaluated table's {@code Encoding}, so the union reports
 * what its rows were decoded with.
 * </p>
 *
 * <p>
 * Note on {@link IDataTable#hashCodeAt(long, int)}: it is deliberately not overridden. A
 * member-absent cell answers the raw form of its absent-column default from {@code getValue}
 * ({@code PLAN-grouping-key-identity} review round 1, M1 — it answered {@code null} before): in a
 * non-STRING column {@link MissingValue#MIS}, which hashes via
 * {@code MissingValue.hashCodeStable()} exactly as a present-but-{@code MIS} cell does; in a STRING
 * column {@code ""}, which hashes as a stored {@code ""} does (owner ruling {@code SVY OQ8} ⓑ).
 * Either way the hash index groups the absent cell with the stored value it equals, as the key
 * identity does.
 * </p>
 *
 * <p>
 * Guards (checked in the constructor, all {@link IllegalArgumentException}): at least one member;
 * no {@code null} member or member metadata; members must agree on
 * {@link DataTableMeta#isColumnNameCaseSensitive()} (a <b>new</b> guard — {@code MergeDataTable}
 * tolerates disagreement by ANDing the flags, but a row-stacking union cannot map columns across
 * members under two different equality rules); no member may report an unknown row count
 * ({@code -1}, permitted by {@link IDataTable#getRowCount()}); the summed row count must fit in
 * {@code int} (the engine narrows row counts to {@code int} throughout — mirrors
 * {@code ChildMatchPreMerger}'s parent guard); and members must agree on each shared column's
 * {@link DataValueType} (a type clash across members fails the union — the caller maps it to a
 * rule-level ERROR rather than coercing values). A member whose column holds no value in any row
 * (every cell a missing value or {@code ""}) is no evidence of a type: it takes the valued members'
 * type and reads as a member lacking the column; when no member holds a value the column is STRING
 * (owner ruling {@code ECT-Q7} ⓐ, {@link UnionColumnTypes}).
 * </p>
 */
public final class UnionDataTable extends AbstractDataTable implements RowSourced
{

    /**
     * Table-level custom metadata key listing the member table names, comma-joined in member order
     * (e.g. {@code "lbch,lbhe,lbur"}). Naming follows {@code MergeDataTable.META_MERGED_FROM} — a
     * <em>column</em>-level convention — rather than the {@code META_KEY_*} table-level keys of
     * {@code DataTableMetaSupport}; chosen deliberately so the two view classes read as a family.
     */
    public static final String META_UNION_OF = "UNION_OF";

    /**
     * Shared "the matched member lacks this column" value of every <b>non-STRING</b> union column —
     * the house idiom: {@link MissingValue#MIS}, the absent-column default of a numeric / boolean /
     * other column (register {@code D34 #3/#4}). Never {@code null}, and
     * {@code isMissingOrInvalid()} is {@code true}. A STRING column's default is {@code ""} (see
     * {@link #absentDefaults}).
     */
    private static final IDataValue MISSING_VALUE = DataValueSupport.getAsDataValue(null,
            DataValueType.MISSING);

    /** The member tables, rows stacked in this order. Defensive copy of the constructor arg. */
    private final IDataTable[] members;

    /**
     * {@code rowOffsets[i]} = first union row of member {@code i}; {@code [members.length]} =
     * total.
     */
    private final long[] rowOffsets;

    /**
     * {@code memberColOfUnionCol[member][unionCol]} → member column index, or {@code -1} when
     * absent or deferred (no value in any row and another type than the union column's; owner
     * ruling {@code ECT-Q7} ⓐ, {@link UnionColumnTypes}).
     */
    private final int[][] memberColOfUnionCol;

    /**
     * {@code absentDefaults[unionColumn]} → the value a cell reads when its owning member lacks the
     * column: the column type's absent-column default (owner ruling {@code SVY OQ8} ⓑ, 2026-10-16:
     * <i>"we always want the default value for an absent column"</i>; register {@code D34 #3/#4}) —
     * {@code DataValueSupport.defaultForType(STRING)}, the present {@code ""}, for a STRING column,
     * and the shared {@link #MISSING_VALUE} for every other type. One value per column, built once,
     * so the read allocates nothing; {@code getValue} answers its raw form, so the hash index and
     * the key identity agree.
     */
    private final IDataValue[] absentDefaults;

    /**
     * Creates the union of the given member tables under the given table name.
     *
     * @param aName
     *            the union's table name — for a split CDISC domain, the domain code (e.g.
     *            {@code LB}). The union's metadata is built fresh: it does <b>not</b> inherit
     *            member 0's {@code tableURI} or custom metadata.
     * @param aMembers
     *            the member tables, in the row-stacking order.
     * @throws IllegalArgumentException
     *             if the members do not meet the requirements listed in the class Javadoc.
     */
    public UnionDataTable(String aName, IDataTable... aMembers) throws IllegalArgumentException
    {
        Objects.requireNonNull(aName, "aName");
        if (CDT.isEmptyOrNull(aMembers))
        {
            throw new IllegalArgumentException("At least 1 member table has to be given!");
        }
        this.members = Arrays.copyOf(aMembers, aMembers.length);
        validateMembers(this.members);

        this.rowOffsets = new long[this.members.length + 1];
        long total = 0;
        for (int i = 0; i < this.members.length; i++)
        {
            rowOffsets[i] = total;
            total += this.members[i].getRowCount();
            if (total > Integer.MAX_VALUE)
            {
                throw new IllegalArgumentException(
                        "member row counts sum past the supported int range (%d rows and counting at member %s)"
                                .formatted(total, nameOf(this.members[i])));
            }
        }
        rowOffsets[this.members.length] = total;

        List<DataTableColumnMeta> unionCols = new ArrayList<>();
        this.memberColOfUnionCol = buildColumnMap(this.members, unionCols);
        this.absentDefaults = buildAbsentDefaults(unionCols);

        // MergeDataTable idiom: assign fields first, setMetaData(...) LAST (AbstractDataTable has
        // no meta-taking constructor).
        setMetaData(createMetaData(aName, this.members, unionCols, total));
    }


    /**
     * The type the split-domain constructor {@link #UnionDataTable(String, IDataTable...)} gives
     * {@code aColumn} over {@code aMembers}, without building the union (owner ruling
     * {@code ECT-Q7} ⓐ, {@link UnionColumnTypes}). Members that lack the column are skipped; when
     * the members that declare it agree, that type is returned without scanning a cell; otherwise a
     * member whose column holds no value in any row is deferred and the column takes the type of
     * the members that hold a value (STRING when every member is blank).
     *
     * <p>
     * The engine's scope gates call this with a split domain's member tables, so that adding an
     * empty member never changes a scope verdict the union itself would not change.
     * </p>
     *
     * @param aMembers
     *            the member tables, in union order.
     * @param aColumn
     *            the column name, matched under each member's own column-name case-sensitivity.
     * @return the resolved type, or {@code null} when two members holding values declare different
     *         types (the union would fail) or no member declares the column.
     */
    public static @Nullable DataValueType resolvedColumnType(IDataTable[] aMembers, String aColumn)
    {
        return UnionColumnTypes.resolvedType(aMembers, aColumn);
    }


    /** Null-member / null-meta / case-sensitivity / unknown-row-count guards. */
    private static void validateMembers(IDataTable[] aMembers)
    {
        Boolean caseSensitive = null;
        for (int i = 0; i < aMembers.length; i++)
        {
            IDataTable t = aMembers[i];
            if (t == null)
            {
                throw new IllegalArgumentException(
                        "Members must not contain any null references. Found null at index %d."
                                .formatted(i));
            }
            DataTableMeta m = t.getMetaData();
            if (m == null)
            {
                throw new IllegalArgumentException(
                        "Members must contain metadata. Found null metadata at index %d."
                                .formatted(i));
            }
            if (t.getRowCount() < 0)
            {
                throw new IllegalArgumentException(
                        "member %s reports an unknown row count (%d); a union needs every member's row count"
                                .formatted(nameOf(t), t.getRowCount()));
            }
            if (caseSensitive == null)
            {
                caseSensitive = m.isColumnNameCaseSensitive();
            }
            else if (caseSensitive != m.isColumnNameCaseSensitive())
            {
                throw new IllegalArgumentException(
                        "members disagree on column-name case-sensitivity (member %s: %s, expected %s)"
                                .formatted(nameOf(t), m.isColumnNameCaseSensitive(),
                                        caseSensitive));
            }
        }
    }


    /**
     * First-seen ordered column union; fills {@code aUnionCols} and returns the per-member
     * union-column → member-column map. A shared column whose {@link DataValueType} differs between
     * members holding values in it fails the union; a member whose column holds no value in any row
     * takes the valued members' type and maps to {@code -1}, like a member lacking the column
     * (owner ruling {@code ECT-Q7} ⓐ, {@link UnionColumnTypes}). Members that agree on every type
     * are never scanned.
     */
    private static int[][] buildColumnMap(IDataTable[] aMembers,
            List<DataTableColumnMeta> aUnionCols)
    {
        boolean caseSensitive = aMembers[0].getMetaData().isColumnNameCaseSensitive();
        Map<String, Integer> unionIndexOfName = new HashMap<>();
        BitSet disagreeing = new BitSet();

        for (IDataTable t : aMembers)
        {
            DataTableMeta m = t.getMetaData();
            for (int c = 0; c < m.getColumnCount(); c++)
            {
                DataTableColumnMeta cm = m.getColumn(c);
                String key = caseSensitive ? cm.getName() : cm.getName().toLowerCase(Locale.ROOT);
                Integer existing = unionIndexOfName.get(key);
                if (existing == null)
                {
                    unionIndexOfName.put(key, aUnionCols.size());
                    aUnionCols.add(
                            DataTableColumnMeta.builderFrom(cm).index(aUnionCols.size()).build());
                }
                else if (aUnionCols.get(existing).getType() != cm.getType())
                {
                    disagreeing.set(existing);
                }
            }
        }

        int[][] maps = new int[aMembers.length][];
        for (int i = 0; i < aMembers.length; i++)
        {
            DataTableMeta m = aMembers[i].getMetaData();
            int[] map = new int[aUnionCols.size()];
            Arrays.fill(map, -1);
            for (int c = 0; c < m.getColumnCount(); c++)
            {
                String key = caseSensitive ? m.getColumn(c).getName()
                        : m.getColumn(c).getName().toLowerCase(Locale.ROOT);
                // The first pass registered every key, so the lookup cannot miss.
                map[Objects.requireNonNull(unionIndexOfName.get(key))] = c;
            }
            maps[i] = map;
        }

        for (int c = disagreeing.nextSetBit(0); c >= 0; c = disagreeing.nextSetBit(c + 1))
        {
            DataTableColumnMeta resolved = switch (UnionColumnTypes.resolve(aMembers, maps, c))
            {
            case UnionColumnTypes.Typed(DataTableColumnMeta column) -> column;
            case UnionColumnTypes.Clash(int first, int other) -> throw clash(aMembers, maps, c,
                    first, other);
            };
            // The name stays the first-seen one, like the column's position; the rest follows
            // the member the type came from.
            aUnionCols.set(c, DataTableColumnMeta.builderFrom(resolved).index(c)
                    .name(aUnionCols.get(c).getName()).build());
        }
        return maps;
    }


    /** The rejection of a union column two valued members declare with different types. */
    private static IllegalArgumentException clash(IDataTable[] aMembers, int[][] aMaps,
            int aUnionColumn, int aFirst, int aOther)
    {
        DataTableColumnMeta firstCol = aMembers[aFirst].getMetaData()
                .getColumn(aMaps[aFirst][aUnionColumn]);
        DataTableColumnMeta otherCol = aMembers[aOther].getMetaData()
                .getColumn(aMaps[aOther][aUnionColumn]);
        return new IllegalArgumentException("members disagree on column %s (%s:%s vs %s:%s)"
                .formatted(firstCol.getName(), nameOf(aMembers[aFirst]), firstCol.getType(),
                        nameOf(aMembers[aOther]), otherCol.getType()));
    }


    /**
     * The per-column absent-column defaults ({@link #absentDefaults}). The union column's type is
     * one type by construction ({@link #buildColumnMap} rejects a clash and defers a blank member
     * of another type), so the default is well defined.
     *
     * @param aUnionCols
     *            the union's columns.
     * @return {@code [unionColumn]} → the value a member-absent cell reads.
     */
    private static IDataValue[] buildAbsentDefaults(List<DataTableColumnMeta> aUnionCols)
    {
        IDataValue[] defaults = new IDataValue[aUnionCols.size()];
        for (int c = 0; c < defaults.length; c++)
        {
            DataValueType type = aUnionCols.get(c).getType();
            defaults[c] = type == DataValueType.STRING ? DataValueSupport.defaultForType(type)
                    : MISSING_VALUE;
        }
        return defaults;
    }


    private static DataTableMeta createMetaData(String aName, IDataTable[] aMembers,
            List<DataTableColumnMeta> aUnionCols, long aTotalRows)
    {
        StringJoiner memberNames = new StringJoiner(",");
        DataTableMeta[] memberMetas = new DataTableMeta[aMembers.length];
        for (int i = 0; i < aMembers.length; i++)
        {
            memberNames.add(nameOf(aMembers[i]));
            memberMetas[i] = aMembers[i].getMetaData();
        }
        // Built fresh (no builderFrom(member 0)): the union must not inherit member 0's tableURI
        // or custom metadata — DataTableMetaBuilder.addMetaData keeps the FIRST value for a
        // duplicate key, so an inherited UNION_OF would shadow the one added here. The only other
        // custom metadata is the members' agreed Encoding pair (B2-Q4 ⓐ).
        DataTableMeta.DataTableMetaBuilder builder = DataTableMeta.builder()//
                .name(aName)//
                .columnNameCaseSensitive(aMembers[0].getMetaData().isColumnNameCaseSensitive())//
                .setColumns(aUnionCols)//
                .rowCount(aTotalRows)//
                .totalRowCount(aTotalRows)//
                .addMetaData(META_UNION_OF, memberNames.toString());
        DataTableMetaEncodings.putAgreedEncoding(builder, memberMetas);
        return builder.build();
    }


    private static String nameOf(IDataTable aTable)
    {
        DataTableMeta meta = aTable.getMetaData();
        String name = meta != null ? meta.getName() : null;
        return name != null ? name : "?";
    }


    /**
     * The member index holding union row {@code aRow}.
     *
     * @param aRow
     *            the 0-based union row index.
     * @return the 0-based member index.
     * @throws IndexOutOfBoundsException
     *             if {@code aRow} is not a valid union row index.
     */
    public int memberOf(long aRow) throws IndexOutOfBoundsException
    {
        ensureValidRow(aRow);
        int m = Arrays.binarySearch(rowOffsets, aRow);
        if (m < 0)
        {
            m = -m - 2;
        }
        else
        {
            // An exact offset hit may sit on a zero-row member (equal consecutive offsets); the
            // row belongs to the first following member that actually has rows.
            while (rowOffsets[m + 1] == aRow)
            {
                m++;
            }
        }
        return m;
    }


    /**
     * The number of member tables, zero-row members included.
     *
     * <p>
     * Part of the read-only member API ({@code PLAN-identity-safe-join-caches} D8), which lets a
     * reader bypass the union and read a member directly. See {@link #memberColumnOf(int, int)} for
     * the invariant that ties the five member methods to {@link #getDataValue(long, int)}.
     * </p>
     *
     * @return the number of members, at least {@code 1}.
     */
    public int memberCount()
    {
        return members.length;
    }


    /**
     * The member table at the given index, exactly as it was handed to the constructor.
     *
     * @param aMember
     *            the 0-based member index.
     * @return the member table.
     * @throws IndexOutOfBoundsException
     *             if {@code aMember} is not in {@code [0, memberCount())}.
     */
    public IDataTable member(int aMember) throws IndexOutOfBoundsException
    {
        return members[checkMember(aMember)];
    }


    /**
     * The union row index of the given member's first row. For a zero-row member this is the start
     * of the next member that has rows (or the union's row count), and no union row maps to it
     * through {@link #memberOf(long)}.
     *
     * @param aMember
     *            the 0-based member index.
     * @return the union row index of the member's row {@code 0}.
     * @throws IndexOutOfBoundsException
     *             if {@code aMember} is not in {@code [0, memberCount())}.
     */
    public long memberRowStart(int aMember) throws IndexOutOfBoundsException
    {
        return rowOffsets[checkMember(aMember)];
    }


    /**
     * {@inheritDoc}
     *
     * <p>
     * The member holding the row, at the member's own row, labelled with the member's name — a
     * split SUPP names the member a qualifier came from ({@code PLAN-feature-merge-record-numbers}
     * MRN-R2).
     * </p>
     */
    @Override
    public boolean forEachSource(long aRow, RowSourceSink aSink)
    {
        int m = memberOf(aRow);
        IDataTable member = member(m);
        aSink.accept(member, aRow - memberRowStart(m), nameOf(member), null);
        return true;
    }


    /**
     * The given member's column index for a union column.
     *
     * <p>
     * The member API ({@code PLAN-identity-safe-join-caches} D8) guarantees, for every union row
     * {@code r} and union column {@code c}, with {@code m = memberOf(r)},
     * {@code mc = memberColumnOf(m, c)} and {@code rr = r - memberRowStart(m)}:
     * </p>
     * <ul>
     * <li>if {@code mc >= 0}, {@link #getDataValue(long, int) getDataValue(r, c)} is exactly
     * {@code member(m).getDataValue(rr, mc)} — the union adds no conversion;</li>
     * <li>if {@code mc < 0}, {@code getDataValue(r, c)} is the column's absent-column default
     * (owner ruling {@code SVY OQ8} ⓑ; register {@code D34 #3/#4}): for a STRING column the present
     * empty string ({@code isMissingOrInvalid()} is {@code false}), for every other type the
     * union's one shared {@link MissingValue#MIS} value ({@code isMissingOrInvalid()} is
     * {@code true}); and {@link #getValue(long, int)} is that value's raw form ({@code ""} /
     * {@link MissingValue#MIS}) — never {@code null} (register {@code D46};
     * {@code PLAN-grouping-key-identity} review round 1, M1).</li>
     * </ul>
     *
     * @param aMember
     *            the 0-based member index.
     * @param aUnionColumn
     *            the 0-based union column index.
     * @return the member's column index, or {@code -1} when that member lacks the column or its
     *         column is deferred (no value in any row and another type than the union column's;
     *         owner ruling {@code ECT-Q7} ⓐ) — a deferred column reads exactly as an absent one.
     * @throws IndexOutOfBoundsException
     *             if {@code aMember} is not in {@code [0, memberCount())}, or {@code aUnionColumn}
     *             is not a valid union column index.
     */
    public int memberColumnOf(int aMember, int aUnionColumn) throws IndexOutOfBoundsException
    {
        int m = checkMember(aMember);
        checkColumn(aUnionColumn);
        return memberColOfUnionCol[m][aUnionColumn];
    }


    private int checkMember(int aMember)
    {
        if (aMember < 0 || aMember >= members.length)
        {
            throw new IndexOutOfBoundsException(
                    ExMsgs.indexOutOfBounds("member", aMember, 0, members.length));
        }
        return aMember;
    }


    /**
     * {@inheritDoc}
     *
     * <p>
     * The members' generations, summed: a change in any member invalidates the union's cached
     * column contents.
     * </p>
     */
    @Override
    protected long sourceContentGeneration()
    {
        long sum = 0L;
        for (IDataTable t : members)
        {
            sum += t.contentGeneration();
        }
        return sum;
    }


    @Override
    public long getRowCount()
    {
        return rowOffsets[members.length];
    }


    @Override
    public long getRealRowIndex(long aRowIndex) throws IndexOutOfBoundsException
    {
        int m = memberOf(aRowIndex);
        return members[m].getRealRowIndex(aRowIndex - rowOffsets[m]);
    }


    /**
     * {@inheritDoc}
     *
     * <p>
     * A cell whose owning member lacks the column answers the raw form of the very absent-column
     * default {@link #getDataValue(long, int)} answers for it — {@code ""} for a STRING column,
     * {@link MissingValue#MIS} for every other type (owner ruling {@code SVY OQ8} ⓑ, 2026-10-16) —
     * never {@code null}: register {@code D46} (<i>"a null will always be converted to a
     * MissingValue. The null value is not allowed as a data value in the IDataTable."</i>). Until
     * {@code PLAN-grouping-key-identity} review round 1 (M1) this answered {@code null}, so a union
     * column holding a member-absent cell and a stored {@code MIS} on another member split into two
     * groups on the hash index (raw {@code null} ≠ {@code MIS}) while the key identity, built from
     * {@code getDataValue}, made them one — two blocks under one key. M1's union half (absent ⇒
     * {@code MIS} for every type) is superseded by {@code SVY OQ8}: a STRING absent cell now groups
     * with a stored {@code ""}, on both channels alike.
     * </p>
     */
    @Override
    public @Nullable Object getValue(long aRow, int aColumn) throws IndexOutOfBoundsException
    {
        int m = memberOf(aRow); // bounds-checks the row
        checkColumn(aColumn);
        int mc = memberColOfUnionCol[m][aColumn];
        return mc < 0 ? absentDefaults[aColumn].getValue()
                : members[m].getValue(aRow - rowOffsets[m], mc);
    }


    /**
     * {@inheritDoc}
     *
     * <p>
     * Unconditionally the union's own reader ({@code UnionColumnReader}): each row through the
     * reader of the member that holds it, {@link IColumnReader.Kind#UNION} — {@code SLOW} when
     * every member holding the column reads {@code SLOW} — and a member that lacks or defers the
     * column reads the absent-column default (PLAN-feature-merged-table-performance P1b).
     * </p>
     */
    @Override
    public IColumnReader reader(int aColumn)
    {
        return new UnionColumnReader(this, aColumn);
    }


    @Override
    public IDataValue getDataValue(long aRow, int aColumn)
    {
        int m = memberOf(aRow); // bounds-checks the row
        checkColumn(aColumn);
        int mc = memberColOfUnionCol[m][aColumn];
        return mc < 0 ? absentDefaults[aColumn] : members[m].getDataValue(aRow - rowOffsets[m], mc);
    }


    /**
     * {@inheritDoc}
     *
     * <p>
     * A column the owning member lacks (or defers, owner ruling {@code ECT-Q7}) reads its
     * absent-column default, a supplied value, not a merge marker: it is <b>supplied</b>. Every
     * other cell delegates to the member, so a member's marker survives.
     * </p>
     */
    @Override
    public boolean isSupplied(long aRow, int aColumn) throws IndexOutOfBoundsException
    {
        int m = memberOf(aRow); // bounds-checks the row
        checkColumn(aColumn);
        int mc = memberColOfUnionCol[m][aColumn];
        return mc < 0 || members[m].isSupplied(aRow - rowOffsets[m], mc);
    }


    private void checkColumn(int aColumn)
    {
        int colCount = getColumnCount();
        if (aColumn < 0 || aColumn >= colCount)
        {
            throw new IndexOutOfBoundsException(
                    ExMsgs.indexOutOfBounds("column", aColumn, 0, colCount));
        }
    }

}
