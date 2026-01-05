package com.example.stockmarket.controller;

import com.example.stockmarket.dto.RevenueResponse;
import com.example.stockmarket.service.RevenueService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class RevenueController {
  private final RevenueService revenueService;

  public RevenueController(RevenueService revenueService) {
    this.revenueService = revenueService;
  }

  @GetMapping("/revenue/{ticker}")
  public RevenueResponse revenue(@PathVariable String ticker) {
    return revenueService.getRevenue(ticker);
  }
}
