package com.techconsulting.lending.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.*;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class IndiaBusinessCalendar {
    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private final Set<LocalDate> holidays;

    public IndiaBusinessCalendar(@Value("${app.business-calendar.holidays:}") String configuredHolidays) {
        this.holidays = Arrays.stream(configuredHolidays.split(","))
                .map(String::trim).filter(value -> !value.isEmpty())
                .map(LocalDate::parse).collect(Collectors.toUnmodifiableSet());
    }

    public boolean isBusinessDay(LocalDate date) {
        return date != null && date.getDayOfWeek() != DayOfWeek.SATURDAY
                && date.getDayOfWeek() != DayOfWeek.SUNDAY && !holidays.contains(date);
    }

    public LocalDate previousBusinessDay(LocalDate date) {
        LocalDate candidate = date;
        do { candidate = candidate.minusDays(1); } while (!isBusinessDay(candidate));
        return candidate;
    }

    public LocalDate nextBusinessDay(LocalDate date) {
        LocalDate candidate = date;
        do { candidate = candidate.plusDays(1); } while (!isBusinessDay(candidate));
        return candidate;
    }

    public LocalDate reportingDate(Instant instant) {
        LocalDate localDate = instant.atZone(ZONE).toLocalDate();
        return isBusinessDay(localDate) ? localDate : previousBusinessDay(localDate.plusDays(1));
    }
}
