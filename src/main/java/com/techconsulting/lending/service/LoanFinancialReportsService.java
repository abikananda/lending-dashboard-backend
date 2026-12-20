package com.techconsulting.lending.service;

import com.techconsulting.lending.domain.ImportBatch;
import com.techconsulting.lending.domain.LoanReportStaging;
import com.techconsulting.lending.domain.ManualLending;
import com.techconsulting.lending.dto.InvestmentReconciliationReport;
import com.techconsulting.lending.dto.RecoveryReport;
import com.techconsulting.lending.dto.PortfolioTrendReport;
import com.techconsulting.lending.repository.ImportBatchRepository;
import com.techconsulting.lending.repository.LoanReportStagingRepository;
import com.techconsulting.lending.repository.ManualLendingRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.*;

@Service
@RequiredArgsConstructor
public class LoanFinancialReportsService {
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    private final ImportBatchRepository batches;
    private final LoanReportStagingRepository staging;
    private final ManualLendingRepository loans;

    public InvestmentReconciliationReport investmentReconciliation(Long userId, Long requestedBatchId) {
        ImportBatch batch;
        if (requestedBatchId != null) {
            batch = batches.findById(requestedBatchId)
                    .filter(value -> Objects.equals(value.getUserId(), userId)
                            && value.getReportType() == ImportBatch.ReportType.LOAN_REPORT)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Loan report import not found"));
        } else {
            batch = batches.findTopByUserIdAndReportTypeOrderByCreatedAtDesc(
                    userId, ImportBatch.ReportType.LOAN_REPORT).orElse(null);
        }

        if (batch == null) {
            return new InvestmentReconciliationReport(null, null, "NO_IMPORTS", null,
                    0, 0, 0, 0, 0, ZERO, ZERO, ZERO, List.of());
        }

        List<LoanReportStaging> sourceRows = staging.findByImportBatchIdOrderByRowNumber(batch.getId());
        List<ManualLending> ledgerRows = loans.findByUserIdAndSourceImportBatchIdOrderByInvestmentDateDesc(
                userId, batch.getId());
        // Stable LenDenClub loan ID is the primary reconciliation key. Scheme ID is
        // only a fallback for legacy rows where BOTH source and ledger lack loan ID.
        Map<String, List<ManualLending>> ledgerByLoanId = new LinkedHashMap<>();
        Map<String, List<ManualLending>> ledgerByLegacyScheme = new LinkedHashMap<>();
        for (ManualLending ledger : ledgerRows) {
            String loanKey = key(ledger.getLoanId());
            if (loanKey != null) {
                ledgerByLoanId.computeIfAbsent(loanKey, ignored -> new ArrayList<>()).add(ledger);
            } else {
                String schemeKey = key(ledger.getSchemeId());
                if (schemeKey != null) {
                    ledgerByLegacyScheme.computeIfAbsent(schemeKey, ignored -> new ArrayList<>()).add(ledger);
                }
            }
        }
        Map<String, Long> sourceIdentityCounts = new HashMap<>();
        for (LoanReportStaging source : sourceRows) {
            String identity = identityKey(source.getLoanId(), source.getSchemeId());
            if (identity != null) sourceIdentityCounts.merge(identity, 1L, Long::sum);
        }

        Set<Long> matchedLedgerIds = new HashSet<>();
        List<InvestmentReconciliationReport.Row> reportRows = new ArrayList<>();
        int matched = 0, mismatched = 0, unprocessed = 0, ledgerOnly = 0;
        BigDecimal sourceInvested = ZERO, ledgerInvested = ZERO;

        for (LoanReportStaging source : sourceRows) {
            BigDecimal sourceAmount = money(source.getInvestedAmount());
            BigDecimal sourceReceived = money(source.getAmountReceived());
            sourceInvested = sourceInvested.add(sourceAmount);
            String loanKey = key(source.getLoanId());
            String schemeKey = key(source.getSchemeId());
            String identity = identityKey(source.getLoanId(), source.getSchemeId());
            List<ManualLending> candidates = loanKey != null
                    ? ledgerByLoanId.getOrDefault(loanKey, List.of())
                    : schemeKey == null ? List.of() : ledgerByLegacyScheme.getOrDefault(schemeKey, List.of());
            boolean ambiguousIdentity = identity != null
                    && (sourceIdentityCounts.getOrDefault(identity, 0L) > 1 || candidates.size() > 1);
            ManualLending ledger = candidates.size() == 1 ? candidates.get(0) : null;
            String status;
            String details;
            BigDecimal ledgerAmount = ledger == null ? ZERO : money(ledger.getInvestedAmount());
            BigDecimal ledgerReceived = ledger == null ? ZERO : money(ledger.getAmountReceived());

            if (!"PROCESSED".equalsIgnoreCase(source.getProcessingStatus())) {
                status = firstNonBlank(source.getProcessingStatus(), source.getValidationStatus(), "UNPROCESSED");
                details = firstNonBlank(source.getValidationErrors(), "Source row was not applied to the loan ledger");
                unprocessed++;
            } else if (ambiguousIdentity) {
                status = "AMBIGUOUS_IDENTITY";
                details = loanKey != null
                        ? "Loan ID is duplicated in the source batch or ledger; automatic reconciliation is unsafe"
                        : "Legacy scheme ID is duplicated where loan ID is unavailable; automatic reconciliation is unsafe";
                mismatched++;
            } else if (ledger == null) {
                status = "MISSING_LEDGER_RECORD";
                details = "Source row is marked processed but no unique ledger row references this import batch";
                mismatched++;
            } else {
                matchedLedgerIds.add(ledger.getId());
                ledgerInvested = ledgerInvested.add(ledgerAmount);
                List<String> differences = new ArrayList<>();
                if (!same(source.getLoanId(), ledger.getLoanId())) differences.add("loanId");
                if (sourceAmount.compareTo(ledgerAmount) != 0) differences.add("investedAmount");
                if (sourceReceived.compareTo(ledgerReceived) != 0) differences.add("amountReceived");
                if (!same(source.getLoanStatus(), ledger.getLoanStatus())) differences.add("loanStatus");
                if (differences.isEmpty()) {
                    status = "MATCHED";
                    details = "Source row and calculated loan ledger agree on identity and reported amounts";
                    matched++;
                } else {
                    status = "DATA_MISMATCH";
                    details = "Differences: " + String.join(", ", differences);
                    mismatched++;
                }
            }

            reportRows.add(new InvestmentReconciliationReport.Row(
                    source.getRowNumber(), source.getSchemeId(), source.getLoanId(), source.getBorrowerName(),
                    status, details, sourceAmount, ledgerAmount, sourceReceived, ledgerReceived));
        }

        for (ManualLending ledger : ledgerRows) {
            if (ledger.getId() != null && !matchedLedgerIds.contains(ledger.getId())) {
                ledgerOnly++;
                ledgerInvested = ledgerInvested.add(money(ledger.getInvestedAmount()));
                reportRows.add(new InvestmentReconciliationReport.Row(
                        null, ledger.getSchemeId(), ledger.getLoanId(), ledger.getBorrowerName(),
                        "LEDGER_ONLY", "Ledger row is linked to this batch but has no matching staged source row",
                        ZERO, money(ledger.getInvestedAmount()), ZERO, money(ledger.getAmountReceived())));
            }
        }

        return new InvestmentReconciliationReport(batch.getId(), batch.getOriginalFileName(),
                batch.getStatus() == null ? null : batch.getStatus().name(), batch.getCreatedAt(),
                sourceRows.size(), matched, mismatched, unprocessed, ledgerOnly,
                sourceInvested, ledgerInvested, sourceInvested.subtract(ledgerInvested), reportRows);
    }

