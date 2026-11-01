package net.cumba.datatable.testkit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.cumba.datatable.ColumnContent;
import net.cumba.datatable.ColumnReaders;
import net.cumba.datatable.DataTableColumnMeta;
import net.cumba.datatable.DataTableMeta;
import net.cumba.datatable.IColumnReader;
import net.cumba.datatable.IDataTable;
import net.cumba.datatable.IDataTableRow;
import net.cumba.datatable.values.DataValueType;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The harness itself: it accepts a table that is safe to read concurrently, and it must reject the
 * two shapes the {@link IDataTable} contract forbids — per-call cursor state in a shared field, and
 * a check-then-act first-touch cache (the cold arm; the warm arm is blind to it by construction,
 * and a test here says so) — or a green result elsewhere proves nothing. Its vacuity control must
 * fire when the reads cannot overlap, and the cold arm must refuse a supplier that repeats an
 * instance. (The internal twin also rejects a format with shared scratch state; this IDataTable has
 * no formatted reads.)
 */
class IDataTableReadConcurrencyContractTest
{

    /** A spin long enough that two concurrent reads reliably meet inside it. */
    private static final long HOLD_NANOS = 20_000L;

    @Test
    void anImmutableTablePasses()
    {
        assertDoesNotThrow(() -> IDataTableReadConcurrencyContract.check(table(12)));
    }


    @Test
    void theColdArmAcceptsAnImmutableTable()
    {
        assertDoesNotThrow(() -> IDataTableReadConcurrencyContract.checkCold(() -> table(12)));
    }


    /**
     * The planted first-touch control (PACK G fold, G4 review): a per-column cache filled on first
     * use, published before it is filled (check-then-act, the cache itself unsynchronised). The
     * warm arm's serial reference read fills every cache before the threads start, so it accepts
     * the table — that is the vacuity the cold arm exists for — and the cold arm, whose threads
     * first-touch an untouched instance together, must reject it.
     */
    @Test
    void aFirstTouchCacheIsInvisibleToTheWarmArmAndRejectedByTheColdArm()
    {
        assertDoesNotThrow(
                () -> IDataTableReadConcurrencyContract.check(new FirstTouchCacheTable(table(12))),
                "the warm arm cannot see a first-touch race: the reference read warms the cache");
        AssertionError error = assertThrows(AssertionError.class,
                () -> IDataTableReadConcurrencyContract
                        .checkCold(() -> new FirstTouchCacheTable(table(12))));
        assertTrue(error.getMessage().contains("answered differently from the serial read"),
                error.getMessage());
    }


    @Test
    void theColdArmRefusesASupplierThatRepeatsAnInstance()
    {
        IDataTable one = table(6);
        AssertionError error = assertThrows(AssertionError.class,
                () -> IDataTableReadConcurrencyContract.checkCold(() -> one));
        assertTrue(error.getMessage().contains("same instance twice"), error.getMessage());
    }


    /**
     * The whole {@code DataTableMeta} is compared: a column label that differs per thread fails.
     */
    @Test
    void aMetaThatDiffersOnAWorkerThreadIsRejected()
    {
        AssertionError error = assertThrows(AssertionError.class,
                () -> IDataTableReadConcurrencyContract.check(new ThreadLabelMetaTable(table(6))));
        assertTrue(error.getMessage().contains("answer 0:"), error.getMessage());
    }


    @Test
    void aTableWithASharedReadCursorIsRejected()
    {
        AssertionError error = assertThrows(AssertionError.class,
                () -> IDataTableReadConcurrencyContract.check(new SharedCursorTable(table(12))));
        assertTrue(error.getMessage().contains("answered differently from the serial read"),
                error.getMessage());
    }


    @Test
    void oneThreadCannotOverlapSoTheVacuityControlFires()
    {
        AssertionError error = assertThrows(AssertionError.class,
                () -> IDataTableReadConcurrencyContract.check(table(3), 1,
                        TimeUnit.MILLISECONDS.toNanos(50)));
        assertTrue(error.getMessage().startsWith("vacuous"), error.getMessage());
    }


    @Test
    void aReadThatThrowsMustThrowTheSameWayEveryTime()
    {
        assertDoesNotThrow(() -> IDataTableReadConcurrencyContract
                .check(new ThrowingHashTable(table(4), () -> "always the same")));

        int[] calls =
        {
                0
        };
        AssertionError error = assertThrows(AssertionError.class,
                () -> IDataTableReadConcurrencyContract
                        .check(new ThrowingHashTable(table(4), () -> "call " + nextCall(calls))));
        assertTrue(error.getMessage().contains("threw java.lang.IllegalStateException: call"),
                error.getMessage());
    }


