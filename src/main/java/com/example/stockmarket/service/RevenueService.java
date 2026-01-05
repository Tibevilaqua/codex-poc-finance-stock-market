package com.example.stockmarket.service;

import com.example.stockmarket.dto.RevenueItem;
import com.example.stockmarket.dto.RevenueResponse;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.BalanceSheetStatement;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.IncomeStatement;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.YahooDate;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.YahooLiability;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.netty.channel.ChannelOption;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;

@Service
public class RevenueService {
  private static final Logger LOGGER = LoggerFactory.getLogger(RevenueService.class);
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
  private static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(5);
  private static final String QUERY_BASE_URL = "https://query1.finance.yahoo.com";
  private static final String COOKIE_BASE_URL = "https://fc.yahoo.com";
  private static final String USER_AGENT =
      "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36"
          + " (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

  private final WebClient queryClient;
  private final WebClient cookieClient;
  private final ObjectMapper objectMapper = new ObjectMapper();

  public RevenueService() {
    HttpClient httpClient =
        HttpClient.create()
            .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) CONNECT_TIMEOUT.toMillis())
            .responseTimeout(RESPONSE_TIMEOUT)
            .followRedirect(true);
    ReactorClientHttpConnector connector = new ReactorClientHttpConnector(httpClient);
    this.queryClient =
        WebClient.builder()
            .baseUrl(QUERY_BASE_URL)
            .clientConnector(connector)
            .defaultHeader(HttpHeaders.USER_AGENT, USER_AGENT)
            .defaultHeader(HttpHeaders.ACCEPT, "application/json")
            .build();
    this.cookieClient =
        WebClient.builder()
            .baseUrl(COOKIE_BASE_URL)
            .clientConnector(connector)
            .defaultHeader(HttpHeaders.USER_AGENT, USER_AGENT)
            .build();
  }

  public RevenueResponse getRevenue(String inputTicker) {
    String ticker = normalizeTicker(inputTicker);

    // Yahoo Finance endpoints are undocumented and may change without notice.
    YahooPayload yahooPayload = fetchYahooRevenue(ticker);
    YahooQuoteSummaryResponse response = yahooPayload.response();

    YahooQuoteSummaryResponse.QuoteSummary quoteSummary = response.quoteSummary();
    if (quoteSummary == null) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Yahoo Finance schema mismatch");
    }
    if (quoteSummary.error() != null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticker not found");
    }
    List<YahooQuoteSummaryResponse.Result> results = quoteSummary.result();
    if (results == null || results.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticker not found");
    }
    YahooQuoteSummaryResponse.Result result = results.get(0);
    YahooQuoteSummaryResponse.IncomeStatementHistory history = result.incomeStatementHistory();
    if (history == null || history.incomeStatementHistory() == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Revenue data not found");
    }
    YahooQuoteSummaryResponse.BalanceSheetHistory balanceSheetHistory = result.balanceSheetHistory();
    List<BalanceSheetStatement> balanceSheetStatements =
        extractBalanceSheetStatements(balanceSheetHistory, yahooPayload.payload());
    if (balanceSheetStatements == null) {
      if (yahooPayload.payload() != null
          && yahooPayload.payload().contains("\"balanceSheetHistory\"")) {
        balanceSheetStatements = List.of();
      } else {
        throw new ResponseStatusException(
            HttpStatus.BAD_GATEWAY, "Yahoo Finance balance sheet data missing");
      }
    }

    Map<String, Long> liabilitiesByYear =
        balanceSheetStatements.stream()
            .map(this::toLiabilitiesByYear)
            .filter(Objects::nonNull)
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (left, right) -> left));

    List<RevenueItem> items =
        history.incomeStatementHistory().stream()
            .map(statement -> toRevenueItem(statement, liabilitiesByYear))
            .filter(Objects::nonNull)
            .sorted(
                Comparator.comparingInt(
                        (RevenueItem item) -> Integer.parseInt(item.fiscalYear()))
                    .reversed())
            .limit(3)
            .toList();

    if (items.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Revenue data not found");
    }

    return new RevenueResponse(ticker, items);
  }

  private YahooPayload fetchYahooRevenue(String ticker) {
    try {
      String cookie = fetchYahooCookie();
      String crumb = fetchYahooCrumb(cookie);
      String payload =
          queryClient
              .get()
              .uri(
                  uriBuilder ->
                      uriBuilder
                          .path("/v10/finance/quoteSummary/{ticker}")
                          .queryParam("modules", "incomeStatementHistory,balanceSheetHistory")
                          .queryParam("crumb", crumb)
                          .build(ticker))
              .header(HttpHeaders.COOKIE, cookie)
              .retrieve()
              .onStatus(
                  status -> status.value() == 404,
                  clientResponse ->
                      Mono.error(
                          new ResponseStatusException(HttpStatus.NOT_FOUND, "Ticker not found")))
              .onStatus(
                  HttpStatusCode::isError,
                  clientResponse ->
                      Mono.error(
                          new ResponseStatusException(
                              HttpStatus.BAD_GATEWAY, "Yahoo Finance upstream error")))
              .bodyToMono(String.class)
              .block(RESPONSE_TIMEOUT.plusSeconds(1));
      if (payload == null || payload.isBlank()) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Yahoo Finance empty response");
      }
      LOGGER.info("Yahoo Finance raw payload: {}", payload);
      try {
        YahooQuoteSummaryResponse response =
            objectMapper.readValue(payload, YahooQuoteSummaryResponse.class);
        return new YahooPayload(response, payload);
      } catch (Exception ex) {
        throw new ResponseStatusException(
            HttpStatus.BAD_GATEWAY, "Yahoo Finance schema mismatch", ex);
      }
    } catch (ResponseStatusException ex) {
      throw ex;
    } catch (WebClientResponseException ex) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Yahoo Finance upstream error", ex);
    } catch (Exception ex) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Yahoo Finance upstream failure", ex);
    }
  }

  private String fetchYahooCookie() {
    try {
      HttpHeaders headers =
          cookieClient
              .get()
              .uri("/")
              .exchangeToMono(
                  response ->
                      response
                          .toBodilessEntity()
                          .map(entity -> entity.getHeaders()))
              .block(RESPONSE_TIMEOUT.plusSeconds(1));

      if (headers == null) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Yahoo Finance cookie missing");
      }

      Optional<String> cookieValue = extractCookie(headers, "A3");
      if (cookieValue.isEmpty()) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Yahoo Finance cookie missing");
      }
      return "A3=" + cookieValue.get();
    } catch (ResponseStatusException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Yahoo Finance cookie failure", ex);
    }
  }

  private String fetchYahooCrumb(String cookie) {
    try {
      String crumb =
          queryClient
              .get()
              .uri("/v1/test/getcrumb")
              .header(HttpHeaders.ACCEPT, "text/plain")
              .header(HttpHeaders.COOKIE, cookie)
              .retrieve()
              .onStatus(
                  HttpStatusCode::isError,
                  clientResponse ->
                      Mono.error(
                          new ResponseStatusException(
                              HttpStatus.BAD_GATEWAY, "Yahoo Finance crumb error")))
              .bodyToMono(String.class)
              .block(RESPONSE_TIMEOUT.plusSeconds(1));

      if (crumb == null || crumb.isBlank()) {
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Yahoo Finance crumb missing");
      }
      return crumb.trim();
    } catch (ResponseStatusException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Yahoo Finance crumb failure", ex);
    }
  }

  private Optional<String> extractCookie(HttpHeaders headers, String name) {
    List<String> setCookies = headers.get(HttpHeaders.SET_COOKIE);
    if (setCookies == null) {
      return Optional.empty();
    }
    for (String cookie : setCookies) {
      String[] parts = cookie.split(";", 2);
      if (parts.length > 0) {
        String[] keyValue = parts[0].split("=", 2);
        if (keyValue.length == 2 && name.equals(keyValue[0])) {
          return Optional.of(keyValue[1]);
        }
      }
    }
    return Optional.empty();
  }

  private RevenueItem toRevenueItem(IncomeStatement statement, Map<String, Long> liabilitiesByYear) {
    if (statement == null) {
      return null;
    }
    String fiscalYear = extractFiscalYear(statement.endDate());
    Long revenue = statement.totalRevenue() == null ? null : statement.totalRevenue().raw();
    if (fiscalYear == null || revenue == null) {
      return null;
    }
    Long totalLiabilities = liabilitiesByYear.get(fiscalYear);
    return new RevenueItem(fiscalYear, revenue, totalLiabilities);
  }

  private Map.Entry<String, Long> toLiabilitiesByYear(BalanceSheetStatement statement) {
    if (statement == null) {
      return null;
    }
    // Yahoo's balanceSheetHistory endDate drives the fiscal year mapping to incomeStatementHistory.
    String fiscalYear = extractFiscalYear(statement.endDate());
    Long liabilities = statement.totalLiab() == null ? null : statement.totalLiab().raw();
    if (fiscalYear == null) {
      return null;
    }
    return Map.entry(fiscalYear, liabilities);
  }

  private List<BalanceSheetStatement> extractBalanceSheetStatements(
      YahooQuoteSummaryResponse.BalanceSheetHistory history, String payload) {
    if (history == null) {
      return extractBalanceSheetStatements(payload);
    }
    // Yahoo sometimes nests statements under balanceSheetHistory or balanceSheetStatements.
    if (history.balanceSheetHistory() != null) {
      return history.balanceSheetHistory();
    }
    return history.balanceSheetStatements() == null ? List.of() : history.balanceSheetStatements();
  }

  private List<BalanceSheetStatement> extractBalanceSheetStatements(String payload) {
    if (payload == null || payload.isBlank()) {
      return null;
    }
    try {
      JsonNode root = objectMapper.readTree(payload);
      JsonNode resultNode = root.path("quoteSummary").path("result");
      if (!resultNode.isArray() || resultNode.isEmpty()) {
        return null;
      }
      JsonNode historyNode = resultNode.get(0).path("balanceSheetHistory");
      if (historyNode.isMissingNode() || historyNode.isNull()) {
        return null;
      }
      JsonNode statementsNode = historyNode.path("balanceSheetHistory");
      if (!statementsNode.isArray()) {
        statementsNode = historyNode.path("balanceSheetStatements");
      }
      if (!statementsNode.isArray()) {
        return List.of();
      }
      List<BalanceSheetStatement> statements = new ArrayList<>();
      for (JsonNode node : statementsNode) {
        YahooDate endDate = null;
        YahooLiability totalLiab = null;
        JsonNode endDateNode = node.get("endDate");
        if (endDateNode != null && !endDateNode.isNull()) {
          endDate = objectMapper.treeToValue(endDateNode, YahooDate.class);
        }
        JsonNode totalLiabNode = node.get("totalLiab");
        if (totalLiabNode != null && !totalLiabNode.isNull()) {
          totalLiab = objectMapper.treeToValue(totalLiabNode, YahooLiability.class);
        }
        statements.add(new BalanceSheetStatement(endDate, totalLiab));
      }
      return statements;
    } catch (Exception ex) {
      return null;
    }
  }

  private record YahooPayload(YahooQuoteSummaryResponse response, String payload) {}

  private String extractFiscalYear(YahooDate endDate) {
    if (endDate == null) {
      return null;
    }
    if (endDate.fmt() != null && endDate.fmt().length() >= 4) {
      return endDate.fmt().substring(0, 4);
    }
    if (endDate.raw() != null) {
      int year = Instant.ofEpochSecond(endDate.raw()).atZone(ZoneOffset.UTC).getYear();
      return String.valueOf(year);
    }
    return null;
  }

  private String normalizeTicker(String input) {
    if (input == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ticker is required");
    }
    String trimmed = input.trim().toUpperCase(Locale.ROOT);
    if (trimmed.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ticker is required");
    }
    if (trimmed.indexOf('.') != trimmed.lastIndexOf('.')) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid ticker format");
    }

    int dotIndex = trimmed.indexOf('.');
    if (dotIndex == -1) {
      if (!trimmed.matches("[A-Z0-9]+")) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid ticker format");
      }
      return trimmed + ".AX";
    }

    String prefix = trimmed.substring(0, dotIndex);
    String suffix = trimmed.substring(dotIndex + 1);
    if (prefix.isEmpty() || suffix.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid ticker format");
    }
    if (!prefix.matches("[A-Z0-9]+") || !suffix.matches("[A-Z0-9]+")) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid ticker format");
    }
    if (!"AX".equals(suffix)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only ASX tickers are supported");
    }
    return prefix + ".AX";
  }

}
