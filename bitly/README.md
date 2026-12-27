# Build a URL shortener (Bitly) — Java 21

An original practice implementation inspired by [Hello Interview's Bitly course review](https://www.hellointerview.com/learn/courses/system-design/lesson/scaling-reads/review-bitly) and [public breakdown](https://www.hellointerview.com/learn/system-design/problem-breakdowns/bitly). The interactive exercise requires enrollment; the scope below follows the public materials.

## 1. Clarify the problem

Users need to turn a long address into a compact link. Visiting that link must redirect to the original address. Support a custom alias and optional expiry; conflicting aliases must not overwrite someone else's link. Accounts and click analytics are intentionally excluded.

Design targets to discuss: 1 billion stored links, 100 million daily active users, redirects below 100 ms, 99.99% availability and an overwhelmingly read-heavy workload. These are interview targets, not measured properties of this local sample.

## 2. Run the code

Requires a full JDK 21 (including the compiler) and Maven 3.9+. No database installation is needed: H2 uses a local file. The app listens on loopback only. Run these commands from the repository root.

```sh
cd bitly
mvn test
mvn spring-boot:run
```

Create a link:

```sh
curl -i http://127.0.0.1:8080/urls \
  -H 'Content-Type: application/json' \
  -d '{"longUrl":"https://example.com/articles/123","customAlias":"demo-link"}'
```

Response: HTTP 201, with a generated or chosen code and short URL. For optional expiry, include an ISO-8601 UTC timestamp such as `"expiresAt":"2027-10-01T00:00:00Z"` (must be future and at most ten years away). Omit the alias for a random code.

Inspect the redirect without following it:

```sh
curl -i http://127.0.0.1:8080/demo-link
```

Expected: HTTP 302, `Location: https://example.com/articles/123`, `Cache-Control: no-store`.

| Status | Meaning |
| --- | --- |
| 201 | Created |
| 302 | Redirect to the long URL |
| 400 | Invalid URL, alias, expiration or JSON |
| 404 | No such short link |
| 409 | Alias already exists |
| 410 | Link expired |
| 503 | Generated-code retries exhausted |

Restart the process and the saved mapping remains in the H2 file. The bounded local cache starts cold. Do not expose this unauthenticated practice server on the internet.

## 3. Follow the code

Start with [UrlController](src/main/java/com/example/bitly/UrlController.java), then [UrlService](src/main/java/com/example/bitly/UrlService.java). The controller handles HTTP; the service owns validation, code allocation and redirect decisions. [UrlRepository](src/main/java/com/example/bitly/UrlRepository.java) handles SQL, [UrlCache](src/main/java/com/example/bitly/UrlCache.java) implements a bounded least-recently-used cache, and [ShortCodeGenerator](src/main/java/com/example/bitly/ShortCodeGenerator.java) picks eight characters using a secure random generator.

Read path:

```text
Client -> URL controller -> service -> local cache (hit)
                                  |
                                  +-> database by code (miss) -> cache fill
                                  |
                                  +-> validate expiry -> 302
```

Write path: validate URL and expiry, choose an alias or generate a code, try a database INSERT, return the short URL. The primary key guarantees uniqueness under simultaneous writers. Retrying random collisions avoids a check-then-insert race. Expired mappings are retained so old short links never silently get reassigned to someone else.

Schema: `code` (primary key), `long_url`, `created_at`, nullable `expires_at`. The database has the authoritative mapping. Cache keys are codes; values are immutable mappings. Entries expire after five minutes or the link's expiration, whichever comes first. Every redirect also checks the current time. Failed/unknown lookups are not cached.

## 4. Scale the design (interview walkthrough)

**Estimate first.** Assume each daily active user generates ten redirects and a read/write ratio of 1,000:1. That's one billion reads/day, approximately 11,600 reads/sec on average, versus roughly 12 writes/sec. At a hypothetical 5x peak we need around 58,000 reads/sec. One billion records at an assumed 500 bytes/record means around 500 GB of logical data, before indexes, replicas and backups. Validate these assumptions with the interviewer.

**Small system:** start with one application server and an indexed relational database. A primary-key lookup is efficient; a separate distributed system is not necessary on day one.

**Read-heavy growth:**

```text
Clients -> load balancer -> stateless redirect service replicas
                                  | cache hit
                                  v
                          Redis / regional cache
                                  | miss
                                  v
                          indexed database replicas

Clients -> write service -> database primary (unique code constraint)
```

- Store permanent mappings in durable PostgreSQL or a suitable key-value store. Replicate and back up the data. Read replicas can lag after new writes; on a lookup miss, retry against the authoritative primary before returning 404.
- Put a shared cache in front of the database. Cache popular code lookups, set TTL no later than link expiration, and use request coalescing to avoid many concurrent misses after a hot key expires. Add rate limits and size bounds.
- Distribute reads between stateless instances; partition by code hash if database volume or throughput eventually requires it. A popular code can be a hot key, so layered caching and replicas help.
- Generated codes: eight base62 characters provide 62^8 possible strings (~218 trillion). Random choices still collide; enforce uniqueness at insert and retry. A counter plus base62 guarantees uniqueness only if allocations are durable and coordinated. Counter ranges reduce coordination but introduce operational complexity and guessability.
- Redirect: use a temporary 302 with no-store so clients recheck expiration. A permanent 301 may be cached, making revocation/expiry harder to honor.
- Availability: serve cache hits during transient database failures only until their TTL/expiry; never return stale expired data. Handle cache failure by falling back to the database with timeouts and concurrency limits. Acknowledge new aliases only after a durable unique insert.
- Observe cache hit rate, p50/p95/p99 redirect latency, redirect errors, DB saturation and code collision rate. Load-test and validate failure scenarios before making latency or availability claims.

**What is not implemented:** external Redis, shared database replicas, multi-region routing, production authentication, rate limiting, abuse prevention and analytics. H2 and the small in-process cache are deliberate choices to keep the Java example easy to run. For real deployment, require HTTPS, registration/rate limits, moderation and operational controls. The server does not fetch the destination URL.

## 5. Tests

`mvn test` checks creation, HTTP redirects, alias conflicts, missing/expired links, simultaneous alias requests, validation, retry on a generated-code collision, cached repeat reads, expiry and cache bounds.
