package net.cumba.datatable.impl.merge;

// OSS-IDENTITY datatable-merge: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.List;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.impl.CachedDataTableColumn;
import net.cumba.datatable.impl.ColumnCachedDataTable;
import net.cumba.datatable.impl.view.UnionDataTable;
import net.cumba.datatable.values.DataValueType;
import net.cumba.datatable.values.GroupKeyPolicy;
import net.cumba.datatable.values.GroupKeyPolicy.KeyPart;
import net.cumba.datatable.values.MissingValue;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * {@code PLAN-identity-safe-join-caches} Phase 3 — {@link KeyCellReader} answers EXACTLY what
 * {@code KEEP_MISSING_KEYS.keyIdentity(table.getColumn(c).getDataValue(row))} answers (since
 * {@code PLAN-key-match-index-identity-rekey}; the identity of {@code keyPart}), over real tables
 * loaded through the production path, and its fast path genuinely fires.
 *
 * <p>
 * ⚠ This class is byte-identical in both engine twins, so it names no buffer class: the fast read
 * belongs to each datatable twin ({@code CachedDataTableColumn.presentStringValue} /
 * {@code presentNumericValue}), whose OWN differential test covers every buffer class of that repo.
 * Here the values are chosen so the production factory lands them in its various buffers.
 * </p>
 */
class KeyCellReaderTest
{

    /** An unrecognised NaN payload — the value the two buffer families classify differently. */
    private static final double ODD_NAN = Double.longBitsToDouble(0x7ff8000000000123L);

    /** A one-column real table "K" of the given declared type, loaded the production way. */
    private static IDataTable table(DataValueType aType, @Nullable Object... aValues)
    {
        CachedDataTableColumn col = new CachedDataTableColumn(0, aType);
        for (Object v : aValues)
        {
            col.addElement(v);
        }
        col.complete();
        return wrap(col, aValues.length);
    }


    private static IDataTable wrap(CachedDataTableColumn aColumn, int aRows)
    {
        DataTableColumnMeta meta = DataTableColumnMeta.builder().index(0).name("K").label("K")
                .type(aColumn.getType()).build();
        DataTableMeta tm = DataTableMeta.builder().name("T").label("T")
                .columns(new DataTableColumnMeta[]
                {
                        meta
                }).rowCount(aRows).totalRowCount(aRows).build();
        return new ColumnCachedDataTable(tm, new CachedDataTableColumn[]
        {
                aColumn
        });
    }


    /**
     * Every row — plus two past the end — must read identically through the reader and the old
     * path; a present cell of a listed buffer must take the FAST arm.
     */
    private static void assertExact(String aLabel, IDataTable aTable)
    {
        KeyCellReader reader = KeyCellReader.of(aTable, 0);
        long rows = aTable.getRowCount();
        for (long r = 0; r < rows + 2; r++)
        {
            KeyPart slow;
            Object slowIdentity;
            try
            {
                slow = GroupKeyPolicy.KEEP_MISSING_KEYS
                        .keyPart(aTable.getColumn(0).getDataValue(r));
                slowIdentity = GroupKeyPolicy.KEEP_MISSING_KEYS
                        .keyIdentity(aTable.getColumn(0).getDataValue(r));
            }
            catch (RuntimeException expected)
            {
                try
                {
                    reader.read(r);
                    fail(aLabel + " row " + r + ": the old path threw, the reader did not");
                }
                catch (RuntimeException actual)
                {
                    assertEquals(expected.getClass(), actual.getClass(), aLabel + " row " + r);
                    assertEquals(expected.getMessage(), actual.getMessage(), aLabel + " row " + r);
                }
                continue;
            }
            Object fast = reader.read(r);
            String where = aLabel + " row " + r;
            assertExactIdentity(slowIdentity, fast, where);
            // ... and the identity of the KeyPart the old reader answered (the bijection)
            assertExactIdentity(slow.identity(), fast, where + " (KeyPart)");
            assertEquals(slow, KeyPart.ofIdentity(fast), where + " (inverse)");
        }
    }


