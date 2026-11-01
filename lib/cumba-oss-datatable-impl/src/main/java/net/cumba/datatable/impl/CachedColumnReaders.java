package net.cumba.datatable.impl;

import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.impl.databuffer.IDataBuffer;
import net.cumba.datatable.impl.databuffer.IDataBufferNumeric;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * The {@link IColumnReader}s of a {@link CachedDataTableColumn} — this twin's own, derived from
 * THIS repository's buffers and {@code createDataValue} arms
 * ({@code PLAN-feature-merged-table-performance} P1b, design 4.1.3). Every reader is
 * {@link IColumnReader.Kind#DIRECT}.
 *
 * <p>
 * ⭐ <b>Each per-kind reader is an existing arm, with the dispatch hoisted.</b> The column's key
 * reads ({@link CachedDataTableColumn#keyMissingValue} and the three typed reads) decide per CALL
 * which arm of {@code AbstractDataBuffer.createDataValue} / {@code AbstractNumericDataBuffer
 * .createDataValue} a cell takes — a field read, a class test, a set lookup. Once a column is
 * complete its buffer is never replaced (no write follows {@code complete()} in main code, design
 * 4.1.4), so {@link #of} decides once, per (declared type, buffer class), and the reader it returns
 * reads only that arm over the captured buffer: no data value, no {@code DataValueMissing}, no
 * boxed number per present cell. The arms make the same public buffer calls the key reads make, so
 * no buffer gains a read and no decode is new.
 * </p>
 *
 * <p>
 * Every read checks the row through {@link CachedDataTableColumn#ensureValidRow(long)} (a later
 * {@code setTableRowCount} reads exactly as through {@code getDataValue}); a row past the stored
 * values reads {@link MissingValue#MIS_ERROR}, as {@code getDataValue} answers it. A typed read of
 * a missing cell and a read for another declared type throw {@link IllegalStateException}. The
 * readers hold only {@code final} fields.
 * </p>
 */
final class CachedColumnReaders
{

    private CachedColumnReaders()
    {
    }


    /**
     * The reader over a complete column's captured buffer: the arm {@code createDataValue} takes
     * for the column's declared type and the buffer's exact class; a boxing {@code DIRECT} reader
     * for every other pair.
     *
     * @param aColumn
     *            the complete column.
     * @param aBuffer
     *            its buffer, which nothing replaces any more.
     * @return the reader.
     */
    static IColumnReader of(CachedDataTableColumn aColumn, IDataBuffer aBuffer)
    {
        // a column built without a declared type (tests, a type-less metadata column) boxes
        IColumnReader arm = aColumn.getType() == null ? null : arm(aColumn, aBuffer);
        return arm != null ? arm : new Boxing(aColumn);
    }


    /** The arm reader for the column's type and the buffer's exact class, or {@code null}. */
    private static @Nullable IColumnReader arm(CachedDataTableColumn aColumn, IDataBuffer aBuffer)
    {
        Class<?> bufferClass = aBuffer.getClass();
        boolean numeric = CachedDataTableColumn.FAST_NUMERIC_BUFFERS.contains(bufferClass);
        boolean object = CachedDataTableColumn.FAST_OBJECT_BUFFERS.contains(bufferClass);
        return switch (aColumn.getType())
        {
        case DOUBLE, LONG -> numeric ? new NumberNumeric(aColumn, (IDataBufferNumeric) aBuffer)
                : object ? new NumberObject(aColumn, aBuffer) : null;
        case STRING -> object ? new StringObject(aColumn, aBuffer) : null;
        default -> null;
        };
    }


    /**
     * The reader of a column that is not complete yet: every read goes through the column's key
     * reads, which re-read the buffer field per call (loading may still replace the buffer). Only
     * tests reach it — every production column is complete before a table is built over it.
     *
     * @param aColumn
     *            the column.
     * @return the reader.
     */
    static IColumnReader perCall(CachedDataTableColumn aColumn)
    {
        return new PerCall(aColumn);
    }


    /** The column's declared type, {@code OTHER} for a column built without one. */
    private static DataValueType declaredOrOther(CachedDataTableColumn aColumn)
    {
        DataValueType type = aColumn.getType();
        return type == null ? DataValueType.OTHER : type;
    }


    private static IllegalStateException notMissing(long aRow)
    {
        return new IllegalStateException("row " + aRow + " is present: ask isMissing first");
    }


    private static IllegalStateException missing(long aRow)
    {
        return new IllegalStateException("row " + aRow + " is missing: ask isMissing first");
    }


    private static IllegalStateException wrongType(DataValueType aDeclared, DataValueType aAsked)
    {
        return new IllegalStateException("a " + aAsked + " read on a " + aDeclared + " reader");
    }


    /** The raw value of a cell the arm calls present: always a {@code Number} there. */
    private static Number presentNumber(@Nullable Object aRaw)
    {
        if (aRaw instanceof Number n)
        {
            return n;
        }
        throw new IllegalStateException("a present numeric cell holds " + aRaw);
    }


    /** {@code AbstractDataBuffer.createDataValue}'s DOUBLE / LONG case over a raw value. */
    private static @Nullable MissingValue objectArmNumberMissing(@Nullable Object aRaw)
    {
        if (aRaw instanceof MissingValue mv)
        {
            return mv;
        }
        if (aRaw instanceof Number n)
        {
            double d = n.doubleValue();
            return Double.isNaN(d) ? MissingValue.forNaN(d) : null;
        }
        return MissingValue.MIS_ERROR;
    }

    /**
     * What every captured reader shares: the column (row check, boxed value) and the buffer size.
     */
    private abstract static class Captured implements IColumnReader
    {

        final CachedDataTableColumn column;

        final DataValueType type;

        final int size;

        Captured(CachedDataTableColumn aColumn, IDataBuffer aBuffer)
        {
            column = aColumn;
            type = aColumn.getType();
            size = aBuffer.size();
        }


        /** The row as a buffer index, checked exactly as {@code getDataValue} checks it. */
        final int index(long aRow)
        {
            return Math.toIntExact(column.ensureValidRow(aRow));
        }


        /**
         * The cell's missing value, or {@code null} for a present cell; {@code aIndex} is below
         * {@link #size}.
         */
        abstract @Nullable MissingValue missingAt(int aIndex);


        @Override
        public final boolean isMissing(long aRow)
        {
            int i = index(aRow);
            return i >= size || missingAt(i) != null;
        }


        @Override
        public final MissingValue missingValue(long aRow)
        {
            int i = index(aRow);
            if (i >= size)
            {
                return MissingValue.MIS_ERROR;
            }
            MissingValue mv = missingAt(i);
            if (mv == null)
            {
                throw notMissing(aRow);
            }
            return mv;
        }


        /**
         * The index of a present cell for a typed read of {@code aAsked}; throws otherwise — the
         * row first ({@code IndexOutOfBoundsException}, as the boxed read), then the type, then a
         * missing cell.
         */
        final int presentIndex(long aRow, DataValueType aAsked)
        {
            int i = index(aRow);
            if (type != aAsked)
            {
                throw wrongType(type, aAsked);
            }
            if (i >= size || missingAt(i) != null)
            {
                throw missing(aRow);
            }
            return i;
        }


        @Override
        public double doubleValue(long aRow)
        {
            index(aRow); // an invalid row throws first, as the boxed read does
            throw wrongType(type, DataValueType.DOUBLE);
        }


        @Override
        public long longValue(long aRow)
        {
            index(aRow); // an invalid row throws first, as the boxed read does
            throw wrongType(type, DataValueType.LONG);
        }


        @Override
        public String stringValue(long aRow)
        {
            index(aRow); // an invalid row throws first, as the boxed read does
            throw wrongType(type, DataValueType.STRING);
        }


        @Override
        public final IDataValue value(long aRow)
        {
            return column.getDataValue(aRow);
        }


        @Override
        public final DataValueType type()
        {
            return type;
        }


        @Override
        public final Kind kind()
        {
            return Kind.DIRECT;
        }
    }


    /**
     * DOUBLE / LONG over a numeric buffer ({@code AbstractNumericDataBuffer.createDataValue}):
     * present unless {@code isMissing}; a missing cell is its {@code MissingValue}, a NaN
     * {@code forNaN}, a {@code null} {@code MIS_UNKNOWN}, anything else {@code MIS}.
     */
    private static final class NumberNumeric extends Captured
    {

        private final IDataBufferNumeric buffer;

        NumberNumeric(CachedDataTableColumn aColumn, IDataBufferNumeric aBuffer)
        {
            super(aColumn, aBuffer);
            buffer = aBuffer;
        }


        @Override
        @Nullable
        MissingValue missingAt(int aIndex)
        {
            if (!buffer.isMissing(aIndex))
            {
                return null;
            }
            Object raw = buffer.getValue(aIndex);
            if (raw instanceof MissingValue mv)
            {
                return mv;
            }
            if (raw instanceof Number n && Double.isNaN(n.doubleValue()))
            {
                return MissingValue.forNaN(n.doubleValue());
            }
            return raw == null ? MissingValue.MIS_UNKNOWN : MissingValue.MIS;
        }


        @Override
        public double doubleValue(long aRow)
        {
            return buffer.getValueAsDouble(presentIndex(aRow, DataValueType.DOUBLE));
        }


        @Override
        public long longValue(long aRow)
        {
            return buffer.getValueAsLong(presentIndex(aRow, DataValueType.LONG));
        }
    }


    /**
     * DOUBLE / LONG over the object buffer ({@code AbstractDataBuffer.createDataValue}'s DOUBLE and
     * LONG cases over the raw value).
     */
    private static final class NumberObject extends Captured
    {

        private final IDataBuffer buffer;

        NumberObject(CachedDataTableColumn aColumn, IDataBuffer aBuffer)
        {
            super(aColumn, aBuffer);
            buffer = aBuffer;
        }


        @Override
        @Nullable
        MissingValue missingAt(int aIndex)
        {
            return objectArmNumberMissing(buffer.getValue(aIndex));
        }


        @Override
        public double doubleValue(long aRow)
        {
            return presentNumber(buffer.getValue(presentIndex(aRow, DataValueType.DOUBLE)))
                    .doubleValue();
        }


        @Override
        public long longValue(long aRow)
        {
            return presentNumber(buffer.getValue(presentIndex(aRow, DataValueType.LONG)))
                    .longValue();
        }
    }


    /**
     * STRING over the object buffer ({@code AbstractDataBuffer}'s STRING arm over the raw value): a
     * {@code MissingValue} is itself, a {@code null} {@code MIS}, a boxed NaN {@code forNaN},
     * anything else present ({@code ""} included).
     */
    private static final class StringObject extends Captured
    {

        private final IDataBuffer buffer;

        StringObject(CachedDataTableColumn aColumn, IDataBuffer aBuffer)
        {
            super(aColumn, aBuffer);
            buffer = aBuffer;
        }


        @Override
        @Nullable
        MissingValue missingAt(int aIndex)
        {
            Object raw = buffer.getValue(aIndex);
            if (raw instanceof MissingValue mv)
            {
                return mv;
            }
            if (raw == null)
            {
                return MissingValue.MIS;
            }
            if (raw instanceof Number n && Double.isNaN(n.doubleValue()))
            {
                return MissingValue.forNaN(n.doubleValue());
            }
            return null;
        }


        @Override
        public String stringValue(long aRow)
        {
            int i = presentIndex(aRow, DataValueType.STRING);
            if (buffer.getValue(i) instanceof String s)
            {
                return s;
            }
            // a present raw value that is not a String: the data value's text decides
            IDataValue dv = column.getDataValue(aRow);
            if (dv.getValue() instanceof String s)
            {
                return s;
            }
            throw new IllegalStateException("row " + aRow + " of a STRING reader holds " + dv);
        }
    }


    /**
     * Every other (type, buffer) pair of the exact column class: {@code DIRECT} — the key path's
     * classification is per table and column class, not per buffer — but each read is the column's
     * boxed value.
     */
    private static final class Boxing implements IColumnReader
    {

        private final CachedDataTableColumn column;

        private final DataValueType type;

        Boxing(CachedDataTableColumn aColumn)
        {
            column = aColumn;
            type = declaredOrOther(aColumn);
        }


        @Override
        public DataValueType type()
        {
            return type;
        }


        @Override
        public boolean isMissing(long aRow)
        {
            return column.getDataValue(aRow).isMissingOrInvalid();
        }


        @Override
        public MissingValue missingValue(long aRow)
        {
            return boxedMissing(column.getDataValue(aRow), aRow);
        }


        @Override
        public double doubleValue(long aRow)
        {
            if (boxedPresent(column.getDataValue(aRow), aRow, type,
                    DataValueType.DOUBLE) instanceof Double d)
            {
                return d;
            }
            throw contradicts(aRow);
        }


        @Override
        public long longValue(long aRow)
        {
            if (boxedPresent(column.getDataValue(aRow), aRow, type,
                    DataValueType.LONG) instanceof Long l)
            {
                return l;
            }
            throw contradicts(aRow);
        }


        @Override
        public String stringValue(long aRow)
        {
            if (boxedPresent(column.getDataValue(aRow), aRow, type,
                    DataValueType.STRING) instanceof String s)
            {
                return s;
            }
            throw contradicts(aRow);
        }


        @Override
        public IDataValue value(long aRow)
        {
            return column.getDataValue(aRow);
        }


        @Override
        public Kind kind()
        {
            return Kind.DIRECT;
        }


        private IllegalStateException contradicts(long aRow)
        {
            return new IllegalStateException("row " + aRow + " of a " + type
                    + " reader holds another type: read value(row)");
        }
    }

    /**
     * The raw value of a present boxed cell for a typed read of {@code aAsked}; throws otherwise.
     */
    private static Object boxedPresent(IDataValue aValue, long aRow, DataValueType aDeclared,
            DataValueType aAsked)
    {
        if (aDeclared != aAsked)
        {
            throw wrongType(aDeclared, aAsked);
        }
        if (aValue.isMissingOrInvalid())
        {
            throw missing(aRow);
        }
        return aValue.getValue();
    }


    /** The missing value of a boxed cell, as {@link IColumnReader#missingValue} defines it. */
    private static MissingValue boxedMissing(IDataValue aValue, long aRow)
    {
        if (!aValue.isMissingOrInvalid())
        {
            throw notMissing(aRow);
        }
        if (aValue.getValue() instanceof MissingValue mv)
        {
            return mv;
        }
        double d = aValue.getValueAsDouble();
        return Double.isNaN(d) ? MissingValue.forNaN(d) : MissingValue.MIS_UNKNOWN;
    }

    /**
     * A column that is not complete: each read through the column's key reads, which re-read the
     * buffer field per call. {@code DIRECT}, for kind parity with the complete column.
     */
    private static final class PerCall implements IColumnReader
    {

        private final CachedDataTableColumn column;

        private final DataValueType type;

        PerCall(CachedDataTableColumn aColumn)
        {
            column = aColumn;
            type = declaredOrOther(aColumn);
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
        public MissingValue missingValue(long aRow)
        {
            MissingValue mv = column.keyMissingValue(aRow);
            if (mv == null)
            {
                throw notMissing(aRow);
            }
            return mv;
        }


        private void requirePresent(long aRow, DataValueType aAsked)
        {
            MissingValue mv = column.keyMissingValue(aRow); // the row check first
            if (type != aAsked)
            {
                throw wrongType(type, aAsked);
            }
            if (mv != null)
            {
                throw missing(aRow);
            }
        }


        @Override
        public double doubleValue(long aRow)
        {
            requirePresent(aRow, DataValueType.DOUBLE);
            return column.keyDoubleValue(aRow);
        }


        @Override
        public long longValue(long aRow)
        {
            requirePresent(aRow, DataValueType.LONG);
            return column.keyLongValue(aRow);
        }


        @Override
        public String stringValue(long aRow)
        {
            requirePresent(aRow, DataValueType.STRING);
            return column.keyStringValue(aRow);
        }


        @Override
        public IDataValue value(long aRow)
        {
            return column.getDataValue(aRow);
        }


        @Override
        public Kind kind()
        {
            return Kind.DIRECT;
        }
    }
}
