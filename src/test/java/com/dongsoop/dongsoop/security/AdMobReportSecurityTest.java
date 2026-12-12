package com.dongsoop.dongsoop.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.dongsoop.dongsoop.admob.client.AdMobClient;
import com.dongsoop.dongsoop.admob.dto.AdMobReport.Platform;
import com.dongsoop.dongsoop.admob.dto.AdMobReport.Row;
import com.dongsoop.dongsoop.appcheck.FirebaseAppCheck;
import com.dongsoop.dongsoop.jwt.TokenGenerator;
import com.dongsoop.dongsoop.jwt.service.DeviceBlacklistService;
import com.dongsoop.dongsoop.role.entity.RoleType;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(
    properties = {
      "admob.enabled=true",
      "admob.publisher-id=pub-123",
      "admob.android-app-id=ca-app-pub-123~456",
      "admob.ios-app-id=ca-app-pub-123~789",
      "admob.client-id=fake-client",
      "admob.client-secret=fake-secret",
      "admob.refresh-token=fake-refresh-token",
      "admob.web-access-key=" + AdMobReportSecurityTest.WEB_KEY
    })
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdMobReportSecurityTest {

  static final String WEB_KEY = "a-test-key-that-is-at-least-32-characters";
  private static final String PATH = "/admin/admob/report";

  @Autowired private MockMvc mockMvc;

  @Autowired private TokenGenerator tokenGenerator;

  @MockitoBean private AdMobClient client;

  @MockitoBean private DeviceBlacklistService deviceBlacklistService;

  @MockitoBean private FirebaseAppCheck firebaseAppCheck;

  @Test
  void guestAndOrdinaryUserCannotReadReportEvenWithWebKey() throws Exception {
    mockMvc
        .perform(
            get(PATH)
                .header("X-Firebase-AppCheck", "fake-app-check")
                .header("X-AdMob-Web-Key", WEB_KEY))
        .andExpect(status().isUnauthorized());

    mockMvc
        .perform(
            get(PATH)
                .header("X-Firebase-AppCheck", "fake-app-check")
                .header("Authorization", bearer(RoleType.USER))
                .header("X-AdMob-Web-Key", WEB_KEY))
        .andExpect(status().isForbidden());

    verifyNoInteractions(client);
  }

  @Test
  void adminStillNeedsTheServerSideKey() throws Exception {
    mockMvc
        .perform(
            get(PATH)
                .header("X-Firebase-AppCheck", "fake-app-check")
                .header("Authorization", bearer(RoleType.ADMIN)))
        .andExpect(status().isForbidden());
    verifyNoInteractions(client);
  }

  @Test
  void adminWebRequestReturnsUncachedReportAndRejectsBadPeriods() throws Exception {
    when(client.fetch(any(), any()))
        .thenAnswer(
            call ->
                new AdMobClient.Result(
                    "KRW",
                    List.of(
                        new Row(
                            call.getArgument(1),
                            Platform.ANDROID,
                            "32",
                            "6500000",
                            "9007199254740993",
                            "100",
                            "0"),
                        new Row(
                            call.getArgument(1), Platform.IOS, "18", "1400000", "45", null, "2")),
                    true));

    mockMvc
        .perform(
            get(PATH)
                .header("X-Firebase-AppCheck", "fake-app-check")
                .header("Authorization", bearer(RoleType.ADMIN))
                .header("X-AdMob-Web-Key", WEB_KEY)
                .param("days", "90"))
        .andExpect(status().isBadRequest());

    mockMvc
        .perform(
            get(PATH)
                .header("X-Firebase-AppCheck", "fake-app-check")
                .header("Authorization", bearer(RoleType.ADMIN))
                .header("X-AdMob-Web-Key", WEB_KEY)
                .param("days", "30"))
        .andExpect(status().isOk())
        .andExpect(header().string("Cache-Control", Matchers.containsString("no-store")))
        .andExpect(jsonPath("$.currencyCode").value("KRW"))
        .andExpect(jsonPath("$.stale").value(false))
        .andExpect(jsonPath("$.rows[0].impressions").value("32"))
        .andExpect(jsonPath("$.rows[0].estimatedEarningsMicros").value("6500000"))
        .andExpect(jsonPath("$.rows[0].adRequests").value("9007199254740993"))
        .andExpect(jsonPath("$.rows[0].matchedRequests").value("100"))
        .andExpect(jsonPath("$.rows[0].clicks").value("0"))
        .andExpect(jsonPath("$.rows[1].matchedRequests").value(Matchers.nullValue()))
        .andExpect(jsonPath("$.upstreamWarning").value(true));

    mockMvc
        .perform(
            get(PATH)
                .header("X-Firebase-AppCheck", "fake-app-check")
                .header("Authorization", bearer(RoleType.USER))
                .header("X-AdMob-Web-Key", WEB_KEY))
        .andExpect(status().isForbidden());
  }

  private String bearer(RoleType role) {
    var auth = new UsernamePasswordAuthenticationToken(1L, null, List.of(role.getAuthority()));
    return "Bearer " + tokenGenerator.generateAccessToken(auth, 42L);
  }
}
