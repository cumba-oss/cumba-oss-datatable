package net.cumba.datatable;

// OSS-IDENTITY datatable-column-reader: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.util.function.LongFunction;
import net.cumba.datatable.values.DataValueSupport;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.GroupKeyPolicy;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;

/**
 * The boxing {@link IColumnReader}s every source answers by default, and the key-identity
 * projections of a reader's answers ({@code PLAN-feature-merged-table-performance} MP-D2).
 *
 * <p>
 * The boxing readers are {@link IColumnReader.Kind#SLOW}: one data value per read, read from the
 * source's own {@code getDataValue}, so they answer exactly what the source answers — the
 * {@link IDataTableColumn#reader()} and {@link IDataTable#reader(int)} defaults, and the fallback
 * of any source whose storage an implementation does not resolve. They hold only {@code final}
 * fields.
 * </p>
 */
public final class ColumnReaders
{

    /** 2^53: every {@code long} below it in magnitude is held exactly by a {@code double}. */
    private static final long TWO_53 = 1L << 53;

    private ColumnReaders()
    {
    }


    /**
     * A boxing reader over a column that declares no type: {@code type()} is
     * {@link DataValueType#OTHER}, so it has no typed read — {@link IColumnReader#value(long)} is
     * its read.
     *
     * @param aColumn
     *            the column.
     * @return the reader, {@link IColumnReader.Kind#SLOW}.
     */
    public static IColumnReader column(IDataTableColumn aColumn)
    {
        return new Boxed(aColumn::getDataValue, DataValueType.OTHER);
    }


    /**
     * A boxing reader over a column of a declared type.
     *
     * @param aColumn
     *            the column.
     * @param aType
     *            the column's declared type.
     * @return the reader, {@link IColumnReader.Kind#SLOW}.
     */
    public static IColumnReader column(IDataTableColumn aColumn, DataValueType aType)
    {
        return new Boxed(aColumn::getDataValue, aType);
    }


    /**
     * A boxing reader over the table's own {@code getDataValue(row, aColumn)} — never through
     * {@code getColumn(aColumn)}, so a wrapper forwarding {@code getColumn} to its base still reads
     * {@link IColumnReader.Kind#SLOW}.
     *
     * @param aTable
     *            the table.
     * @param aColumn
     *            a column of the table's metadata.
     * @return the reader, {@link IColumnReader.Kind#SLOW}, typed by the metadata.
     * @throws IndexOutOfBoundsException
     *             when the metadata has no column {@code aColumn}.
     */
    public static IColumnReader table(IDataTable aTable, int aColumn)
    {
        DataValueType type = aTable.getMetaData().getColumn(aColumn).getType();
        return new Boxed(row -> aTable.getDataValue(row, aColumn), type);
    }


    /**
     * The row's <b>key identity</b> — exactly
     * {@code GroupKeyPolicy.KEEP_MISSING_KEYS.keyIdentity(aReader.value(aRow))}, without the data
     * value where the reader resolves its storage: the {@link MissingValue} of a missing cell, the
     * text of a STRING cell ({@code ""} included), the canonical {@code Double} of a number
     * ({@code -0.0} is {@code 0.0}), the exact {@code Long} of a LONG no {@code double} holds.
     *
     * @param aReader
     *            the reader.
     * @param aRow
     *            the row.
     * @return a {@code String}, a {@code Double}, a {@code Long} or a {@code MissingValue}.
     */
    public static Object keyIdentity(IColumnReader aReader, long aRow)
    {
        Object fast = aReader.kind() == IColumnReader.Kind.SLOW ? null
                : fastIdentity(aReader, aRow, false);
        return fast != null ? fast
                : GroupKeyPolicy.KEEP_MISSING_KEYS.keyIdentity(aReader.value(aRow));
    }


    /**
     * The row's <b>text-join key identity</b> — exactly
     * {@code GroupKeyPolicy.KEEP_MISSING_KEYS.textKeyIdentity(aReader.value(aRow))}, what the
     * RELREC link indexes key on, without the data value where the reader resolves its storage: the
     * {@link MissingValue} of a missing cell, the text of a STRING cell ({@code ""} included), the
     * cleaned text of a number (the exact digits of a LONG no {@code double} holds).
     *
     * @param aReader
     *            the reader.
     * @param aRow
     *            the row.
     * @return a {@code String} or a {@code MissingValue}.
     */
    public static Object textKeyIdentity(IColumnReader aReader, long aRow)
    {
        Object fast = aReader.kind() == IColumnReader.Kind.SLOW ? null
                : fastIdentity(aReader, aRow, true);
        return fast != null ? fast
                : GroupKeyPolicy.KEEP_MISSING_KEYS.textKeyIdentity(aReader.value(aRow));
    }


