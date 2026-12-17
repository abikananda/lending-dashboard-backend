package com.techconsulting.lending.dto;

import java.time.LocalDate;

public record BusinessDayReport(LocalDate indiaDate, boolean businessDay,
                                LocalDate reportingDate, String timeZone) { }
