package com.crewsync.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "crewsync.demo")
public record DemoProperties(
        boolean publicAccessEnabled,
        boolean readOnly
) {}
