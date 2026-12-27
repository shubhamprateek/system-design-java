package com.example.bitly;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class UrlController {
    private final UrlService service;
    private final String baseUrl;

    public UrlController(UrlService service, @Value("${app.base-url}") String baseUrl) {
        this.service = service;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    @PostMapping("/urls")
    public ResponseEntity<CreateUrlResponse> create(@RequestBody CreateUrlRequest request) {
        UrlMapping mapping = service.create(request);
        String shortUrl = baseUrl + "/" + mapping.code();
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create(shortUrl))
                .body(new CreateUrlResponse(mapping.code(), shortUrl, mapping.expiresAt()));
    }

    @GetMapping("/{code}")
    public ResponseEntity<Void> redirect(@PathVariable String code) {
        URI destination = service.resolve(code);
        return ResponseEntity.status(HttpStatus.FOUND)
                .cacheControl(CacheControl.noStore())
                .location(destination)
                .build();
    }
}
