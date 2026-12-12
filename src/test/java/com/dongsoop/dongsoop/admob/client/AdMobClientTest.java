package com.dongsoop.dongsoop.admob.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.dongsoop.dongsoop.admob.config.AdMobProperties;
import com.dongsoop.dongsoop.admob.dto.AdMobReport.Platform;
import com.dongsoop.dongsoop.admob.dto.AdMobReport.Row;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AdMobClientTest {

  private static final LocalDate START = LocalDate.of(2026, 11, 11);
  private static final LocalDate END = LocalDate.of(2026, 12, 10);
  private static final String ANDROID = "ca-app-pub-123~456";
  private static final String IOS = "ca-app-pub-123~789";

  private MockRestServiceServer server;
  private AdMobClient client;

  @BeforeEach
  void setUp() {
    AdMobProperties properties = new AdMobProperties();
    properties.setPublisherId("pub-123");
    properties.setAndroidAppId(ANDROID);
    properties.setIosAppId(IOS);
    properties.setClientId("fake-client");
    properties.setClientSecret("fake-client-secret");
    properties.setRefreshToken("fake-refresh-token");

    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    client = new AdMobClient(properties, builder.build());
  }

  @Test
  void filtersBothAppsAndPreservesMicrosWithWarning() {
    expectReport(response(ANDROID, true, true));

    AdMobClient.Result result = client.fetch(START, END);

    assertThat(result.currencyCode()).isEqualTo("KRW");
    assertThat(result.rows())
        .containsExactly(
            new Row(
                END, Platform.ANDROID, "32", "9007199254740993", "9223372036854775807", "45", "0"));
    assertThat(result.upstreamWarning()).isTrue();
    server.verify();
  }

  @Test
  void allowsSuccessfulEmptyReport() {
    expectReport(
        """
                [{"header":{"localizationSettings":{"currencyCode":"USD"}}},{"footer":{}}]
                """);

    AdMobClient.Result result = client.fetch(START, END);

    assertThat(result.rows()).isEmpty();
    assertThat(result.upstreamWarning()).isFalse();
    server.verify();
  }

  @Test
  void rejectsUnexpectedAppEvenIfGoogleReturnsIt() {
    expectReport(response("ca-app-pub-123~999", false, true));
    assertThatThrownBy(() -> client.fetch(START, END)).isInstanceOf(IllegalArgumentException.class);
    server.verify();
  }

  @Test
  void rejectsTruncatedReport() {
    expectReport(response(IOS, false, false));
    assertThatThrownBy(() -> client.fetch(START, END)).isInstanceOf(IllegalArgumentException.class);
    server.verify();
  }

  @Test
  void preservesBasicFieldsAndSiblingCountsIfOptionalCountIsMissing() {
    expectReport(response(IOS, false, true).replace("\"CLICKS\":{\"integerValue\":0},", ""));

    AdMobClient.Result result = client.fetch(START, END);

    assertThat(result.rows())
        .containsExactly(
            new Row(
                END, Platform.IOS, "32", "9007199254740993", "9223372036854775807", "45", null));
    assertThat(result.upstreamWarning()).isTrue();
    server.verify();
  }

  @Test
  void preservesBasicFieldsAndSiblingCountsIfOptionalCountIsInvalid() {
    expectReport(response(IOS, false, true).replace("\"integerValue\":0", "\"integerValue\":-1"));

    AdMobClient.Result result = client.fetch(START, END);

    assertThat(result.rows())
        .singleElement()
        .satisfies(
            row -> {
              assertThat(row.impressions()).isEqualTo("32");
              assertThat(row.adRequests()).isEqualTo("9223372036854775807");
              assertThat(row.clicks()).isNull();
            });
    assertThat(result.upstreamWarning()).isTrue();
    server.verify();
  }

  @Test
  void rejectsMalformedBasicMetrics() {
    expectReport(
        response(IOS, false, true).replace("\"integerValue\":\"32\"", "\"integerValue\":\"-32\""));
    assertThatThrownBy(() -> client.fetch(START, END)).isInstanceOf(IllegalArgumentException.class);
    server.verify();
  }

  private void expectReport(String body) {
    server
        .expect(requestTo("https://oauth2.googleapis.com/token"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(
            content()
                .string(
                    "grant_type=refresh_token&client_id=fake-client&client_secret=fake-client-secret&refresh_token=fake-refresh-token"))
        .andRespond(withSuccess("{\"access_token\":\"fake-access\"}", MediaType.APPLICATION_JSON));
    server
        .expect(
            requestTo("https://admob.googleapis.com/v1/accounts/pub-123/networkReport:generate"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer fake-access"))
        .andExpect(jsonPath("$.reportSpec.dimensionFilters[0].dimension").value("APP"))
        .andExpect(jsonPath("$.reportSpec.dimensionFilters[0].matchesAny.values[0]").value(ANDROID))
        .andExpect(jsonPath("$.reportSpec.dimensionFilters[0].matchesAny.values[1]").value(IOS))
        .andExpect(
            jsonPath("$.reportSpec.metrics")
                .value(
                    contains(
                        "IMPRESSIONS",
                        "ESTIMATED_EARNINGS",
                        "AD_REQUESTS",
                        "MATCHED_REQUESTS",
                        "CLICKS")))
        .andExpect(jsonPath("$.reportSpec.dimensions").value(contains("DATE", "APP")))
        .andExpect(jsonPath("$.reportSpec.dateRange.endDate.day").value(10))
        .andExpect(jsonPath("$.reportSpec.timeZone").value("America/Los_Angeles"))
        .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
  }

  private static String response(String app, boolean delayed, boolean complete) {
    return """
                [{"header":{"localizationSettings":{"currencyCode":"KRW"}}},
                {"row":{"dimensionValues":{"DATE":{"value":"20261210"},"APP":{"value":"%s"}},
                "metricValues":{"IMPRESSIONS":{"integerValue":"32"},"CLICKS":{"integerValue":0},
                  "AD_REQUESTS":{"integerValue":"9223372036854775807"},"MATCHED_REQUESTS":{"integerValue":"00045"},
                  "ESTIMATED_EARNINGS":{"microsValue":"9007199254740993"}}}}
                %s]
                """
        .formatted(
            app,
            complete
                ? delayed
                    ? ",{\"footer\":{\"warnings\":[{\"type\":\"DATA_DELAYED\"}]}}"
                    : ",{\"footer\":{}}"
                : "");
  }
}