    public RecoveryReport recovery(Long userId) {
        List<ManualLending> allLoans = loans.findByUserIdOrderByInvestmentDateDesc(userId);
        BigDecimal invested = ZERO, received = ZERO, principal = ZERO, interest = ZERO;
        BigDecimal outstanding = ZERO, npa = ZERO, probableNpa = ZERO;
        List<RecoveryReport.LoanRecovery> rows = new ArrayList<>();

        for (ManualLending loan : allLoans) {
            BigDecimal loanInvested = money(loan.getInvestedAmount());
            BigDecimal loanReceived = money(loan.getAmountReceived());
            BigDecimal loanPrincipal = money(loan.getCalculatedPrincipalReceived());
            BigDecimal loanInterest = money(loan.getCalculatedInterestReceived());
            BigDecimal loanOutstanding = money(loan.getOutstandingPrincipal());
            BigDecimal loanNpa = money(loan.getNpaAmount());
            BigDecimal loanProbableNpa = money(loan.getProbableNpaAmount());

            invested = invested.add(loanInvested);
            received = received.add(loanReceived);
            principal = principal.add(loanPrincipal);
            interest = interest.add(loanInterest);
            outstanding = outstanding.add(loanOutstanding);
            npa = npa.add(loanNpa);
            probableNpa = probableNpa.add(loanProbableNpa);

            rows.add(new RecoveryReport.LoanRecovery(
                    loan.getSchemeId(), loan.getLoanId(), loan.getBorrowerName(),
                    loan.getInvestmentDate(), loan.getLastEmiPaidOn(), loan.getExpectedMaturityDate(),
                    loan.getLoanStatus(), loan.getDpd(), loan.isNpa(), loan.getNpaReason(),
                    loan.isProbableNpa(), loanInvested, loanReceived, loanPrincipal, loanInterest,
                    loanOutstanding, loanNpa, loanProbableNpa));
        }

        return new RecoveryReport(allLoans.size(), invested, received, principal, interest,
                outstanding, npa, probableNpa, rows);
    }

