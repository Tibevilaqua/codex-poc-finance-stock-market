package com.example.stockmarket.dto;

import java.util.List;

public record RevenueResponse(String ticker, List<RevenueItem> items) {}
