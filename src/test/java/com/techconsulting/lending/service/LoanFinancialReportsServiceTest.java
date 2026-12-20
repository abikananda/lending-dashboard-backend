package com.techconsulting.lending.service;

import com.techconsulting.lending.domain.ImportBatch;
import com.techconsulting.lending.domain.LoanReportStaging;
import com.techconsulting.lending.domain.ManualLending;
import com.techconsulting.lending.dto.InvestmentReconciliationReport;
import com.techconsulting.lending.repository.ImportBatchRepository;
import com.techconsulting.lending.repository.LoanReportStagingRepository;
import com.techconsulting.lending.repository.ManualLendingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class LoanFinancialReportsServiceTest {
    private final ImportBatchRepository batches = mock(ImportBatchRepository.class);
    private final LoanReportStagingRepository staging = mock(LoanReportStagingRepository.class);
    private final ManualLendingRepository loans = mock(ManualLendingRepository.class);
    private final LoanFinancialReportsService service = new LoanFinancialReportsService(batches, staging, loans);

    @Test
    void reconciliationReportsMatchedAndUnprocessedRowsWithoutMixingUsers() {
        ImportBatch batch = batch(7L, 3L);
        when(batches.findById(3L)).thenReturn(Optional.of(batch));
        LoanReportStaging matched = source(21, "SCHEME-1", "LOAN-1", "500", "135.55", "PROCESSED");
        LoanReportStaging invalid = source(22, "SCHEME-2", "LOAN-2", "0", "0", "SKIPPED");
        when(staging.findByImportBatchIdOrderByRowNumber(3L)).thenReturn(List.of(matched, invalid));
        ManualLending ledger = ledger(9L, "SCHEME-1", "LOAN-1", "500", "135.55");
        when(loans.findByUserIdAndSourceImportBatchIdOrderByInvestmentDateDesc(7L, 3L))
                .thenReturn(List.of(ledger));

        var report = service.investmentReconciliation(7L, 3L);

        assertThat(report.matchedRows()).isEqualTo(1);
        assertThat(report.unprocessedRows()).isEqualTo(1);
        assertThat(report.mismatchedRows()).isZero();
        assertThat(report.sourceInvestedAmount()).isEqualByComparingTo("500.00");
        assertThat(report.ledgerInvestedAmount()).isEqualByComparingTo("500.00");
        assertThat(report.rows()).extracting(InvestmentReconciliationReport.Row::status)
                .containsExactly("MATCHED", "SKIPPED");
    }

    @Test
    void reconciliationFlagsDuplicateSourceSchemeIdsAsAmbiguous() {
        when(batches.findById(3L)).thenReturn(Optional.of(batch(7L, 3L)));
        LoanReportStaging first = source(21, "DUP-SCHEME", "LOAN-1", "500", "0", "PROCESSED");
        LoanReportStaging second = source(22, "DUP-SCHEME", "LOAN-2", "600", "0", "PROCESSED");
        when(staging.findByImportBatchIdOrderByRowNumber(3L)).thenReturn(List.of(first, second));
        when(loans.findByUserIdAndSourceImportBatchIdOrderByInvestmentDateDesc(7L, 3L))
                .thenReturn(List.of(ledger(9L, "DUP-SCHEME", "LOAN-1", "500", "0")));

        var report = service.investmentReconciliation(7L, 3L);

        assertThat(report.mismatchedRows()).isEqualTo(2);
        assertThat(report.rows()).extracting(InvestmentReconciliationReport.Row::status)
                .containsExactly("AMBIGUOUS_IDENTITY", "AMBIGUOUS_IDENTITY", "LEDGER_ONLY");
    }

    @Test
    void reconciliationFlagsDuplicateLedgerSchemeIdsAsAmbiguous() {
        when(batches.findById(3L)).thenReturn(Optional.of(batch(7L, 3L)));
        LoanReportStaging source = source(21, "DUP-SCHEME", "LOAN-1", "500", "0", "PROCESSED");
        when(staging.findByImportBatchIdOrderByRowNumber(3L)).thenReturn(List.of(source));
        when(loans.findByUserIdAndSourceImportBatchIdOrderByInvestmentDateDesc(7L, 3L))
                .thenReturn(List.of(
                        ledger(9L, "DUP-SCHEME", "LOAN-1", "500", "0"),
                        ledger(10L, "DUP-SCHEME", "LOAN-1", "500", "0")));

        var report = service.investmentReconciliation(7L, 3L);

        assertThat(report.mismatchedRows()).isEqualTo(1);
        assertThat(report.rows()).extracting(InvestmentReconciliationReport.Row::status)
                .containsExactly("AMBIGUOUS_IDENTITY", "LEDGER_ONLY", "LEDGER_ONLY");
    }

    @Test
    void rejectsImportBatchOwnedByAnotherUser() {
        when(batches.findById(3L)).thenReturn(Optional.of(batch(8L, 3L)));
        assertThatThrownBy(() -> service.investmentReconciliation(7L, 3L))
                .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(staging, loans);
    }

    @Test
    void recoveryReportAggregatesPrincipalInterestAndNpaExposure() {
        ManualLending loan = ledger(9L, "SCHEME-1", "LOAN-1", "500", "135.55");
        loan.setCalculatedPrincipalReceived(new BigDecimal("125.00"));
        loan.setCalculatedInterestReceived(new BigDecimal("10.55"));
        loan.setOutstandingPrincipal(new BigDecimal("375.00"));
        loan.setNpa(true);
        loan.setNpaAmount(new BigDecimal("375.00"));
        when(loans.findByUserIdOrderByInvestmentDateDesc(7L)).thenReturn(List.of(loan));

        var report = service.recovery(7L);

        assertThat(report.totalInvestedAmount()).isEqualByComparingTo("500.00");
        assertThat(report.totalReceivedAmount()).isEqualByComparingTo("135.55");
        assertThat(report.principalRecovered()).isEqualByComparingTo("125.00");
        assertThat(report.interestRecovered()).isEqualByComparingTo("10.55");
        assertThat(report.outstandingPrincipal()).isEqualByComparingTo("375.00");
        assertThat(report.npaOutstanding()).isEqualByComparingTo("375.00");
        assertThat(report.loans()).hasSize(1);
    }

    private ImportBatch batch(Long userId, Long id) {
        ImportBatch batch = new ImportBatch();
        batch.setId(id);
        batch.setUserId(userId);
        batch.setReportType(ImportBatch.ReportType.LOAN_REPORT);
        batch.setStatus(ImportBatch.Status.COMPLETED);
        batch.setOriginalFileName("MANUAL_LENDING_REPORT.xlsx");
        return batch;
    }

    private LoanReportStaging source(int row, String scheme, String loan, String invested,
                                     String received, String processing) {
        LoanReportStaging value = new LoanReportStaging();
        value.setRowNumber(row);
        value.setSchemeId(scheme);
        value.setLoanId(loan);
        value.setInvestedAmount(new BigDecimal(invested));
        value.setAmountReceived(new BigDecimal(received));
        value.setProcessingStatus(processing);
        value.setValidationStatus("VALID");
        value.setLoanStatus("ACTIVE");
        return value;
    }

    private ManualLending ledger(Long id, String scheme, String loan, String invested, String received) {
        ManualLending value = new ManualLending();
        value.setId(id);
        value.setSchemeId(scheme);
        value.setLoanId(loan);
        value.setInvestedAmount(new BigDecimal(invested));
        value.setAmountReceived(new BigDecimal(received));
        value.setLoanStatus("ACTIVE");
        return value;
    }
}
