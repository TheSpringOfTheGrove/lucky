package com.hnz.luck5.module.lottery.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

/** Selects independent public domains for the three player-link formats. */
@Component
public class LotteryPlayerLinkDomainPool {

    private static final String LOCAL_FALLBACK = "http://localhost:8080";

    private final boolean enabled;
    private final List<String> originalBases;
    private final List<String> shortBases;
    private final List<String> link5Bases;

    public LotteryPlayerLinkDomainPool(
            @Value("${lottery.player-links.domain-pool-enabled:false}") boolean enabled,
            @Value("${lottery.player-links.original-domains:82253450.zh-r-iyouxi.com,82253452.zh-r-iyouxi.com}")
            String originalDomains,
            @Value("${lottery.player-links.short-domains:zh-r-iyouxi.com}") String shortDomains,
            @Value("${lottery.player-links.link5-domains:82253451.zh-r-iyouxi.com}") String link5Domains) {
        this.enabled = enabled;
        this.originalBases = parseBases(originalDomains);
        this.shortBases = parseBases(shortDomains);
        this.link5Bases = parseBases(link5Domains);
    }

    public SelectedBases select(String requestOrigin) {
        String fallback = normalizeBase(requestOrigin);
        if (fallback == null) {
            fallback = LOCAL_FALLBACK;
        }
        if (!enabled) {
            return new SelectedBases(fallback, fallback, fallback);
        }
        return new SelectedBases(randomBase(originalBases, fallback), randomBase(shortBases, fallback),
                randomBase(link5Bases, fallback));
    }

    private static List<String> parseBases(String configured) {
        if (configured == null || configured.isBlank()) {
            return List.of();
        }
        return Arrays.stream(configured.split("[,\\r\\n]+"))
                .map(LotteryPlayerLinkDomainPool::normalizeBase)
                .filter(base -> base != null)
                .distinct()
                .toList();
    }

    private static String randomBase(List<String> pool, String fallback) {
        if (pool.isEmpty()) {
            return fallback;
        }
        return pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
    }

    private static String normalizeBase(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String candidate = raw.trim();
        if (candidate.contains("://") && !candidate.matches("(?i)^https?://.*")) {
            return null;
        }
        if (!candidate.matches("(?i)^https?://.*")) {
            candidate = "https://" + candidate;
        }
        try {
            URI uri = URI.create(candidate);
            String scheme = uri.getScheme();
            if (scheme == null || uri.getHost() == null || uri.getUserInfo() != null
                    || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
                return null;
            }
            return scheme.toLowerCase(Locale.ROOT) + "://" + uri.getRawAuthority();
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public record SelectedBases(String originalBase, String shortBase, String link5Base) {
    }
}
