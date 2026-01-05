package com.example.stockmarket.service;

import com.example.stockmarket.dto.RevenueItem;
import com.example.stockmarket.dto.RevenueResponse;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.BalanceSheetHistory;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.BalanceSheetStatement;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.IncomeStatement;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.IncomeStatementHistory;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.QuoteSummary;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.Result;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.YahooDate;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.YahooLiability;
import com.example.stockmarket.dto.yahoo.YahooQuoteSummaryResponse.YahooRevenue;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RevenueServiceTest {
  private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

  @Test
  void getRevenue_normalizesTickerAndMapsResponse() throws Exception {
    YahooQuoteSummaryResponse response =
        new YahooQuoteSummaryResponse(
            new QuoteSummary(
                List.of(
                    new Result(
                        new IncomeStatementHistory(
                            List.of(
                                new IncomeStatement(
                                    new YahooDate("2023-06-30", null), new YahooRevenue(1_000L)),
                                new IncomeStatement(
                                    new YahooDate(
                                        null,
                                        Instant.parse("2022-06-30T00:00:00Z").getEpochSecond()),
                                    new YahooRevenue(900L)),
                                new IncomeStatement(
                                    new YahooDate("2021-06-30", null), new YahooRevenue(800L)),
                                new IncomeStatement(null, new YahooRevenue(700L)),
                                new IncomeStatement(
                                    new YahooDate("2020-06-30", null), new YahooRevenue(null)))),
                        new BalanceSheetHistory(
                            List.of(
                                new BalanceSheetStatement(
                                    new YahooDate("2023-06-30", null), new YahooLiability(500L)),
                                new BalanceSheetStatement(
                                    new YahooDate(
                                        null,
                                        Instant.parse("2022-06-30T00:00:00Z").getEpochSecond()),
                                    new YahooLiability(450L)),
                                new BalanceSheetStatement(
                                    new YahooDate("2021-06-30", null), new YahooLiability(400L))),
                            null))),
                null));

    RevenueService service =
        serviceWithResponses(
            Map.of(
                "/v1/test/getcrumb", textResponse(HttpStatus.OK, "crumb123"),
                "/v10/finance/quoteSummary/BHP.AX", jsonResponse(HttpStatus.OK, response)),
            Map.of("/", cookieResponse("A3=abc")));

    RevenueResponse result = service.getRevenue("  bhp  ");

    assertEquals("BHP.AX", result.ticker());
    assertEquals(
        List.of(
            new RevenueItem("2023", 1_000L, 500L),
            new RevenueItem("2022", 900L, 450L),
            new RevenueItem("2021", 800L, 400L)),
        result.items());
  }

  @Test
  void getRevenue_rejectsInvalidTicker() {
    RevenueService service = new RevenueService();

    ResponseStatusException actual =
        assertThrows(ResponseStatusException.class, () -> service.getRevenue("BRK.A.B"));

    assertEquals(HttpStatus.BAD_REQUEST, actual.getStatusCode());
  }

  @Test
  void getRevenue_handlesSchemaMismatch() throws Exception {
    YahooQuoteSummaryResponse response = new YahooQuoteSummaryResponse(null);
    RevenueService service =
        serviceWithResponses(
            Map.of(
                "/v1/test/getcrumb", textResponse(HttpStatus.OK, "crumb123"),
                "/v10/finance/quoteSummary/BHP.AX", jsonResponse(HttpStatus.OK, response)),
            Map.of("/", cookieResponse("A3=abc")));

    ResponseStatusException actual =
        assertThrows(ResponseStatusException.class, () -> service.getRevenue("BHP"));

    assertEquals(HttpStatus.BAD_GATEWAY, actual.getStatusCode());
  }

  @Test
  void getRevenue_handlesEmptyResults() throws Exception {
    YahooQuoteSummaryResponse response =
        new YahooQuoteSummaryResponse(new QuoteSummary(List.of(), null));
    RevenueService service =
        serviceWithResponses(
            Map.of(
                "/v1/test/getcrumb", textResponse(HttpStatus.OK, "crumb123"),
                "/v10/finance/quoteSummary/BHP.AX", jsonResponse(HttpStatus.OK, response)),
            Map.of("/", cookieResponse("A3=abc")));

    ResponseStatusException actual =
        assertThrows(ResponseStatusException.class, () -> service.getRevenue("BHP"));

    assertEquals(HttpStatus.NOT_FOUND, actual.getStatusCode());
  }

  @Test
  void getRevenue_handlesMissingIncomeStatementHistory() throws Exception {
    YahooQuoteSummaryResponse response =
        new YahooQuoteSummaryResponse(
            new QuoteSummary(
                List.of(new Result(null, new BalanceSheetHistory(List.of(), null))), null));
    RevenueService service =
        serviceWithResponses(
            Map.of(
                "/v1/test/getcrumb", textResponse(HttpStatus.OK, "crumb123"),
                "/v10/finance/quoteSummary/BHP.AX", jsonResponse(HttpStatus.OK, response)),
            Map.of("/", cookieResponse("A3=abc")));

    ResponseStatusException actual =
        assertThrows(ResponseStatusException.class, () -> service.getRevenue("BHP"));

    assertEquals(HttpStatus.NOT_FOUND, actual.getStatusCode());
  }

  @Test
  void getRevenue_handlesUpstreamFailure() throws Exception {
    RevenueService service =
        serviceWithResponses(
            Map.of(
                "/v1/test/getcrumb", textResponse(HttpStatus.OK, "crumb123"),
                "/v10/finance/quoteSummary/BHP.AX", ClientResponse.create(HttpStatus.BAD_GATEWAY).build()),
            Map.of("/", cookieResponse("A3=abc")));

    ResponseStatusException actual =
        assertThrows(ResponseStatusException.class, () -> service.getRevenue("BHP"));

    assertEquals(HttpStatus.BAD_GATEWAY, actual.getStatusCode());
  }

  private static RevenueService serviceWithResponses(
      Map<String, ClientResponse> queryResponses, Map<String, ClientResponse> cookieResponses)
      throws Exception {
    RevenueService service = new RevenueService();
    WebClient queryClient =
        WebClient.builder()
            .exchangeFunction(new StubExchangeFunction(queryResponses))
            .baseUrl("https://query1.finance.yahoo.com")
            .build();
    WebClient cookieClient =
        WebClient.builder()
            .exchangeFunction(new StubExchangeFunction(cookieResponses))
            .baseUrl("https://fc.yahoo.com")
            .build();
    setField(service, "queryClient", queryClient);
    setField(service, "cookieClient", cookieClient);
    return service;
  }

  private static ClientResponse jsonResponse(HttpStatus status, Object body) throws Exception {
    String json = OBJECT_MAPPER.writeValueAsString(body);
    return ClientResponse.create(status)
        .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
        .body(json)
        .build();
  }

  private static ClientResponse textResponse(HttpStatus status, String body) {
    return ClientResponse.create(status)
        .header(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_PLAIN_VALUE)
        .body(body)
        .build();
  }

  private static ClientResponse cookieResponse(String cookie) {
    return ClientResponse.create(HttpStatus.OK)
        .header(HttpHeaders.SET_COOKIE, cookie)
        .build();
  }

  private static void setField(Object target, String fieldName, Object value) throws Exception {
    Field field = RevenueService.class.getDeclaredField(fieldName);
    field.setAccessible(true);
    field.set(target, value);
  }

  private static final class StubExchangeFunction implements ExchangeFunction {
    private final Map<String, ClientResponse> responses;

    private StubExchangeFunction(Map<String, ClientResponse> responses) {
      this.responses = responses;
    }

    @Override
    public Mono<ClientResponse> exchange(ClientRequest request) {
      String path = request.url().getPath();
      ClientResponse response = responses.get(path);
      if (response == null) {
        return Mono.error(new IllegalStateException("No stub response for " + path));
      }
      return Mono.just(response);
    }
  }
}
