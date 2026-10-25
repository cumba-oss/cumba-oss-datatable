package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import net.cumba.datatable.IDataTable;
import net.cumba.datatable.IDataTableColumn;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.impl.ColumnCachedDataTable;
import net.cumba.datatable.impl.view.UnionDataTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.GroupKeyPolicy;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * Reads one key column's cells as <b>key identities</b> — exactly what
 * {@code GroupKeyPolicy.KEEP_MISSING_KEYS.keyIdentity(table.getColumn(c).getDataValue(row))}
 * answers (the identity of {@code keyPart}, in bijection with it), without allocating the
 * {@code IDataValue} (and, on views, the {@code DefaultDataTableColumn}) that path allocates per
 * cell ({@code PLAN-identity-safe-join-caches} D6/D8), and without the {@code KeyPart} wrapper per
 * cell ({@code PLAN-key-match-index-identity-rekey}). The engine's {@code KeyCellReader}, moved
 * into the datatable layer by {@code PLAN-merged-evaluation-table} W1.
 *
 * <p>
 * ⭐⭐ <b>{@link #read} is fast for PRESENT cells only; every other cell takes today's path.</b> The
 * fast read is the COLUMN's: {@link CachedDataTableColumn#presentStringValue} and
 * {@link CachedDataTableColumn#presentNumericValue} answer a present value without building a data
 * value, or say "ask {@code getDataValue}". Each datatable twin derives them from its OWN value
 * creation — the twins' buffer sets and {@code createDataValue} arms differ (the OSS twin has no
 * factor or bit-packed buffers, and tests {@code isMissing} before its numeric type switch where
 * the internal twin tests it per type), so no reproduction of them could live here and be right in
 * both ({@code PLAN-identity-safe-join-caches} D6, as rebuilt at the OSS phase). The engine names
 * no buffer class, and so stays byte-identical across the twins. What the column answers maps onto
 * {@code keyIdentity} exactly: a non-empty {@code DataValueString} is its own {@code String}
 * ({@code Present(s)}'s identity); a non-missing {@code DataValueLong}/{@code DataValueDouble} held
 * exactly by a {@code double} is the canonical {@code Double}
 * ({@code GroupKeyPolicy.numberKeyIdentity}, {@code PresentNumber(value)}'s identity).
 * </p>
 *
 * <p>
 * ⭐ <b>The primitive key read</b> ({@code PLAN-corej-memory-footprint} MO6 (b), owner 2026-10-21):
 * beside {@link #read}, a caller that keys a column itself reads
 * {@code isMissing(row) ? getMissingValue(row) : getDouble(row)} (or {@link #getLong} /
 * {@link #getString}, by {@link #type()}), which on the fast arm allocates nothing per cell — no
 * data value, no {@code DataValueMissing}, no boxed number. The contract, for every row and every
 * reader: {@link #isMissing} is true exactly when {@code read(row)} is a {@link MissingValue}, and
 * then {@link #getMissingValue} is that constant; otherwise, by the declared type,
 * {@code read(row)} is {@code numberKeyIdentity(getDouble(row))} (DOUBLE), the identity of
 * {@code new DataValueLong(getLong(row))} (LONG, exact beyond 2^53) or {@code getString(row)}
 * (STRING, the buffer's own instance, {@code ""} for an empty cell — an empty string is never
 * missing). A NaN is a missing carrier, never a value: a bare NaN is {@code MIS}, any other payload
 * that encodes no marker {@code MIS_UNKNOWN} (ruling BNM N1). A typed getter called for another
 * declared type throws {@link IllegalStateException}; a column of any other type (BOOLEAN, OTHER,
 * …) answers {@link #isMissing} / {@link #getMissingValue} and keeps {@link #read} for its present
 * cells. ⚠ A typed getter is only for a cell {@link #isMissing} calls present: for a missing one
 * its answer is unspecified (the fast arm returns the stored bits without a check).
 * </p>
 *
 * <p>
 * Dispatch is on the EXACT table and column classes, so a class this reader does not know — a view,
 * a mock — always takes the old path ({@link Slow}): safe, never wrong. A {@link UnionDataTable} (a
 * split domain) reads each row through its member ({@link UnionDataTable#memberOf}); a column the
 * member lacks (or defers) is read through the union itself, exactly as before, and answers the
 * union's absent-column default ({@code ""}, present, for STRING; {@code MIS} for every other
 * type).
 * </p>
 */
public interface KeyCellReader
{

    /**
     * The row's key identity.
     *
     * @param aRow
     *            the row in the table this reader was built for.
     * @return exactly {@code KEEP_MISSING_KEYS.keyIdentity(table.getColumn(c).getDataValue(aRow))}
     *         — a {@code String}, a canonical {@code Double}, a {@code Long} or a
     *         {@code MissingValue}.
     */
    Object read(long aRow);


    /**
     * The column's declared type, fixed per reader: it selects which typed getter applies.
     *
     * @return the declared type of the key column.
     */
    DataValueType type();


    /**
     * Whether the cell keys as a {@link MissingValue} — exactly
     * {@code read(aRow) instanceof MissingValue}. Never true for an empty string.
     *
     * @param aRow
     *            the row in the table this reader was built for.
     * @return true for a missing cell.
     */
    boolean isMissing(long aRow);


    /**
     * The missing value a missing cell keys as — the canonical constant {@code read(aRow)} answers,
     * without a {@code DataValueMissing} on the fast arm.
     *
     * @param aRow
     *            a row {@link #isMissing} calls missing.
     * @return the missing value.
     * @throws IllegalStateException
     *             if the cell is not missing.
     */
    MissingValue getMissingValue(long aRow);


    /**
     * The stored {@code double} of a present cell of a DOUBLE column; its key identity is
     * {@code GroupKeyPolicy.numberKeyIdentity(getDouble(aRow))}.
     *
     * @param aRow
     *            a row {@link #isMissing} calls present.
     * @return the stored double.
     * @throws IllegalStateException
     *             if the column is not a DOUBLE column.
     */
    double getDouble(long aRow);


    /**
     * The exact {@code long} of a present cell of a LONG column (no 2^53 limit); its key identity
     * is that of {@code new DataValueLong(getLong(aRow))}.
     *
     * @param aRow
     *            a row {@link #isMissing} calls present.
     * @return the exact long.
     * @throws IllegalStateException
     *             if the column is not a LONG column.
     */
    long getLong(long aRow);


    /**
     * The text of a present cell of a STRING column — its key identity: the buffer's own instance
     * where it holds one, {@code ""} for an empty cell.
     *
     * @param aRow
     *            a row {@link #isMissing} calls present.
     * @return the text.
     * @throws IllegalStateException
     *             if the column is not a STRING column.
     */
    String getString(long aRow);


    /**
     * A reader for column {@code aColumn} of {@code aTable}.
     *
     * @param aTable
     *            the table.
     * @param aColumn
     *            a valid column index of {@code aTable}.
     * @return the reader; the old path for any table or column class other than the two named
     *         above.
     */
    static KeyCellReader of(IDataTable aTable, int aColumn)
    {
        if (aTable.getClass() == ColumnCachedDataTable.class)
        {
            IDataTableColumn column;
            try
            {
                column = aTable.getColumn(aColumn);
            }
            catch (IndexOutOfBoundsException ex)
            {
                // The old path resolved the column per CELL, so a key column the table's metadata
                // names but its held columns lack threw only when a row was read — never for a
                // zero-row table. Resolving it here must not move that throw to build time
                // (review round 1, lane B): such a column reads the old way.
                return new Slow(aTable, aColumn);
            }
            if (column.getClass() == CachedDataTableColumn.class
                    && column instanceof CachedDataTableColumn cached)
            {
                return new Direct(cached);
            }
        }
        if (aTable.getClass() == UnionDataTable.class && aTable instanceof UnionDataTable union)
        {
            return new Union(union, aColumn);
        }
        return new Slow(aTable, aColumn);
    }


    /**
     * One reader per key column; {@code null} where the column is absent ({@code -1}).
     *
     * @param aTable
     *            the table.
     * @param aColumns
     *            the key column indices, {@code -1} where absent.
     * @return the readers, index-aligned with {@code aColumns}.
     */
    static @Nullable KeyCellReader[] of(IDataTable aTable, int[] aColumns)
    {
        @Nullable
        KeyCellReader[] readers = new KeyCellReader[aColumns.length];
        for (int i = 0; i < aColumns.length; i++)
        {
            readers[i] = aColumns[i] < 0 ? null : of(aTable, aColumns[i]);
        }
        return readers;
    }

    /**
     * The old path, for any table or column class this interface does not know: a data value per
     * cell, classified by {@code keyIdentity} — correct, allocating, and {@code getColumn} per row.
     * The typed getters answer from that identity, so a cell whose value contradicts the column's
     * declared type (a view whose metadata names another type) throws {@link IllegalStateException}
     * rather than answer a different key than {@link #read} does. Stateless.
     */
    final class Slow implements KeyCellReader
    {

        private final IDataTable table;

        private final int column;

        Slow(IDataTable aTable, int aColumn)
        {
            table = aTable;
            column = aColumn;
        }


        /**
         * The typed-getter guard of every reader: {@code aAsked} must be the reader's declared
         * type. A static of this nested class, not a private interface method, which SpotBugs reads
         * as never called.
         */
        static void requireType(DataValueType aDeclared, DataValueType aAsked)
        {
            if (aDeclared != aAsked)
            {
                throw new IllegalStateException(
                        "a " + aAsked + " key read on a " + aDeclared + " key column");
            }
        }


        /**
         * The {@code getMissingValue} guard of every reader: a present cell has no missing value.
         */
        static IllegalStateException notMissing(long aRow, Object aIdentity)
        {
            return new IllegalStateException("row " + aRow + " is not missing (it keys as "
                    + aIdentity + "): ask isMissing first");
        }


        @Override
        public Object read(long aRow)
        {
            return GroupKeyPolicy.KEEP_MISSING_KEYS
                    .keyIdentity(table.getColumn(column).getDataValue(aRow));
        }


        /** {@inheritDoc} From the table's metadata, read per call: building never throws. */
        @Override
        public DataValueType type()
        {
            return table.getMetaData().getColumn(column).getType();
        }


        @Override
        public boolean isMissing(long aRow)
        {
            return read(aRow) instanceof MissingValue;
        }


        @Override
        public MissingValue getMissingValue(long aRow)
        {
            Object identity = read(aRow);
            if (identity instanceof MissingValue mv)
            {
                return mv;
            }
            throw notMissing(aRow, identity);
        }


        @Override
        public double getDouble(long aRow)
        {
            requireType(type(), DataValueType.DOUBLE);
            Object identity = read(aRow);
            if (identity instanceof Double d)
            {
                return d;
            }
            throw new IllegalStateException("row " + aRow + " of a DOUBLE key column keys as "
                    + identity + ", not as a number a double holds: ask isMissing first");
        }


        @Override
        public long getLong(long aRow)
        {
            requireType(type(), DataValueType.LONG);
            Object identity = read(aRow);
            if (identity instanceof Long l)
            {
                return l;
            }
            // a long a double holds exactly keys as its canonical Double
            if (identity instanceof Double d && d >= -0x1p63 && d < 0x1p63
                    && Double.compare(Math.rint(d), d) == 0)
            {
                return (long) d.doubleValue();
            }
            throw new IllegalStateException("row " + aRow + " of a LONG key column keys as "
                    + identity + ", not as a long: ask isMissing first");
        }


        @Override
        public String getString(long aRow)
        {
            requireType(type(), DataValueType.STRING);
            Object identity = read(aRow);
            if (identity instanceof String s)
            {
                return s;
            }
            throw new IllegalStateException("row " + aRow + " of a STRING key column keys as "
                    + identity + ", not as text: ask isMissing first");
        }
    }


    /**
     * A {@link CachedDataTableColumn} of a {@link ColumnCachedDataTable}: present cells straight
     * from the buffer, everything else the old way. A named class (not a lambda) so a test can
     * prove the dispatcher chose it, and it counts its fall-backs so a test can prove the fast arm
     * is what answered (review round 1, lane B, MEDIUM). Not confined to one thread: a
     * {@code KeyedMatcher} keeps its readers for its lifetime, and the lazy key-match view probes
     * through them from several threads at once (§3.10). The plain counter is therefore only a test
     * instrument read at quiescence — a racing increment may be lost, and no answer depends on it
     * (PACK G fold, G4 review). The primitive key read is the column's
     * ({@link CachedDataTableColumn#keyMissingValue} and the three typed reads), derived per twin
     * from its own value creation like the present-value reads {@link #read} uses; it counts no
     * fall-backs.
     */
    final class Direct implements KeyCellReader
    {

        private final CachedDataTableColumn column;

        private final DataValueType type;

        /**
         * 2^53: below it in magnitude every {@code long} is held exactly by the {@code double} the
         * fast read answers.
         */
        private static final double TWO_53 = 0x1p53;

        private long fallbacks;

        Direct(CachedDataTableColumn aColumn)
        {
            column = aColumn;
            type = aColumn.getType();
        }


        @Override
        public Object read(long aRow)
        {
            // The column's present-value reads call ensureValidRow first — the very check
            // getDataValue makes — so a bad row throws the same exception, message included.
            switch (type)
            {
            case STRING ->
            {
                String s = column.presentStringValue(aRow);
                if (s != null)
                {
                    return s;
                }
            }
            case LONG, DOUBLE ->
            {
                double v = column.presentNumericValue(aRow);
                // A LONG beyond 2^53 may be one no double holds exactly: its identity is the exact
                // Long, which only the value itself can decide, so it takes the old path
                // (PLAN-grouping-key-identity L1 -- the fast and the slow reader must agree).
                if (!Double.isNaN(v) && (type == DataValueType.DOUBLE || Math.abs(v) < TWO_53))
                {
                    return GroupKeyPolicy.numberKeyIdentity(v);
                }
            }
            default ->
            {
                // no fast read for any other declared type
            }
            }
            fallbacks++;
            return GroupKeyPolicy.KEEP_MISSING_KEYS.keyIdentity(column.getDataValue(aRow));
        }


        @Override
        public DataValueType type()
        {
            return type;
        }


        @Override
        public boolean isMissing(long aRow)
        {
            return column.keyMissingValue(aRow) != null;
        }


        @Override
        public MissingValue getMissingValue(long aRow)
        {
            MissingValue mv = column.keyMissingValue(aRow);
            if (mv == null)
            {
                throw Slow.notMissing(aRow, read(aRow));
            }
            return mv;
        }


        @Override
        public double getDouble(long aRow)
        {
            Slow.requireType(type, DataValueType.DOUBLE);
            return column.keyDoubleValue(aRow);
        }


        @Override
        public long getLong(long aRow)
        {
            Slow.requireType(type, DataValueType.LONG);
            return column.keyLongValue(aRow);
        }


        @Override
        public String getString(long aRow)
        {
            Slow.requireType(type, DataValueType.STRING);
            return column.keyStringValue(aRow);
        }


        /** Returns how many cells this reader answered the old way — the test instrument. */
        long fallbacks()
        {
            return fallbacks;
        }
    }


    /**
     * A split-domain union: each row is read through the member that holds it, with that member's
     * own reader (built lazily); a column the member lacks is read through the union, exactly as
     * before — the union's absent-column default ({@code ""}, present, for STRING; {@code MIS} for
     * every other type). Not confined to one thread, like every reader: two concurrent first
     * touches of a member may each build its reader, and the later plain write wins — the readers
     * are equivalent and stateless for the answer, so every probe reads the same cell (PACK G
     * fold). The primitive key read delegates the same way, after its own type check.
     */
    final class Union implements KeyCellReader
    {

        private final UnionDataTable table;

        private final int column;

        private final @Nullable KeyCellReader[] perMember;

        private final KeyCellReader viaUnion;

        /** The union column's declared type, read from its metadata on first use (benign race). */
        private @Nullable DataValueType type;

        Union(UnionDataTable aUnion, int aColumn)
        {
            table = aUnion;
            column = aColumn;
            perMember = new KeyCellReader[aUnion.memberCount()];
            viaUnion = new Slow(aUnion, aColumn);
        }


        /**
         * The reader for a row of member {@code aMember}: that member's own (built on first touch),
         * or the union's for a column the member lacks ({@code aMemberColumn < 0}).
         */
        private KeyCellReader readerFor(int aMember, int aMemberColumn)
        {
            if (aMemberColumn < 0)
            {
                return viaUnion;
            }
            KeyCellReader r = perMember[aMember];
            if (r == null)
            {
                r = of(table.member(aMember), aMemberColumn);
                perMember[aMember] = r;
            }
            return r;
        }


        /** The row to hand the reader {@link #readerFor} chose for union row {@code aRow}. */
        private long memberRow(int aMember, int aMemberColumn, long aRow)
        {
            return aMemberColumn < 0 ? aRow : aRow - table.memberRowStart(aMember);
        }


        @Override
        public Object read(long aRow)
        {
            int m = table.memberOf(aRow); // throws exactly as getDataValue does for a bad row
            int memberColumn = table.memberColumnOf(m, column);
            return readerFor(m, memberColumn).read(memberRow(m, memberColumn, aRow));
        }


        /** {@inheritDoc} The union column's, from the union's metadata: building never throws. */
        @Override
        public DataValueType type()
        {
            DataValueType t = type;
            if (t == null)
            {
                t = table.getMetaData().getColumn(column).getType();
                type = t;
            }
            return t;
        }


        @Override
        public boolean isMissing(long aRow)
        {
            int m = table.memberOf(aRow);
            int memberColumn = table.memberColumnOf(m, column);
            return readerFor(m, memberColumn).isMissing(memberRow(m, memberColumn, aRow));
        }


        @Override
        public MissingValue getMissingValue(long aRow)
        {
            int m = table.memberOf(aRow);
            int memberColumn = table.memberColumnOf(m, column);
            return readerFor(m, memberColumn).getMissingValue(memberRow(m, memberColumn, aRow));
        }


        @Override
        public double getDouble(long aRow)
        {
            Slow.requireType(type(), DataValueType.DOUBLE);
            int m = table.memberOf(aRow);
            int memberColumn = table.memberColumnOf(m, column);
            return readerFor(m, memberColumn).getDouble(memberRow(m, memberColumn, aRow));
        }


        @Override
        public long getLong(long aRow)
        {
            Slow.requireType(type(), DataValueType.LONG);
            int m = table.memberOf(aRow);
            int memberColumn = table.memberColumnOf(m, column);
            return readerFor(m, memberColumn).getLong(memberRow(m, memberColumn, aRow));
        }


        @Override
        public String getString(long aRow)
        {
            Slow.requireType(type(), DataValueType.STRING);
            int m = table.memberOf(aRow);
            int memberColumn = table.memberColumnOf(m, column);
            return readerFor(m, memberColumn).getString(memberRow(m, memberColumn, aRow));
        }


        /** Returns the reader built for member {@code aMember}, or {@code null} — for tests. */
        @Nullable
        KeyCellReader memberReader(int aMember)
        {
            return perMember[aMember];
        }
    }
}
