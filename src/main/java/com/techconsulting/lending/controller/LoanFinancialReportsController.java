package com.techconsulting.lending.controller;

import com.techconsulting.lending.dto.InvestmentReconciliationReport;
import com.techconsulting.lending.dto.RecoveryReport;
import com.techconsulting.lending.security.JwtFilter.AppPrincipal;
import com.techconsulting.lending.service.LoanFinancialReportsService;
import com.techconsulting.lending.service.IndiaBusinessCalendar;
import com.techconsulting.lending.dto.PortfolioTrendReport;
import com.techconsulting.lending.dto.BusinessDayReport;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/reports")
@RequiredArgsConstructor
public class LoanFinancialReportsController {
    private final LoanFinancialReportsService reports;
    private final IndiaBusinessCalendar calendar;

    @GetMapping("/investment-reconciliation")
    public InvestmentReconciliationReport investmentReconciliation(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) Long batchId) {
        return reports.investmentReconciliation(principal.id(), batchId);
    }

    @GetMapping("/reconciliation-exceptions")
    public List<InvestmentReconciliationReport.Row> exceptions(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) Long batchId) {
        return reports.investmentReconciliation(principal.id(), batchId).rows().stream()
                .filter(row -> !"MATCHED".equalsIgnoreCase(row.status()))
                .toList();
    }

    @GetMapping("/portfolio-trend")
    public PortfolioTrendReport portfolioTrend(@AuthenticationPrincipal AppPrincipal principal,
                                                @RequestParam(defaultValue = "12") int months) {
        return reports.portfolioTrend(principal.id(), months);
    }

    @GetMapping("/business-day")
    public BusinessDayReport businessDay() {
        LocalDate today = LocalDate.now(IndiaBusinessCalendar.ZONE);
        return new BusinessDayReport(today, calendar.isBusinessDay(today),
                calendar.reportingDate(Instant.now()), IndiaBusinessCalendar.ZONE.getId());
    }

    @GetMapping("/recovery")
    public RecoveryReport recovery(@AuthenticationPrincipal AppPrincipal principal) {
        return reports.recovery(principal.id());
    }
}
