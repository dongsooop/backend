package com.dongsoop.dongsoop.admob.service;

import com.dongsoop.dongsoop.admob.client.AdMobClient;
import com.dongsoop.dongsoop.admob.config.AdMobProperties;
import com.dongsoop.dongsoop.admob.dto.AdMobReport;
import com.dongsoop.dongsoop.admob.exception.AdMobReportException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;

@Service
@Slf4j
public class AdMobReportService {

    private static final int MAX_DAYS = 30;
    private static final Duration RETRY_DELAY = Duration.ofMinutes(15);
    private static final Duration MAX_STALE_AGE = Duration.ofDays(7);

    private final AdMobProperties properties;
    private final AdMobClient client;
    private final Clock clock;
    private Snapshot snapshot;
    private Instant retryAt = Instant.MIN;

    @Autowired
    public AdMobReportService(AdMobProperties properties, AdMobClient client) {
        this(properties, client, Clock.systemUTC());
    }

    AdMobReportService(AdMobProperties properties, AdMobClient client, Clock clock) {
        this.properties = properties;
        this.client = client;
        this.clock = clock;
    }

    public AdMobReport getReport(int days, String webAccessKey) {
        if (days != 7 && days != MAX_DAYS) {
            throw AdMobReportException.invalidPeriod();
        }
        if (!properties.isReady()) {
            throw AdMobReportException.unavailable();
        }
        if (webAccessKey == null || !MessageDigest.isEqual(
                properties.getWebAccessKey().getBytes(StandardCharsets.UTF_8),
                webAccessKey.getBytes(StandardCharsets.UTF_8))) {
            throw AdMobReportException.forbidden();
        }

        Snapshot current = getSnapshot();
        LocalDate startDate = current.endDate().minusDays(days - 1L);
        return new AdMobReport(startDate, current.endDate(), AdMobClient.REPORT_ZONE.getId(),
                current.result().currencyCode(), current.fetchedAt(), current.stale(),
                current.result().upstreamWarning(),
                current.result().rows().stream().filter(row -> !row.date().isBefore(startDate)).toList());
    }

    private synchronized Snapshot getSnapshot() {
        Instant now = clock.instant();
        LocalDate endDate = now.atZone(AdMobClient.REPORT_ZONE).toLocalDate().minusDays(1);
        if (snapshot != null && snapshot.endDate().equals(endDate)) {
            return snapshot;
        }
        if (!now.isBefore(retryAt)) {
            try {
                AdMobClient.Result result = client.fetch(endDate.minusDays(MAX_DAYS - 1L), endDate);
                snapshot = new Snapshot(endDate, clock.instant(), result, false);
                retryAt = Instant.MIN;
                return snapshot;
            } catch (RestClientException | IllegalArgumentException | DateTimeException failure) {
                // No upstream body, volumes, account identifiers or credential values in logs.
                log.warn("AdMob report refresh failed ({})", failure.getClass().getSimpleName());
                retryAt = clock.instant().plus(RETRY_DELAY);
            }
        }
        if (snapshot != null && Duration.between(snapshot.fetchedAt(), now).compareTo(MAX_STALE_AGE) <= 0) {
            return new Snapshot(snapshot.endDate(), snapshot.fetchedAt(), snapshot.result(), true);
        }
        throw AdMobReportException.unavailable();
    }

    private record Snapshot(LocalDate endDate, Instant fetchedAt, AdMobClient.Result result, boolean stale) {
    }
}
