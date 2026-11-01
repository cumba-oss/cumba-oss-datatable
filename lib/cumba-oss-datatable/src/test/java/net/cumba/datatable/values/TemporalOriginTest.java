package net.cumba.datatable.values;

// OSS-IDENTITY datatable-sas-calendar: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import org.junit.jupiter.api.Test;

/**
 * Equivalence pin for F-prov-14. {@link TemporalOrigin} replaced four independently-written
 * definitions of the same instant, in three different units:
 *
 * <ul>
 * <li>{@code SASFormatFactory.SAS_DATE_EPOCH} / {@code SAS_DATETIME_EPOCH} — {@code LocalDate} /
 * {@code LocalDateTime} {@code 1960-01-01} (delegates since, removed as dead in 2026-11, the SAS
 * calendar of FC1-Q3 reads {@link TemporalOrigin#toLocalDate})</li>
 * <li>{@code CdtValues.SAS_EPOCH} — {@code LocalDate} {@code 1960-01-01}</li>
 * <li>{@code ExcelTableProvider.ExcelRow.SAS_DATETIME_EPOCH_MILLIS} — {@code -315619200000L}</li>
 * <li>{@code ParquetTableProvider.SAS_EPOCH_OFFSET_DAYS} / {@code _SECONDS} — {@code 3653} and
 * {@code 315619200}</li>
 * </ul>
 *
 * <p>
 * The move was a pure refactor, so there is no behaviour change to assert. This test asserts the
 * equivalence instead: each literal the constants replaced, written out here, still equals what
 * {@link TemporalOrigin} derives. If someone ever moves the origin, this test — not a silently
 * reinterpreted dataset — is what fails first.
 * </p>
 *
 * <p>
 * The calendar conversions (PLAN-feature-formats-catalogs FC1-Q3) are pinned by the pairs of the
 * owner's SAS 9.4 oracle ({@code DATE9.} / {@code E8601DA.} rows of
 * {@code sas-oracle/temporal-put.csv.gz}): day 745153 is 28FEB4000, 745154 01MAR4000, 745155
 * 02MAR4000, 2936547 31DEC9999, 2936550 03JAN10000 and 6589335 31DEC20000; the same pairs pin
 * {@code SasCalendar} in {@code cumba-cdisc-dsj}.
 * </p>
 */
class TemporalOriginTest
{

    @Test
    void originIsNineteenSixtyJanuaryFirst()
    {
        assertEquals(LocalDate.of(1960, 1, 1), TemporalOrigin.ORIGIN_DATE);
        assertEquals(LocalDateTime.of(1960, 1, 1, 0, 0, 0), TemporalOrigin.ORIGIN_DATE_TIME);
    }


    @Test
    void dayOffsetIs3653()
    {
        assertEquals(3653L, TemporalOrigin.OFFSET_DAYS);
        assertEquals(-3653L, TemporalOrigin.ORIGIN_EPOCH_DAY);
    }


    @Test
    void secondOffsetIs315619200()
    {
        assertEquals(315_619_200L, TemporalOrigin.OFFSET_SECONDS);
    }


    @Test
    void milliOffsetIsMinus315619200000()
    {
        assertEquals(-315_619_200_000L, TemporalOrigin.ORIGIN_EPOCH_MILLI);
    }


    /**
     * The three units must describe the <em>same</em> instant — the whole point of deriving them
     * from one {@link LocalDate} rather than writing three literals.
     */
    @Test
    void theThreeUnitsAgreeWithEachOther()
    {
        assertEquals(TemporalOrigin.OFFSET_DAYS * 86_400L, TemporalOrigin.OFFSET_SECONDS);
        assertEquals(-TemporalOrigin.OFFSET_SECONDS * 1_000L, TemporalOrigin.ORIGIN_EPOCH_MILLI);
        assertEquals(TemporalOrigin.ORIGIN_DATE_TIME.toInstant(ZoneOffset.UTC).toEpochMilli(),
                TemporalOrigin.ORIGIN_EPOCH_MILLI);
    }


    @Test
    void theSasOraclePairsBothWays()
    {
        long[] days =
        {
                745_153L, 745_154L, 745_155L, 2_936_547L, 2_936_550L, 6_589_335L, 0L, -1L, -138_061L
        };
        LocalDate[] dates =
        {
                LocalDate.of(4000, 2, 28), LocalDate.of(4000, 3, 1), LocalDate.of(4000, 3, 2),
                LocalDate.of(9999, 12, 31), LocalDate.of(10000, 1, 3), LocalDate.of(20000, 12, 31),
                LocalDate.of(1960, 1, 1), LocalDate.of(1959, 12, 31), LocalDate.of(1582, 1, 1)
        };
        for (int i = 0; i < days.length; i++)
        {
            assertEquals(dates[i], TemporalOrigin.toLocalDate(days[i]), "day " + days[i]);
            assertEquals(days[i], TemporalOrigin.toSasDay(dates[i]), dates[i].toString());
        }
        // plain day arithmetic is two days off at the common "open end" sentinel 31DEC9999
        assertEquals(LocalDate.of(9999, 12, 29), TemporalOrigin.ORIGIN_DATE.plusDays(2_936_547L));
    }


