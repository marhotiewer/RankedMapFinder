package io.github.marhotiewer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * A polite JSON client for the ScoreSaber and BeatLeader APIs.
 *
 * Every host is limited to {@value #REQUESTS_PER_SECOND} requests per second, shared by all
 * threads. When a host answers "too many requests", every request to that host pauses for as
 * long as it asks and then continues more slowly. Every request has a hard deadline, so a
 * stalled connection is retried instead of hanging. Network errors and 5xx answers are retried
 * with backoff; other 4xx answers fail at once.
 *
 * {@link #getAll} fetches many URLs at the same time, which keeps a whole ranked list or a
 * player's full score history quick to load.
 *
 * To cancel, interrupt the calling thread; the call then throws InterruptedException.
 * Close the client when done to release its connections.
 *
 * Requires Java 21+ and Jackson (com.fasterxml.jackson.core:jackson-databind).
 */
public final class ApiClient implements AutoCloseable {

    /** Called (on the calling thread) about twice a second while a host is paused. */
    @FunctionalInterface
    public interface RateLimitListener {
        void onRateLimited(String host, int secondsLeft);
    }

    /** Receives done / total counts while {@link #getAll} runs, on the calling thread. */
    @FunctionalInterface
    public interface ProgressListener {
        void onProgress(int done, int total);
    }

    /** Thrown for a 404: the requested player or page does not exist. */
    public static final class NotFoundException extends IOException {
        private static final long serialVersionUID = 1L;

        NotFoundException(String message) {
            super(message);
        }
    }

    private static final int MAX_ATTEMPTS = 5;              // for network errors and server errors
    private static final int MAX_RATE_LIMITED = 10;         // "too many requests" answers per request
    private static final int REQUESTS_PER_SECOND = 5;       // per host: be polite to the APIs
    private static final Duration REQUEST_DEADLINE = Duration.ofSeconds(30); // whole request, body included
    private static final Duration MAX_RATE_LIMIT_WAIT = Duration.ofSeconds(90);
    private static final String USER_AGENT = "RankedMapFinder/1.0";

    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, RateLimiter> limiters = new ConcurrentHashMap<>();
    private final HttpClient client;
    private volatile RateLimitListener rateLimitListener;

    public ApiClient() {
        // HTTP/1.1 spreads parallel requests over separate connections, so one stalled
        // connection cannot hold up every request (as it can when HTTP/2 multiplexes them all).
        client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /** Optional; receives pauses caused by "too many requests". May be null. */
    public void setRateLimitListener(RateLimitListener listener) {
        this.rateLimitListener = listener;
    }

    /** GET one URL and parse it as JSON. */
    public JsonNode get(String url) throws IOException, InterruptedException {
        return fetchJson(url);
    }

    /**
     * GETs all URLs at the same time (each host still paced by its rate limit) and returns
     * the parsed answers in the same order as the URLs. Throws if any of them fails.
     *
     * @param progress optional, may be null
     */
    public List<JsonNode> getAll(List<String> urls, ProgressListener progress)
            throws IOException, InterruptedException {
        List<JsonNode> results = new ArrayList<>(urls.size());
        for (int i = 0; i < urls.size(); i++) results.add(null);
        if (urls.isEmpty()) return results;

        record Done(int index, JsonNode json) { }
        ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor(); // the rate limiters pace the requests
        try {
            ExecutorCompletionService<Done> fetches = new ExecutorCompletionService<>(pool);
            for (int i = 0; i < urls.size(); i++) {
                int index = i;
                fetches.submit(() -> new Done(index, fetchJson(urls.get(index))));
            }
            for (int done = 0; done < urls.size(); ) {
                Future<Done> future = fetches.poll(500, TimeUnit.MILLISECONDS);
                if (future == null) {
                    reportPauses();
                    continue;
                }
                Done d = unwrap(future);
                results.set(d.index(), d.json());
                done++;
                if (progress != null) {
                    try { progress.onProgress(done, urls.size()); } catch (RuntimeException ignored) { }
                }
            }
        } finally {
            pool.shutdownNow(); // on failure or cancel: stop the requests still running
        }
        return results;
    }

    @Override
    public void close() {
        client.shutdownNow();
    }

    // ---------------------------------------------------------------- internals

    private void reportPauses() {
        RateLimitListener listener = rateLimitListener;
        if (listener == null) return;
        for (Map.Entry<String, RateLimiter> e : limiters.entrySet()) {
            long secondsLeft = TimeUnit.NANOSECONDS.toSeconds(e.getValue().pausedNanosLeft() + 999_999_999L);
            if (secondsLeft > 0) {
                try { listener.onRateLimited(e.getKey(), (int) secondsLeft); } catch (RuntimeException ignored) { }
            }
        }
    }

    private static <T> T unwrap(Future<T> future) throws IOException, InterruptedException {
        try {
            return future.get();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException io) throw io;
            if (cause instanceof InterruptedException ie) throw ie;
            if (cause instanceof RuntimeException re) throw re;
            throw new IOException(cause);
        }
    }

    private JsonNode fetchJson(String url) throws IOException, InterruptedException {
        URI uri = URI.create(url);
        RateLimiter limiter = limiters.computeIfAbsent(uri.getHost(), h -> new RateLimiter(REQUESTS_PER_SECOND));
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_DEADLINE) // only covers the response headers; see send()
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();

        IOException lastError = null;
        int failures = 0;
        int rateLimited = 0;
        while (true) {
            limiter.acquire();
            HttpResponse<String> response = null;
            try {
                response = send(request);
            } catch (IOException e) {
                lastError = e; // timeouts, resets, TLS hiccups: all worth retrying
            }

            if (response != null && response.statusCode() == 200) {
                return mapper.readTree(response.body());
            }
            if (response != null && response.statusCode() == 404) {
                throw new NotFoundException("Not found: " + url);
            }
            if (response != null && response.statusCode() == 429) {
                lastError = new IOException("HTTP 429 (too many requests) from " + url);
                if (++rateLimited > MAX_RATE_LIMITED) break;
                limiter.pause(rateLimitWait(response)); // every request to this host waits
                continue;
            }
            if (response != null && response.statusCode() < 500) {
                throw new IOException("HTTP " + response.statusCode() + " from " + url); // 4xx: retrying won't help
            }
            if (response != null) lastError = new IOException("HTTP " + response.statusCode() + " from " + url);
            if (++failures >= MAX_ATTEMPTS) break;
            Thread.sleep(1000L << (failures - 1)); // 1s, 2s, 4s, 8s
        }
        throw new IOException("Giving up after repeated failures: " + url, lastError);
    }

    /**
     * Sends the request with a deadline for the whole response, body included. The client's own
     * timeout stops at the headers, so a connection that stalls mid-body would otherwise block forever.
     */
    private HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
        CompletableFuture<HttpResponse<String>> future = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        try {
            return future.get(REQUEST_DEADLINE.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new HttpTimeoutException("No complete response within " + REQUEST_DEADLINE.toSeconds() + " s");
        } catch (InterruptedException e) {
            future.cancel(true);
            throw e;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) throw io;
            throw new IOException(e.getCause());
        }
    }

    /** How long a 429 asks us to wait: Retry-After, else the rate-limit reset header, else 5 s. Capped. */
    private static Duration rateLimitWait(HttpResponse<?> response) {
        Duration wait = header(response, "Retry-After")
                .or(() -> header(response, "X-RateLimit-Reset"))
                .map(ApiClient::parseWait)
                .orElse(Duration.ofSeconds(5));
        return wait.compareTo(MAX_RATE_LIMIT_WAIT) > 0 ? MAX_RATE_LIMIT_WAIT : wait;
    }

    private static Optional<String> header(HttpResponse<?> response, String name) {
        return response.headers().firstValue(name);
    }

    /** Seconds to wait, or a Unix timestamp (seconds) to wait until. Unparseable: 5 s. */
    private static Duration parseWait(String value) {
        try {
            long n = Long.parseLong(value.trim());
            long now = System.currentTimeMillis() / 1000;
            long seconds = n > 1_000_000_000L ? n - now : n; // large values are timestamps
            return Duration.ofSeconds(Math.max(1, seconds));
        } catch (NumberFormatException e) {
            return Duration.ofSeconds(5); // e.g. an HTTP date; use a sane default
        }
    }

    /**
     * Spaces requests to one host evenly, shared by all threads. After a "too many requests"
     * answer, it pauses every request for the requested time and halves the rate (down to one
     * request per second), so the work settles below the server's limit.
     */
    private static final class RateLimiter {
        private static final long MAX_INTERVAL_NANOS = 1_000_000_000L;

        private long intervalNanos;
        private long next = System.nanoTime();
        private long pausedUntil = System.nanoTime();

        RateLimiter(int perSecond) {
            this.intervalNanos = 1_000_000_000L / perSecond;
        }

        void acquire() throws InterruptedException {
            while (true) {
                long waitNanos;
                synchronized (this) {
                    long now = System.nanoTime();
                    long slot = Math.max(now, Math.max(next, pausedUntil));
                    if (slot <= now) {
                        next = now + intervalNanos;
                        return;
                    }
                    waitNanos = slot - now;
                }
                Thread.sleep(Duration.ofNanos(waitNanos)); // then check again: a pause may have started meanwhile
            }
        }

        synchronized void pause(Duration duration) {
            pausedUntil = Math.max(pausedUntil, System.nanoTime() + duration.toNanos());
            intervalNanos = Math.min(MAX_INTERVAL_NANOS, intervalNanos * 2);
        }

        synchronized long pausedNanosLeft() {
            return Math.max(0, pausedUntil - System.nanoTime());
        }
    }
}
