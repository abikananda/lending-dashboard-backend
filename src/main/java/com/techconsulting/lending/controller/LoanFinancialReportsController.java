package com.techconsulting.lending.controller;

import com.techconsulting.lending.dto.InvestmentReconciliationReport;
import com.techconsulting.lending.dto.RecoveryReport;
import com.techconsulting.lending.security.JwtFilter.AppPrincipal;
import com.techconsulting.lending.service.LoanFinancialReportsService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/reports")
@RequiredArgsConstructor
public class LoanFinancialReportsController {
    private final LoanFinancialReportsService reports;

    @GetMapping("/investment-reconciliation")
    public InvestmentReconciliationReport investmentReconciliation(
            @AuthenticationPrincipal AppPrincipal principal,
            @RequestParam(required = false) Long batchId) {
        return reports.investmentReconciliation(principal.id(), batchId);
    }

    @GetMapping("/recovery")
    public RecoveryReport recovery(@AuthenticationPrincipal AppPrincipal principal) {
        return reports.recovery(principal.id());
    }
}
