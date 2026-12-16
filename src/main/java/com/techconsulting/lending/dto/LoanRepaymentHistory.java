package com.techconsulting.lending.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record LoanRepaymentHistory(List<Snapshot> snapshots) {
    public record Snapshot(Instant importedAt, Long importBatchId, int sourceRowNumber,
                           BigDecimal cumulativeReceived, BigDecimal reportedPrincipalReceived,
                           BigDecimal reportedInterestReceived, String processingStatus) { }
}
