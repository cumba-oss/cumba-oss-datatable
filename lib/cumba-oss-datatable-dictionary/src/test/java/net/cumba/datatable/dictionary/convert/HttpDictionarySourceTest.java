package net.cumba.datatable.dictionary.convert;

// OSS-IDENTITY datatable-dictionary: byte-identical in cumba-datatable and cumba-oss-datatable.
// Edit in cumba-datatable, then copy; check_oss_identity.py fails on any divergence.

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import net.cumba.datatable.dictionary.convert.HttpDictionarySource.Download;
import net.cumba.datatable.dictionary.convert.HttpDictionarySource.DownloadLimits;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link HttpDictionarySource} against a real HTTP server on loopback, serving the shapes the three
 * credential-free authorities actually serve — including NCI EVS's defining quirk, the
 * single-page-app shell answered with HTTP 200 for any unmatched path, and precisionFDA's 308
 * redirect. Nothing here touches the public internet.
 */
class HttpDictionarySourceTest
{

    /** Roughly the real EVS shell: HTTP 200, {@code text/html}, ~2.9 KB of app scaffold. */
    private static final byte[] SPA_SHELL = ("<!doctype html>\n<html lang=\"en\">\n<head>"
            + "<title>NCI EVS</title></head>\n<body><div id=\"root\"></div>"
            + "<script src=\"/static/js/main.js\"></script></body></html>\n" + "<!-- "
            + "x".repeat(2700) + " -->\n").getBytes(StandardCharsets.UTF_8);

    private static final String MEDRT_TXT = "Cyclooxygenase Inhibitors [MoA]\tN0000000160\tMED-RT\n"
            + "1-Compartment [PK]\tN0000170948\tMED-RT\n";

    private static final String SEND_TERMINOLOGY = String.join("\n",
            "Code\tCodelist Code\tCodelist Extensible (Yes/No)\tCodelist Name"
                    + "\tCDISC Submission Value\tCDISC Synonym(s)\tCDISC Definition"
                    + "\tNCI Preferred Term",
            "C88025\t\tNo\tNeoplasm Type\tNEOPLASM\t\tThe codelist itself\tNeoplasm",
            "C3677\tC88025\tNo\tNeoplasm Type\tADENOMA, BENIGN\t\tA benign one\tAdenoma",
            "C3678\tC88025\tNo\tNeoplasm Type\tADENOMA, MALIGNANT\t\tA malignant one\tAdenoma", "")
            + "\n";

    private static final String DATE_STAMP = "SEND Terminology 2026-03-27\n";

    private static final String UNII_RECORDS = "UNII\tDISPLAY_NAME\tMF\tINCHIKEY\n"
            + "R16CO5Y76E\tASPIRIN\tC9H8O4\tBSYNRYMUTXBXSQ\n"
            + "H4L5F6D7S8\tSODIUM CHLORIDE\tClNa\t\n";

    private static final String HGNC_SET = "hgnc_id\tsymbol\tstatus\talias_symbol\tdate_modified\n"
            + "HGNC:3430\tERBB2\tApproved\t\"NEU|HER2\"\t2023-01-20\n"
            + "HGNC:27622\tFRRS1\tApproved\t\t2026-10-23\n";

    private HttpServer server;

    private String baseUri;

    /** Path (decoded) &rarr; [content-type, body]; anything unmatched gets the SPA shell. */
    private final Map<String, byte[]> files = new LinkedHashMap<>();

    private final Map<String, String> contentTypes = new LinkedHashMap<>();

    private byte[] dtsZip = new byte[0];

    private byte[] uniiZip = new byte[0];

    /** Holds a stalling handler until the test ends. */
    private final CountDownLatch release = new CountDownLatch(1);

