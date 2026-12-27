package com.example.bitly;

import java.time.Instant;

public record CreateUrlRequest(String longUrl, String customAlias, Instant expiresAt) {}
