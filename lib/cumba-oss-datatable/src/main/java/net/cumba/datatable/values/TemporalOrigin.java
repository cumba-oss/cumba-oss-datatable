package net.cumba.datatable.values;

// OSS-IDENTITY datatable-sas-calendar: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;

/**
 * The data table's canonical temporal origin: <b>1960-01-01T00:00:00</b>.
 *
 * <p>
 * Every temporal value in the product is stored as a plain number counted from this instant — days
 * for DATE columns, seconds since midnight for TIME columns, seconds for DATETIME columns. That is
 * true regardless of the file format a value came from: Parquet, Excel, CDT, Dataset-JSON, SAS
 * transport and sas7bdat all re-base onto this origin at load time, and the exporters re-base back
 * out of it. The constants here exist so that origin is written down <em>once</em>: the offsets are
 * all derived from {@link #ORIGIN_DATE}, so no caller ever hand-writes {@code 3653},
 * {@code 315619200} or {@code -315619200000L} again.
 * </p>
 *
 * <p>
 * <b>The value is deliberately aligned with the SAS epoch — this is not a coincidence.</b> SAS
 * datasets are the highest-volume input this product reads, and their numeric date and datetime
 * values are already counted from 1960-01-01. Choosing the same origin means those values pass
 * through the read path verbatim, with no per-cell arithmetic on the hottest loop in the product;
 * every other format pays a conversion instead. The name of this class is format-neutral because
 * the origin now belongs to the data model rather than to SAS, but the number was picked for that
 * alignment and must keep it.
 * </p>
 *
 * <p>
 * <b>⚠ Changing this value would silently reinterpret every stored date and datetime in the
 * product.</b> Nothing is stamped with the origin it was written against: a table already in
 * memory, a {@code .cdt} file on disk and an exported dataset all hold bare numbers. Move the
 * origin and every one of them shifts by the delta, without a single error, warning or failing
 * round trip. It is fixed for the life of the format.
 * </p>
 *
 * <p>
 * <b>The calendar is SAS's, not plain {@code java.time}'s.</b> SAS counts the years divisible by
 * 4000 as common years, so its day 745154 is 4000-03-01 where {@code ORIGIN_DATE.plusDays(745154)}
 * is 4000-02-29, and its {@code '31DEC9999'd} — the usual "open end" sentinel — is 2936547, which
 * plain day arithmetic writes as 9999-12-29. Every conversion between a stored count and a civil
 * date or date-time goes through {@link #toLocalDate(long)}, {@link #toSasDay(LocalDate)},
 * {@link #toLocalDateTime(long)} and {@link #toSasSecond(LocalDateTime)}
 * (PLAN-feature-formats-catalogs FC1-Q3: display, readers and exporters agree, and a round trip
 * count → date → count is exact). The offset constants stay for the paths that count in another
 * calendar on purpose: a Unix day or second is plain arithmetic, and the database repositories push
 * their date arithmetic down into SQL, which counts in the database's calendar (FC1-Q4, a named gap
 * for dates from 4000-03-01 on).
 * </p>
 */
public final class TemporalOrigin
{

    /** Seconds in a day, used to derive the second offset from the day offset. */
    private static final long SECONDS_PER_DAY = 86_400L;

    /** Milliseconds in a day, used to derive {@link #ORIGIN_EPOCH_MILLI}. */
    private static final long MILLIS_PER_DAY = 86_400_000L;

    /**
     * The origin itself: 1960-01-01, deliberately the SAS epoch (see the class javadoc).
     */
    public static final LocalDate ORIGIN_DATE = LocalDate.of(1960, 1, 1);

    /**
     * The origin as a local date-time: 1960-01-01T00:00:00. Convenience for the DATETIME paths,
     * derived from {@link #ORIGIN_DATE}.
     */
    public static final LocalDateTime ORIGIN_DATE_TIME = ORIGIN_DATE.atStartOfDay();

    /**
     * The origin expressed as a Unix epoch day: {@code -3653}. Negative because the origin precedes
     * 1970-01-01.
     */
    public static final long ORIGIN_EPOCH_DAY = ORIGIN_DATE.toEpochDay();

    /**
     * Day offset: {@code 3653}. Add it to a Unix epoch day to obtain a day count from this origin,
     * subtract it to go back.
     */
    public static final long OFFSET_DAYS = -ORIGIN_EPOCH_DAY;

    /**
     * Second offset: {@code 315_619_200}. Add it to a Unix epoch second to obtain a second count
     * from this origin, subtract it to go back.
     */
    public static final long OFFSET_SECONDS = OFFSET_DAYS * SECONDS_PER_DAY;

    /**
     * The origin expressed in milliseconds since the Unix epoch: {@code -315_619_200_000}. Negative
     * because the origin precedes 1970-01-01; subtract it from a Unix millisecond timestamp (as the
     * Excel path does with {@code java.util.Date#getTime()}) to obtain milliseconds from this
     * origin.
     */
    public static final long ORIGIN_EPOCH_MILLI = ORIGIN_EPOCH_DAY * MILLIS_PER_DAY;