    /** Equal, of the same class, and for a number the same raw bits ({@code -0.0} is not 0.0). */
    private static void assertExactIdentity(Object aExpected, Object aActual, String aWhere)
    {
        assertEquals(aExpected, aActual, aWhere);
        assertEquals(aExpected.getClass(), aActual.getClass(), aWhere);
        if (aExpected instanceof Double e && aActual instanceof Double a)
        {
            assertEquals(Double.doubleToRawLongBits(e), Double.doubleToRawLongBits(a),
                    aWhere + " (raw bits)");
        }
    }


    @Test
    void everyTypeBufferAndAwkwardValueReadsExactly()
    {
        List<@Nullable Object> manyStrings = new ArrayList<>();
        for (int i = 0; i < 60; i++)
        {
            manyStrings.add("S" + i);
        }
        manyStrings.addAll(java.util.Arrays.asList("", " ", ".", null, MissingValue.MIS_A,
                MissingValue.MIS, "NaN"));
        assertExact("STRING unique", table(DataValueType.STRING, manyStrings.toArray()));

        List<@Nullable Object> fewStrings = new ArrayList<>();
        for (int i = 0; i < 30; i++)
        {
            fewStrings.addAll(java.util.Arrays.asList("A", "B", "", null, MissingValue.MIS_B));
        }
        assertExact("STRING factor", table(DataValueType.STRING, fewStrings.toArray()));
        assertExact("STRING single", table(DataValueType.STRING, "ONLY", "ONLY", "ONLY"));
        assertExact("STRING numbers", table(DataValueType.STRING, 1.5, 7L, Double.NaN, ODD_NAN));

        List<@Nullable Object> manyLongs = new ArrayList<>();
        for (long i = 0; i < 60; i++)
        {
            manyLongs.add(i * 1_000_003L);
        }
        // Only values BOTH datatable twins' LONG buffers accept (the OSS one refuses a fractional,
        // NaN or non-numeric value); the twins' own tests cover those (review, MEDIUM 1).
        manyLongs.addAll(java.util.Arrays.asList(null, MissingValue.MIS_C, 7, -0.0, (1L << 53) + 1,
                Long.MAX_VALUE, Long.MIN_VALUE + 1));
        assertExact("LONG unique", table(DataValueType.LONG, manyLongs.toArray()));
        // PLAN-grouping-key-identity (L1): a LONG no double holds exactly is its own exact part on
        // the fast reader too -- the fast read answers a double, so such a value takes the old path
        IDataTable big = table(DataValueType.LONG, (1L << 53) + 1, 1L << 53);
        KeyCellReader bigReader = KeyCellReader.of(big, 0);
        // assertEquals(Object, Object): a Long is not equal to a Double, so the identity's type is
        // asserted too
        assertEquals((1L << 53) + 1, bigReader.read(0));
        assertEquals(0x1p53, bigReader.read(1));
        List<@Nullable Object> fewLongs = new ArrayList<>();
        for (int i = 0; i < 30; i++)
        {
            fewLongs.addAll(java.util.Arrays.asList(1L, 2L, null, MissingValue.MIS));
        }
        assertExact("LONG factor", table(DataValueType.LONG, fewLongs.toArray()));
        assertExact("LONG single", table(DataValueType.LONG, 5L, 5L, 5L));
        // A column whose one value is MISSING (internally a single-value buffer that reports
        // isMissing).
        assertExact("LONG all-missing", table(DataValueType.LONG, null, null, null));
        assertExact("LONG all-.A",
                table(DataValueType.LONG, MissingValue.MIS_A, MissingValue.MIS_A));

        List<@Nullable Object> manyDoubles = new ArrayList<>();
        for (int i = 0; i < 60; i++)
        {
            manyDoubles.add(i * Math.PI);
        }
        // the -0.0 members of these DOUBLE grids are stored as 0.0 since NZL O1
        // (PLAN-negative-zero-on-load): they now exercise the store rule, not a signed zero cell
        manyDoubles.addAll(java.util.Arrays.asList(-0.0, 0.0, Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY, Double.NaN, ODD_NAN, MissingValue.MIS_Z.asDouble(),
                MissingValue.MIS, MissingValue.MIS_D, 1e300, Double.MIN_VALUE));
        assertExact("DOUBLE unique", table(DataValueType.DOUBLE, manyDoubles.toArray()));
        List<@Nullable Object> floats = new ArrayList<>();
        for (int i = 0; i < 60; i++)
        {
            floats.add(i + 0.5);
        }
        // Float-exact values (internally the factory then chooses a 32-bit buffer); the other
        // DOUBLE fixtures carry ODD_NAN.
        floats.addAll(
                java.util.Arrays.asList(-0.0, Double.NaN, MissingValue.MIS, MissingValue.MIS_B));
        assertExact("DOUBLE float-exact", table(DataValueType.DOUBLE, floats.toArray()));
        List<@Nullable Object> fewDoubles = new ArrayList<>();
        for (int i = 0; i < 30; i++)
        {
            fewDoubles.addAll(java.util.Arrays.asList(1.25, -0.0, MissingValue.MIS, ODD_NAN));
        }
        assertExact("DOUBLE factor", table(DataValueType.DOUBLE, fewDoubles.toArray()));
        assertExact("DOUBLE single", table(DataValueType.DOUBLE, 2.5, 2.5));
        // (null refused by the OSS DOUBLE buffer; MIS is the portable missing)
        assertExact("DOUBLE all-missing",
                table(DataValueType.DOUBLE, MissingValue.MIS, MissingValue.MIS));
    }