    @BeforeEach
    void startServer() throws IOException
    {
        dtsZip = zip(Map.of("MEDRT_2026/MEDRT_Release_Notes_20260706.txt",
                "2026.07.06\nRelease notes.\n", "MEDRT_2026/Core_MEDRT_20260706_DTS.xml",
                "<terminology><namespace><version>2026.07.06</version></namespace></terminology>",
                "MEDRT_2026/unrelated.bin", "not wanted"));
        uniiZip = zip(Map.of("UNII_Records_4Aug2026.txt", UNII_RECORDS));

        files.clear();
        contentTypes.clear();
        serve("/ftp1/MED-RT/MEDRT.txt", "text/plain", MEDRT_TXT.getBytes(StandardCharsets.UTF_8));
        serve("/ftp1/MED-RT/Core_MEDRT_DTS.zip", "application/zip", dtsZip);
        serve("/ftp1/CDISC/SEND/SEND Terminology.txt", "text/plain",
                SEND_TERMINOLOGY.getBytes(StandardCharsets.UTF_8));
        serve("/ftp1/CDISC/SEND/SEND Publication Date Stamp.txt", "text/plain",
                DATE_STAMP.getBytes(StandardCharsets.UTF_8));
        serve("/gateway/UNII_Data.zip", "application/zip", uniiZip);
        serve("/public-download-files/hgnc/tsv/tsv/hgnc_complete_set.txt", "text/plain",
                HGNC_SET.getBytes(StandardCharsets.UTF_8));

        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::dispatch);
        server.createContext("/uniisearch/", this::redirectToGateway);
        server.start();
        baseUri = "http://" + InetAddress.getLoopbackAddress().getHostAddress() + ":"
                + server.getAddress().getPort();
    }


    @AfterEach
    void stopServer()
    {
        release.countDown();
        server.stop(0);
    }


    private void serve(String aPath, String aContentType, byte[] aBody)
    {
        files.put(aPath, aBody);
        contentTypes.put(aPath, aContentType);
    }


    /** Serves the registered file — or, exactly like NCI EVS, the SPA shell with HTTP 200. */
    private void dispatch(HttpExchange aExchange) throws IOException
    {
        String path = aExchange.getRequestURI().getPath();
        byte[] body = files.get(path);
        String contentType = body == null ? "text/html" : contentTypes.get(path);
        byte[] payload = body == null ? SPA_SHELL : body;
        aExchange.getResponseHeaders().set("Content-Type", contentType);
        aExchange.sendResponseHeaders(200, payload.length);
        try (OutputStream out = aExchange.getResponseBody())
        {
            out.write(payload);
        }
    }


    /** precisionFDA's shape: the stable URL 308-redirects to an API-gateway URL. */
    private void redirectToGateway(HttpExchange aExchange) throws IOException
    {
        aExchange.getResponseHeaders().set("Location", baseUri + "/gateway/UNII_Data.zip");
        aExchange.sendResponseHeaders(308, -1);
        aExchange.close();
    }


    private static byte[] zip(Map<String, String> aEntries) throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes))
        {
            for (Map.Entry<String, String> e : aEntries.entrySet())
            {
                out.putNextEntry(new ZipEntry(e.getKey()));
                out.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }


    /**
     * A zip of STORED entries: unlike a DEFLATED one, whose local header says {@code -1}, each
     * entry declares its size up front — the shape the size checks read before copying.
     */
    private static byte[] storedZip(Map<String, String> aEntries) throws IOException
    {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes))
        {
            for (Map.Entry<String, String> e : aEntries.entrySet())
            {
                byte[] data = e.getValue().getBytes(StandardCharsets.UTF_8);
                java.util.zip.CRC32 crc = new java.util.zip.CRC32();
                crc.update(data);
                ZipEntry entry = new ZipEntry(e.getKey());
                entry.setMethod(ZipEntry.STORED);
                entry.setSize(data.length);
                entry.setCompressedSize(data.length);
                entry.setCrc(crc.getValue());
                out.putNextEntry(entry);
                out.write(data);
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }


    private static String sha256(byte[] aBytes)
    {
        try
        {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(aBytes));
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------
    // The three real sources, end to end against the stub authorities
    // ------------------------------------------------------------------


    /** MED-RT: flat file plus the DTS zip, whose version sources are extracted beside it. */
    @Test
    void medRtDownloadYieldsAConvertibleLayout() throws IOException
    {
        try (HttpDictionarySource source = HttpDictionarySource.medRt(baseUri + "/ftp1/"))
        {
            Path dir = source.resolve();

            assertEquals(MEDRT_TXT, Files.readString(dir.resolve("MEDRT.txt")));
            assertTrue(Files.isRegularFile(dir.resolve("MEDRT_Release_Notes_20260706.txt")),
                    "the release notes are extracted, flattened, beside the flat file");
            assertTrue(Files.isRegularFile(dir.resolve("Core_MEDRT_20260706_DTS.xml")));
            assertFalse(Files.exists(dir.resolve("unrelated.bin")),
                    "unwanted zip entries are not extracted");
            assertEquals("2026.07.06", new MedRtConverter().versionOf(dir),
                    "the converter must find a real version in the downloaded layout");

            List<DictionarySource.Artefact> artefacts = source.artefacts();
            assertEquals(2, artefacts.size());
            assertEquals(sha256(MEDRT_TXT.getBytes(StandardCharsets.UTF_8)),
                    artefacts.get(0).sha256(), "the SHA-256 is of the raw bytes as fetched");
            assertEquals(sha256(dtsZip), artefacts.get(1).sha256(),
                    "for a zip, of the zip itself, not its entries");
            assertTrue(source.provenance().contains("/ftp1/MED-RT/MEDRT.txt"), source.provenance());
        }
    }


    /**
     * Task 4, end to end: the neoplasm acquisition fetches the publication date stamp too, so an
     * install from the fetched layout yields a real version instead of being skipped — the Phase 3
     * finding this phase must not repeat.
     */
    @Test
    void aNeoplasmInstallFromTheFetchedLayoutHasARealVersion(@TempDir Path store) throws IOException
    {
        DictionaryInstaller installer = new DictionaryInstaller(store);

        String version = installer.install(HttpDictionarySource.neoplasm(baseUri + "/ftp1/"),
                new NeoplasmConverter(), "notice", false);

        assertEquals("2026-03-27", version,
                "the version must come from the fetched date stamp, never be empty: "
                        + installer.getReport().getSkipped());
        assertTrue(Files.isRegularFile(
                store.resolve("neoplasm").resolve("2026-03-27").resolve("neoplasm.json")));
        String sources = Files.readString(store.resolve(DictionaryInstaller.SOURCES_FILE));
        assertTrue(sources.contains("## neoplasm"), sources);
        assertTrue(sources.contains(sha256(SEND_TERMINOLOGY.getBytes(StandardCharsets.UTF_8))),
                "SOURCES.md must carry the raw artefact's SHA-256: " + sources);
        assertTrue(sources.contains("SEND%20Publication%20Date%20Stamp.txt"),
                "and the date stamp's URL: " + sources);
    }


    /** precisionFDA's 308 redirect is followed, and the records file extracted from the zip. */
    @Test
    void uniiRedirectIsFollowedAndTheZipExtracted() throws IOException
    {
        try (HttpDictionarySource source = HttpDictionarySource
                .unii(baseUri + "/uniisearch/archive/latest/UNII_Data.zip"))
        {
            Path dir = source.resolve();

            assertEquals(UNII_RECORDS, Files.readString(dir.resolve("UNII_Records_4Aug2026.txt")));
            assertEquals("4Aug2026", new UniiConverter().versionOf(dir));
            assertEquals(1, source.artefacts().size());
            assertEquals(sha256(uniiZip), source.artefacts().get(0).sha256());
        }
    }


    /** G-355: the HGNC complete set is one plain file; its content carries the version. */
    @Test
    void hgncDownloadYieldsAConvertibleLayout() throws IOException
    {
        try (HttpDictionarySource source = HttpDictionarySource
                .hgnc(baseUri + "/public-download-files/hgnc/tsv/tsv/hgnc_complete_set.txt"))
        {
            Path dir = source.resolve();

            assertEquals(HGNC_SET, Files.readString(dir.resolve("hgnc_complete_set.txt")));
            assertEquals("2026-10-23", new HgncConverter().versionOf(dir));
            assertEquals(2, new HgncConverter().convert(dir).path("levels").path("HGNC").size());
            assertEquals(1, source.artefacts().size());
            assertEquals(sha256(HGNC_SET.getBytes(StandardCharsets.UTF_8)),
                    source.artefacts().get(0).sha256());
        }
    }


    /** The production URL: genenames.org's public bucket (the EBI FTP path answers 404). */
    @Test
    void theDefaultHgncUrlIsThePublicBucket() throws IOException
    {
        assertEquals("https://storage.googleapis.com/public-download-files/hgnc/tsv/tsv/"
                + "hgnc_complete_set.txt", HttpDictionarySource.DEFAULT_HGNC_URL);
        try (HttpDictionarySource source = HttpDictionarySource
                .hgnc(HttpDictionarySource.DEFAULT_HGNC_URL))
        {
            assertEquals(HttpDictionarySource.DEFAULT_HGNC_URL, source.provenance());
        }
    }

    // ------------------------------------------------------------------
    // The SPA shell is an error, never content
    // ------------------------------------------------------------------


    /** A 200 {@code text/html} response where a data file was expected means "does not exist". */
    @Test
    void theSpaShellIsRejectedAsMissingFileNotSavedAsContent() throws IOException
    {
        files.remove("/ftp1/CDISC/SEND/SEND Publication Date Stamp.txt");

        try (HttpDictionarySource source = HttpDictionarySource.neoplasm(baseUri + "/ftp1/"))
        {
            IOException thrown = assertThrows(IOException.class, source::resolve);
            assertTrue(thrown.getMessage().contains("does not exist"), thrown.getMessage());
            assertTrue(thrown.getMessage().contains("Date%20Stamp"), thrown.getMessage());
        }
    }


    /** The shell is caught by the byte sniff even when the server mislabels its content type. */
    @Test
    void aMislabeledHtmlShellIsStillRejected() throws IOException
    {
        serve("/ftp1/MED-RT/MEDRT.txt", "text/plain", SPA_SHELL);

        try (HttpDictionarySource source = HttpDictionarySource.medRt(baseUri + "/ftp1/"))
        {
            IOException thrown = assertThrows(IOException.class, source::resolve);
            assertTrue(thrown.getMessage().contains("HTML page"), thrown.getMessage());
        }
    }


    @Test
    void aNonOkStatusIsAnError() throws IOException
    {
        server.createContext("/gone", exchange ->
        {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        try (HttpDictionarySource source = new HttpDictionarySource("test",
                List.of(new Download(baseUri + "/gone", "gone.txt", false, List.of())),
                DownloadLimits.defaults()))
        {
            IOException thrown = assertThrows(IOException.class, source::resolve);
            assertTrue(thrown.getMessage().contains("HTTP 404"), thrown.getMessage());
        }
    }


    /**
     * A server that sends the head and a few bytes, then nothing (W36): the download fails within
     * the body stall naming the URL - the sniff's read is bounded too, it is the one that stalls
     * here - and leaves no partial file.
     */
    @Test
    void aBodyThatStallsFailsWithinTheStallNamingTheUrl() throws IOException
    {
        server.createContext("/stall", exchange ->
        {
            exchange.getResponseHeaders().add("Content-Type", "text/plain");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody())
            {
                out.write("Code\t".getBytes(StandardCharsets.UTF_8));
                out.flush();
                release.await(60, TimeUnit.SECONDS);
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        });
        String url = baseUri + "/stall";
        try (HttpDictionarySource source = new HttpDictionarySource("test",
                List.of(new Download(url, "stall.txt", false, List.of())),
                DownloadLimits.defaults(), Duration.ofMillis(500)))
        {
            long start = System.nanoTime();
            SocketTimeoutException thrown = assertTimeoutPreemptively(Duration.ofSeconds(20),
                    () -> assertThrows(SocketTimeoutException.class, source::resolve));
            assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(15),
                    "ended by the stall bound, not by a timeout of the request");
            assertTrue(thrown.getMessage().contains(url), thrown.getMessage());
            assertTrue(thrown.getMessage().contains("500 ms"), thrown.getMessage());
            assertTrue(source.artefacts().isEmpty(), "nothing was downloaded");
        }
    }


    /** A body slower than the stall in all but never silent for as long is not cut (W36). */
    @Test
    void aSlowBodyThatKeepsMovingIsNotCut() throws IOException
    {
        byte[] body = HGNC_SET.repeat(40).getBytes(StandardCharsets.UTF_8);
        server.createContext("/slow", exchange ->
        {
            exchange.getResponseHeaders().add("Content-Type", "text/plain");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody())
            {
                int chunk = body.length / 10 + 1;
                for (int off = 0; off < body.length; off += chunk)
                {
                    Thread.sleep(100);
                    out.write(body, off, Math.min(chunk, body.length - off));
                    out.flush();
                }
            }
            catch (InterruptedException e)
            {
                Thread.currentThread().interrupt();
            }
        });
        try (HttpDictionarySource source = new HttpDictionarySource("test",
                List.of(new Download(baseUri + "/slow", "slow.txt", false, List.of())),
                DownloadLimits.defaults(), Duration.ofMillis(500)))
        {
            long start = System.nanoTime();
            Path layout = source.resolve();
            assertTrue(System.nanoTime() - start > TimeUnit.MILLISECONDS.toNanos(500),
                    "the whole download took longer than the stall");
            assertEquals(body.length, Files.size(layout.resolve("slow.txt")));
        }
    }


    @Test
    void aZeroBodyStallIsRefused()
    {
        List<Download> one = List.of(new Download(baseUri + "/x", "x.txt", false, List.of()));
        DownloadLimits limits = DownloadLimits.defaults();
        assertThrows(IllegalArgumentException.class,
                () -> new HttpDictionarySource("test", one, limits, Duration.ZERO));
    }


    /** A "zip" without the PK signature is refused before any extraction is attempted. */
    @Test
    void aNonZipServedAsAZipIsRefused() throws IOException
    {
        serve("/ftp1/MED-RT/Core_MEDRT_DTS.zip", "application/zip",
                "junk that is not a zip".getBytes(StandardCharsets.UTF_8));

        try (HttpDictionarySource source = HttpDictionarySource.medRt(baseUri + "/ftp1/"))
        {
            IOException thrown = assertThrows(IOException.class, source::resolve);
            assertTrue(thrown.getMessage().contains("not a zip archive"), thrown.getMessage());
        }
    }


    /** A zip that carries none of the wanted entries is an error, not a silent success. */
    @Test
    void aZipWithoutTheWantedEntriesIsAnError() throws IOException
    {
        serve("/ftp1/MED-RT/Core_MEDRT_DTS.zip", "application/zip",
                zip(Map.of("something/else.txt", "irrelevant")));

        try (HttpDictionarySource source = HttpDictionarySource.medRt(baseUri + "/ftp1/"))
        {
            IOException thrown = assertThrows(IOException.class, source::resolve);
            assertTrue(thrown.getMessage().contains("no entries matching"), thrown.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Limits — exercised at kilobyte scale, exactly why they are injectable
    // ------------------------------------------------------------------


    @Test
    void anOversizedArtefactIsRefusedMidDownload() throws IOException
    {
        try (HttpDictionarySource source = new HttpDictionarySource("test", List.of(
                new Download(baseUri + "/ftp1/MED-RT/MEDRT.txt", "MEDRT.txt", false, List.of())),
                new DownloadLimits(16, 1024, 1024, 100, 1024)))
        {
            IOException thrown = assertThrows(IOException.class, source::resolve);
            assertTrue(thrown.getMessage().contains("exceeds 16 bytes"), thrown.getMessage());
        }
    }


    @Test
    void anOversizedZipEntryIsRefused() throws IOException
    {
        try (HttpDictionarySource source = new HttpDictionarySource("test",
                List.of(new Download(baseUri + "/gateway/UNII_Data.zip", "UNII_Data.zip", true,
                        List.of("UNII_Records_*.txt"))),
                new DownloadLimits(1024 * 1024, 16, 1024 * 1024, 100, 1024)))
        {
            IOException thrown = assertThrows(IOException.class, source::resolve);
            assertTrue(thrown.getMessage().contains("exceeds 16 bytes"), thrown.getMessage());
        }
    }


    @Test
    void aZipBombTripsTheCompressionRatioGuard() throws IOException
    {
        // 4 MB of zeroes compresses to ~4 KB — an expansion far beyond 2:1 once past the
        // 1 KB grace, tripping the guard while everything stays kilobyte-scale on the wire.
        byte[] zeroes = new byte[4 * 1024 * 1024];
        serve("/gateway/UNII_Data.zip", "application/zip",
                zip(Map.of("UNII_Records_bomb.txt", new String(zeroes, StandardCharsets.UTF_8))));

        try (HttpDictionarySource source = new HttpDictionarySource("test",
                List.of(new Download(baseUri + "/gateway/UNII_Data.zip", "UNII_Data.zip", true,
                        List.of("UNII_Records_*.txt"))),
                new DownloadLimits(64L * 1024 * 1024, 64L * 1024 * 1024, 64L * 1024 * 1024, 2,
                        1024)))
        {
            IOException thrown = assertThrows(IOException.class, source::resolve);
            assertTrue(thrown.getMessage().contains("expands more than 2:1"), thrown.getMessage());
        }
    }


    /** The overflow pinning shared with the pickle source: a huge ratio saturates, never wraps. */
    @Test
    void ratioAllowanceSaturatesInsteadOfWrapping()
    {
        assertEquals(Long.MAX_VALUE,
                HttpDictionarySource.ratioAllowance(Long.MAX_VALUE, 1_000_003L));
        assertEquals(200L, HttpDictionarySource.ratioAllowance(100L, 2L));
    }

    // ------------------------------------------------------------------
    // close() — only what this source created
    // ------------------------------------------------------------------


    @Test
    void closeRemovesTheDirectoryItCreatedAndNothingElse(@TempDir Path unrelated) throws IOException
    {
        Path bystander = Files.writeString(unrelated.resolve("bystander.txt"), "untouched");
        try (HttpDictionarySource source = HttpDictionarySource.neoplasm(baseUri + "/ftp1/"))
        {
            Path dir = source.resolve();
            assertTrue(Files.isDirectory(dir));

            source.close();

            assertFalse(Files.exists(dir), "the temp directory this source created is removed");
            assertTrue(Files.exists(bystander), "and nothing else is touched");
            source.close(); // a second close is a no-op, not an error
        }
    }


    @Test
    void closeBeforeResolveDeletesNothing() throws IOException
    {
        try (HttpDictionarySource source = HttpDictionarySource.medRt(baseUri + "/ftp1/"))
        {
            source.close();
            // Nothing was fetched, so there is nothing recorded and nothing to delete...
            assertTrue(source.artefacts().isEmpty(), "close() before resolve() fetches nothing");
            // ...and a second close stays a no-op, not an error.
            assertDoesNotThrow(source::close);
        }
    }

    // ------------------------------------------------------------------
    // Construction contracts
    // ------------------------------------------------------------------


    @Test
    void aDownloadFileNameMustBePlain()
    {
        assertThrows(IllegalArgumentException.class,
                () -> new Download("https://x/y", "../escape.txt", false, List.of()));
    }


    @Test
    void anUnzippedDownloadMustNameItsWantedEntries()
    {
        assertThrows(IllegalArgumentException.class,
                () -> new Download("https://x/y.zip", "y.zip", true, List.of()));
    }


    @Test
    void limitsMustBePositive()
    {
        assertThrows(IllegalArgumentException.class, () -> new DownloadLimits(0, 1, 1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new DownloadLimits(1, 0, 1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new DownloadLimits(1, 1, -1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new DownloadLimits(1, 1, 1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new DownloadLimits(1, 1, 1, 1, 0));
        assertEquals(1L, new DownloadLimits(1, 1, 1, 1, 1).compressionRatioGraceBytes());
    }

    // ------------------------------------------------------------------
    // Limits are inclusive: exactly at a cap passes, one byte over refuses
    // ------------------------------------------------------------------


    private HttpDictionarySource zipSource(DownloadLimits aLimits)
    {
        return new HttpDictionarySource("test",
                List.of(new Download(baseUri + "/gateway/UNII_Data.zip", "UNII_Data.zip", true,
                        List.of("UNII_Records_*.txt"))),
                aLimits);
    }


    @Test
    void anArtefactOfExactlyTheCapIsAccepted() throws IOException
    {
        byte[] body = "exactly sixteen!".getBytes(StandardCharsets.UTF_8);
        serve("/ftp1/MED-RT/exact.txt", "text/plain", body);
        try (HttpDictionarySource source = new HttpDictionarySource("test", List.of(
                new Download(baseUri + "/ftp1/MED-RT/exact.txt", "exact.txt", false, List.of())),
                new DownloadLimits(body.length, 1024, 1024, 100, 1024)))
        {
            Path dir = source.resolve();
            assertEquals(body.length, Files.size(dir.resolve("exact.txt")));
        }
    }


    @Test
    void anEntryOfExactlyTheEntryAndTotalCapIsAccepted() throws IOException
    {
        String content = "0123456789abcdef0123456789abcdef"; // 32 bytes
        serve("/gateway/UNII_Data.zip", "application/zip",
                zip(Map.of("UNII_Records_x.txt", content)));
        try (HttpDictionarySource source = zipSource(
                new DownloadLimits(1024 * 1024, 32, 32, 100, 1024 * 1024)))
        {
            assertEquals(32, Files.size(source.resolve().resolve("UNII_Records_x.txt")));
        }
        try (HttpDictionarySource source = zipSource(
                new DownloadLimits(1024 * 1024, 31, 1024, 100, 1024 * 1024)))
        {
            assertTrue(assertThrows(IOException.class, source::resolve).getMessage()
                    .contains("exceeds 31 bytes"));
        }
    }


    /** The total cap counts every extracted entry, not each one alone. */
    @Test
    void theTotalCapSumsEveryExtractedEntry() throws IOException
    {
        String sixHundred = "x".repeat(600);
        Map<String, String> two = new LinkedHashMap<>();
        two.put("UNII_Records_a.txt", sixHundred);
        two.put("UNII_Records_b.txt", sixHundred);
        serve("/gateway/UNII_Data.zip", "application/zip", zip(two));
        try (HttpDictionarySource source = zipSource(
                new DownloadLimits(1024 * 1024, 1024, 1000, 1_000_000, 1024 * 1024)))
        {
            assertTrue(assertThrows(IOException.class, source::resolve).getMessage()
                    .contains("would exceed 1000 bytes"));
        }
    }


    /**
     * The ratio guard measures the COMPRESSED bytes actually read: incompressible content past the
     * grace passes a 2:1 cap; highly compressible content at exactly the grace passes too (the
     * grace is inclusive).
     */
    @Test
    void theRatioGuardCountsCompressedBytesRead_andTheGraceIsInclusive() throws IOException
    {
        byte[] random = new byte[8 * 1024];
        new Random(7).nextBytes(random);
        String incompressible = HexFormat.of().formatHex(random); // 16 KB of hex digits
        serve("/gateway/UNII_Data.zip", "application/zip",
                zip(Map.of("UNII_Records_r.txt", incompressible)));
        try (HttpDictionarySource source = zipSource(
                new DownloadLimits(1024 * 1024, 1024 * 1024, 1024 * 1024, 4, 1024)))
        {
            assertEquals(incompressible.length(),
                    Files.size(source.resolve().resolve("UNII_Records_r.txt")));
        }

        String zeroes = "0".repeat(1024);
        serve("/gateway/UNII_Data.zip", "application/zip",
                zip(Map.of("UNII_Records_z.txt", zeroes)));
        try (HttpDictionarySource source = zipSource(
                new DownloadLimits(1024 * 1024, 1024 * 1024, 1024 * 1024, 2, 1024)))
        {
            assertEquals(1024, Files.size(source.resolve().resolve("UNII_Records_z.txt")),
                    "1 KB of zeroes expands far beyond 2:1, but stays within the 1 KB grace");
        }
    }

    // ------------------------------------------------------------------
    // Declared sizes (STORED entries), interruption, and the byte count
    // ------------------------------------------------------------------


    /**
     * A STORED entry declares its size: one of exactly the entry cap, and a second of exactly the
     * total that remains, are accepted on their declared sizes; one byte more is refused before a
     * byte is written.
     */
    @Test
    void declaredSizesAreCheckedInclusively() throws IOException
    {
        Map<String, String> two = new LinkedHashMap<>();
        two.put("UNII_Records_a.txt", "0123456789abcdef0123456789abcdef"); // 32 bytes
        two.put("UNII_Records_b.txt", "0123456789abcdef"); // 16 bytes
        serve("/gateway/UNII_Data.zip", "application/zip", storedZip(two));
        try (HttpDictionarySource source = zipSource(
                new DownloadLimits(1024 * 1024, 32, 48, 100, 1024 * 1024)))
        {
            Path dir = source.resolve();
            assertEquals(32, Files.size(dir.resolve("UNII_Records_a.txt")));
            assertEquals(16, Files.size(dir.resolve("UNII_Records_b.txt")));
        }
        try (HttpDictionarySource source = zipSource(
                new DownloadLimits(1024 * 1024, 31, 1024, 100, 1024 * 1024)))
        {
            assertTrue(assertThrows(IOException.class, source::resolve).getMessage()
                    .contains("zip entry UNII_Records_a.txt exceeds 31 bytes"));
        }
        try (HttpDictionarySource source = zipSource(
                new DownloadLimits(1024 * 1024, 32, 47, 100, 1024 * 1024)))
        {
            assertTrue(assertThrows(IOException.class, source::resolve).getMessage()
                    .contains("would exceed 47 bytes"));
        }
    }


    /**
     * A fetch on an interrupted thread fails as an {@code IOException} naming the URL — and the
     * thread's interrupt status is restored for its caller, not swallowed.
     */
    @Test
    void anInterruptedFetchFailsAndKeepsTheInterruptStatus() throws IOException
    {
        try (HttpDictionarySource source = HttpDictionarySource.medRt(baseUri + "/ftp1/"))
        {
            IOException thrown;
            boolean stillInterrupted;
            Thread.currentThread().interrupt();
            try
            {
                thrown = assertThrows(IOException.class, source::resolve);
            }
            finally
            {
                stillInterrupted = Thread.interrupted();
            }
            assertTrue(stillInterrupted, "the interrupt status is restored");
            assertTrue(thrown.getMessage().contains("interrupted while fetching"),
                    thrown.getMessage());
            assertTrue(thrown.getMessage().contains("/ftp1/MED-RT/MEDRT.txt"), thrown.getMessage());
        }
    }


    /**
     * The zip-bomb guard's byte count sees every byte pulled through the stream, by every read path
     * — single bytes (a zero byte included), bulk reads and skips — and nothing at end of input.
     */
    @Test
    void theCountingStreamCountsEveryPulledByteByEveryPath() throws IOException
    {
        try (HttpDictionarySource.CountingInputStream in = new HttpDictionarySource.CountingInputStream(
                new java.io.ByteArrayInputStream(new byte[]
                {
                        0, 7, 1, 2, 3, 4, 5, 6, 8, 9
                })))
        {
            assertEquals(0, in.read(), "a zero byte is a byte");
            assertEquals(1, in.count());
            assertEquals(7, in.read());
            assertEquals(2, in.count());
            byte[] buffer = new byte[16];
            assertEquals(3, in.read(buffer, 0, 3));
            assertEquals(5, in.count());
            assertEquals(2, in.skip(2));
            assertEquals(7, in.count());
            assertEquals(3, in.read(buffer, 0, 16));
            assertEquals(10, in.count());
            assertEquals(-1, in.read());
            assertEquals(-1, in.read(buffer, 0, 16));
            assertEquals(0, in.skip(5));
            assertEquals(10, in.count(), "end of input adds nothing");
        }
    }


    /**
     * A temporary directory whose files cannot be removed (POSIX: the directory is made read-only,
     * so its files cannot be unlinked) fails {@code close()} with the checked cause — the unchecked
     * wrapper's trace kept as a suppressed exception.
     */
    @Test
    void aCloseThatCannotDeleteRethrowsTheCheckedCause() throws IOException
    {
        try (HttpDictionarySource source = HttpDictionarySource.neoplasm(baseUri + "/ftp1/"))
        {
            Path dir = source.resolve();
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    Files.getFileAttributeView(dir,
                            java.nio.file.attribute.PosixFileAttributeView.class) != null,
                    "no POSIX permission bits on this file system (Windows)");
            org.junit.jupiter.api.Assumptions.assumeFalse(runsAsRoot(dir),
                    "runs as root, which deletes from an r-x folder; CI runs as uid 1000");
            assumeModeBitsStored(dir, "r-x------");
            Files.setPosixFilePermissions(dir,
                    java.nio.file.attribute.PosixFilePermissions.fromString("r-x------"));
            try
            {
                assertEquals("r-x------", java.nio.file.attribute.PosixFilePermissions
                        .toString(Files.getPosixFilePermissions(dir)), "the lock took effect");
                assertFalse(Files.isWritable(dir),
                        "a non-root user must be refused writing an r-x folder");
                IOException thrown = assertThrows(IOException.class, source::close);
                assertTrue(thrown instanceof java.nio.file.AccessDeniedException,
                        thrown.toString());
                assertEquals(1, thrown.getSuppressed().length);
                assertTrue(thrown.getSuppressed()[0] instanceof java.io.UncheckedIOException,
                        thrown.getSuppressed()[0].toString());
            }
            finally
            {
                // the failed close forgot the directory, so the test removes what is left
                Files.setPosixFilePermissions(dir,
                        java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
                try (var walk = Files.walk(dir))
                {
                    for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList())
                    {
                        Files.deleteIfExists(p);
                    }
                }
            }
        }
    }


    /**
     * Whether the build user is root, which bypasses the permission check entirely. The cause is
     * read from the owner of a file the user creates ({@code unix:uid} 0, also under {@code unshare
     * -r}), never from whether a refusal happened.
     *
     * @param aDir
     *            a directory to create the throw-away probe in.
     * @return {@code true} when the build runs as root, so the test cannot deny it anything.
     */
    private static boolean runsAsRoot(Path aDir) throws IOException
    {
        Path probe = Files.createTempFile(aDir, "uid", ".probe");
        try
        {
            return ((Number) Files.getAttribute(probe, "unix:uid")).intValue() == 0;
        }
        finally
        {
            Files.delete(probe);
        }
    }


    /**
     * Skips unless this file system stores mode bits: a throw-away probe file in {@code aDir} is
     * given {@code aMode} and must read it back. The skip depends only on the file system, never on
     * the test's own lock, so a lost lock fails the test instead of skipping it.
     *
     * @param aDir
     *            a directory of the file system under test, to create the probe in.
     * @param aMode
     *            the mode the test locks its target with, e.g. {@code r-x------}.
     */
    private static void assumeModeBitsStored(Path aDir, String aMode) throws IOException
    {
        Path probe = Files.createTempFile(aDir, "mode", ".probe");
        try
        {
            Files.setPosixFilePermissions(probe,
                    java.nio.file.attribute.PosixFilePermissions.fromString(aMode));
            org.junit.jupiter.api.Assumptions.assumeTrue(
                    java.nio.file.attribute.PosixFilePermissions
                            .toString(Files.getPosixFilePermissions(probe)).equals(aMode),
                    "the file system keeps no mode bits (a probe file does not read them back)");
        }
        finally
        {
            Files.setPosixFilePermissions(probe,
                    java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
            Files.delete(probe);
        }
    }


    /**
     * The compression-ratio limit is inclusive: an entry that expands to EXACTLY the allowed ratio
     * of the compressed bytes read so far passes. The exact point is found by replaying the
     * extraction's own byte count over candidate sizes, so the boundary is hit whatever the
     * platform's deflater produces.
     */
    @Test
    void anEntryAtExactlyTheRatioLimitPasses() throws IOException
    {
        int length = 4095;
        long ratio = 0;
        byte[] zip = new byte[0];
        while (ratio == 0 && ++length < 60_000)
        {
            zip = zip(Map.of("UNII_Records_z.txt", "0".repeat(length)));
            ratio = exactRatioInOneRead(zip, length);
        }
        assertTrue(ratio > 1, "some entry size hits the ratio exactly in one read");
        serve("/gateway/UNII_Data.zip", "application/zip", zip);
        try (HttpDictionarySource source = zipSource(
                new DownloadLimits(1024 * 1024, 1024 * 1024, 1024 * 1024, ratio, 1)))
        {
            assertEquals(length, Files.size(source.resolve().resolve("UNII_Records_z.txt")),
                    "exactly " + ratio + ":1 is within the limit");
        }
        try (HttpDictionarySource source = zipSource(
                new DownloadLimits(1024 * 1024, 1024 * 1024, 1024 * 1024, ratio - 1, 1)))
        {
            assertTrue(assertThrows(IOException.class, source::resolve).getMessage()
                    .contains("expands more than " + (ratio - 1) + ":1"));
        }
    }


    /**
     * Replays the extraction's byte count: the ratio of {@code aLength} written bytes to the
     * compressed bytes read when the whole entry arrives in ONE read, or 0 when it does not arrive
     * in one read or the ratio is not a whole number.
     */
    private static long exactRatioInOneRead(byte[] aZip, int aLength) throws IOException
    {
        try (HttpDictionarySource.CountingInputStream counted = new HttpDictionarySource.CountingInputStream(
                new java.io.ByteArrayInputStream(aZip));
                java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(counted))
        {
            in.getNextEntry();
            int firstRead = in.read(new byte[64 * 1024]);
            long compressed = counted.count();
            boolean whole = firstRead == aLength && in.read(new byte[1]) == -1;
            return whole && aLength % compressed == 0 ? aLength / compressed : 0;
        }
    }
}
