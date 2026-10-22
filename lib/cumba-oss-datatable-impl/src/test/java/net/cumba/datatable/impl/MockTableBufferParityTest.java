package net.cumba.datatable.impl;

// OSS-IDENTITY datatable-testkit: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.IDataTableColumn;
import net.cumba.datatable.testkit.MockTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.IDataValue;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * ⭐ The oracle of {@link MockTable}: the same literal, built once through the fixture and once
 * through the <b>production</b> column and table ({@link CachedDataTableColumn} →
 * {@code addElement} → {@code complete()} → {@link ColumnCachedDataTable}), must answer alike on
 * every accessor of both views, bounds included ({@code PLAN-feature-mockito-free-mocktable}
 * MT-C5). This is what makes "the fixture answers what a loaded table answers" a measured claim
 * rather than a comment.
 *
 * <p>
 * The oracle's cells are written the way the shipped providers write them: a present value as
 * itself, a missing cell as the {@link MissingValue} object. ⚠ Never as a Java {@code null} —
 * {@code DataBufferString.setValue(null)} stores {@code ""}, a <em>present</em> blank, which is the
 * opposite of a missing cell. The oracle is deliberately NOT {@code SimpleDatatableFactory} (a CSV
 * factory that knows only DOUBLE and STRING and turns a blank into {@code ""}): a parity test over
 * it would be green by construction on exactly the LONG and missing arms that matter.
 * </p>
 *
 * <p>
 * The literal covers every column kind of the builder — {@code col} (incl. a missing and a blank
 * cell), {@code colSasMissing} in both its LONG and its STRING shape, {@code colLong},
 * {@code colDouble} (incl. {@code 30.0}, {@code -0.0} and {@code NaN}, the three values whose
 * rendering or storage the product normalises). Byte-identical in both twins; the constructors it
 * uses are public with the same signatures in both impls.
 * </p>
 */
class MockTableBufferParityTest
{

    /** Column KIND order of the builder: col, colSasMissing, colLong, colDouble. */
    private static final int ROWS = 5;

    private static IDataTable fixture()
    {
        return MockTable.of().name("DM") //
                .col("S", "a", "", null, "007", "b") //
                .colSasMissing("K", "007", null, "7", "-3", "0") //
                .colSasMissing("T", "x", null, "1.5", "", "y") //
                .colLong("L", 7L, null, -3L, 0L, Long.MAX_VALUE) //
                .colDouble("D", 30.0, null, -0.0, Double.NaN, 36.6) //
                .build();
    }


    /** The same literal through the production column and table classes. */
    private static IDataTable oracle(DataTableMeta aMeta)
    {
        List<CachedDataTableColumn> cols = new ArrayList<>();
        cols.add(column(0, DataValueType.STRING, "a", "", MissingValue.MIS, "007", "b"));
        cols.add(column(1, DataValueType.LONG, 7L, MissingValue.MIS, 7L, -3L, 0L));
        cols.add(column(2, DataValueType.STRING, "x", MissingValue.MIS, "1.5", "", "y"));
        cols.add(column(3, DataValueType.LONG, 7L, MissingValue.MIS, -3L, 0L, Long.MAX_VALUE));
        cols.add(column(4, DataValueType.DOUBLE, 30.0, MissingValue.MIS, -0.0, Double.NaN, 36.6));
        return new ColumnCachedDataTable(aMeta, cols);
    }


    private static CachedDataTableColumn column(int aIndex, DataValueType aType, Object... aCells)
    {
        CachedDataTableColumn col = new CachedDataTableColumn(aIndex, aType);
        for (Object cell : aCells)
        {
            col.addElement(cell);
        }
        col.complete();
        return col;
    }


    @Test
    void theFixtureMetaIsWhatTheOracleIsBuiltOn()
    {
        IDataTable fx = fixture();
        DataTableMeta meta = fx.getMetaData();
        assertEquals(List.of("S", "K", "T", "L", "D"),
                meta.getAllColumns().map(DataTableColumnMeta::getName).toList());
        assertEquals(
                List.of(DataValueType.STRING, DataValueType.LONG, DataValueType.STRING,
                        DataValueType.LONG, DataValueType.DOUBLE),
                meta.getAllColumns().map(DataTableColumnMeta::getType).toList());
        IDataTable or = oracle(meta);
        assertEquals(or.getRowCount(), fx.getRowCount());
        assertEquals(or.getColumnCount(), fx.getColumnCount());
        assertEquals(ROWS, fx.getRowCount());
    }


