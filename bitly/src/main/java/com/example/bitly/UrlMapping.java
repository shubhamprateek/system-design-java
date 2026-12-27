package com.example.bitly;

import java.time.Instant;

/** A Java record is an immutable data carrier. */
public record UrlMapping(String code, String longUrl, Instant createdAt, Instant expiresAt) {
    public boolean isExpired(Instant now) {
        return expiresAt != null && !now.isBefore(expiresAt);
    }
}
