package net.cumba.datatable.impl;

// OSS-IDENTITY datatable-testkit: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import net.cumba.datatable.ColumnCachedDataTable;
import net.cumba.datatable.ColumnContent;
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
 * Three literals. The first covers every column kind of the builder — {@code col} (incl. a missing
 * and a blank cell), {@code colSasMissing} in both its LONG and its STRING shape, {@code colLong},
 * {@code colDouble} (incl. {@code 30.0}, {@code -0.0} and {@code NaN}, the three values whose
 * rendering or storage the product normalises). The second drives the buffers {@code complete()}
 * specialises: an all-integral DOUBLE column ({@code DataBufferIntegralDouble}), a repetitive
 * STRING column ({@code DataBufferFactor}), an all-missing {@code colSasMissing} (a LONG column of
 * nothing but {@code MIS}), and a {@code MissingValue}-payload NaN and a NaN whose payload names NO
 * missing code in a DOUBLE column (the latter is {@code MIS_UNKNOWN} on every channel since DL2,
 * ruling BNM N1; until then a production double column answered it raw from {@code getValue} and as
 * a missing from {@code getDataValue}, and the builder rejected it). The third is a 0-row table
 * ({@code NO_ROWS}, and the {@code 0 <= row < 0} bounds text). Byte-identical in both twins; the
 * constructors it uses are public with the same signatures in both impls.
 * </p>
 */
class MockTableBufferParityTest
{

    /** A NaN carrying a {@link MissingValue} payload, as a SAS special missing is stored. */
    private static final double PAYLOAD_NAN = MissingValue.MIS_A.asDouble();

    /** A NaN whose payload names no missing code: {@code MIS_UNKNOWN} (ruling BNM N1, DL2). */
    private static final double UNRECOGNISED_NAN = Double.longBitsToDouble(0x7FF8_0000_0000_0123L);

    /** One literal: the fixture and the oracle built from the same cells. */
    private record Case(String name, IDataTable fixture, IDataTable oracle)
    {
    }

    private static List<Case> cases()
    {
        List<Case> out = new ArrayList<>();

        // 1. every column kind; column KIND order of the builder: col, colSasMissing, colLong,
        // colDouble
        IDataTable f1 = MockTable.of().name("DM") //
                .col("S", "a", "", null, "007", "b") //
                .colSasMissing("K", "007", null, "7", "-3", "0") //
                .colSasMissing("T", "x", null, "1.5", "", "y") //
                .colLong("L", 7L, null, -3L, 0L, Long.MAX_VALUE) //
                .colDouble("D", 30.0, null, -0.0, Double.NaN, 36.6) //
                .build();
        List<CachedDataTableColumn> c1 = new ArrayList<>();
        c1.add(column(0, DataValueType.STRING, "a", "", MissingValue.MIS, "007", "b"));
        c1.add(column(1, DataValueType.LONG, 7L, MissingValue.MIS, 7L, -3L, 0L));
        c1.add(column(2, DataValueType.STRING, "x", MissingValue.MIS, "1.5", "", "y"));
        c1.add(column(3, DataValueType.LONG, 7L, MissingValue.MIS, -3L, 0L, Long.MAX_VALUE));
        c1.add(column(4, DataValueType.DOUBLE, 30.0, MissingValue.MIS, -0.0, Double.NaN, 36.6));
        out.add(new Case("every kind", f1, new ColumnCachedDataTable(f1.getMetaData(), c1)));

        // 2. the specialised buffers: a repetitive STRING column (factor), an all-missing
        // colSasMissing (LONG of nothing but MIS), an all-integral DOUBLE column, a DOUBLE column
        // with a MissingValue-payload NaN (a SAS special missing)
        IDataTable f2 = MockTable.of().name("AE") //
                .col("F", "a", "a", "b", "a", "b", "b") //
                .colSasMissing("M", null, null, null, null, null, null) //
                .colDouble("I", 1.0, 2.0, null, 3.0, 0.0, -4.0) //
                .colDouble("P", 1.5, PAYLOAD_NAN, 2.5, null, UNRECOGNISED_NAN, Double.NaN) //
                .build();
        List<CachedDataTableColumn> c2 = new ArrayList<>();
        c2.add(column(0, DataValueType.STRING, "a", "a", "b", "a", "b", "b"));
        c2.add(column(1, DataValueType.LONG, MissingValue.MIS, MissingValue.MIS, MissingValue.MIS,
                MissingValue.MIS, MissingValue.MIS, MissingValue.MIS));
        c2.add(column(2, DataValueType.DOUBLE, 1.0, 2.0, MissingValue.MIS, 3.0, 0.0, -4.0));
        c2.add(column(3, DataValueType.DOUBLE, 1.5, PAYLOAD_NAN, 2.5, MissingValue.MIS,
                UNRECOGNISED_NAN, Double.NaN));
        out.add(new Case("specialised buffers", f2,
                new ColumnCachedDataTable(f2.getMetaData(), c2)));

        // 3. no rows at all
        IDataTable f3 = MockTable.of().name("EMPTY").col("S").colLong("L").colDouble("D").build();
        List<CachedDataTableColumn> c3 = new ArrayList<>();
        c3.add(column(0, DataValueType.STRING));
        c3.add(column(1, DataValueType.LONG));
        c3.add(column(2, DataValueType.DOUBLE));
        out.add(new Case("0 rows", f3, new ColumnCachedDataTable(f3.getMetaData(), c3)));
        return out;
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
        List<Case> cases = cases();
        assertEquals(3, cases.size());
        Case first = cases.get(0);
        DataTableMeta meta = first.fixture().getMetaData();
        assertEquals(List.of("S", "K", "T", "L", "D"),
                meta.getAllColumns().map(DataTableColumnMeta::getName).toList());
        assertEquals(
                List.of(DataValueType.STRING, DataValueType.LONG, DataValueType.STRING,
                        DataValueType.LONG, DataValueType.DOUBLE),
                meta.getAllColumns().map(DataTableColumnMeta::getType).toList());
        assertEquals(DataValueType.LONG,
                cases.get(1).fixture().getMetaData().getColumn(1).getType(),
                "an all-missing colSasMissing column is LONG");
        for (Case c : cases)
        {
            assertEquals(c.oracle().getRowCount(), c.fixture().getRowCount(), c.name());
            assertEquals(c.oracle().getColumnCount(), c.fixture().getColumnCount(), c.name());
        }
        assertEquals(5, first.fixture().getRowCount());
        assertEquals(6, cases.get(1).fixture().getRowCount());
        assertEquals(0, cases.get(2).fixture().getRowCount());
        assertEquals(ColumnContent.NO_ROWS, cases.get(2).fixture().getColumnContent(0));
    }