    /** The years whose 29 February SAS does not have are the multiples of this. */
    private static final int SKIPPED_LEAP_CYCLE = 4000;

    /**
     * The day counts {@code LocalDate} holds before SAS's correction; outside, {@code plusDays}
     * overflows its {@code long} arithmetic and throws {@code ArithmeticException}.
     */
    private static final long MIN_PLAIN_DAY = LocalDate.MIN.toEpochDay() - ORIGIN_EPOCH_DAY;

    private static final long MAX_PLAIN_DAY = LocalDate.MAX.toEpochDay() - ORIGIN_EPOCH_DAY;

    private TemporalOrigin()
    {
    }


    /**
     * The 29 Februaries SAS does not count up to a Gregorian date: one per year divisible by 4000
     * up to its year, less this year's when the date is still before its 29 February. Years below
     * 4000 (every year at or below 0 included) follow plain {@code java.time}.
     */
    private static long skippedBefore(LocalDate aDate)
    {
        int year = aDate.getYear();
        if (year < SKIPPED_LEAP_CYCLE)
        {
            return 0;
        }
        long skipped = year / SKIPPED_LEAP_CYCLE;
        if (year % SKIPPED_LEAP_CYCLE == 0 && aDate.getMonthValue() <= 2
                && !(aDate.getMonthValue() == 2 && aDate.getDayOfMonth() == 29))
        {
            skipped--;
        }
        return skipped;
    }


    /**
     * The date of a stored day count, in SAS's calendar.
     *
     * @param aSasDay
     *            days since {@link #ORIGIN_DATE}.
     * @return the date: {@code 745154} is 4000-03-01, {@code 2936547} is 9999-12-31.
     * @throws DateTimeException
     *             when the date is outside {@code LocalDate}'s range, for every {@code long} (never
     *             an {@code ArithmeticException}).
     */
    public static LocalDate toLocalDate(long aSasDay)
    {
        if (aSasDay < MIN_PLAIN_DAY || aSasDay > MAX_PLAIN_DAY)
        {
            // every caller handles a DateTimeException; an ArithmeticException aborted an export
            throw new DateTimeException(
                    "SAS day count " + aSasDay + " is outside LocalDate's range");
        }
        LocalDate plain = ORIGIN_DATE.plusDays(aSasDay);
        long skipped = skippedBefore(plain);
        if (skipped == 0)
        {
            return plain;
        }
        LocalDate corrected = ORIGIN_DATE.plusDays(aSasDay + skipped);
        long again = skippedBefore(corrected);
        // the correction can step over one more skipped 29 February (at most one: they are
        // 4000 years apart), and it never lands on one, which SAS's calendar lacks
        return again == skipped ? corrected : ORIGIN_DATE.plusDays(aSasDay + again);
    }


    /**
     * The stored day count of a date, in SAS's calendar.
     *
     * @param aDate
     *            a Gregorian date.
     * @return days since {@link #ORIGIN_DATE}.
     * @throws DateTimeParseException
     *             for 29 February of a year divisible by 4000 (4000-02-29, 8000-02-29, …), a date
     *             SAS cannot hold; the text is the ISO date, the index 0. A reader stores such a
     *             cell as an error value, an exporter writes the value as given.
     */
    public static long toSasDay(LocalDate aDate)
    {
        if (aDate.getYear() >= SKIPPED_LEAP_CYCLE && aDate.getYear() % SKIPPED_LEAP_CYCLE == 0
                && aDate.getMonthValue() == 2 && aDate.getDayOfMonth() == 29)
        {
            throw new DateTimeParseException("SAS's calendar has no " + aDate, aDate.toString(), 0);
        }
        return aDate.toEpochDay() - ORIGIN_EPOCH_DAY - skippedBefore(aDate);
    }


    /**
     * The date and time of a whole stored second count, in SAS's calendar.
     *
     * @param aSasSecond
     *            seconds since {@link #ORIGIN_DATE_TIME}.
     * @return the local date-time.
     * @throws java.time.DateTimeException
     *             when the date is outside {@code LocalDate}'s range.
     */
    public static LocalDateTime toLocalDateTime(long aSasSecond)
    {
        return toLocalDate(Math.floorDiv(aSasSecond, SECONDS_PER_DAY))
                .atTime(LocalTime.ofSecondOfDay(Math.floorMod(aSasSecond, SECONDS_PER_DAY)));
    }


    /**
     * The whole stored second count of a local date-time, in SAS's calendar; its fraction of a
     * second is dropped (a caller that keeps one adds it).
     *
     * @param aDateTime
     *            a local date-time.
     * @return seconds since {@link #ORIGIN_DATE_TIME}.
     * @throws DateTimeParseException
     *             for a date SAS cannot hold ({@link #toSasDay(LocalDate)}).
     */
    public static long toSasSecond(LocalDateTime aDateTime)
    {
        return toSasDay(aDateTime.toLocalDate()) * SECONDS_PER_DAY
                + aDateTime.toLocalTime().toSecondOfDay();
    }
}