    /**
     * D8: a split-domain union reads through its members exactly — members of different buffer
     * classes and declared types, a member lacking the column, a member that is itself a union, and
     * a member that is a view (review round 1, lane B, LOW: the first version covered STRING only).
     */
    @Test
    void aUnionReadsThroughItsMembersExactly()
    {
        List<@Nullable Object> manyLongs = new ArrayList<>();
        for (long i = 0; i < 40; i++)
        {
            manyLongs.add(i * 7L);
        }
        manyLongs.add(null);
        IDataTable objectLongs = table(DataValueType.LONG, manyLongs.toArray());
        IDataTable singleLong = table(DataValueType.LONG, 9L, 9L);
        IDataTable missingLongs = table(DataValueType.LONG, null, MissingValue.MIS_A);
        CachedDataTableColumn other = new CachedDataTableColumn(0, DataValueType.STRING);
        other.addElement("x");
        other.complete();
        DataTableColumnMeta om = DataTableColumnMeta.builder().index(0).name("OTHER").label("OTHER")
                .type(DataValueType.STRING).build();
        IDataTable lacksK = new ColumnCachedDataTable(
                DataTableMeta.builder().name("T").label("T").columns(new DataTableColumnMeta[]
                {
                        om
                }).rowCount(1).totalRowCount(1).build(), new CachedDataTableColumn[]
                {
                        other
                });
        UnionDataTable inner = new UnionDataTable("LB", singleLong, missingLongs);
        IDataTable view = new net.cumba.datatable.impl.view.ViewDataTable(
                table(DataValueType.LONG, 3L, null), null, null);
        UnionDataTable union = new UnionDataTable("LB", objectLongs, lacksK, inner, view);
        assertExactUnion(union);
        assertExactUnion(new UnionDataTable("LB", table(DataValueType.STRING, "U1", "", null),
                lacksK, table(DataValueType.STRING, "U3", MissingValue.MIS_A)));
    }


    private static void assertExactUnion(UnionDataTable aUnion)
    {
        int k = aUnion.getMetaData().getColumnIndex("K");
        KeyCellReader reader = KeyCellReader.of(aUnion, k);
        for (long r = 0; r < aUnion.getRowCount() + 2; r++)
        {
            Object slow;
            try
            {
                slow = GroupKeyPolicy.KEEP_MISSING_KEYS
                        .keyIdentity(aUnion.getColumn(k).getDataValue(r));
            }
            catch (RuntimeException expected)
            {
                try
                {
                    reader.read(r);
                    fail("row " + r + ": the old path threw, the reader did not");
                }
                catch (RuntimeException actual)
                {
                    assertEquals(expected.getClass(), actual.getClass(), "row " + r);
                    assertEquals(expected.getMessage(), actual.getMessage(), "row " + r);
                }
                continue;
            }
            assertExactIdentity(slow, reader.read(r), "union row " + r);
        }
    }


