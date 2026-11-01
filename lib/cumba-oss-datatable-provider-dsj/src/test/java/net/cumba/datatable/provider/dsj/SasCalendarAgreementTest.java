package net.cumba.datatable.provider.dsj;

// OSS-IDENTITY datatable-sas-calendar: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.stream.LongStream;
import net.cumba.cdisc.dsj.ColumnDataType;
import net.cumba.cdisc.dsj.ColumnTargetDataType;
import net.cumba.cdisc.dsj.DataTypeMapperFactory;
import net.cumba.cdisc.dsj.IDataTypeMapper;
import net.cumba.datatable.values.TemporalOrigin;
import org.junit.jupiter.api.Test;

/**
 * The two copies of SAS's calendar agree (PLAN-feature-formats-catalogs review fold LOW-5): the
 * Dataset-JSON reader / writer counts dates and datetimes through {@code SasCalendar} in
 * {@code cumba-cdisc-dsj}, which has no {@code net.cumba} dependency, and every other path through
 * {@link TemporalOrigin}; they are separate copies of one rule (years divisible by 4000 are common
 * years). This module sees both, so it compares them: every day in &plusmn;3&middot;10<sup>6</sup>,
 * plus the oracle's 745153..745155, 2936547 and 6589335, both ways, as the DSJ mappers see them
 * (ISO text in, SAS count out, and back).
 */
class SasCalendarAgreementTest
{

    private static final long RANGE = 3_000_000L;

    private static final long[] ORACLE_DAYS =
    {
            745_153L, 745_154L, 745_155L, 2_936_547L, 6_589_335L
    };

    private final DataTypeMapperFactory factory = new DataTypeMapperFactory();

    /**
     * In parallel: the mappers keep no state, and parsing six million datetimes serially takes ~50
     * s.
     */
    private static LongStream days()
    {
        return LongStream.concat(LongStream.rangeClosed(-RANGE, RANGE), LongStream.of(ORACLE_DAYS))
                .parallel();
    }


    @Test
    void theDsjDateMapperCountsDaysAsTemporalOriginDoes()
    {
        IDataTypeMapper mapper = factory.getMapper(ColumnDataType.DATE,
                ColumnTargetDataType.INTEGER);
        long compared = days().filter(day ->
        {
            LocalDate expected = TemporalOrigin.toLocalDate(day);
            String iso = expected.format(DateTimeFormatter.ISO_LOCAL_DATE);
            Object text = mapper.mapValueFromTargetType(day);
            Object count = mapper.mapValueToTargetType(iso);
            if (!iso.equals(text) || !Long.valueOf(TemporalOrigin.toSasDay(expected)).equals(count)
                    || count == null || (Long) count != day)
            {
                fail("SAS day " + day + ": TemporalOrigin " + iso + ", DSJ mapper " + text + " / "
                        + count);
            }
            return true;
        }).count();
        assertEquals(2 * RANGE + 1 + ORACLE_DAYS.length, compared, "every day was compared");
    }


    @Test
    void theDsjDatetimeMapperCountsSecondsAsTemporalOriginDoes()
    {
        IDataTypeMapper mapper = factory.getMapper(ColumnDataType.DATETIME,
                ColumnTargetDataType.INTEGER);
        long compared = days().filter(day ->
        {
            // a clock that varies from day to day, so the second of the day is compared too
            long second = day * 86_400L + Math.floorMod(day * 7_919L, 86_400L);
            LocalDateTime expected = TemporalOrigin.toLocalDateTime(second);
            String iso = expected.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            Object text = mapper.mapValueFromTargetType(second);
            Object count = mapper.mapValueToTargetType(iso);
            if (!iso.equals(text)
                    || !Long.valueOf(TemporalOrigin.toSasSecond(expected)).equals(count)
                    || (Long) count != second)
            {
                fail("SAS second " + second + ": TemporalOrigin " + iso + ", DSJ mapper " + text
                        + " / " + count);
            }
            return true;
        }).count();
        assertEquals(2 * RANGE + 1 + ORACLE_DAYS.length, compared, "every day was compared");
    }
}
