package net.cumba.cdisc.metadata.store.pickle;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
 * </p>
 */
public final class GitRefs
{

    /** The most bytes of an advertisement read before the listing is refused. */
    static final int MAX_ADVERTISEMENT_BYTES = 1024 * 1024;

    private static final String TAG_PREFIX = "refs/tags/";

    private static final String PEELED_SUFFIX = "^{}";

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
     *            the repository URI, {@code https} only, e.g.
     *            {@code https://github.com/cdisc-org/cdisc-rules-engine}.
     * @param aTimeout
     *            the connect and request timeout.
     * @return the tag names, sorted by {@link #NEWEST_FIRST}; empty when the repository has no
     *         tags.
     * @throws IllegalArgumentException
     *             when the repository is not an {@code https} URI.
     * @throws IOException
     *             when the request fails, the server answers other than 200, or the advertisement
     *             exceeds {@link #MAX_ADVERTISEMENT_BYTES}.
     */
    public static List<String> listTags(URI aRepository, Duration aTimeout) throws IOException
    {
        requireHttps(aRepository);
        String base = aRepository.toString();
        while (base.endsWith("/"))
        {
            base = base.substring(0, base.length() - 1);
        }
        URI advertisement = URI.create(base + "/info/refs?service=git-upload-pack");
        HttpRequest request = HttpRequest.newBuilder(advertisement).timeout(aTimeout).GET().build();
        try (HttpClient http = HttpClient.newBuilder().connectTimeout(aTimeout)
                .followRedirects(HttpClient.Redirect.NORMAL).build())
        {
            HttpResponse<InputStream> response = http.send(request,
                    HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body())
            {
                if (response.statusCode() != 200)
                {
                    throw new IOException("tag listing failed for " + advertisement + ": HTTP "
                            + response.statusCode());
                }
                return parseTags(readCapped(body, MAX_ADVERTISEMENT_BYTES));
            }
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
            InterruptedIOException ie = new InterruptedIOException(
                    "tag listing interrupted for " + advertisement);
            ie.initCause(e);
            throw ie;
        }
    }


    /** Refuses any repository that is not an absolute {@code https} URI. */
    static void requireHttps(URI aRepository)
    {
        if (!"https".equalsIgnoreCase(aRepository.getScheme()) || aRepository.getHost() == null)
        {
            throw new IllegalArgumentException(
                    "only https repositories can be listed: " + aRepository);
        }
    }


    /**
     * Reads at most {@code aCap} bytes and refuses a longer stream.
     *
     * @throws IOException
     *             when the stream holds more than {@code aCap} bytes.
     */
    static byte[] readCapped(InputStream aIn, int aCap) throws IOException
    {
        byte[] bytes = aIn.readNBytes(aCap);
        if (bytes.length == aCap && aIn.read() >= 0)
        {
            throw new IOException("the ref advertisement exceeds " + aCap
                    + " bytes; refusing a truncated tag list");
        }
        return bytes;
    }


    /**
     * The tag names in a raw {@code info/refs} body, peeled duplicates folded, sorted by
     * {@link #NEWEST_FIRST}.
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
            if (!name.isEmpty())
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
     * a release before its suffixed pre-releases ({@code v1.0.0} before {@code v1.0.0-rc1}); tags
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
        int bySuffix = sb.compareTo(sa);
        return bySuffix != 0 ? bySuffix : a.compareTo(b);
    };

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