    /**
     * The on/off switch: the key-match suites' shapes expand identically with direct reads forced
     * off and on — over REAL tables, where the fast arms fire.
     */
    @Test
    void theDispatcherChoosesTheFastReaderAndItAnswersPresentCellsItself()
    {
        IDataTable real = table(DataValueType.STRING, "A", "B", "", null, "C");
        KeyCellReader reader = KeyCellReader.of(real, 0);
        assertTrue(reader instanceof KeyCellReader.Direct,
                "a ColumnCachedDataTable column must get the direct reader: " + reader);
        KeyCellReader.Direct direct = (KeyCellReader.Direct) reader;
        for (long r : new long[]
        {
                0, 1, 4
        })
        {
            direct.read(r);
        }
        assertEquals(0, direct.fallbacks(), "present cells must be answered by the fast arm");
        direct.read(2);
        direct.read(3);
        assertEquals(2, direct.fallbacks(), "the blank and the missing cell take the old path");

        // The numeric fast path too (review, MEDIUM 2): the datatable tests prove the COLUMN
        // answers, this proves the ENGINE asks — for LONG and DOUBLE, with portable values.
        for (IDataTable numeric : List.of(table(DataValueType.LONG, 5L, 7L, MissingValue.MIS),
                table(DataValueType.DOUBLE, 2.5, 3.5, MissingValue.MIS)))
        {
            KeyCellReader.Direct nd = (KeyCellReader.Direct) KeyCellReader.of(numeric, 0);
            nd.read(0);
            nd.read(1);
            assertEquals(0, nd.fallbacks(), "present numbers must be answered by the fast arm");
            nd.read(2);
            assertEquals(1, nd.fallbacks(), "the missing cell takes the old path");
        }

        UnionDataTable union = new UnionDataTable("LB", real, table(DataValueType.STRING, "D"));
        KeyCellReader ur = KeyCellReader.of(union, union.getMetaData().getColumnIndex("K"));
        assertTrue(ur instanceof KeyCellReader.Union, "a union must get the union reader: " + ur);
        ur.read(5);
        assertTrue(((KeyCellReader.Union) ur).memberReader(1) instanceof KeyCellReader.Direct,
                "a union member that is a real table must get the direct reader");
    }


    /**
     * Review round 1, lane B, LOW: a column the metadata names but the held columns lack used to
     * throw only when a CELL was read — a zero-row table never threw. Building the reader must not
     * move that throw to build time.
     */
    @Test
    void aColumnBeyondTheHeldColumnsDoesNotThrowAtBuildTime()
    {
        IDataTable empty = table(DataValueType.STRING);
        KeyCellReader reader = KeyCellReader.of(empty, 5);
        assertFalse(reader instanceof KeyCellReader.Direct);
    }


    /** A mock (unknown class) always takes the old path — safe, never wrong. */
    @Test
    void anUnknownTableClassTakesTheOldPath()
    {
        IDataTable mock = new net.cumba.datatable.impl.view.ViewDataTable(
                table(DataValueType.STRING, "a", "", null), null, null);
        KeyCellReader reader = KeyCellReader.of(mock, 0);
        for (long r = 0; r < 3; r++)
        {
            assertEquals(
                    GroupKeyPolicy.KEEP_MISSING_KEYS.keyIdentity(mock.getColumn(0).getDataValue(r)),
                    reader.read(r));
        }
    }


    /**
     * A column the table's metadata names but its held columns lack reads the old way: the reader
     * is built (a zero-row table never reads it), and a read throws like the old path did.
     */
    @Test
    void aColumnTheTableNamesButDoesNotHold_takesTheOldPath()
    {
        DataTableColumnMeta k = DataTableColumnMeta.builder().index(0).name("K").label("K")
                .type(DataValueType.STRING).build();
        DataTableColumnMeta missing = DataTableColumnMeta.builder().index(1).name("M").label("M")
                .type(DataValueType.STRING).build();
        CachedDataTableColumn held = new CachedDataTableColumn(0, DataValueType.STRING);
        held.addElement("a");
        held.complete(1);
        IDataTable t = new ColumnCachedDataTable(DataTableMeta.builder().name("T").label("T")
                .setColumns(k, missing).rowCount(1).totalRowCount(1).build(), held);
        KeyCellReader reader = KeyCellReader.of(t, 1);
        assertNotNull(reader, "built without reading a row");
        assertThrows(IndexOutOfBoundsException.class, () -> reader.read(0));
        assertEquals("a", KeyCellReader.of(t, 0).read(0), "the held column reads normally");
    }
}
