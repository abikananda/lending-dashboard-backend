package com.techconsulting.lending.service;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class IndiaBusinessCalendarTest {
    private final IndiaBusinessCalendar calendar =
            new IndiaBusinessCalendar("2026-01-26,2026-08-15");

    @Test
    void excludesWeekendsAndConfiguredIndiaHolidays() {
        assertThat(calendar.isBusinessDay(LocalDate.parse("2026-01-23"))).isTrue();
        assertThat(calendar.isBusinessDay(LocalDate.parse("2026-01-24"))).isFalse();
        assertThat(calendar.isBusinessDay(LocalDate.parse("2026-01-26"))).isFalse();
    }

    @Test
    void movesAcrossWeekendAndHolidayBoundaries() {
        assertThat(calendar.previousBusinessDay(LocalDate.parse("2026-01-27")))
                .isEqualTo(LocalDate.parse("2026-01-23"));
        assertThat(calendar.nextBusinessDay(LocalDate.parse("2026-01-23")))
                .isEqualTo(LocalDate.parse("2026-01-27"));
    }

    @Test
    void derivesReportingDateInIndiaTimeZone() {
        assertThat(calendar.reportingDate(Instant.parse("2026-01-26T02:00:00Z")))
                .isEqualTo(LocalDate.parse("2026-01-23"));
    }
}
