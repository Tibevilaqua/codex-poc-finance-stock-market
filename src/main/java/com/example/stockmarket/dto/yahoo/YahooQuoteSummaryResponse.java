package com.example.stockmarket.dto.yahoo;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record YahooQuoteSummaryResponse(QuoteSummary quoteSummary) {
  public record QuoteSummary(List<Result> result, QuoteSummaryError error) {}

  public record QuoteSummaryError(String description, String code) {}

  public record Result(
      @JsonProperty("incomeStatementHistory") IncomeStatementHistory incomeStatementHistory,
      @JsonProperty("balanceSheetHistory") BalanceSheetHistory balanceSheetHistory) {}

  public record IncomeStatementHistory(List<IncomeStatement> incomeStatementHistory) {}

  public record IncomeStatement(YahooDate endDate, YahooRevenue totalRevenue) {}

  public record BalanceSheetHistory(
      @JsonProperty("balanceSheetHistory") List<BalanceSheetStatement> balanceSheetHistory,
      @JsonProperty("balanceSheetStatements") List<BalanceSheetStatement> balanceSheetStatements) {}

  public record BalanceSheetStatement(YahooDate endDate, YahooLiability totalLiab) {}

  public record YahooDate(String fmt, Long raw) {}

  public record YahooRevenue(Long raw) {}

  public record YahooLiability(Long raw) {}
}