    @Test
    void everyCellAnswersAlikeThroughTheTableView()
    {
        int cells = 0;
        for (Case cs : cases())
        {
            IDataTable fx = cs.fixture();
            IDataTable or = cs.oracle();
            for (int c = 0; c < fx.getColumnCount(); c++)
            {
                for (long r = 0; r < fx.getRowCount(); r++)
                {
                    String at = cs.name() + " table[" + r + "," + c + "] ";
                    same(at + "getValue", or.getValue(r, c), fx.getValue(r, c));
                    sameCell(at, or.getDataValue(r, c), fx.getDataValue(r, c));
                    assertEquals(or.hashCodeAt(r, c), fx.hashCodeAt(r, c), at + "hashCodeAt");
                    assertEquals(or.isMissingOrNull(r, c), fx.isMissingOrNull(r, c),
                            at + "isMissingOrNull");
                    assertEquals(or.isEmptyOrMissing(r, c), fx.isEmptyOrMissing(r, c),
                            at + "isEmptyOrMissing");
                    assertEquals(or.isSupplied(r, c), fx.isSupplied(r, c), at + "isSupplied");
                    cells++;
                }
                assertEquals(or.getColumnContent(c), fx.getColumnContent(c),
                        cs.name() + " getColumnContent(" + c + ")");
            }
        }
        assertEquals(5 * 5 + 6 * 4, cells, "every cell of every literal was compared");
    }


    @Test
    void everyCellAnswersAlikeThroughTheColumnView()
    {
        int cells = 0;
        for (Case cs : cases())
        {
            IDataTable fx = cs.fixture();
            IDataTable or = cs.oracle();
            for (int c = 0; c < fx.getColumnCount(); c++)
            {
                IDataTableColumn oc = or.getColumn(c);
                IDataTableColumn fc = fx.getColumn(c);
                assertEquals(oc.getRowCount(), fc.getRowCount(),
                        cs.name() + " column " + c + " getRowCount");
                for (long r = 0; r < fx.getRowCount(); r++)
                {
                    String at = cs.name() + " column[" + c + "].row " + r + " ";
                    same(at + "getValue", oc.getValue(r), fc.getValue(r));
                    sameCell(at, oc.getDataValue(r), fc.getDataValue(r));
                    assertEquals(oc.hashCodeAt(r), fc.hashCodeAt(r), at + "hashCodeAt");
                    assertEquals(oc.isMissingOrNull(r), fc.isMissingOrNull(r),
                            at + "isMissingOrNull");
                    assertEquals(oc.isEmptyOrMissing(r), fc.isEmptyOrMissing(r),
                            at + "isEmptyOrMissing");
                    cells++;
                }
                assertEquals(oc.getValueList(), fc.getValueList(),
                        cs.name() + " column " + c + " getValueList");
            }
        }
        assertEquals(5 * 5 + 6 * 4, cells, "every cell of every literal was compared");
    }


