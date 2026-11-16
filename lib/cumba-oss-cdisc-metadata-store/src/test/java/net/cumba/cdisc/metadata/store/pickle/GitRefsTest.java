package net.cumba.cdisc.metadata.store.pickle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * {@link GitRefs} against a synthetic smart-HTTP advertisement larger than the 64 KiB
 * {@link GitRefDiscovery} reads for {@code HEAD}. The advertisement is generated here, never
 * recorded from a real forge. No network.
 */
class GitRefsTest
{

    private static final String ADVERTISEMENT_TYPE = "application/x-git-upload-pack-advertisement";

    private @org.jspecify.annotations.Nullable HttpServer server;

    /** Released when a test ends, so a stalled handler thread never outlives it. */
    private final CountDownLatch release = new CountDownLatch(1);

    /** Version tags generated: {@code v0.0.0} … {@code v9.59.0}, in advertisement order. */
    private static final int MAJORS = 10;

    private static final int MINORS = 60;

    private static String sha(int aSeed)
    {
        return String.format(Locale.ROOT, "%040x", aSeed);
    }


    private static String pkt(String aData)
    {
        return String.format(Locale.ROOT, "%04x", aData.getBytes(StandardCharsets.UTF_8).length + 4)
                + aData;
    }


    /**
     * The advertisement: service header, flush, HEAD with capabilities, two branches, every version
     * tag once plain and once peeled (annotated), three non-version tags, flush. Tags are
     * advertised in name order, so the newest version ({@code v9.59.0}) sits beyond 64 KiB.
     */
    private static byte[] advertisement()
    {
        StringBuilder b = new StringBuilder();
        b.append(pkt("# service=git-upload-pack\n")).append("0000");
        b.append(pkt(sha(1) + " HEAD\0multi_ack symref=HEAD:refs/heads/main agent=git/test\n"));
        b.append(pkt(sha(2) + " refs/heads/develop\n"));
        b.append(pkt(sha(3) + " refs/heads/main\n"));
        int seed = 10;
        b.append(pkt(sha(seed++) + " refs/tags/nightly\n"));
        b.append(pkt(sha(seed++) + " refs/tags/Archive-2019\n"));
        for (int major = 0; major < MAJORS; major++)
        {
            for (int minor = 0; minor < MINORS; minor++)
            {
                String tag = "refs/tags/v" + major + "." + minor + ".0";
                b.append(pkt(sha(seed++) + " " + tag + "\n"));
                b.append(pkt(sha(seed++) + " " + tag + "^{}\n"));
            }
        }
        b.append(pkt(sha(seed++) + " refs/tags/v1.0.0-rc1\n"));
        b.append(pkt(sha(seed) + " refs/tags/zz-last-word\n"));
        b.append("0000");
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }


    @Test
    void theSyntheticAdvertisementIsLargerThanTheHeadDiscoveryCap()
    {
        assertTrue(advertisement().length > 64 * 1024,
                "the fixture must exceed the 64 KiB HEAD read, or it proves nothing");
    }


    @Test
    void listsEveryTagNewestFirstWithPeeledLinesFolded() throws IOException
    {
        List<String> tags = GitRefs.parseTags(advertisement());

        List<String> expected = new ArrayList<>();
        for (int major = MAJORS - 1; major >= 0; major--)
        {
            for (int minor = MINORS - 1; minor >= 0; minor--)
            {
                expected.add("v" + major + "." + minor + ".0");
                if (major == 1 && minor == 0)
                {
                    expected.add("v1.0.0-rc1");
                }
            }
        }
        expected.add("Archive-2019");
        expected.add("nightly");
        expected.add("zz-last-word");
        assertEquals(expected, tags);
    }


    @Test
    void versionsCompareNumberByNumberNotAsText()
    {
        List<String> tags = new ArrayList<>(
                List.of("v0.9.0", "v0.17.1", "0.17", "v0.17.1-rc1", "main-snapshot", "V0.100"));
        tags.sort(GitRefs.NEWEST_FIRST);
        assertEquals(List.of("V0.100", "v0.17.1", "v0.17.1-rc1", "0.17", "v0.9.0", "main-snapshot"),
                tags);
    }

    /** A subscription that records its cancellation. */
    private static final class Subscription implements Flow.Subscription
    {