    public PortfolioTrendReport portfolioTrend(Long userId, int requestedMonths) {
        int months = Math.max(1, Math.min(requestedMonths, 60));
        YearMonth end = YearMonth.now(IndiaBusinessCalendar.ZONE);
        YearMonth start = end.minusMonths(months - 1L);
        Map<YearMonth, PortfolioTrendReport.Month> totals = new LinkedHashMap<>();
        for (int i = 0; i < months; i++) {
            YearMonth month = start.plusMonths(i);
            totals.put(month, new PortfolioTrendReport.Month(month.toString(), 0, ZERO, ZERO, ZERO, ZERO));
        }
        for (ManualLending loan : loans.findByUserIdOrderByInvestmentDateDesc(userId)) {
            if (loan.getInvestmentDate() == null) continue;
            PortfolioTrendReport.Month current = totals.get(YearMonth.from(loan.getInvestmentDate()));
            if (current == null) continue;
            totals.put(YearMonth.from(loan.getInvestmentDate()), new PortfolioTrendReport.Month(
                    current.month(), current.loanCount() + 1,
                    current.investedAmount().add(money(loan.getInvestedAmount())),
                    current.receivedAmount().add(money(loan.getAmountReceived())),
                    current.outstandingPrincipal().add(money(loan.getOutstandingPrincipal())),
                    current.npaOutstanding().add(money(loan.getNpaAmount()))));
        }
        return new PortfolioTrendReport(start.toString(), end.toString(), List.copyOf(totals.values()));
    }

    private static String identityKey(String loanId, String schemeId) {
        String stableLoanId = key(loanId);
        if (stableLoanId != null) return "LOAN:" + stableLoanId;
        String legacySchemeId = key(schemeId);
        return legacySchemeId == null ? null : "SCHEME:" + legacySchemeId;
    }

    private static String key(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    private static boolean same(String left, String right) {
        return Objects.equals(key(left), key(right));
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null ? ZERO : value.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value;
        return null;
    }
}
