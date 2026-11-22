package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import net.cumba.datatable.values.MissingValue;

/**
 * The state of the cell a value-level where clause reads from a row for one check variable
 * (PLAN-bugfix-vlm-matcher-missing-ne section 3), as a {@link ValueLevelReader} answers it: a
 * present value whose text the reader hands over separately ({@link State#TEXT}), a {@link Missing
 * missing} cell of one kind, or no cell ({@link State#ABSENT}, {@link State#UNREAD}). Every
 * instance is a shared constant, so reading a cell allocates nothing (owner ruling 2026-11-21 on
 * BF-C10); no {@code null} crosses {@link ValueLevelMatch}'s API.
 *
 * <ul>
 * <li>{@link State#TEXT} &mdash; a present value; its text is {@link ValueLevelReader#text}
 * ({@code ""} for a stored empty string). The matcher reads a blank text as {@code ""}.</li>
 * <li>{@link Missing} &mdash; a present column whose cell is a {@link MissingValue}, of any kind;
 * one cached instance per kind.</li>
 * <li>{@link State#ABSENT} &mdash; a check variable of the value list's own dataset that the table
 * lacks: it reads its absent-column default (owner ruling BF-Q1 (i)).</li>
 * <li>{@link State#UNREAD} &mdash; no value is read: a variable of another dataset, a variable the
 * caller does not read, a row that has not loaded, a closed model. It never holds (BF-Q1
 * (ii)).</li>
 * </ul>
 */
public sealed interface ValueLevelCell permits ValueLevelCell.Missing, ValueLevelCell.State
{

    /** A missing cell of one kind; one cached instance per kind (no per-row allocation). */
    final class Missing implements ValueLevelCell
    {

        private static final Map<MissingValue, Missing> BY_KIND;
        static
        {
            EnumMap<MissingValue, Missing> byKind = new EnumMap<>(MissingValue.class);
            for (MissingValue k : MissingValue.values())
            {
                byKind.put(k, new Missing(k));
            }
            BY_KIND = Collections.unmodifiableMap(byKind);
        }

        private final MissingValue kind;

        private Missing(MissingValue aKind)
        {
            kind = aKind;
        }


        /**
         * The missing kind.
         *
         * @return the kind.
         */
        public MissingValue kind()
        {
            return kind;
        }


        @Override
        public String toString()
        {
            return "Missing[" + kind.name() + "]";
        }
    }


    /**
     * A present value ({@link #TEXT}), no column of the record's own dataset ({@link #ABSENT}), or
     * no value read ({@link #UNREAD}).
     */
    enum State implements ValueLevelCell
    {
        /** A present value: its text is {@link ValueLevelReader#text}. */
        TEXT,
        /** A check variable of the value list's own dataset that the table lacks. */
        ABSENT,
        /** No value is read. */
        UNREAD
    }

    /**
     * The cached cell of one missing kind.
     *
     * @param aKind
     *            the kind.
     * @return the cell.
     */
    static ValueLevelCell missing(MissingValue aKind)
    {
        return Objects.requireNonNull(Missing.BY_KIND.get(aKind), "every kind is cached");
    }
}
