package com.example.bitly;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Small local LRU cache. The database is still the source of truth. */
@Component
public class UrlCache {
    private static final int CAPACITY = 1_000;
    private static final Duration TTL = Duration.ofMinutes(5);
    private final Map<String, Entry> entries = new LinkedHashMap<>(16, 0.75f, true);

    private record Entry(UrlMapping mapping, Instant validUntil) {}

    public synchronized Optional<UrlMapping> get(String code, Instant now) {
        Entry entry = entries.get(code);
        if (entry == null) {
            return Optional.empty();
        }
        if (!now.isBefore(entry.validUntil())) {
            entries.remove(code);
            return Optional.empty();
        }
        return Optional.of(entry.mapping());
    }

    public synchronized void put(UrlMapping mapping, Instant now) {
        // Never cache an entry beyond its expiration date.
        Instant validUntil = now.plus(TTL);
        if (mapping.expiresAt() != null && mapping.expiresAt().isBefore(validUntil)) {
            validUntil = mapping.expiresAt();
        }
        if (!now.isBefore(validUntil)) {
            return;
        }
        entries.put(mapping.code(), new Entry(mapping, validUntil));
        if (entries.size() > CAPACITY) {
            entries.remove(entries.keySet().iterator().next());
        }
    }
}