    @Test
    void everyCellAnswersAlikeThroughTheTableView()
    {
        IDataTable fx = fixture();
        IDataTable or = oracle(fx.getMetaData());
        for (int c = 0; c < fx.getColumnCount(); c++)
        {
            for (long r = 0; r < ROWS; r++)
            {
                String at = "table[" + r + "," + c + "] ";
                same(at + "getValue", or.getValue(r, c), fx.getValue(r, c));
                sameCell(at, or.getDataValue(r, c), fx.getDataValue(r, c));
                assertEquals(or.hashCodeAt(r, c), fx.hashCodeAt(r, c), at + "hashCodeAt");
                assertEquals(or.isMissingOrNull(r, c), fx.isMissingOrNull(r, c),
                        at + "isMissingOrNull");
                assertEquals(or.isEmptyOrMissing(r, c), fx.isEmptyOrMissing(r, c),
                        at + "isEmptyOrMissing");
                assertEquals(or.isSupplied(r, c), fx.isSupplied(r, c), at + "isSupplied");
            }
            assertEquals(or.getColumnContent(c), fx.getColumnContent(c),
                    "getColumnContent(" + c + ")");
        }
    }


    @Test
    void everyCellAnswersAlikeThroughTheColumnView()
    {
        IDataTable fx = fixture();
        IDataTable or = oracle(fx.getMetaData());
        for (int c = 0; c < fx.getColumnCount(); c++)
        {
            IDataTableColumn oc = or.getColumn(c);
            IDataTableColumn fc = fx.getColumn(c);
            assertEquals(oc.getRowCount(), fc.getRowCount(), "column " + c + " getRowCount");
            for (long r = 0; r < ROWS; r++)
            {
                String at = "column[" + c + "].row " + r + " ";
                same(at + "getValue", oc.getValue(r), fc.getValue(r));
                sameCell(at, oc.getDataValue(r), fc.getDataValue(r));
                assertEquals(oc.hashCodeAt(r), fc.hashCodeAt(r), at + "hashCodeAt");
                assertEquals(oc.isMissingOrNull(r), fc.isMissingOrNull(r), at + "isMissingOrNull");
                assertEquals(oc.isEmptyOrMissing(r), fc.isEmptyOrMissing(r),
                        at + "isEmptyOrMissing");
            }
            assertEquals(oc.getValueList(), fc.getValueList(), "column " + c + " getValueList");
        }
    }


    @Test
    void boundsFailWithTheSameMessageInBothDimensions()
    {
        IDataTable fx = fixture();
        IDataTable or = oracle(fx.getMetaData());
        List<String> messages = new ArrayList<>();
        messages.add(sameThrow("getValue(ROWS, 0)", or, fx, t -> t.getValue(ROWS, 0)));
        messages.add(sameThrow("getValue(-1, 0)", or, fx, t -> t.getValue(-1, 0)));
        messages.add(sameThrow("getValue(0, 5)", or, fx, t -> t.getValue(0, 5)));
        messages.add(sameThrow("getValue(0, -1)", or, fx, t -> t.getValue(0, -1)));
        messages.add(sameThrow("getValue(ROWS, 5): the row is checked first", or, fx,
                t -> t.getValue(ROWS, 5)));
        messages.add(sameThrow("getDataValue(ROWS, 0)", or, fx, t -> t.getDataValue(ROWS, 0)));
        messages.add(sameThrow("getDataValue(0, 5)", or, fx, t -> t.getDataValue(0, 5)));
        messages.add(sameThrow("hashCodeAt(ROWS, 0)", or, fx, t -> t.hashCodeAt(ROWS, 0)));
        messages.add(
                sameThrow("isMissingOrNull(ROWS, 0)", or, fx, t -> t.isMissingOrNull(ROWS, 0)));
        messages.add(
                sameThrow("isEmptyOrMissing(ROWS, 0)", or, fx, t -> t.isEmptyOrMissing(ROWS, 0)));
        messages.add(sameThrow("getColumn(5)", or, fx, t -> t.getColumn(5)));
        messages.add(sameThrow("getColumn(-1)", or, fx, t -> t.getColumn(-1)));
        messages.add(sameThrow("getColumn(0).getValue(ROWS)", or, fx,
                t -> t.getColumn(0).getValue(ROWS)));
        messages.add(sameThrow("getColumn(0).getDataValue(-1)", or, fx,
                t -> t.getColumn(0).getDataValue(-1)));
        messages.add(sameThrow("getColumn(0).hashCodeAt(ROWS)", or, fx,
                t -> t.getColumn(0).hashCodeAt(ROWS)));
        messages.add(sameThrow("getRealRowIndex(ROWS)", or, fx, t -> t.getRealRowIndex(ROWS)));

        // Every pair threw the same text, and the text is the production ExMsgs wording -- not
        // the testkit's former "is out of bounds, valid range" phrasing.
        assertEquals(16, messages.size());
        assertEquals(16, messages.stream().filter(m -> m.contains("is out of range")).count(),
                () -> "production wording expected in every message: " + messages);
        assertEquals("Row 5 is out of range 0 <= row < 5", messages.get(0));
        assertEquals("Column 5 is out of range 0 <= column < 5", messages.get(2));
        assertEquals(messages.get(0), messages.get(4), "the row is checked before the column");
    }


