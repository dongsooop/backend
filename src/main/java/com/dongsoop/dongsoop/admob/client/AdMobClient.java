package com.dongsoop.dongsoop.admob.client;

import com.dongsoop.dongsoop.admob.config.AdMobProperties;
import com.dongsoop.dongsoop.admob.dto.AdMobReport.Platform;
import com.dongsoop.dongsoop.admob.dto.AdMobReport.Row;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Currency;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

@Component
public class AdMobClient {

  public static final ZoneId REPORT_ZONE = ZoneId.of("America/Los_Angeles");
  private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
  private static final String REPORT_URL =
      "https://admob.googleapis.com/v1/accounts/{publisherId}/networkReport:generate";
  private static final int MAX_ROWS = 60;

  private final RestClient client;
  private final AdMobProperties properties;

  @Autowired
  public AdMobClient(AdMobProperties properties, RestClient.Builder builder) {
    this(properties, createClient(builder));
  }

  AdMobClient(AdMobProperties properties, RestClient client) {
    this.properties = properties;
    this.client = client;
  }

  private static RestClient createClient(RestClient.Builder builder) {
    HttpClient httpClient =
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
    factory.setReadTimeout(Duration.ofSeconds(5));
    return builder.requestFactory(factory).build();
  }

  public Result fetch(LocalDate startDate, LocalDate endDate) {
    JsonNode response =
        client
            .post()
            .uri(REPORT_URL, properties.getPublisherId())
            .headers(headers -> headers.setBearerAuth(accessToken()))
            .contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("reportSpec", reportSpec(startDate, endDate)))
            .retrieve()
            .body(JsonNode.class);
    return parseReport(response, startDate, endDate);
  }

  private String accessToken() {
    LinkedMultiValueMap<String, String> form = new LinkedMultiValueMap<>();
    form.add("grant_type", "refresh_token");
    form.add("client_id", properties.getClientId());
    form.add("client_secret", properties.getClientSecret());
    form.add("refresh_token", properties.getRefreshToken());

    JsonNode response =
        client
            .post()
            .uri(TOKEN_URL)
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .body(form)
            .retrieve()
            .body(JsonNode.class);
    return text(response, "access_token");
  }

  private Map<String, Object> reportSpec(LocalDate startDate, LocalDate endDate) {
    return Map.of(
        "dateRange", Map.of("startDate", googleDate(startDate), "endDate", googleDate(endDate)),
        "dimensions", List.of("DATE", "APP"),
        "metrics",
            List.of(
                "IMPRESSIONS", "ESTIMATED_EARNINGS", "AD_REQUESTS", "MATCHED_REQUESTS", "CLICKS"),
        "dimensionFilters",
            List.of(
                Map.of(
                    "dimension",
                    "APP",
                    "matchesAny",
                    Map.of(
                        "values",
                        List.of(properties.getAndroidAppId(), properties.getIosAppId())))),
        "maxReportRows", MAX_ROWS,
        "timeZone", REPORT_ZONE.getId());
  }

  private static Map<String, Integer> googleDate(LocalDate date) {
    return Map.of(
        "year", date.getYear(), "month", date.getMonthValue(), "day", date.getDayOfMonth());
  }

  private Result parseReport(JsonNode response, LocalDate startDate, LocalDate endDate) {
    if (response == null
        || !response.isArray()
        || response.size() < 2
        || response.size() > MAX_ROWS + 2) {
      throw malformed();
    }
    JsonNode header = response.get(0).path("header");
    JsonNode footer = response.get(response.size() - 1).path("footer");
    if (!header.isObject() || !footer.isObject()) {
      throw malformed();
    }

    String currencyCode = text(header.path("localizationSettings"), "currencyCode");
    Currency.getInstance(currencyCode);
    List<Row> rows = new ArrayList<>();
    Set<RowKey> seen = new HashSet<>();
    boolean incompleteMetrics = false;
    for (int i = 1; i < response.size() - 1; i++) {
      JsonNode row = response.get(i).path("row");
      LocalDate date =
          LocalDate.parse(
              text(row.path("dimensionValues").path("DATE"), "value"),
              DateTimeFormatter.BASIC_ISO_DATE);
      Platform platform = platform(text(row.path("dimensionValues").path("APP"), "value"));
      if (date.isBefore(startDate)
          || date.isAfter(endDate)
          || !seen.add(new RowKey(date, platform))) {
        throw malformed();
      }

      JsonNode metrics = row.path("metricValues");
      String adRequests = optionalCount(metrics, "AD_REQUESTS");
      String matchedRequests = optionalCount(metrics, "MATCHED_REQUESTS");
      String clicks = optionalCount(metrics, "CLICKS");
      incompleteMetrics |= adRequests == null || matchedRequests == null || clicks == null;
      rows.add(
          new Row(
              date,
              platform,
              count(metrics, "IMPRESSIONS"),
              int64(metrics.path("ESTIMATED_EARNINGS"), "microsValue"),
              adRequests,
              matchedRequests,
              clicks));
    }
    rows.sort(Comparator.comparing(Row::date).thenComparing(Row::platform));
    return new Result(
        currencyCode, List.copyOf(rows), incompleteMetrics || !footer.path("warnings").isEmpty());
  }

  private Platform platform(String appId) {
    if (properties.getAndroidAppId().equals(appId)) {
      return Platform.ANDROID;
    }
    if (properties.getIosAppId().equals(appId)) {
      return Platform.IOS;
    }
    throw malformed();
  }

  private static String count(JsonNode metrics, String name) {
    String count = int64(metrics.path(name), "integerValue");
    if (count.startsWith("-")) {
      throw malformed();
    }
    return count;
  }

  private static String optionalCount(JsonNode metrics, String name) {
    try {
      return count(metrics, name);
    } catch (IllegalArgumentException invalidMetric) {
      // An unavailable addition does not invalidate the pre-existing report fields.
      return null;
    }
  }

  private static String int64(JsonNode node, String field) {
    JsonNode value = node.path(field);
    if ((!value.isTextual() && !value.isIntegralNumber()) || !value.asText().matches("-?[0-9]+")) {
      throw malformed();
    }
    return Long.toString(Long.parseLong(value.asText()));
  }

  private static String text(JsonNode node, String field) {
    if (node == null || !node.path(field).isTextual() || node.path(field).textValue().isBlank()) {
      throw malformed();
    }
    return node.path(field).textValue();
  }

  private static IllegalArgumentException malformed() {
    return new IllegalArgumentException("Invalid AdMob response");
  }

  private record RowKey(LocalDate date, Platform platform) {}

  public record Result(String currencyCode, List<Row> rows, boolean upstreamWarning) {}
}
