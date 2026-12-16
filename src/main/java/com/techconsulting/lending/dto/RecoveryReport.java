package com.techconsulting.lending.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public record RecoveryReport(
        int totalLoans,
        BigDecimal totalInvestedAmount,
        BigDecimal totalReceivedAmount,
        BigDecimal principalRecovered,
        BigDecimal interestRecovered,
        BigDecimal outstandingPrincipal,
        BigDecimal npaOutstanding,
        BigDecimal probableNpaOutstanding,
        List<LoanRecovery> loans) {

    public record LoanRecovery(
            String schemeId,
            String loanId,
            String borrowerName,
            LocalDate investmentDate,
            LocalDate lastEmiPaidOn,
            LocalDate expectedMaturityDate,
            String loanStatus,
            int dpd,
            boolean npa,
            String npaReason,
            boolean probableNpa,
            BigDecimal investedAmount,
            BigDecimal amountReceived,
            BigDecimal principalRecovered,
            BigDecimal interestRecovered,
            BigDecimal outstandingPrincipal,
            BigDecimal npaAmount,
            BigDecimal probableNpaAmount) { }
}
