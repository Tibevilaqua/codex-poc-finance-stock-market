package com.example.stockmarket.controller;

import com.example.stockmarket.dto.RevenueItem;
import com.example.stockmarket.dto.RevenueResponse;
import com.example.stockmarket.service.RevenueService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RevenueControllerTest {
  @Test
  void revenue_returnsServiceResponse() {
    RevenueService service = Mockito.mock(RevenueService.class);
    RevenueController controller = new RevenueController(service);
    RevenueResponse expected =
        new RevenueResponse("BHP.AX", List.of(new RevenueItem("2023", 1_000L, 500L)));

    Mockito.when(service.getRevenue("BHP.AX")).thenReturn(expected);

    RevenueResponse actual = controller.revenue("BHP.AX");

    assertEquals(expected, actual);
    Mockito.verify(service).getRevenue("BHP.AX");
  }

  @Test
  void revenue_propagatesInvalidTicker() {
    RevenueService service = Mockito.mock(RevenueService.class);
    RevenueController controller = new RevenueController(service);
    ResponseStatusException expected =
        new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ticker is required");

    Mockito.when(service.getRevenue("")).thenThrow(expected);

    ResponseStatusException actual =
        assertThrows(ResponseStatusException.class, () -> controller.revenue(""));

    assertEquals(HttpStatus.BAD_REQUEST, actual.getStatusCode());
  }

  @Test
  void revenue_propagatesUpstreamFailure() {
    RevenueService service = Mockito.mock(RevenueService.class);
    RevenueController controller = new RevenueController(service);
    ResponseStatusException expected =
        new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Yahoo Finance upstream error");

    Mockito.when(service.getRevenue("BHP.AX")).thenThrow(expected);

    ResponseStatusException actual =
        assertThrows(ResponseStatusException.class, () -> controller.revenue("BHP.AX"));

    assertEquals(HttpStatus.BAD_GATEWAY, actual.getStatusCode());
  }
}
