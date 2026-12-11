package com.dongsoop.dongsoop.admob.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.dongsoop.dongsoop.admob.client.AdMobClient;
import com.dongsoop.dongsoop.admob.config.AdMobProperties;
import com.dongsoop.dongsoop.admob.dto.AdMobReport.Platform;
import com.dongsoop.dongsoop.admob.dto.AdMobReport.Row;
import com.dongsoop.dongsoop.admob.exception.AdMobReportException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClientException;

class AdMobReportServiceTest {

    private static final String WEB_KEY = "a-test-key-that-is-at-least-32-characters";
    private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");
    private final AdMobProperties properties = new AdMobProperties();
    private final AdMobClient client = mock(AdMobClient.class);
    private final Clock clock = mock(Clock.class);
    private final AdMobReportService service = new AdMobReportService(properties, client, clock);

    @BeforeEach
    void setUp() {
        properties.setEnabled(true);
        properties.setPublisherId("pub-123");
        properties.setAndroidAppId("ca-app-pub-123~456");
        properties.setIosAppId("ca-app-pub-123~789");
        properties.setClientId("fake-client");
        properties.setClientSecret("fake-secret");
        properties.setRefreshToken("fake-refresh-token");
        properties.setWebAccessKey(WEB_KEY);
        when(clock.instant()).thenReturn(NOW);
    }

    @Test
    void sevenAndThirtyDaysShareOneSnapshot() {
        Row olderRow = new Row(LocalDate.of(2026, 12, 3), Platform.IOS, "12", "200000");
        Row recentRow = new Row(LocalDate.of(2026, 12, 4), Platform.ANDROID, "6", "100000");
        when(client.fetch(any(), any())).thenReturn(new AdMobClient.Result("KRW", List.of(olderRow, recentRow), false));

        assertThat(service.getReport(7, WEB_KEY).rows()).containsExactly(recentRow);
        assertThat(service.getReport(30, WEB_KEY).rows()).containsExactly(olderRow, recentRow);
        verify(client).fetch(LocalDate.of(2026, 11, 11), LocalDate.of(2026, 12, 10));
    }

    @Test
    void unauthorizedWebAndInvalidPeriodsDoNotFetch() {
        assertThatThrownBy(() -> service.getReport(7, "invalid"))
                .isInstanceOfSatisfying(AdMobReportException.class,
                        error -> assertThat(error.getHttpStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThatThrownBy(() -> service.getReport(31, WEB_KEY))
                .isInstanceOfSatisfying(AdMobReportException.class,
                        error -> assertThat(error.getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        properties.setEnabled(false);
        assertThatThrownBy(() -> service.getReport(7, WEB_KEY))
                .isInstanceOfSatisfying(AdMobReportException.class,
                        error -> assertThat(error.getHttpStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verifyNoInteractions(client);
    }

    @Test
    void incompleteOrMismatchedConfigurationNeverFetchesAnAccountWideReport() {
        properties.setEnabled(true);
        properties.setIosAppId("");
        assertThatThrownBy(() -> service.getReport(7, WEB_KEY))
                .isInstanceOfSatisfying(AdMobReportException.class,
                        error -> assertThat(error.getHttpStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        properties.setIosAppId("ca-app-pub-456~789");
        assertThatThrownBy(() -> service.getReport(7, WEB_KEY))
                .isInstanceOfSatisfying(AdMobReportException.class,
                        error -> assertThat(error.getHttpStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        verifyNoInteractions(client);
    }

    @Test
    void unavailableWithoutSnapshotAndThrottlesRepeatedFailures() {
        when(client.fetch(any(), any())).thenThrow(new RestClientException("untrusted body"));

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> service.getReport(7, WEB_KEY))
                    .isInstanceOfSatisfying(AdMobReportException.class,
                            error -> assertThat(error.getHttpStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE))
                    .hasMessageNotContaining("untrusted body");
        }
        verify(client, times(1)).fetch(any(), any());
    }

    @Test
    void failedRefreshKeepsOldSnapshotAndItsDates() {
        when(client.fetch(any(), any())).thenReturn(new AdMobClient.Result("KRW", List.of(), false))
                .thenThrow(new RestClientException("timeout"));

        assertThat(service.getReport(7, WEB_KEY).stale()).isFalse();
        when(clock.instant()).thenReturn(NOW.plusSeconds(86_400));
        var stale = service.getReport(7, WEB_KEY);
        assertThat(stale.stale()).isTrue();
        assertThat(stale.endDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(stale.lastSyncedAt()).isEqualTo(NOW);
    }
}
