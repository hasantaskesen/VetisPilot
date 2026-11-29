package com.vetispilot.channel;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings under {@code vetispilot.channels} in application.yml.
 *
 * @param secrets       channel code → HMAC key (from .env). An empty key switches the channel off.
 * @param maxAgeSeconds how old a signed request may be (replay protection)
 */
@ConfigurationProperties("vetispilot.channels")
public record ChannelProperties(Map<String, String> secrets, int maxAgeSeconds) {

    public ChannelProperties {
        secrets = secrets == null ? Map.of() : Map.copyOf(secrets);
        if (maxAgeSeconds <= 0) {
            maxAgeSeconds = 300;
        }
    }

    /** The key of a channel, or null if the channel is unknown or switched off. */
    public String secretOf(String channelCode) {
        String s = secrets.get(channelCode);
        return s == null || s.isBlank() ? null : s;
    }
}
