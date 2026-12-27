package com.example.bitly;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class UrlService {
    private static final Pattern CODE = Pattern.compile("[A-Za-z0-9_-]{3,32}");
    private static final Set<String> RESERVED = Set.of("urls", "error", "health");
    private static final int MAX_GENERATION_ATTEMPTS = 10;
    private final UrlRepository repository;
    private final UrlCache cache;
    private final ShortCodeGenerator generator;
    private final Clock clock;

    public UrlService(UrlRepository repository, UrlCache cache, ShortCodeGenerator generator, Clock clock) {
        this.repository = repository;
        this.cache = cache;
        this.generator = generator;
        this.clock = clock;
    }

    public UrlMapping create(CreateUrlRequest request) {
        if (request == null) {
            throw error(HttpStatus.BAD_REQUEST, "Provide a URL.");
        }
        String longUrl = validateUrl(request.longUrl());
        // Persist at microsecond precision so an H2 reload and the cache agree.
        Instant now = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        Instant expiresAt = request.expiresAt() == null ? null
                : request.expiresAt().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (expiresAt != null && (!expiresAt.isAfter(now) || expiresAt.isAfter(now.plus(Duration.ofDays(3650))))) {
            throw error(HttpStatus.BAD_REQUEST, "Expiration must be in the future and within ten years.");
        }
        String alias = request.customAlias();
        if (alias != null && !alias.isBlank()) {
            if (!validCode(alias)) {
                throw error(HttpStatus.BAD_REQUEST, "Alias must be 3–32 URL-safe characters and not reserved.");
            }
            UrlMapping mapping = new UrlMapping(alias, longUrl, now, expiresAt);
            if (!repository.insert(mapping)) {
                throw error(HttpStatus.CONFLICT, "Alias already exists.");
            }
            return mapping;
        }

        for (int i = 0; i < MAX_GENERATION_ATTEMPTS; i++) {
            String code = generator.generate();
            UrlMapping mapping = new UrlMapping(code, longUrl, now, expiresAt);
            // A collision can happen even with random codes. Retry safely.
            if (repository.insert(mapping)) {
                return mapping;
            }
        }
        throw error(HttpStatus.SERVICE_UNAVAILABLE, "Could not allocate a short code. Try again.");
    }

    public URI resolve(String code) {
        if (!validCode(code)) {
            throw error(HttpStatus.NOT_FOUND, "Short link not found.");
        }
        Instant now = clock.instant();
        UrlMapping mapping = cache.get(code, now).orElseGet(() -> {
            UrlMapping found = repository.find(code)
                    .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Short link not found."));
            cache.put(found, now);
            return found;
        });
        // Recheck even on cache hits, including a request near the expiry boundary.
        if (mapping.isExpired(clock.instant())) {
            throw error(HttpStatus.GONE, "Short link expired.");
        }
        return URI.create(mapping.longUrl());
    }

    private static boolean validCode(String code) {
        return code != null && CODE.matcher(code).matches() && !RESERVED.contains(code);
    }

    private static String validateUrl(String value) {
        if (value == null || value.isBlank() || value.length() > 2048) {
            throw error(HttpStatus.BAD_REQUEST, "Provide an HTTP or HTTPS URL of at most 2048 characters.");
        }
        URI url;
        try {
            url = URI.create(value);
        } catch (IllegalArgumentException invalid) {
            throw error(HttpStatus.BAD_REQUEST, "Invalid URL.");
        }
        if (url.getHost() == null || url.getUserInfo() != null
                || !("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()))
                || url.toASCIIString().length() > 2048) {
            throw error(HttpStatus.BAD_REQUEST, "Use an absolute HTTP or HTTPS URL without embedded credentials.");
        }
        return url.toASCIIString();
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
