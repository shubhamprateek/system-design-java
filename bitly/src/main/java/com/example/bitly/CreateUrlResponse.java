package com.example.bitly;

import java.time.Instant;

public record CreateUrlResponse(String code, String shortUrl, Instant expiresAt) {}
