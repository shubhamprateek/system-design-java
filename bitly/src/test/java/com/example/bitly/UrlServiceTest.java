package com.example.bitly;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UrlServiceTest {
    private final UrlRepository repository = mock(UrlRepository.class);
    private final ShortCodeGenerator generator = mock(ShortCodeGenerator.class);
    private final Instant initial = Instant.parse("2026-01-01T00:00:00Z");
    private final MutableClock clock = new MutableClock(initial);
    private final UrlService service = new UrlService(repository, new UrlCache(), generator, clock);

    @Test
    void retriesGeneratedCodeCollision() {
        when(generator.generate()).thenReturn("abc12345", "def67890");
        when(repository.insert(any())).thenReturn(false, true);
        UrlMapping created = service.create(new CreateUrlRequest("https://example.com/long", null, null));
        assertEquals("def67890", created.code());
        verify(repository, times(2)).insert(any());
    }

    @Test
    void cacheServesRepeatReadButNeverRedirectsAfterExpiry() {
        Instant expiry = initial.plusSeconds(2);
        UrlMapping link = new UrlMapping("coffee", "https://example.com/path", initial, expiry);
        when(repository.find("coffee")).thenReturn(Optional.of(link));
        assertEquals(link.longUrl(), service.resolve("coffee").toString());
        assertEquals(link.longUrl(), service.resolve("coffee").toString());
        verify(repository, times(1)).find("coffee");
        clock.advance(Duration.ofSeconds(2));
        ResponseStatusException gone = assertThrows(ResponseStatusException.class,
                () -> service.resolve("coffee"));
        assertEquals(HttpStatus.GONE, gone.getStatusCode());
    }

    @Test
    void rejectsInvalidInputsWithoutWriting() {
        for (String url : new String[]{"", "javascript:alert(1)", "/relative",
                "https://user:password@example.com", "https://example.com/\nfoo"}) {
            assertThrows(ResponseStatusException.class,
                    () -> service.create(new CreateUrlRequest(url, null, null)));
        }
        assertThrows(ResponseStatusException.class,
                () -> service.create(new CreateUrlRequest("https://example.com", "urls", null)));
        assertThrows(ResponseStatusException.class,
                () -> service.create(new CreateUrlRequest("https://example.com", null, initial)));
        verifyNoInteractions(repository);
    }

    private static class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant now) { this.now = now; }
        void advance(Duration duration) { now = now.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
