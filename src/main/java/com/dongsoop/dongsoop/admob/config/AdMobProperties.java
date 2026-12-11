package com.dongsoop.dongsoop.admob.config;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties("admob")
public class AdMobProperties {

    private static final Pattern PUBLISHER_ID = Pattern.compile("pub-[0-9]+");

    private boolean enabled;
    private String publisherId = "";
    private String androidAppId = "";
    private String iosAppId = "";
    private String clientId = "";
    private String clientSecret = "";
    private String refreshToken = "";
    private String webAccessKey = "";

    public boolean isReady() {
        if (!enabled || !PUBLISHER_ID.matcher(publisherId).matches()) {
            return false;
        }
        Pattern appId = Pattern.compile("ca-app-" + publisherId + "~[0-9]+");
        return appId.matcher(androidAppId).matches()
                && appId.matcher(iosAppId).matches()
                && !androidAppId.equals(iosAppId)
                && webAccessKey.length() >= 32
                && List.of(clientId, clientSecret, refreshToken).stream().noneMatch(String::isBlank);
    }

    public String getPublisherId() { return publisherId; }
    public String getAndroidAppId() { return androidAppId; }
    public String getIosAppId() { return iosAppId; }
    public String getClientId() { return clientId; }
    public String getClientSecret() { return clientSecret; }
    public String getRefreshToken() { return refreshToken; }
    public String getWebAccessKey() { return webAccessKey; }

    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public void setPublisherId(String publisherId) { this.publisherId = publisherId; }
    public void setAndroidAppId(String androidAppId) { this.androidAppId = androidAppId; }
    public void setIosAppId(String iosAppId) { this.iosAppId = iosAppId; }
    public void setClientId(String clientId) { this.clientId = clientId; }
    public void setClientSecret(String clientSecret) { this.clientSecret = clientSecret; }
    public void setRefreshToken(String refreshToken) { this.refreshToken = refreshToken; }
    public void setWebAccessKey(String webAccessKey) { this.webAccessKey = webAccessKey; }
}