    private static void same(String aWhat, @Nullable Object aExpected, @Nullable Object aActual)
    {
        // Objects.equals on the raw objects; a Double NaN never equals itself, so compare the
        // bits for doubles (the oracle's -0.0 is stored as 0.0 and so must the fixture's).
        if (aExpected instanceof Double e && aActual instanceof Double a)
        {
            assertEquals(Double.doubleToRawLongBits(e), Double.doubleToRawLongBits(a),
                    aWhat + " (double bits) expected " + e + " but was " + a);
            return;
        }
        if (!Objects.equals(aExpected, aActual))
        {
            assertEquals(describe(aExpected), describe(aActual), aWhat);
            assertEquals(aExpected, aActual, aWhat);
        }
    }


    private static void sameCell(String aAt, IDataValue aExpected, IDataValue aActual)
    {
        assertEquals(aExpected.getType(), aActual.getType(), aAt + "getDataValue().getType");
        same(aAt + "getDataValue().getValue", aExpected.getValue(), aActual.getValue());
        assertEquals(aExpected.getValueAsString(), aActual.getValueAsString(),
                aAt + "getDataValue().getValueAsString");
        assertEquals(Double.doubleToRawLongBits(aExpected.getValueAsDouble()),
                Double.doubleToRawLongBits(aActual.getValueAsDouble()),
                aAt + "getDataValue().getValueAsDouble");
        assertEquals(String.valueOf(aExpected.getValueAsNumber()),
                String.valueOf(aActual.getValueAsNumber()),
                aAt + "getDataValue().getValueAsNumber");
        assertEquals(aExpected.isMissingOrInvalid(), aActual.isMissingOrInvalid(),
                aAt + "getDataValue().isMissingOrInvalid");
        assertEquals(aExpected.isEmptyOrMissing(), aActual.isEmptyOrMissing(),
                aAt + "getDataValue().isEmptyOrMissing");
        assertEquals(aExpected, aActual, aAt + "getDataValue() equals (value classes)");
    }


    private static String sameThrow(String aWhat, IDataTable aOracle, IDataTable aFixture,
            Function<IDataTable, @Nullable Object> aRead)
    {
        IndexOutOfBoundsException expected = assertThrows(IndexOutOfBoundsException.class,
                () -> aRead.apply(aOracle), aWhat + ": the oracle throws");
        IndexOutOfBoundsException actual = assertThrows(IndexOutOfBoundsException.class,
                () -> aRead.apply(aFixture), aWhat + ": the fixture throws");
        assertEquals(expected.getMessage(), actual.getMessage(), aWhat + ": same message");
        return actual.getMessage();
    }


    private static String describe(@Nullable Object aValue)
    {
        return aValue == null ? "null" : aValue.getClass().getSimpleName() + "(" + aValue + ")";
    }
}
