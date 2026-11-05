package net.cumba.cdisc.metadata.store.seed;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.cumba.cdisc.library.api.client.CdiscLibraryClient;
import net.cumba.web.api.cache.CacheEntry;
import net.cumba.web.api.cache.GzipFileApiCache;
import net.cumba.web.api.cache.NoOpApiCache;
import net.cumba.web.api.http.HttpRequest;
import net.cumba.web.api.http.HttpResponse;
import net.cumba.web.api.http.HttpTransport;
import org.jspecify.annotations.Nullable;

/**
 * A test {@link HttpTransport} that answers from a <b>recorded response directory</b> — the
 * {@code GzipFileApiCache} layout {@code PickleCacheSeeder} and {@link SeedFixtures#writeWebCache}
 * write — <b>read-only</b>, the way the Library would answer (PLAN-feature-seed-from-cdisc-api
 * SD-8). It replaces the recorded-cache seed path that SC-Q7 removed: the client under test has
 * {@link NoOpApiCache#INSTANCE}, so the seed sends every request, and this transport is where they
 * arrive.
 *
 * <p>
 * The file of a request is found by the cache's own lookup ({@code GzipFileApiCache.get}), so
 * nothing here re-implements its file naming. A request with no recorded file is answered
 * {@code 404}. {@link #answerEverything(int)} scripts a fixed status instead (401 for a refused
 * key, 5xx for an outage). Every request is recorded with its {@code api-key} header, so a test can
 * assert the key <b>did</b> arrive (the positive control of the sentinel test, SD-2).
 * </p>
 */
public final class RecordedResponsesTransport implements HttpTransport
{

    /** The header the CDISC Library client sends the key in. */
    public static final String API_KEY_HEADER = "api-key";

    private final @Nullable GzipFileApiCache recorded;

    private final List<Seen> seen = Collections.synchronizedList(new ArrayList<>());

    private volatile int scriptedStatus;

    /**
     * One request as it arrived.
     *
     * @param path
     *            the request's path and query
     * @param apiKey
     *            its {@code api-key} header, or {@code null}
     */
    public record Seen(String path, @Nullable String apiKey)
    {
    }

    /**
     * @param aRecordedDir
     *            the recorded response directory, or {@code null} for none (every request 404
     *            unless scripted).
     */
    public RecordedResponsesTransport(@Nullable Path aRecordedDir)
    {
        recorded = aRecordedDir == null ? null
                : new GzipFileApiCache(aRecordedDir.toAbsolutePath(), ".json");
    }


    /**
     * Answers every later request with this status and a small JSON body, ignoring the recording.
     *
     * @param aStatus
     *            the status, e.g. 401; {@code 0} restores the recording.
     * @return this transport.
     */
    public RecordedResponsesTransport answerEverything(int aStatus)
    {
        scriptedStatus = aStatus;
        return this;
    }


    @Override
    public HttpResponse send(HttpRequest aRequest) throws IOException
    {
        String query = aRequest.uri().getRawQuery();
        seen.add(new Seen(aRequest.uri().getRawPath() + (query != null ? "?" + query : ""),
                aRequest.header(API_KEY_HEADER)));
        int status = scriptedStatus;
        if (status != 0)
        {
            return response(status, "{\"message\":\"scripted " + status + "\"}");
        }
        Optional<CacheEntry> entry = recorded != null ? recorded.get(aRequest) : Optional.empty();
        if (entry.isEmpty())
        {
            return response(404, "{\"message\":\"not recorded\"}");
        }
        return entry.get().toHttpResponse();
    }


    private static HttpResponse response(int aStatus, String aBody)
    {
        return new HttpResponse(aStatus, Map.of("Content-Type", List.of("application/json")),
                new ByteArrayInputStream(aBody.getBytes(StandardCharsets.UTF_8)));
    }


    /**
     * The requests so far, in arrival order.
     *
     * @return a copy.
     */
    public List<Seen> seen()
    {
        synchronized (seen)
        {
            return List.copyOf(seen);
        }
    }


    /**
     * A seed access over this transport: the given key and base URL, no response cache.
     *
     * @param aApiKey
     *            the key the client sends.
     * @param aBaseUrl
     *            the base URL.
     * @return the access.
     */
    public CdiscLibraryAccess access(String aApiKey, String aBaseUrl)
    {
        return CdiscLibraryAccessImpl.forTesting(CdiscLibraryClient.builder().apiKey(aApiKey)
                .baseUrl(aBaseUrl).cache(NoOpApiCache.INSTANCE).transport(this).build());
    }
}