        private boolean cancelled;

        @Override
        public void request(long aCount)
        {
            // the test pushes the items itself
        }


        @Override
        public void cancel()
        {
            cancelled = true;
        }
    }

    @Test
    void aBodyLargerThanTheCapIsRefusedNotTruncated()
    {
        GitRefs.CappedBody body = new GitRefs.CappedBody(GitRefs.MAX_ADVERTISEMENT_BYTES);
        Subscription subscription = new Subscription();
        body.onSubscribe(subscription);
        body.onNext(List.of(ByteBuffer.wrap(new byte[GitRefs.MAX_ADVERTISEMENT_BYTES]),
                ByteBuffer.wrap(new byte[1])));
        body.onComplete();
        ExecutionException e = assertThrows(ExecutionException.class,
                () -> body.getBody().toCompletableFuture().get());
        assertTrue(e.getCause().getMessage().contains("exceeds"), e.getCause().getMessage());
        assertTrue(subscription.cancelled, "the stream is cancelled, not read to its end");
    }


    @Test
    void aBodyOfExactlyTheCapIsRead() throws Exception
    {
        GitRefs.CappedBody body = new GitRefs.CappedBody(GitRefs.MAX_ADVERTISEMENT_BYTES);
        Subscription subscription = new Subscription();
        body.onSubscribe(subscription);
        body.onNext(List.of(ByteBuffer.wrap(new byte[GitRefs.MAX_ADVERTISEMENT_BYTES - 1])));
        body.onNext(List.of(ByteBuffer.wrap(new byte[1])));
        body.onComplete();
        assertEquals(GitRefs.MAX_ADVERTISEMENT_BYTES,
                body.getBody().toCompletableFuture().get().length);
        assertFalse(subscription.cancelled);
    }


    @Test
    void aRefusedAnswerIsNotRead() throws Exception
    {
        GitRefs.CappedBody body = new GitRefs.CappedBody(0);
        Subscription subscription = new Subscription();
        body.onSubscribe(subscription);
        assertTrue(subscription.cancelled);
        assertEquals(0, body.getBody().toCompletableFuture().get().length);
    }


    @Test
    void anHttpRepositoryIsRefusedBeforeAnyRequest()
    {
        assertThrows(IllegalArgumentException.class, () -> GitRefs
                .listTags(URI.create("http://github.com/cdisc-org/x"), Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class,
                () -> GitRefs.listTags(URI.create("file:/tmp/repo"), Duration.ofSeconds(1)));
    }


    /**
     * A query, a fragment or user info would end up inside every URL built from the repository
     * ({@code …#x/info/refs} asks for the repository's web page): refused before any request.
     */
    @Test
    void aRepositoryWithAQueryAFragmentOrUserInfoIsRefusedBeforeAnyRequest()
    {
        for (String uri : List.of("https://example.org/o/r?tab=tags", "https://example.org/o/r#x",
                "https://user:secret@example.org/o/r"))
        {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> GitRefs.listTags(URI.create(uri), Duration.ofSeconds(1)), uri);
            assertTrue(e.getMessage().contains("query, a fragment or user info"), e.getMessage());
        }
    }


    @Test
    void aCloneUrlNamesTheSameRepository()
    {
        assertEquals("https://example.org/o/r",
                GitRefs.normaliseRepository("https://example.org/o/r"));
        assertEquals("https://example.org/o/r",
                GitRefs.normaliseRepository("https://example.org/o/r.git"));
        assertEquals("https://example.org/o/r",
                GitRefs.normaliseRepository("https://example.org/o/r.git/"));
        assertEquals("https://example.org/o/r",
                GitRefs.normaliseRepository("https://example.org/o/r//"));
        assertEquals("https://example.org/o/r.git",
                GitRefs.normaliseRepository("https://example.org/o/r.git.git"), "one suffix only");
    }


