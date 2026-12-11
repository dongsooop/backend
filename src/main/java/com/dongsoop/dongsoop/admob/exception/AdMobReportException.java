package com.dongsoop.dongsoop.admob.exception;

import com.dongsoop.dongsoop.common.exception.CustomException;
import org.springframework.http.HttpStatus;

public final class AdMobReportException extends CustomException {

    private AdMobReportException(String message, HttpStatus status) {
        super(message, status);
    }

    public static AdMobReportException unavailable() {
        return new AdMobReportException("광고 실적을 일시적으로 조회할 수 없습니다.", HttpStatus.SERVICE_UNAVAILABLE);
    }

    public static AdMobReportException forbidden() {
        return new AdMobReportException("광고 실적을 조회할 권한이 없습니다.", HttpStatus.FORBIDDEN);
    }

    public static AdMobReportException invalidPeriod() {
        return new AdMobReportException("조회 기간은 7일 또는 30일이어야 합니다.", HttpStatus.BAD_REQUEST);
    }
}