    /**
     * The (text-join) key identity from the reader's primitive reads, or {@code null} where the
     * boxed value must decide: a type without a typed read, a LONG beyond 2^53, and a typed read
     * that refuses (a union row read through a {@code SLOW} member whose box contradicts the
     * declared type).
     */
    private static @Nullable Object fastIdentity(IColumnReader aReader, long aRow, boolean aText)
    {
        DataValueType type = aReader.type();
        if (type != DataValueType.STRING && type != DataValueType.DOUBLE
                && type != DataValueType.LONG)
        {
            return null;
        }
        try
        {
            if (aReader.isMissing(aRow))
            {
                return aReader.missingValue(aRow);
            }
            return switch (type)
            {
            case STRING -> aReader.stringValue(aRow);
            case DOUBLE ->
            {
                double d = aReader.doubleValue(aRow);
                yield aText ? DataValueSupport.toCleanText(d == 0.0 ? 0.0 : d)
                        : GroupKeyPolicy.numberKeyIdentity(d);
            }
            default ->
            {
                long l = aReader.longValue(aRow);
                if (l <= -TWO_53 || l >= TWO_53)
                {
                    yield null;
                }
                double d = l;
                yield aText ? DataValueSupport.toCleanText(d) : GroupKeyPolicy.numberKeyIdentity(d);
            }
            };
        }
        catch (IllegalStateException ex)
        {
            return null;
        }
    }


    /**
     * The missing value a missing data value carries: its {@link MissingValue}, else {@code forNaN}
     * of a NaN double, else {@code MIS_UNKNOWN}; a present one throws.
     */
    private static MissingValue missingOf(IDataValue aValue, long aRow)
    {
        if (!aValue.isMissingOrInvalid())
        {
            throw new IllegalStateException(
                    "row " + aRow + " is present (" + aValue + "): ask isMissing first");
        }
        if (aValue.getValue() instanceof MissingValue mv)
        {
            return mv;
        }
        double d = aValue.getValueAsDouble();
        return Double.isNaN(d) ? MissingValue.forNaN(d) : MissingValue.MIS_UNKNOWN;
    }


    /** The typed-read guard: a read for another declared type throws. */
    private static void requireType(DataValueType aDeclared, DataValueType aAsked)
    {
        if (aDeclared != aAsked)
        {
            throw new IllegalStateException("a " + aAsked + " read on a " + aDeclared + " reader");
        }
    }

    /** One boxed data value per read, from the source's own {@code getDataValue}. */
    private static final class Boxed implements IColumnReader
    {

        private final LongFunction<IDataValue> source;

        private final DataValueType type;

        Boxed(LongFunction<IDataValue> aSource, DataValueType aType)
        {
            source = aSource;
            type = aType;
        }


        @Override
        public DataValueType type()
        {
            return type;
        }


        @Override
        public boolean isMissing(long aRow)
        {
            return source.apply(aRow).isMissingOrInvalid();
        }


        @Override
        public MissingValue missingValue(long aRow)
        {
            return missingOf(source.apply(aRow), aRow);
        }


        @Override
        public double doubleValue(long aRow)
        {
            IDataValue dv = source.apply(aRow); // an invalid row throws first
            requireType(type, DataValueType.DOUBLE);
            requirePresent(aRow, dv);
            if (dv.getValue() instanceof Double d)
            {
                return d;
            }
            throw contradicts(aRow, dv);
        }


        @Override
        public long longValue(long aRow)
        {
            IDataValue dv = source.apply(aRow); // an invalid row throws first
            requireType(type, DataValueType.LONG);
            requirePresent(aRow, dv);
            if (dv.getValue() instanceof Long l)
            {
                return l;
            }
            throw contradicts(aRow, dv);
        }


        @Override
        public String stringValue(long aRow)
        {
            IDataValue dv = source.apply(aRow); // an invalid row throws first
            requireType(type, DataValueType.STRING);
            requirePresent(aRow, dv);
            if (dv.getValue() instanceof String s)
            {
                return s;
            }
            throw contradicts(aRow, dv);
        }


        @Override
        public IDataValue value(long aRow)
        {
            return source.apply(aRow);
        }


        @Override
        public Kind kind()
        {
            return Kind.SLOW;
        }


        private static void requirePresent(long aRow, IDataValue aValue)
        {
            if (aValue.isMissingOrInvalid())
            {
                throw new IllegalStateException(
                        "row " + aRow + " is missing (" + aValue + "): ask isMissing first");
            }
        }


        private IllegalStateException contradicts(long aRow, IDataValue aValue)
        {
            return new IllegalStateException("row " + aRow + " of a " + type + " reader holds "
                    + aValue + ": read value(row)");
        }
    }
}
