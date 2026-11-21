package net.cumba.datatable;

// OSS-IDENTITY datatable-engine-api: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import net.cumba.datatable.values.MissingValue;

/**
 * What a value-level where clause reads from a row for one check variable
 * (PLAN-bugfix-vlm-matcher-missing-ne section 3): a present value's {@link Text text}, a
 * {@link Missing missing} cell of one kind, or a {@link State state} when no cell is read. No
 * {@code null} crosses {@link ValueLevelMatch}'s API.
 *
 * <ul>
 * <li>{@link Text} &mdash; a present value's text; {@code ""} for a stored empty string. The
 * matcher reads a blank text as {@code ""}.</li>
 * <li>{@link Missing} &mdash; a present column whose cell is a {@link MissingValue}, of any kind;
 * one cached instance per kind, so a reader allocates nothing for it.</li>
 * <li>{@link State#ABSENT} &mdash; a check variable of the value list's own dataset that the table
 * lacks: it reads its absent-column default (owner ruling BF-Q1 (i)).</li>
 * <li>{@link State#UNREAD} &mdash; no value is read: a variable of another dataset, a variable the
 * caller does not read, a row that has not loaded, a closed model. It never holds (BF-Q1
 * (ii)).</li>
 * </ul>
 */
public sealed interface ValueLevelCell
        permits
        ValueLevelCell.Text,
        ValueLevelCell.Missing,
        ValueLevelCell.State
{

    /**
     * A present value's text.
     *
     * @param text
     *            the text; {@code ""} for a stored empty string.
     */
    record Text(String text) implements ValueLevelCell
    {

        /** Refuses a {@code null} text: a reader names a missing cell by {@link Missing}. */
        public Text
        {
            Objects.requireNonNull(text, "text");
        }
    }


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
     * No column of the record's own dataset ({@link #ABSENT}), or no value read ({@link #UNREAD}).
     */
    enum State implements ValueLevelCell
    {
        /** A check variable of the value list's own dataset that the table lacks. */
        ABSENT,
        /** No value is read. */
        UNREAD
    }

    /**
     * A present value's text.
     *
     * @param aText
     *            the text.
     * @return the cell.
     */
    static ValueLevelCell text(String aText)
    {
        return new Text(aText);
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