    @Test
    void aThreadThatDiesFailsTheCheck()
    {
        AssertionError error = assertThrows(AssertionError.class,
                () -> IDataTableReadConcurrencyContract.check(new ErrorOnWorkerTable(table(2))));
        assertTrue(error.getMessage().startsWith("a reading thread failed or hung"),
                error.getMessage());
    }


    @Test
    void twoThreadsAreEnoughAndStopOnceTheyHaveMet()
    {
        long start = System.nanoTime();
        assertDoesNotThrow(() -> IDataTableReadConcurrencyContract.check(table(6), 2,
                TimeUnit.SECONDS.toNanos(5)));
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(4),
                "two threads that met must not keep reading until the overlap deadline");
    }


    @Test
    void aLoneThreadKeepsTryingUntilTheOverlapDeadline()
    {
        long start = System.nanoTime();
        assertThrows(AssertionError.class, () -> IDataTableReadConcurrencyContract.check(table(3),
                1, TimeUnit.MILLISECONDS.toNanos(300)));
        assertTrue(System.nanoTime() - start >= TimeUnit.MILLISECONDS.toNanos(250),
                "the check gave up before the overlap deadline");
    }


    @Test
    void withoutADeadlineAThreadReadsExactlyTheMinimumPasses()
    {
        RecordingTable recording = new RecordingTable(table(5));
        assertThrows(AssertionError.class,
                () -> IDataTableReadConcurrencyContract.check(recording, 1, 0));
        assertEquals(IDataTableReadConcurrencyContract.MIN_PASSES * 5,
                recording.workerRowNames.size());
        assertEquals(List.of(true), recording.workerDaemon.stream().distinct().toList(),
                "the reading threads must be daemons, so a hung read cannot keep the JVM alive");
    }


    @Test
    void aRowStreamThatDisagreesWithGetRowIsRejected()
    {
        IDataTable other = table(12);
        IDataTable table = new Delegating(
                new SyntheticDataTable("T", List.of("ID", "N"), new String[]
                {
                        "x", "y"
                }, 12))
        {

            @Override
            public Stream<IDataTableRow> getRows()
            {
                return other.getRows();
            }
        };
        AssertionError error = assertThrows(AssertionError.class,
                () -> IDataTableReadConcurrencyContract.check(table));
        assertTrue(error.getMessage().contains("getRows().parallel()"), error.getMessage());
    }


    /** Rows from {@code 7 * firstRow}, wrapping; every other thread reverses the columns. */
    @Test
    void eachThreadReadsInItsOwnOrder()
    {
        assertEquals(5, IDataTableReadConcurrencyContract.firstRow(2, 3));
        assertEquals(List.of(false, true, false, true), IntStream.range(0, 4)
                .mapToObj(IDataTableReadConcurrencyContract::reverseColumns).toList());

        RecordingTable forward = new RecordingTable(table(10));
        IDataTableReadConcurrencyContract.read(forward, 1, false);
        assertEquals(List.of(7L, 8L, 9L, 0L, 1L, 2L, 3L, 4L, 5L, 6L), forward.rowNames);
        assertEquals(List.of(0, 1), forward.contentColumns);
        assertEquals(List.of(0, 1), forward.hashColumns.subList(0, 2));

        RecordingTable reversed = new RecordingTable(table(10));
        IDataTableReadConcurrencyContract.read(reversed, 0, true);
        assertEquals(0L, reversed.rowNames.get(0));
        assertEquals(List.of(1, 0), reversed.contentColumns);
        assertEquals(List.of(1, 0), reversed.hashColumns.subList(0, 2));
    }


    /** Every answer sits at its canonical place, whatever order a thread reads in. */
    @Test
    void theReadOrderDoesNotMoveAnAnswer()
    {
        IDataTable table = table(5);
        List<Object> canonical = IDataTableReadConcurrencyContract.read(table, 0, false);
        assertEquals(canonical, IDataTableReadConcurrencyContract.read(table, 3, true));
        assertEquals(canonical, IDataTableReadConcurrencyContract.read(table, 4, false));
    }


    @Test
    void theAnswersCoverEveryReadOnce()
    {
        IDataTable table = table(2);
        List<Object> answers = IDataTableReadConcurrencyContract.read(table, 0, false);
        // 2 table answers (the whole meta, the shape) + 1 per column (content) + per row 3 + 5
        // per cell (the fifth: the column reader)
        assertEquals(2 + 2 + 2 * (3 + 2 * 5), answers.size());
        assertEquals(table.getMetaData(), answers.get(0), "the whole DataTableMeta, by equals");
        assertEquals("2 rows, 2 columns", answers.get(1));
        assertEquals(List.of(String.valueOf(table.getColumnContent(0)),
                String.valueOf(table.getColumnContent(1))), answers.subList(2, 4));
        int row1 = 2 + 2 + 3 + 2 * 5;
        assertEquals("2", answers.get(row1));
        assertEquals("1", answers.get(row1 + 1));
        assertTrue(String.valueOf(answers.get(row1 + 2)).startsWith("1@1 ["),
                String.valueOf(answers.get(row1 + 2)));
        assertEquals(table.getValue(1, 0) == null ? "null" : "String:" + table.getValue(1, 0),
                answers.get(row1 + 3));
        String dv = String.valueOf(answers.get(row1 + 4));
        assertTrue(dv.startsWith("STRING="), dv);
        String blank = String.valueOf(answers.get(row1 + 5));
        assertTrue(blank.matches("(true|false)/(true|false)/(true|false)"), blank);
        assertEquals(String.valueOf(table.hashCodeAt(1, 0)), answers.get(row1 + 6));
        String reader = String.valueOf(answers.get(row1 + 7));
        assertTrue(reader.startsWith(table.reader(0).kind() + "/STRING: "), reader);
        String next = String.valueOf(answers.get(row1 + 8));
        assertTrue(next.startsWith("Long:") || "null".equals(next), next);
    }


    private static int nextCall(int[] aCalls)
    {
        synchronized (aCalls)
        {
            return ++aCalls[0];
        }
    }


    /**
     * The cold arm takes exactly one untouched instance per round, one for the serial reference and
     * one for the parallel rows -- and a single round is allowed.
     */
    @Test
    void theColdArmTakesOneInstancePerRoundPlusTheReferenceAndTheParallelRows()
    {
        AtomicInteger handedOut = new AtomicInteger();

        assertDoesNotThrow(() -> IDataTableReadConcurrencyContract.checkCold(() ->
        {
            handedOut.incrementAndGet();
            return table(6);
        }, 2, 1));

        assertEquals(3, handedOut.get());
    }


    /** The cold arm also compares the parallel row stream of an untouched instance. */
    @Test
    void theColdArmRejectsARowStreamThatDisagreesWithGetRow()
    {
        IDataTable other = table(12);
        AssertionError error = assertThrows(AssertionError.class,
                () -> IDataTableReadConcurrencyContract.checkCold(() -> new Delegating(table(12))
                {

                    @Override
                    public Stream<IDataTableRow> getRows()
                    {
                        return other.getRows().skip(1);
                    }
                }, 2, 1));
        assertTrue(error.getMessage().contains("getRows().parallel() on an untouched instance"),
                error.getMessage());
    }


    /**
     * A caller interrupted while it waits for the reading threads gets an assertion error and keeps
     * its interrupt flag.
     */
    @Test
    void anInterruptedCallerFailsAndKeepsItsInterruptFlag()
    {
        Thread.currentThread().interrupt();
        try
        {
            AssertionError error = assertThrows(AssertionError.class,
                    () -> IDataTableReadConcurrencyContract.check(table(6)));
            assertEquals("interrupted", error.getMessage());
            assertTrue(Thread.currentThread().isInterrupted());
        }
        finally
        {
            Thread.interrupted();
        }
    }


    /**
     * The reader arm: a column whose {@code reader} throws answers the failure (every pass alike),
     * and a reader without a typed read answers its boxed value.
     */
    @Test
    void theReaderArm_answersAThrowingReader_andAnUntypedOne()
    {
        IDataTable base = MockTable.of().col("A", "x", "y").col("B", "1", "2").build();
        IDataTable table = new IDataTable()
        {

            @Override
            public DataTableMeta getMetaData()
            {
                return base.getMetaData();
            }


            @Override
            public long getRowCount()
            {
                return base.getRowCount();
            }


            @Override
            public @Nullable Object getValue(long aRow, int aColumn)
            {
                return base.getValue(aRow, aColumn);
            }


            @Override
            public IColumnReader reader(int aColumn)
            {
                if (aColumn == 0)
                {
                    throw new IllegalStateException("no reader here");
                }
                return ColumnReaders.column(base.getColumn(aColumn));
            }
        };
        List<Object> answers = IDataTableReadConcurrencyContract.read(table, 0, false);
        assertTrue(
                answers.stream()
                        .anyMatch(a -> String.valueOf(a)
                                .startsWith("reader threw java.lang.IllegalStateException")),
                String.valueOf(answers));
        assertTrue(answers.stream().anyMatch(a -> String.valueOf(a).startsWith("SLOW/OTHER: ")),
                String.valueOf(answers));
        IDataTableReadConcurrencyContract.check(table, 2);
    }


    private static IDataTable table(int aRows)
    {
        Map<String, DataValueType> columns = new LinkedHashMap<>();
        columns.put("ID", DataValueType.STRING);
        columns.put("N", DataValueType.LONG);
        return new SyntheticDataTable("T", columns, aRows);
    }


    private static void hold()
    {
        long end = System.nanoTime() + HOLD_NANOS;
        while (System.nanoTime() < end)
        {
            Thread.onSpinWait();
        }
    }

    /** Delegates every read the harness makes; subclasses break one of them. */
    private abstract static class Delegating implements IDataTable
    {

        final IDataTable delegate;

        Delegating(IDataTable aDelegate)
        {
            delegate = aDelegate;
        }


        @Override
        public DataTableMeta getMetaData()
        {
            return delegate.getMetaData();
        }


        @Override
        public long getRowCount()
        {
            return delegate.getRowCount();
        }


        @Override
        public @Nullable Object getValue(long aRow, int aColumn)
        {
            return delegate.getValue(aRow, aColumn);
        }
    }


    /** Records the reads that show a thread's order, and who read on which thread. */
    private static final class RecordingTable extends Delegating
    {

        final List<Long> rowNames = new CopyOnWriteArrayList<>();

        final List<Integer> contentColumns = new CopyOnWriteArrayList<>();

        final List<Integer> hashColumns = new CopyOnWriteArrayList<>();

        final List<Long> workerRowNames = new CopyOnWriteArrayList<>();

        final List<Boolean> workerDaemon = new CopyOnWriteArrayList<>();

        private final Thread owner = Thread.currentThread();

        RecordingTable(IDataTable aDelegate)
        {
            super(aDelegate);
        }


        @Override
        public String getRowName(long aRowIndex)
        {
            if (Thread.currentThread() == owner)
            {
                rowNames.add(aRowIndex);
            }
            else
            {
                workerRowNames.add(aRowIndex);
                workerDaemon.add(Thread.currentThread().isDaemon());
            }
            return delegate.getRowName(aRowIndex);
        }


        @Override
        public ColumnContent getColumnContent(int aColumn)
        {
            if (Thread.currentThread() == owner)
            {
                contentColumns.add(aColumn);
            }
            return delegate.getColumnContent(aColumn);
        }


        @Override
        public int hashCodeAt(long aRow, int aColumn)
        {
            if (Thread.currentThread() == owner)
            {
                hashColumns.add(aColumn);
            }
            return delegate.hashCodeAt(aRow, aColumn);
        }
    }


    /**
     * The planted first-touch control: a per-column value cache built on first use. The slot is
     * checked, the empty array published into it, and only then filled — the check-then-act shape
     * of a lazily filled map or array with no synchronisation. A thread arriving while another
     * fills the column reads its {@code null}s. Array caches rather than a {@code HashMap} on
     * purpose: the shape under test is the publication, and a racing {@code HashMap.put} could
     * corrupt the map instead of answering.
     *
     * <p>
     * The mismatch is FORCED, not timed: with only a 12-row fill window (about 240 µs) a loaded
     * runner scheduled the other readers after it, the cold arm saw no race and this control failed
     * (cumba-oss-datatable run 44187, Pitest's unmutated run, 2026-10-20). A worker that publishes
     * a cache now writes no cell until some reader has read the LAST row of a published cache still
     * empty (one latch per instance, so any column's empty read releases every waiting publisher).
     * That reader has by then seen the whole column empty — a column-content scan reads every row
     * before it, a row read answers {@code null} — so its answer differs from the serial one
     * whatever runs next. The thread that built the table never waits, so the reference read stays
     * serial and the warm arm blind. Nor does a fork-join worker: the parallel-rows pass splits the
     * rows, and a waiting worker may hold the only task that would read the last row (measured: a 5
     * s stall in 2 of 300 runs). That pass therefore races only by chance; the three rounds carry
     * the forced mismatch.
     */
    private static final class FirstTouchCacheTable extends Delegating
    {

        /** A safety bound only: the barrier-released readers arrive long before it. */
        private static final long MEET_SECONDS = 5;

        private final Thread owner = Thread.currentThread();

        // Published before it is filled on purpose: the first-touch race this fixture models. The
        // slots are atomic only so another reader sees a published cache at once; the cache itself
        // is a plain array, filled after the empty last-row read.
        private final AtomicReferenceArray<Object[]> columns;

        private final CountDownLatch readEmpty = new CountDownLatch(1);

        FirstTouchCacheTable(IDataTable aDelegate)
        {
            super(aDelegate);
            columns = new AtomicReferenceArray<>(aDelegate.getColumnCount());
        }


        @Override
        public @Nullable Object getValue(long aRow, int aColumn)
        {
            Object[] cache = columns.get(aColumn);
            if (cache == null)
            {
                cache = new Object[(int) delegate.getRowCount()];
                columns.set(aColumn, cache);
                if (Thread.currentThread() != owner
                        && !(Thread.currentThread() instanceof ForkJoinWorkerThread))
                {
                    awaitAnEmptyRead();
                }
                for (int r = 0; r < cache.length; r++)
                {
                    cache[r] = delegate.getValue(r, aColumn);
                }
                return cache[(int) aRow];
            }
            Object value = cache[(int) aRow];
            if (value == null && aRow == cache.length - 1)
            {
                readEmpty.countDown();
            }
            return value;
        }


        private void awaitAnEmptyRead()
        {
            try
            {
                // false (nobody came within the bound) needs no handling: the cold arm then finds
                // no race and the test's assertThrows fails, saying nothing was thrown
                readEmpty.await(MEET_SECONDS, TimeUnit.SECONDS);
            }
            catch (InterruptedException ex)
            {
                Thread.currentThread().interrupt();
            }
        }
    }


    /** Answers a different column label to every thread but the one that built it. */
    private static final class ThreadLabelMetaTable extends Delegating
    {

        private final Thread owner = Thread.currentThread();

        ThreadLabelMetaTable(IDataTable aDelegate)
        {
            super(aDelegate);
        }


        @Override
        public DataTableMeta getMetaData()
        {
            DataTableMeta meta = delegate.getMetaData();
            if (Thread.currentThread() == owner)
            {
                return meta;
            }
            DataTableColumnMeta[] columns = meta.getColumns().clone();
            columns[0] = columns[0].toBuilder()
                    .label("seen from " + Thread.currentThread().getName()).build();
            return meta.toBuilder().columns(columns).build();
        }
    }


    /** One shared cursor on the read path: a concurrent read steals another's coordinates. */
    private static final class SharedCursorTable extends Delegating
    {

        // A field on purpose: the shared cursor IS the defect this fixture models.
        @SuppressWarnings("PMD.SingularField")
        private long cursorRow = -1;

        SharedCursorTable(IDataTable aDelegate)
        {
            super(aDelegate);
        }


        @Override
        public @Nullable Object getValue(long aRow, int aColumn)
        {
            cursorRow = aRow;
            hold();
            return delegate.getValue(cursorRow, aColumn);
        }
    }


    /** A cell read that throws with a message from {@code aMessage}. */
    private static final class ThrowingHashTable extends Delegating
    {

        private final java.util.function.Supplier<String> message;

        ThrowingHashTable(IDataTable aDelegate, java.util.function.Supplier<String> aMessage)
        {
            super(aDelegate);
            message = aMessage;
        }


        @Override
        public int hashCodeAt(long aRow, int aColumn)
        {
            throw new IllegalStateException(message.get());
        }
    }


    /** Reads fine on the calling thread, but an Error kills every reading thread. */
    private static final class ErrorOnWorkerTable extends Delegating
    {

        private final Thread owner = Thread.currentThread();

        ErrorOnWorkerTable(IDataTable aDelegate)
        {
            super(aDelegate);
        }


        @Override
        public long getRowCount()
        {
            if (Thread.currentThread() != owner)
            {
                throw new LinkageError("worker");
            }
            return delegate.getRowCount();
        }
    }
}
