package com.dongsoop.dongsoop.admob.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record AdMobReport(
    LocalDate startDate,
    LocalDate endDate,
    String timeZone,
    String currencyCode,
    Instant lastSyncedAt,
    boolean stale,
    boolean upstreamWarning,
    List<Row> rows) {

  public enum Platform {
    ANDROID,
    IOS
  }

  public record Row(
      LocalDate date,
      Platform platform,
      String impressions,
      String estimatedEarningsMicros,
      String adRequests,
      String matchedRequests,
      String clicks) {}
}