    /**
     * Tags that cannot be put into an archive URL as they are ({@code %}, {@code #}, {@code ..})
     * are not offered.
     */
    @Test
    void tagsThatAreNotSafeInAnArchiveUrlAreLeftOut()
    {
        String body = pkt("# service=git-upload-pack\n") + "0000"
                + pkt(sha(1) + " HEAD\0symref=HEAD:refs/heads/main\n")
                + pkt(sha(2) + " refs/tags/v1.0.0\n") + pkt(sha(3) + " refs/tags/v1%2e1\n")
                + pkt(sha(4) + " refs/tags/v2#beta\n") + pkt(sha(5) + " refs/tags/../escape\n")
                + pkt(sha(6) + " refs/tags/v0.9.0\n") + "0000";
        assertEquals(List.of("v1.0.0", "v0.9.0"),
                GitRefs.parseTags(body.getBytes(StandardCharsets.UTF_8)));
    }


    @Test
    void numberedPreReleasesCompareByTheirNumber()
    {
        List<String> tags = new ArrayList<>(
                List.of("v1.0.0-rc9", "v1.0.0-rc10", "v1.0.0", "v1.0.0-rc2", "v1.0.0-beta12"));
        tags.sort(GitRefs.NEWEST_FIRST);
        assertEquals(List.of("v1.0.0", "v1.0.0-rc10", "v1.0.0-rc9", "v1.0.0-rc2", "v1.0.0-beta12"),
                tags);
    }

    // ------------------------------------------------------------------
    // Against a loopback server (the https check bypassed through fetchTags)
    // ------------------------------------------------------------------


    @AfterEach
    void stopServer()
    {
        release.countDown();
        HttpServer s = server;
        if (s != null)
        {
            s.stop(0);
        }
    }


