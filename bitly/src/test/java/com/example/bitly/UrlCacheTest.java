package com.example.bitly;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UrlCacheTest {
    @Test
    void cacheHasBoundedCapacityAndTTL() {
        UrlCache cache = new UrlCache();
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        for (int i = 0; i < 1001; i++) {
            cache.put(new UrlMapping("key-" + i, "https://example.com", now, null), now);
        }
        assertTrue(cache.get("key-0", now).isEmpty());
        assertTrue(cache.get("key-1000", now).isPresent());
        assertTrue(cache.get("key-1000", now.plusSeconds(300)).isEmpty());
    }
}
