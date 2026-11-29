package com.vetispilot.channel;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Reads the channel settings (keys, maximum age) from application.yml / .env. */
@Configuration
@EnableConfigurationProperties(ChannelProperties.class)
public class ChannelConfig {
}