    /** Serves {@code /repo/info/refs} through the handler; returns the repository URI. */
    private URI serve(com.sun.net.httpserver.HttpHandler aHandler) throws IOException
    {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
                0);
        s.createContext("/repo/info/refs", aHandler);
        s.start();
        server = s;
        return URI.create("http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":"
                + s.getAddress().getPort() + "/repo");
    }


    private static void answer(HttpExchange aExchange, String aType, byte[] aBody)
        throws IOException
    {
        aExchange.getResponseHeaders().add("Content-Type", aType);
        aExchange.sendResponseHeaders(200, aBody.length);
        try (OutputStream out = aExchange.getResponseBody())
        {
            out.write(aBody);
        }
    }


    @Test
    void listsTheTagsOfALoopbackRepositoryGivenAsACloneUrl() throws IOException
    {
        URI repo = serve(x -> answer(x, ADVERTISEMENT_TYPE, advertisement()));
        List<String> tags = GitRefs.fetchTags(URI.create(repo + ".git"), Duration.ofSeconds(10));
        assertEquals("v9.59.0", tags.get(0));
        assertEquals(MAJORS * MINORS + 4, tags.size());
    }


    /**
     * A server that sends its headers and then stalls inside the body must not hold the caller
     * beyond the deadline: the request timeout covers only the headers.
     */
    @Test
    void aBodyThatStallsEndsAtTheDeadline() throws IOException
    {
        byte[] head = advertisement();
        URI repo = serve(x ->
        {
            x.getResponseHeaders().add("Content-Type", ADVERTISEMENT_TYPE);
            x.sendResponseHeaders(200, head.length);
            OutputStream out = x.getResponseBody();
            out.write(head, 0, head.length / 2);
            out.flush();
            try
            {
                release.await(60, TimeUnit.SECONDS);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
            x.close();
        });
        long start = System.nanoTime();
        HttpTimeoutException e = assertTimeoutPreemptively(Duration.ofSeconds(30),
                () -> assertThrows(HttpTimeoutException.class,
                        () -> GitRefs.fetchTags(repo, Duration.ofSeconds(2))));
        long took = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start);
        assertTrue(took < 20, "ended after " + took + " s");
        assertTrue(e.getMessage().contains("did not finish within"), e.getMessage());
    }


    /** A web page answered with 200 (a repository URI the forge does not serve over git). */
    @Test
    void aTwoHundredThatIsNotAnAdvertisementIsRefused() throws IOException
    {
        URI repo = serve(x -> answer(x, "text/html; charset=utf-8", advertisement()));
        IOException e = assertThrows(IOException.class,
                () -> GitRefs.fetchTags(repo, Duration.ofSeconds(10)));
        assertTrue(e.getMessage().contains("not a git smart-HTTP repository"), e.getMessage());
        assertTrue(e.getMessage().contains("text/html"), e.getMessage());
    }


    /** The right type, but not the smart-HTTP framing (no service line first). */
    @Test
    void anAdvertisementWithoutTheServiceLineIsRefused() throws IOException
    {
        String body = pkt(sha(1) + " HEAD\0symref=HEAD:refs/heads/main\n")
                + pkt(sha(2) + " refs/tags/v1.0.0\n") + "0000";
        URI repo = serve(x -> answer(x, ADVERTISEMENT_TYPE + "; charset=utf-8",
                body.getBytes(StandardCharsets.UTF_8)));
        IOException e = assertThrows(IOException.class,
                () -> GitRefs.fetchTags(repo, Duration.ofSeconds(10)));
        assertTrue(e.getMessage().contains("not a git smart-HTTP repository"), e.getMessage());
        assertTrue(e.getMessage().contains("first line"), e.getMessage());
    }


    @Test
    void anAdvertisementWithoutTagsListsNothing()
    {
        String body = pkt("# service=git-upload-pack\n") + "0000"
                + pkt(sha(1) + " HEAD\0symref=HEAD:refs/heads/main\n")
                + pkt(sha(1) + " refs/heads/main\n") + "0000";
        assertEquals(List.of(), GitRefs.parseTags(body.getBytes(StandardCharsets.UTF_8)));
    }


    /**
     * The pkt-line framing at its edges: an empty line ({@code 0004}) is a line, a packet that ends
     * exactly at the end of the body is read, and a packet whose length runs past the body ends the
     * listing.
     */
    @Test
    void pktLinesAtTheEdgesOfTheBody()
    {
        assertEquals(List.of(""), GitRefs.pktLines("0004".getBytes(StandardCharsets.US_ASCII)));
        assertEquals(List.of("hello"),
                GitRefs.pktLines("0009hello".getBytes(StandardCharsets.US_ASCII)));
        assertEquals(List.of("ok"),
                GitRefs.pktLines("0006ok0010abc".getBytes(StandardCharsets.US_ASCII)));
    }


    /** A line that starts with the capability separator carries no ref, so no tag. */
    @Test
    void aLineWithNothingBeforeItsNulIsNoRef()
    {
        String body = pkt("\0 refs/tags/v9.9.9\n") + pkt(sha(2) + " refs/tags/v1.0.0\n") + "0000";
        assertEquals(List.of("v1.0.0"), GitRefs.parseTags(body.getBytes(StandardCharsets.UTF_8)));
    }


    /** A suffix that is a prefix of the other is the older one. */
    @Test
    void aSuffixThatIsAPrefixOfTheOtherIsOlder()
    {
        List<String> tags = new ArrayList<>(
                List.of("v1.0.0-rc", "v1.0.0-rc1", "v2.0.0-rc1", "v2.0.0-rc"));
        tags.sort(GitRefs.NEWEST_FIRST);
        assertEquals(List.of("v2.0.0-rc1", "v2.0.0-rc", "v1.0.0-rc1", "v1.0.0-rc"), tags);
    }


    /**
     * A request the server breaks off (it closes the connection without an answer) fails naming the
     * advertisement URL and the client's own reason.
     */
    @Test
    void aConnectionClosedWithoutAnAnswerFailsWithTheClientsReason() throws IOException
    {
        URI repo = serve(HttpExchange::close);
        IOException e = assertThrows(IOException.class,
                () -> GitRefs.fetchTags(repo, Duration.ofSeconds(10)));

        assertTrue(e.getCause() instanceof ExecutionException, String.valueOf(e.getCause()));
        Throwable reason = e.getCause().getCause();
        assertEquals("tag listing failed for " + repo + "/info/refs?service=git-upload-pack: "
                + reason.getMessage(), e.getMessage());
    }


    /** An interrupted caller gets an InterruptedIOException and keeps its interrupt status. */
    @Test
    void anInterruptedCallerKeepsItsInterruptStatus() throws IOException
    {
        URI repo = serve(x -> answer(x, ADVERTISEMENT_TYPE, advertisement()));
        Thread.currentThread().interrupt();
        try
        {
            assertThrows(java.io.InterruptedIOException.class,
                    () -> GitRefs.fetchTags(repo, Duration.ofSeconds(10)));
            assertTrue(Thread.currentThread().isInterrupted(), "the interrupt status is restored");
        }
        finally
        {
            Thread.interrupted();
        }
    }
}
