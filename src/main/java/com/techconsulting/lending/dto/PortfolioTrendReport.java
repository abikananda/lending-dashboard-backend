package com.techconsulting.lending.dto;

import java.math.BigDecimal;
import java.util.List;

public record PortfolioTrendReport(String fromMonth, String toMonth, List<Month> months) {
    public record Month(String month, int loanCount, BigDecimal investedAmount,
                       BigDecimal receivedAmount, BigDecimal outstandingPrincipal,
                       BigDecimal npaOutstanding) { }
}