    @Test
    void aDateSasCannotHoldThrows()
    {
        for (LocalDate d : new LocalDate[]
        {
                LocalDate.of(4000, 2, 29), LocalDate.of(8000, 2, 29), LocalDate.of(20000, 2, 29)
        })
        {
            DateTimeParseException e = assertThrows(DateTimeParseException.class,
                    () -> TemporalOrigin.toSasDay(d));
            assertEquals(d.toString(), e.getParsedString());
            assertEquals(0, e.getErrorIndex());
        }
        // a leap day SAS has, and every year below 4000 (0, -1, before 1582), follow java.time
        for (LocalDate d : new LocalDate[]
        {
                LocalDate.of(2000, 2, 29), LocalDate.of(0, 2, 29), LocalDate.of(-1, 6, 1),
                LocalDate.of(1581, 12, 31), LocalDate.of(3999, 12, 31)
        })
        {
            assertEquals(d.toEpochDay() - TemporalOrigin.ORIGIN_EPOCH_DAY,
                    TemporalOrigin.toSasDay(d), d.toString());
            assertEquals(d,
                    TemporalOrigin.toLocalDate(d.toEpochDay() - TemporalOrigin.ORIGIN_EPOCH_DAY),
                    d.toString());
        }
    }


    @Test
    void everyCountRoundTripsExactly()
    {
        LocalDate previous = TemporalOrigin.toLocalDate(-3_000_001L);
        for (long n = -3_000_000L; n <= 3_000_000L; n++)
        {
            LocalDate d = TemporalOrigin.toLocalDate(n);
            assertEquals(n, TemporalOrigin.toSasDay(d));
            // consecutive counts are consecutive SAS dates: only a 29 February of a year divisible
            // by 4000 is ever skipped
            if (!d.equals(previous.plusDays(1)))
            {
                assertEquals(previous.plusDays(2), d, "the day after " + previous);
                assertEquals(LocalDate.of(d.getYear(), 3, 1), d);
                assertEquals(0, d.getYear() % 4000, d.toString());
            }
            previous = d;
        }
    }


    @Test
    void theDatetimeTwins()
    {
        long end = 2_936_547L * 86_400L + 86_399L;
        assertEquals(LocalDateTime.of(9999, 12, 31, 23, 59, 59),
                TemporalOrigin.toLocalDateTime(end));
        assertEquals(end, TemporalOrigin.toSasSecond(LocalDateTime.of(9999, 12, 31, 23, 59, 59)));
        assertEquals(LocalDateTime.of(1959, 12, 31, 23, 59, 59),
                TemporalOrigin.toLocalDateTime(-1L));
        assertEquals(-1L, TemporalOrigin.toSasSecond(LocalDateTime.of(1959, 12, 31, 23, 59, 59)));
        assertEquals(745_154L * 86_400L,
                TemporalOrigin.toSasSecond(LocalDateTime.of(4000, 3, 1, 0, 0, 0, 999_999_999)),
                "the fraction of a second is dropped");
        assertThrows(DateTimeParseException.class,
                () -> TemporalOrigin.toSasSecond(LocalDateTime.of(4000, 2, 29, 12, 0)));
    }


    @Test
    void aCountOutsideLocalDatesRangeThrowsADateTimeExceptionForEveryLong()
    {
        // review fold LOW-1: plusDays overflowed near Long.MIN_VALUE with an ArithmeticException,
        // which the exporters do not catch (an RDS export of a DATE9. DOUBLE of -1e19 aborted)
        for (long day : new long[]
        {
                Long.MIN_VALUE, Long.MAX_VALUE, (long) -1e19, (long) 1e19, Long.MIN_VALUE / 2,
                -400_000_000_000L, 400_000_000_000L
        })
        {
            assertThrows(DateTimeException.class, () -> TemporalOrigin.toLocalDate(day),
                    Long.toString(day));
        }
        assertThrows(DateTimeException.class, () -> TemporalOrigin.toLocalDateTime(Long.MIN_VALUE));
        assertThrows(DateTimeException.class, () -> TemporalOrigin.toLocalDateTime(Long.MAX_VALUE));
        // the bounds themselves: LocalDate.MIN is still a date, one day below it is not
        long min = LocalDate.MIN.toEpochDay() - LocalDate.of(1960, 1, 1).toEpochDay();
        assertEquals(LocalDate.MIN, TemporalOrigin.toLocalDate(min));
        assertThrows(DateTimeException.class, () -> TemporalOrigin.toLocalDate(min - 1));
    }
}
