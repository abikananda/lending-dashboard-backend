package com.techconsulting.lending.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record InvestmentReconciliationReport(
        Long batchId,
        String fileName,
        String importStatus,
        Instant importedAt,
        int sourceRows,
        int matchedRows,
        int mismatchedRows,
        int unprocessedRows,
        int ledgerOnlyRows,
        BigDecimal sourceInvestedAmount,
        BigDecimal ledgerInvestedAmount,
        BigDecimal investedAmountDifference,
        List<Row> rows) {

    public record Row(
            Integer rowNumber,
            String schemeId,
            String loanId,
            String borrowerName,
            String status,
            String details,
            BigDecimal sourceInvestedAmount,
            BigDecimal ledgerInvestedAmount,
            BigDecimal sourceReceivedAmount,
            BigDecimal ledgerReceivedAmount) { }
}
