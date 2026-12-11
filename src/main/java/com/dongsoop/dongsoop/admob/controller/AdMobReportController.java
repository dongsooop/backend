package com.dongsoop.dongsoop.admob.controller;

import com.dongsoop.dongsoop.admob.dto.AdMobReport;
import com.dongsoop.dongsoop.admob.exception.AdMobReportException;
import com.dongsoop.dongsoop.admob.service.AdMobReportService;
import com.dongsoop.dongsoop.role.entity.RoleType;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.annotation.Secured;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/admob")
@RequiredArgsConstructor
public class AdMobReportController {

    private final AdMobReportService service;

    @GetMapping("/report")
    @Secured(RoleType.ADMIN_ROLE)
    public ResponseEntity<AdMobReport> report(
            @RequestParam(name = "days", defaultValue = "7") String days,
            @RequestHeader(name = "X-AdMob-Web-Key", required = false) String webAccessKey) {
        if (!"7".equals(days) && !"30".equals(days)) {
            throw AdMobReportException.invalidPeriod();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore().cachePrivate())
                .body(service.getReport(Integer.parseInt(days), webAccessKey));
    }
}
