package net.cumba.cdisc.metadata.store.pickle;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Lists the tags a git repository advertises over <em>smart HTTP</em>.
 *
 * <p>
 * {@code GET <repo>/info/refs?service=git-upload-pack} is served unauthenticated by every forge
 * that speaks git over HTTP, so it lists a repository's tags without a forge-specific JSON API, a
 * token, pagination or a rate limit (GitHub's REST API allows 60 anonymous calls an hour). The body
 * is pkt-line framed: each line starts with its length as four hex digits (the four included),
 * {@code 0000} is a flush packet, and a ref line reads {@code <40-hex id> <refname>}, the first one
 * followed by a NUL and the capability list. An annotated tag appears twice, once more peeled as
 * {@code refs/tags/<name>^{}}; the two fold into one name.
 * </p>
 *
 * <p>
 * The read is capped at {@link #MAX_ADVERTISEMENT_BYTES} (1 MiB): a full ref advertisement is
 * larger than the 64 KiB {@link GitRefDiscovery} needs for {@code HEAD} alone (the cdisc-org
 * repository advertised 68 365 bytes on 2026-11-06), and a larger body is refused rather than
 * truncated, because a truncated list would silently drop the newest tags. Branches are not listed.
 * The whole listing — connect, headers and body — runs under one deadline, so a server that stalls
 * in the middle of the body cannot hold the caller longer than the timeout. A 200 answer that is
 * not a smart-HTTP advertisement (a web page, a dumb-HTTP ref list) is refused, not read as "no
 * tags".
 * </p>
 */
public final class GitRefs
{

    /** The most bytes of an advertisement read before the listing is refused. */
    static final int MAX_ADVERTISEMENT_BYTES = 1024 * 1024;

    private static final String TAG_PREFIX = "refs/tags/";

    private static final String PEELED_SUFFIX = "^{}";

    /** The media type of a smart-HTTP ref advertisement for {@code git-upload-pack}. */
    private static final String ADVERTISEMENT_TYPE = "application/x-git-upload-pack-advertisement";

    /** The first pkt-line of a smart-HTTP advertisement. */
    private static final String SERVICE_LINE = "# service=git-upload-pack";

    private static final String GIT_SUFFIX = ".git";

    /**
     * A ref name that can be put into an archive URL as it is: letters, digits, {@code . _ / -},
     * never {@code ..} (checked separately).
     */
    private static final Pattern SAFE_REF = Pattern.compile("[A-Za-z0-9._/-]+");

    /** A digit run or a run of anything else, for the suffix comparison. */
    private static final Pattern CHUNK = Pattern.compile("\\d+|\\D+");

    /**
     * {@code v1.2.3}, {@code 1.2}, {@code v0.17.1-rc1}: an optional {@code v}, dotted numbers, a
     * suffix.
     */
    private static final Pattern VERSION = Pattern
            .compile("[vV]?(?<nums>\\d+(?:\\.\\d+)*)(?<suffix>.*)");

    private static final Pattern DOT = Pattern.compile("\\.");

    private GitRefs()
    {
    }


    /**
     * The tags {@code aRepository} advertises, newest version first.
     *
     * @param aRepository
     *            the repository URI, {@code https} only, without query, fragment or user info, e.g.
     *            {@code https://github.com/cdisc-org/cdisc-rules-engine}; a clone URL ending in
     *            {@code .git} is read as the repository it names ({@link #normaliseRepository}).
     * @param aTimeout
     *            the deadline of the whole listing: connecting, the response headers and the body.
     * @return the tag names, sorted by {@link #NEWEST_FIRST}; tags that cannot be put into an
     *         archive URL as they are ({@link #isSafeRef}) are left out; empty when the repository
     *         has no tags.
     * @throws IllegalArgumentException
     *             when the repository is not an {@code https} URI or carries a query, a fragment or
     *             user info.
     * @throws IOException
     *             when the request fails or does not finish within {@code aTimeout}, the server
     *             answers other than 200, the answer is not a smart-HTTP advertisement, or the
     *             advertisement exceeds {@link #MAX_ADVERTISEMENT_BYTES}.
     */
    public static List<String> listTags(URI aRepository, Duration aTimeout) throws IOException
    {
        requireHttps(aRepository);
        return fetchTags(aRepository, aTimeout);
    }


    /**
     * The listing without the {@code https} check — the seam a loopback test server needs.
     */
    static List<String> fetchTags(URI aRepository, Duration aTimeout) throws IOException
    {
        URI advertisement = URI.create(
                normaliseRepository(aRepository.toString()) + "/info/refs?service=git-upload-pack");
        HttpRequest request = HttpRequest.newBuilder(advertisement).timeout(aTimeout).GET().build();
        HttpResponse.BodyHandler<byte[]> handler = info -> new CappedBody(
                info.statusCode() == 200 && isAdvertisement(info.headers())
                        ? MAX_ADVERTISEMENT_BYTES
                        : 0);
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(aTimeout)
                .followRedirects(HttpClient.Redirect.NORMAL).build())
        {
            CompletableFuture<HttpResponse<byte[]>> pending = http.sendAsync(request, handler);
            try
            {
                HttpResponse<byte[]> response = pending.get(aTimeout.toNanos(),
                        TimeUnit.NANOSECONDS);
                if (response.statusCode() != 200)
                {
                    throw new IOException("tag listing failed for " + advertisement + ": HTTP "
                            + response.statusCode());
                }
                if (!isAdvertisement(response.headers()))
                {
                    throw notSmartHttp(advertisement, "it answered "
                            + response.headers().firstValue("Content-Type").orElse("no type"));
                }
                byte[] body = response.body();
                List<String> lines = pktLines(body);
                if (lines.isEmpty() || !SERVICE_LINE.equals(lines.get(0)))
                {
                    throw notSmartHttp(advertisement, "its first line is not " + SERVICE_LINE);
                }
                return parseTags(body);
            }
            catch (TimeoutException e)
            {
                HttpTimeoutException te = new HttpTimeoutException(
                        "tag listing for " + advertisement + " did not finish within " + aTimeout);
                te.initCause(e);
                throw te;
            }
            catch (ExecutionException e)
            {
                Throwable cause = e.getCause();
                throw new IOException("tag listing failed for " + advertisement + ": "
                        + (cause == null ? e : cause).getMessage(), e);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
                InterruptedIOException ie = new InterruptedIOException(
                        "tag listing interrupted for " + advertisement);
                ie.initCause(e);
                throw ie;
            }
            finally
            {
                // a stalled exchange is aborted here, so close() does not wait for it
                pending.cancel(true);
                http.shutdownNow();
            }
        }
    }


    private static IOException notSmartHttp(URI aAdvertisement, String aWhy)
    {
        return new IOException(
                "not a git smart-HTTP repository: " + aAdvertisement + " (" + aWhy + ")");
    }


    private static boolean isAdvertisement(HttpHeaders aHeaders)
    {
        String type = aHeaders.firstValue("Content-Type").orElse("");
        int semicolon = type.indexOf(';');
        String media = (semicolon >= 0 ? type.substring(0, semicolon) : type).strip();
        return ADVERTISEMENT_TYPE.equalsIgnoreCase(media);
    }


    /**
     * The repository as every URL of it is built from: trailing slashes removed, then one trailing
     * {@code .git} (a clone URL lists its tags, but its {@code archive/} path answers 404).
     *
     * @param aRepository
     *            the repository URI text.
     * @return the normalised text.
     */
    public static String normaliseRepository(String aRepository)
    {
        String text = stripTrailingSlashes(aRepository);
        if (text.endsWith(GIT_SUFFIX))
        {
            text = stripTrailingSlashes(text.substring(0, text.length() - GIT_SUFFIX.length()));
        }
        return text;
    }


    private static String stripTrailingSlashes(String aText)
    {
        String text = aText;
        while (text.endsWith("/"))
        {
            text = text.substring(0, text.length() - 1);
        }
        return text;
    }


    /**
     * Whether a ref name can be put into an archive URL as it is: letters, digits, {@code . _ / -},
     * and no {@code ..} (an advertisement is untrusted input: {@code ../../x} would climb out of
     * the {@code archive/} path).
     *
     * @param aRef
     *            the ref name.
     * @return {@code true} when safe.
     */
    static boolean isSafeRef(String aRef)
    {
        return SAFE_REF.matcher(aRef).matches() && !aRef.contains("..");
    }


    /**
     * Refuses any repository that is not an absolute {@code https} URI with a host, or that carries
     * a query, a fragment or user info (each would end up inside every URL built from it).
     */
    static void requireHttps(URI aRepository)
    {
        if (!"https".equalsIgnoreCase(aRepository.getScheme()) || aRepository.getHost() == null)
        {
            throw new IllegalArgumentException(
                    "only https repositories can be listed: " + aRepository);
        }
        if (aRepository.getRawQuery() != null || aRepository.getRawFragment() != null
                || aRepository.getRawUserInfo() != null)
        {
            throw new IllegalArgumentException(
                    "a repository URI must not carry a query, a fragment or user info: "
                            + aRepository);
        }
    }

    /**
     * Collects at most {@code cap} body bytes; a longer body fails the response (refused, never
     * truncated) and cancels the stream. With a cap of 0 the body is not read at all: the stream is
     * cancelled at once and the body is empty (an answer refused by its status or type).
     */
    static final class CappedBody implements HttpResponse.BodySubscriber<byte[]>
    {

        private final int cap;

        private final CompletableFuture<byte[]> result = new CompletableFuture<>();

        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        private Flow.@Nullable Subscription subscription;

        CappedBody(int aCap)
        {
            cap = aCap;
        }


        @Override
        public CompletionStage<byte[]> getBody()
        {
            // a view the caller cannot complete
            return result.minimalCompletionStage();
        }


        @Override
        public void onSubscribe(Flow.Subscription aSubscription)
        {
            subscription = aSubscription;
            if (cap == 0)
            {
                aSubscription.cancel();
                result.complete(new byte[0]);
                return;
            }
            aSubscription.request(Long.MAX_VALUE);
        }


        @Override
        public void onNext(List<ByteBuffer> aItems)
        {
            if (result.isDone())
            {
                return;
            }
            for (ByteBuffer item : aItems)
            {
                int n = item.remaining();
                if (n > cap - bytes.size())
                {
                    result.completeExceptionally(new IOException("the ref advertisement exceeds "
                            + cap + " bytes; refusing a truncated tag list"));
                    Flow.Subscription s = subscription;
                    if (s != null)
                    {
                        s.cancel();
                    }
                    return;
                }
                byte[] chunk = new byte[n];
                item.get(chunk);
                bytes.write(chunk, 0, n);
            }
        }


        @Override
        public void onError(Throwable aError)
        {
            result.completeExceptionally(aError);
        }


        @Override
        public void onComplete()
        {
            result.complete(bytes.toByteArray());
        }
    }

    /**
     * The tag names in a raw {@code info/refs} body, peeled duplicates folded, names that fail
     * {@link #isSafeRef} left out, sorted by {@link #NEWEST_FIRST}.
     */
    static List<String> parseTags(byte[] aAdvertisement)
    {
        Set<String> tags = new LinkedHashSet<>();
        for (String line : pktLines(aAdvertisement))
        {
            int nul = line.indexOf('\0');
            String ref = nul >= 0 ? line.substring(0, nul) : line;
            int space = ref.indexOf(' ');
            if (space < 0)
            {
                continue;
            }
            String name = ref.substring(space + 1).strip();
            if (!name.startsWith(TAG_PREFIX))
            {
                continue;
            }
            name = name.substring(TAG_PREFIX.length());
            if (name.endsWith(PEELED_SUFFIX))
            {
                name = name.substring(0, name.length() - PEELED_SUFFIX.length());
            }
            if (isSafeRef(name))
            {
                tags.add(name);
            }
        }
        List<String> sorted = new ArrayList<>(tags);
        sorted.sort(NEWEST_FIRST);
        return sorted;
    }


    /** Splits a pkt-line body into its data lines (flush packets dropped, trailing LF removed). */
    static List<String> pktLines(byte[] aBody)
    {
        List<String> lines = new ArrayList<>();
        int pos = 0;
        while (pos + 4 <= aBody.length)
        {
            int length;
            try
            {
                length = Integer.parseInt(new String(aBody, pos, 4, StandardCharsets.US_ASCII), 16);
            }
            catch (NumberFormatException e)
            {
                break;
            }
            if (length == 0)
            {
                pos += 4;
                continue;
            }
            if (length < 4 || pos + length > aBody.length)
            {
                break;
            }
            String data = new String(aBody, pos + 4, length - 4, StandardCharsets.UTF_8);
            if (data.endsWith("\n"))
            {
                data = data.substring(0, data.length() - 1);
            }
            lines.add(data);
            pos += length;
        }
        return lines;
    }

    /**
     * Version tags newest first, compared number by number ({@code v0.17.1} after {@code v0.9.0});
     * a release before its suffixed pre-releases ({@code v1.0.0} before {@code v1.0.0-rc1}); two
     * suffixes compared run by run, digit runs as numbers ({@code -rc10} before {@code -rc9}); tags
     * that are not versions last, alphabetically.
     */
    static final Comparator<String> NEWEST_FIRST = (a, b) ->
    {
        Matcher ma = VERSION.matcher(a);
        Matcher mb = VERSION.matcher(b);
        boolean va = ma.matches();
        boolean vb = mb.matches();
        if (va != vb)
        {
            return va ? -1 : 1;
        }
        if (!va)
        {
            return a.toLowerCase(Locale.ROOT).compareTo(b.toLowerCase(Locale.ROOT));
        }
        int byNumbers = compareNumbers(mb.group("nums"), ma.group("nums"));
        if (byNumbers != 0)
        {
            return byNumbers;
        }
        String sa = ma.group("suffix");
        String sb = mb.group("suffix");
        if (sa.isEmpty() != sb.isEmpty())
        {
            return sa.isEmpty() ? -1 : 1;
        }
        int bySuffix = compareSuffixes(sb, sa);
        return bySuffix != 0 ? bySuffix : a.compareTo(b);
    };

    /**
     * Compares two suffixes run by run: two digit runs numerically, otherwise as text; a digit run
     * sorts before a text run; a suffix that is a prefix of the other sorts first.
     */
    private static int compareSuffixes(String aLeft, String aRight)
    {
        Matcher l = CHUNK.matcher(aLeft);
        Matcher r = CHUNK.matcher(aRight);
        while (true)
        {
            boolean hasL = l.find();
            boolean hasR = r.find();
            if (!hasL || !hasR)
            {
                return Boolean.compare(hasL, hasR);
            }
            String cl = l.group();
            String cr = r.group();
            boolean dl = Character.isDigit(cl.charAt(0));
            boolean dr = Character.isDigit(cr.charAt(0));
            int c;
            if (dl && dr)
            {
                c = compareDigits(cl, cr);
            }
            else if (dl != dr)
            {
                c = dl ? -1 : 1;
            }
            else
            {
                c = cl.compareTo(cr);
            }
            if (c != 0)
            {
                return c;
            }
        }
    }


    private static int compareNumbers(String aLeft, String aRight)
    {
        String[] l = DOT.splitAsStream(aLeft).toArray(String[]::new);
        String[] r = DOT.splitAsStream(aRight).toArray(String[]::new);
        for (int i = 0; i < Math.max(l.length, r.length); i++)
        {
            int c = compareDigits(i < l.length ? l[i] : "0", i < r.length ? r[i] : "0");
            if (c != 0)
            {
                return c;
            }
        }
        return 0;
    }


    /** Compares two digit strings numerically without overflow. */
    private static int compareDigits(String aLeft, String aRight)
    {
        String l = aLeft.replaceFirst("^0+(?=\\d)", "");
        String r = aRight.replaceFirst("^0+(?=\\d)", "");
        return l.length() != r.length() ? Integer.compare(l.length(), r.length()) : l.compareTo(r);
    }
}
