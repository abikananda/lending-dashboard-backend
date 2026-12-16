package com.techconsulting.lending.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.techconsulting.lending.domain.ImportBatch;
import com.techconsulting.lending.domain.LoanReportStaging;
import com.techconsulting.lending.domain.ManualLending;
import com.techconsulting.lending.domain.User;
import com.techconsulting.lending.repository.ImportBatchRepository;
import com.techconsulting.lending.repository.LoanReportStagingRepository;
import com.techconsulting.lending.repository.ManualLendingRepository;
import com.techconsulting.lending.repository.UserRepository;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class LoanExcelImportServiceTest {
    @Test
    void importsFormattedLenDenClubManualLendingReport() throws Exception {
        ImportBatchRepository batches = mock(ImportBatchRepository.class);
        LoanReportStagingRepository staging = mock(LoanReportStagingRepository.class);
        ManualLendingRepository loans = mock(ManualLendingRepository.class);
        LoanCalculationService calculations = mock(LoanCalculationService.class);
        BorrowerNameResolver borrowerNames = mock(BorrowerNameResolver.class);
        UserRepository users = mock(UserRepository.class);
        User user = new User();
        user.setLenderId("IAKI7TL1UT6K");
        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(batches.findByUserIdAndReportTypeAndFileChecksum(any(), any(), any())).thenReturn(Optional.empty());
        when(batches.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(loans.findByUserIdAndSchemeIdIgnoreCase(7L, "LOA-KLBUNNZP")).thenReturn(Optional.empty());
        when(borrowerNames.resolve("LOA-KLBUNNZP")).thenReturn(Optional.of(
                new BorrowerNameResolver.BorrowerIdentity("BRW-123", "Jane Doe")));
        when(calculations.calculate(any(), any(), any(), any())).thenReturn(new ManualLending());

        LoanExcelImportService service = new LoanExcelImportService(
                batches, staging, loans, calculations, borrowerNames, users, new ObjectMapper());
        ImportBatch result = service.upload(7L, new MockMultipartFile(
                "file", "MANUAL_LENDING_REPORT_IAKI7TL1UT6K_17882911422250.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", reportBytes()));

        ArgumentCaptor<LoanReportStaging> captor = ArgumentCaptor.forClass(LoanReportStaging.class);
        verify(calculations).calculate(eq(7L), isNull(), captor.capture(), any());
        LoanReportStaging row = captor.getValue();
        assertThat(row.getRowNumber()).isEqualTo(21);
        assertThat(row.getSchemeId()).isEqualTo("LOA-KLBUNNZP");
        assertThat(row.getLoanId()).isEqualTo("LOA-KLBUNNZP");
        assertThat(row.getBorrowerPublicId()).isEqualTo("BRW-123");
        assertThat(row.getBorrowerName()).isEqualTo("Jane Doe");
        assertThat(row.getInvestedAmount()).isEqualByComparingTo("500");
        assertThat(row.getAmountReceived()).isEqualByComparingTo("135.55");
        assertThat(row.getReportedPrincipalReceived()).isEqualByComparingTo("125");
        assertThat(row.getReportedInterestReceived()).isEqualByComparingTo("10.55");
        assertThat(row.getReportedNpaAmount()).isEqualByComparingTo("0");
        assertThat(row.getTenure()).isEqualByComparingTo("4");
        assertThat(row.getInvestmentDate()).isEqualTo(LocalDate.of(2026, 8, 10));
        assertThat(row.getDpd()).isZero();
        assertThat(row.getLoanType()).isEqualTo("Monthly");
        assertThat(row.getSource()).isEqualTo("LENDENCLUB_MANUAL_LENDING_REPORT");
        assertThat(row.getRawRowJson()).contains("principalreceived", "platformfee", "lendenclubscore");
        assertThat(result.getStatus()).isEqualTo(ImportBatch.Status.COMPLETED);
        assertThat(result.getTotalRows()).isOne();
        assertThat(result.getInsertedRows()).isOne();
    }

    @Test
    void excludesCancelledRowsBeforeFinancialValidation() throws Exception {
        ImportBatchRepository batches = mock(ImportBatchRepository.class);
        LoanReportStagingRepository staging = mock(LoanReportStagingRepository.class);
        ManualLendingRepository loans = mock(ManualLendingRepository.class);
        LoanCalculationService calculations = mock(LoanCalculationService.class);
        BorrowerNameResolver borrowerNames = mock(BorrowerNameResolver.class);
        UserRepository users = mock(UserRepository.class);
        User user = new User();
        user.setLenderId("IAKI7TL1UT6K");

        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(batches.findByUserIdAndReportTypeAndFileChecksum(any(), any(), any()))
                .thenReturn(Optional.empty());
        when(batches.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        LoanExcelImportService service = new LoanExcelImportService(
                batches, staging, loans, calculations, borrowerNames, users, new ObjectMapper());

        ImportBatch result = service.upload(7L, new MockMultipartFile(
                "file", "MANUAL_LENDING_REPORT_IAKI7TL1UT6K_cancelled.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                reportBytes("CANCELLED", 0, 0)));

        assertThat(result.getStatus()).isEqualTo(ImportBatch.Status.COMPLETED);
        assertThat(result.getTotalRows()).isOne();
        assertThat(result.getSkippedRows()).isOne();
        assertThat(result.getInvalidRows()).isZero();
        assertThat(result.getInsertedRows()).isZero();
        assertThat(result.getUpdatedRows()).isZero();

        ArgumentCaptor<LoanReportStaging> staged = ArgumentCaptor.forClass(LoanReportStaging.class);
        verify(staging).save(staged.capture());
        assertThat(staged.getValue().getValidationStatus()).isEqualTo("EXCLUDED");
        assertThat(staged.getValue().getProcessingStatus()).isEqualTo("SKIPPED");
        assertThat(staged.getValue().getLoanStatus()).isEqualTo("CANCELLED");
        verifyNoInteractions(calculations, borrowerNames, loans);
    }

    @Test
    void rejectsReportOwnedByAnotherLenderBeforeCreatingBatch() throws Exception {
        ImportBatchRepository batches = mock(ImportBatchRepository.class);
        UserRepository users = mock(UserRepository.class);
        User user = new User();
        user.setLenderId("IAKI7TL1UT6K");
        when(users.findById(7L)).thenReturn(Optional.of(user));
        LoanExcelImportService service = new LoanExcelImportService(
                batches, mock(LoanReportStagingRepository.class), mock(ManualLendingRepository.class),
                mock(LoanCalculationService.class), mock(BorrowerNameResolver.class), users,
                new ObjectMapper());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.upload(7L,
                        new MockMultipartFile("file", "MANUAL_LENDING_REPORT_OTHER_17882911422250.xlsx",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                reportBytes())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("does not belong to the logged-in lender");
        verifyNoInteractions(batches);
    }

    @Test
    void importsActualManualLendingReportLayoutWithBorrowerIdentityColumns() throws Exception {
        ImportBatchRepository batches = mock(ImportBatchRepository.class);
        LoanReportStagingRepository staging = mock(LoanReportStagingRepository.class);
        ManualLendingRepository loans = mock(ManualLendingRepository.class);
        LoanCalculationService calculations = mock(LoanCalculationService.class);
        BorrowerNameResolver borrowerNames = mock(BorrowerNameResolver.class);
        UserRepository users = mock(UserRepository.class);
        User user = new User();
        user.setLenderId("TESTLENDER");
        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(batches.findByUserIdAndReportTypeAndFileChecksum(any(), any(), any())).thenReturn(Optional.empty());
        when(batches.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(loans.findByUserIdAndSchemeIdIgnoreCase(7L, "SCHEME-OLD-001")).thenReturn(Optional.empty());
        when(borrowerNames.resolve("LOAN-OLD-001")).thenReturn(Optional.empty());
        when(calculations.calculate(any(), any(), any(), any())).thenReturn(new ManualLending());

        LoanExcelImportService service = new LoanExcelImportService(
                batches, staging, loans, calculations, borrowerNames, users, new ObjectMapper());
        ImportBatch result = service.upload(7L, new MockMultipartFile(
                "file", "MANUAL_LENDING_REPORT_TESTLENDER_20261217.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                manualReportActualLayoutBytes()));

        ArgumentCaptor<LoanReportStaging> captor = ArgumentCaptor.forClass(LoanReportStaging.class);
        verify(calculations).calculate(eq(7L), isNull(), captor.capture(), any());
        LoanReportStaging row = captor.getValue();
        assertThat(row.getRowNumber()).isEqualTo(21);
        assertThat(row.getSchemeId()).isEqualTo("SCHEME-OLD-001");
        assertThat(row.getLoanId()).isEqualTo("LOAN-OLD-001");
        assertThat(row.getBorrowerPublicId()).isEqualTo("BRW-OLD-001");
        assertThat(row.getBorrowerName()).isEqualTo("Sample Borrower");
        assertThat(row.getInvestedAmount()).isEqualByComparingTo("500");
        assertThat(row.getAmountReceived()).isEqualByComparingTo("135.55");
        assertThat(row.getReportedPrincipalReceived()).isEqualByComparingTo("125");
        assertThat(row.getReportedInterestReceived()).isEqualByComparingTo("10.55");
        assertThat(row.getReportedNpaAmount()).isEqualByComparingTo("0");
        assertThat(row.getInvestmentDate()).isEqualTo(LocalDate.of(2026, 8, 10));
        assertThat(row.getLastEmiPaidOn()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(row.getExpectedMaturityDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(row.getDpd()).isZero();
        assertThat(row.getSource()).isEqualTo("LENDENCLUB_MANUAL_LENDING_REPORT");
        assertThat(result.getStatus()).isEqualTo(ImportBatch.Status.COMPLETED);
        verify(borrowerNames).resolve("LOAN-OLD-001");
    }

    @Test
    void importsActualInvestmentReportLayoutAndPreservesGrossTotalReceived() throws Exception {
        ImportBatchRepository batches = mock(ImportBatchRepository.class);
        LoanReportStagingRepository staging = mock(LoanReportStagingRepository.class);
        ManualLendingRepository loans = mock(ManualLendingRepository.class);
        LoanCalculationService calculations = mock(LoanCalculationService.class);
        BorrowerNameResolver borrowerNames = mock(BorrowerNameResolver.class);
        UserRepository users = mock(UserRepository.class);
        User user = new User();
        user.setLenderId("TESTLENDER");
        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(batches.findByUserIdAndReportTypeAndFileChecksum(any(), any(), any())).thenReturn(Optional.empty());
        when(batches.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(loans.findByUserIdAndSchemeIdIgnoreCase(7L, "LOAN-INV-001")).thenReturn(Optional.empty());
        when(borrowerNames.resolve("LOAN-INV-001")).thenReturn(Optional.of(
                new BorrowerNameResolver.BorrowerIdentity("BRW-INV-001", "Sample Borrower")));
        when(calculations.calculate(any(), any(), any(), any())).thenReturn(new ManualLending());

        LoanExcelImportService service = new LoanExcelImportService(
                batches, staging, loans, calculations, borrowerNames, users, new ObjectMapper());
        ImportBatch result = service.upload(7L, new MockMultipartFile(
                "file", "Investment_Report_TESTLENDER (1).xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                investmentReportBytes("TESTLENDER")));

        ArgumentCaptor<LoanReportStaging> captor = ArgumentCaptor.forClass(LoanReportStaging.class);
        verify(calculations).calculate(eq(7L), isNull(), captor.capture(), any());
        LoanReportStaging row = captor.getValue();
        assertThat(row.getRowNumber()).isEqualTo(25);
        assertThat(row.getSchemeId()).isEqualTo("LOAN-INV-001");
        assertThat(row.getLoanId()).isEqualTo("LOAN-INV-001");
        assertThat(row.getBorrowerPublicId()).isEqualTo("BRW-INV-001");
        assertThat(row.getBorrowerName()).isEqualTo("Sample Borrower");
        assertThat(row.getInvestedAmount()).isEqualByComparingTo("500");
        assertThat(row.getAmountReceived()).isEqualByComparingTo("135.55");
        assertThat(row.getReportedPrincipalReceived()).isEqualByComparingTo("125");
        assertThat(row.getReportedInterestReceived()).isEqualByComparingTo("10.55");
        assertThat(row.getReportedNpaAmount()).isEqualByComparingTo("0");
        assertThat(row.getTenure()).isEqualByComparingTo("4");
        assertThat(row.getInvestmentDate()).isEqualTo(LocalDate.of(2026, 12, 17));
        assertThat(row.getDpd()).isZero();
        assertThat(row.getLoanType()).isEqualTo("Monthly");
        assertThat(row.getSource()).isEqualTo("LENDENCLUB_INVESTMENT_REPORT");
        assertThat(row.getRawRowJson()).contains("totalreceived", "netreceivedsenttobank");
        assertThat(result.getStatus()).isEqualTo(ImportBatch.Status.COMPLETED);
        assertThat(result.getInsertedRows()).isOne();
    }

    @Test
    void rejectsInvestmentReportWhenWorkbookLenderIdDoesNotMatchFilenameOwner() throws Exception {
        ImportBatchRepository batches = mock(ImportBatchRepository.class);
        UserRepository users = mock(UserRepository.class);
        User user = new User();
        user.setLenderId("TESTLENDER");
        when(users.findById(7L)).thenReturn(Optional.of(user));
        when(batches.findByUserIdAndReportTypeAndFileChecksum(any(), any(), any())).thenReturn(Optional.empty());
        when(batches.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        LoanExcelImportService service = new LoanExcelImportService(
                batches, mock(LoanReportStagingRepository.class), mock(ManualLendingRepository.class),
                mock(LoanCalculationService.class), mock(BorrowerNameResolver.class), users,
                new ObjectMapper());

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.upload(7L, new MockMultipartFile(
                        "file", "Investment_Report_TESTLENDER.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                        investmentReportBytes("OTHER-LENDER"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Workbook User ID does not match");
    }

    private byte[] manualReportActualLayoutBytes() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("Manual Lending Report");
            sheet.createRow(0).createCell(0).setCellValue("LenDenClub");
            var owner = sheet.createRow(3);
            owner.createCell(0).setCellValue("User ID");
            owner.createCell(1).setCellValue("TESTLENDER");
            String[] headers = {
                    "Scheme ID", "Loan ID", "Loan Type", "Investment Date", "Tenure",
                    "Disbursed Amount", "Total Amount Received", "Principal Received",
                    "Interest Received", "NPA", "Loan Status", "DPD", "Borrower Public ID",
                    "Borrower Name", "Outstanding Principal", "NPA Reason", "Probable NPA",
                    "Probable NPA Amount", "Last EMI Paid On", "Expected Maturity Date"
            };
            var header = sheet.createRow(19);
            for (int i = 0; i < headers.length; i++) header.createCell(i).setCellValue(headers[i]);
            Object[] values = {
                    "SCHEME-OLD-001", "LOAN-OLD-001", "Personal Loan", "10/08/2026", 4,
                    500, 135.55, 125, 10.55, 0, "ACTIVE", 0, "BRW-OLD-001",
                    "Sample Borrower", 375, "", false, 0, "01/11/2026", "10/12/2026"
            };
            var data = sheet.createRow(20);
            for (int i = 0; i < values.length; i++) {
                if (values[i] instanceof Number number) data.createCell(i).setCellValue(number.doubleValue());
                else if (values[i] instanceof Boolean bool) data.createCell(i).setCellValue(bool);
                else data.createCell(i).setCellValue(values[i].toString());
            }
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private byte[] investmentReportBytes(String lenderId) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("Loan Level Summary");
            sheet.createRow(0).createCell(0).setCellValue("Investment report");
            sheet.createRow(2).createCell(0).setCellValue("Lender details");
            var owner = sheet.createRow(4);
            owner.createCell(0).setCellValue("User ID");
            owner.createCell(1).setCellValue(lenderId);
            sheet.createRow(8).createCell(0).setCellValue("Period summary");
            String[] headers = {
                    "Lending Type", "Product", "Order ID", "Loan ID", "Repayment Type",
                    "Disbursement Date", "Repayment Start Date", "Invested Amount (₹)",
                    "Interest Rate (%p.a.)", "Tenure (in months)", "LDC Score", "Loan Status",
                    "DPD", "Total Received (₹)", "Principal Received (₹)", "Interest Received (₹)",
                    "NPA Recovery (₹)", "Platform Fee (₹)", "Recovery Fees (₹)", "Recovery Expenses (₹)",
                    "Net Received  (sent to bank) (₹)", "Absolute Return (%)", "Annualised Net Return (%)",
                    "Principal Outstanding (₹)", "NPA (₹)", "Closure / NPA Date"
            };
            var header = sheet.createRow(23);
            for (int i = 0; i < headers.length; i++) header.createCell(i).setCellValue(headers[i]);
            Object[] values = {
                    "Manual", "Personal Loan", "12345678901234", "LOAN-INV-001", "Monthly",
                    "17/12/2026", "01/01/2027", 500, 36.48, 4, 800, "ACTIVE", "0",
                    135.55, 125, 10.55, 0, 3.76, 0, 0, 131.79, "—", "—", 375, 0, "—"
            };
            var data = sheet.createRow(24);
            for (int i = 0; i < values.length; i++) {
                if (values[i] instanceof Number number) data.createCell(i).setCellValue(number.doubleValue());
                else data.createCell(i).setCellValue(values[i].toString());
            }
            workbook.write(output);
            return output.toByteArray();
        }
    }

    private byte[] reportBytes() throws Exception {
        return reportBytes("ACTIVE", 500, 4);
    }

    private byte[] reportBytes(String status, double disbursedAmount, double tenure) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("Sheet");
            sheet.createRow(0).createCell(0).setCellValue("Innofin Solutions Private Limited");
            sheet.createRow(7).createCell(0).setCellValue("Manual Lending Summary");
            String[] headers = {"Order ID", "Loan ID", "Disbursement Date", "Disbursed Amount (₹)",
                    "Repayment Type", "Repayment Start Date (expected)",
                    "Total Repayment Amount (illustrative) (₹)", "Total Amount Received (₹)",
                    "Principal Received (₹)", "Interest Received (₹)", "Platform Fee (₹)",
                    "Profit & Loss (₹)", "NPA", "Loan Status", "Loan Closure/NPA Date",
                    "DPD (days past due)", "Interest Rate (%)", "Tenure (months)", "LenDenClub Score"};
            var header = sheet.createRow(19);
            for (int i = 0; i < headers.length; i++) header.createCell(i).setCellValue(headers[i]);
            Object[] values = {"50397065657571", "LOA-KLBUNNZP", "10/08/2026", disbursedAmount, "Monthly",
                    "01/09/2026", 557.25, 135.55, 125, 10.55, 3.76, 0, 0, status, "", 0, 36.48, tenure, 800};
            var data = sheet.createRow(20);
            for (int i = 0; i < values.length; i++) {
                if (values[i] instanceof Number number) data.createCell(i).setCellValue(number.doubleValue());
                else data.createCell(i).setCellValue(values[i].toString());
            }
            workbook.write(output);
            return output.toByteArray();
        }
    }
}