    @Test
    void boundsFailWithTheSameMessageInBothDimensions()
    {
        List<String> messages = new ArrayList<>();
        for (Case cs : cases())
        {
            IDataTable fx = cs.fixture();
            IDataTable or = cs.oracle();
            long rc = fx.getRowCount();
            int cc = fx.getColumnCount();
            String n = cs.name() + " ";
            messages.add(sameThrow(n + "getValue(rc, 0)", or, fx, t -> t.getValue(rc, 0)));
            messages.add(sameThrow(n + "getValue(-1, 0)", or, fx, t -> t.getValue(-1, 0)));
            messages.add(sameThrow(n + "getValue(0, cc)", or, fx, t -> t.getValue(0, cc)));
            messages.add(sameThrow(n + "getValue(0, -1)", or, fx, t -> t.getValue(0, -1)));
            messages.add(sameThrow(n + "getValue(rc, cc): the row is checked first", or, fx,
                    t -> t.getValue(rc, cc)));
            messages.add(sameThrow(n + "getDataValue(rc, 0)", or, fx, t -> t.getDataValue(rc, 0)));
            messages.add(sameThrow(n + "getDataValue(0, cc)", or, fx, t -> t.getDataValue(0, cc)));
            messages.add(
                    sameThrow(n + "getDataValue(rc, cc)", or, fx, t -> t.getDataValue(rc, cc)));
            messages.add(sameThrow(n + "hashCodeAt(rc, 0)", or, fx, t -> t.hashCodeAt(rc, 0)));
            messages.add(
                    sameThrow(n + "isMissingOrNull(rc, 0)", or, fx, t -> t.isMissingOrNull(rc, 0)));
            messages.add(sameThrow(n + "isEmptyOrMissing(rc, 0)", or, fx,
                    t -> t.isEmptyOrMissing(rc, 0)));
            messages.add(sameThrow(n + "getColumn(cc)", or, fx, t -> t.getColumn(cc)));
            messages.add(sameThrow(n + "getColumn(-1)", or, fx, t -> t.getColumn(-1)));
            messages.add(sameThrow(n + "getColumn(0).getValue(rc)", or, fx,
                    t -> t.getColumn(0).getValue(rc)));
            messages.add(sameThrow(n + "getColumn(0).getDataValue(-1)", or, fx,
                    t -> t.getColumn(0).getDataValue(-1)));
            messages.add(sameThrow(n + "getColumn(0).hashCodeAt(rc)", or, fx,
                    t -> t.getColumn(0).hashCodeAt(rc)));
            messages.add(sameThrow(n + "getRealRowIndex(rc)", or, fx, t -> t.getRealRowIndex(rc)));
        }

        // Every pair threw the same text, and the text is the production ExMsgs wording -- not
        // the testkit's former "is out of bounds, valid range" phrasing.
        assertEquals(3 * 17, messages.size());
        assertEquals(3 * 17, messages.stream().filter(m -> m.contains("is out of range")).count(),
                () -> "production wording expected in every message: " + messages);
        assertEquals("Row 5 is out of range 0 <= row < 5", messages.get(0));
        assertEquals("Column 5 is out of range 0 <= column < 5", messages.get(2));
        assertEquals(messages.get(0), messages.get(4), "the row is checked before the column");
        assertEquals("Row 0 is out of range 0 <= row < 0", messages.get(2 * 17),
                "a 0-row table rejects row 0 with the production text");
    }


    private static void same(String aWhat, @Nullable Object aExpected, @Nullable Object aActual)
    {
        // Objects.equals on the raw objects; a Double NaN never equals itself, so compare the
        // bits for doubles (the oracle's -0.0 is stored as 0.0 and so must the fixture's; a
        // payload NaN keeps its bits on both sides).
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
