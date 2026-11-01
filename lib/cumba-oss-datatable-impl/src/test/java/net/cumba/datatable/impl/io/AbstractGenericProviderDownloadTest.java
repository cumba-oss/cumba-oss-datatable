package net.cumba.datatable.impl.io;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Tests for {@link AbstractGenericProvider#downloadToFile}: content is copied byte-exactly, the
 * temp-file variant carries the source extension and is readable by its owner only, and a failing
 * download raises IOException without leaving its temp file behind.
 */
class AbstractGenericProviderDownloadTest
{

    private static class Probe extends AbstractGenericProvider<String>
    {

        @Override
        public String provide(java.net.URI aUri, net.cumba.datatable.io.FileInfo aFileInfo)
        {
            return null;
        }
    }

    @TempDir
    Path tmp;

    /** The loopback servers a test started; stopped after each test. */
    private final List<HttpServer> servers = new ArrayList<>();

    @AfterEach
    void stopServers()
    {
        servers.forEach(s -> s.stop(0));
        servers.clear();
    }


    @Test
    void downloadCopiesTheContentExactly() throws IOException
    {
        byte[] payload = new byte[300_000];
        for (int i = 0; i < payload.length; i++)
        {
            payload[i] = (byte) (i * 31);
        }
        Path src = tmp.resolve("data.bin");
        Files.write(src, payload);

        Probe probe = new Probe();
        File out = tmp.resolve("out.bin").toFile();
        probe.downloadToFile(src.toUri(), out, 4096);
        assertArrayEquals(payload, Files.readAllBytes(out.toPath()));
    }


    @Test
    void tempFileVariantDownloadsAndKeepsTheExtension() throws IOException
    {
        Path src = tmp.resolve("table.csv");
        Files.writeString(src, "A,B\n1,2\n");

        Probe probe = new Probe();
        File out = probe.downloadToFile(src.toUri());
        try
        {
            assertNotNull(out);
            assertTrue(out.getName().endsWith(".csv"), out.getName());
            assertArrayEquals(Files.readAllBytes(src), Files.readAllBytes(out.toPath()));
        }
        finally
        {
            Files.deleteIfExists(out.toPath());
        }
    }


    /** The downloaded temp file is created owner-only (0600), not with the umask's permissions. */
    @Test
    void tempFileVariantIsReadableByItsOwnerOnly() throws IOException
    {
        assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "POSIX file permissions only");
        Path src = tmp.resolve("table.csv");
        Files.writeString(src, "A,B\n1,2\n");

        File out = new Probe().downloadToFile(src.toUri());
        try
        {
            assertEquals(PosixFilePermissions.fromString("rw-------"),
                    Files.getPosixFilePermissions(out.toPath()));
        }
        finally
        {
            Files.deleteIfExists(out.toPath());
        }
    }


    /**
     * A file opened from inside a zip keeps its extension. For an opaque {@code jar:} URI
     * {@code getPath()} is null, and the temp file used to get no extension at all, so no
     * {@code FileInfo} pattern could match it (see {@code PLAN-jar-url-stream-cache}, D4).
     */
    @Test
    void aZipEntryKeepsItsExtensionAndContent() throws IOException
    {
        Path zip = tmp.resolve("bundle.zip");
        try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(
                Files.newOutputStream(zip)))
        {
            zos.putNextEntry(new java.util.zip.ZipEntry("dir/table.csv"));
            zos.write("A,B\n1,2\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        File out = new Probe()
                .downloadToFile(java.net.URI.create("jar:" + zip.toUri() + "!/dir/table.csv"));
        try
        {
            assertTrue(out.getName().endsWith(".csv"), out.getName());
            assertArrayEquals("A,B\n1,2\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    Files.readAllBytes(out.toPath()));
        }
        finally
        {
            Files.deleteIfExists(out.toPath());
        }
    }


    /**
     * A source without an extension yields a temp file without one. The extension used to be taken
     * from the whole path with {@code getAfterLast(path, '.')}, which answers the WHOLE path when
     * there is no dot — a "suffix" full of path separators.
     */
    @Test
    void aSourceWithoutAnExtensionGetsNoSuffix() throws IOException
    {
        Path src = tmp.resolve("noextension");
        Files.writeString(src, "x");

        File out = new Probe().downloadToFile(src.toUri());
        try
        {
            assertTrue(out.getName().startsWith("temp_cumba"), out.getName());
            assertEquals(false, out.getName().contains("."), out.getName());
        }
        finally
        {
            Files.deleteIfExists(out.toPath());
        }
    }


    /**
     * Only a plausible extension becomes the suffix. A name ending in a dot, or with characters
     * after the last dot that a temp-file name cannot carry (a decoded NUL, a backslash, the
     * characters Windows reserves), yields no suffix instead of making {@code createTempFile} throw
     * an unchecked {@code IllegalArgumentException} out of a method declared
     * {@code throws IOException}.
     */
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings =
    {
            "data.", "a.c%00sv", "a.b%5Cc", "a.c%3Fsv"
    })
    void anImplausibleExtensionGivesNoSuffix(String aName) throws IOException
    {
        java.net.URI uri = tmp.toUri().resolve(aName);
        Probe probe = new Probe()
        {

            @Override
            protected void downloadToFile(java.net.URI aUri, File aFile, int aBufferSize)
            {
                // the download itself is not under test; only the temp file's name is
            }
        };

        File out = probe.downloadToFile(uri);
        try
        {
            assertTrue(out.getName().startsWith("temp_cumba"), out.getName());
            assertEquals(false, out.getName().contains("."), out.getName());
        }
        finally
        {
            Files.deleteIfExists(out.toPath());
        }
    }


    /**
     * A missing source raises IOException, and the temp file the download had already created is
     * deleted. The probe records the very file the real copy was asked to fill, so the check names
     * that file rather than scanning a temp directory other processes also write to.
     */
    @Test
    void missingSourceRaisesIoException()
    {
        File[] target = new File[1];
        Probe probe = new Probe()
        {

            @Override
            protected void downloadToFile(java.net.URI aUri, File aFile, int aBufferSize)
                throws IOException
            {
                target[0] = aFile;
                super.downloadToFile(aUri, aFile, aBufferSize);
            }
        };
        assertThrows(IOException.class,
                () -> probe.downloadToFile(tmp.resolve("absent.bin").toUri()));
        assertNotNull(target[0], "the temp-file variant reached the copy");
        assertTrue(target[0].getName().startsWith("temp_cumba"), target[0].getName());
        assertFalse(target[0].exists(), "the failed download left its temp file behind");
    }


    /**
     * A file served with {@code Content-Encoding: gzip} (a gz-only file on the test-data host,
     * PLAN-testdata-hosting-gzip B3) is stored DECODED: the temp file holds the original bytes, so
     * {@code dataset_size}, taken from that file, is the uncompressed size. The server sends the
     * header unconditionally, whatever the request asked for.
     */
    @Test
    void aGzipEncodedDownloadIsStoredDecoded() throws IOException
    {
        byte[] original = paddedXpt();
        File out = new Probe().downloadToFile(serve(gzip(original), true));
        try
        {
            assertTrue(out.getName().endsWith(".xpt"), out.getName());
            assertEquals(original.length, out.length(), "the uncompressed size");
            assertArrayEquals(original, Files.readAllBytes(out.toPath()));
        }
        finally
        {
            Files.deleteIfExists(out.toPath());
        }
    }


    /**
     * Sensitivity arm of {@link #aGzipEncodedDownloadIsStoredDecoded()}: the same gzip bytes sent
     * WITHOUT the header are a file that happens to be gzip, and are stored raw.
     */
    @Test
    void theSameBytesWithoutTheHeaderAreStoredRaw() throws IOException
    {
        byte[] gzipped = gzip(paddedXpt());
        File out = new Probe().downloadToFile(serve(gzipped, false));
        try
        {
            assertArrayEquals(gzipped, Files.readAllBytes(out.toPath()));
        }
        finally
        {
            Files.deleteIfExists(out.toPath());
        }
    }


    /** 64 KiB shaped like a transport file: an 80-byte header record, then blank padding. */
    private static byte[] paddedXpt()
    {
        byte[] bytes = new byte[64 * 1024];
        Arrays.fill(bytes, (byte) ' ');
        byte[] header = "HEADER RECORD*******LIBRARY HEADER RECORD!!!!!!!000000000000000000000000000000"
                .getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(header, 0, bytes, 0, header.length);
        return bytes;
    }


    private static byte[] gzip(byte[] aBytes) throws IOException
    {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(buffer))
        {
            gz.write(aBytes);
        }
        return buffer.toByteArray();
    }


    /**
     * Serves {@code aBody} as {@code /t.xpt} on loopback until the test ends; with
     * {@code aGzipHeader} the response carries {@code Content-Encoding: gzip}. The bind address and
     * the URI's host come from the same object, so an IPv6-only loopback cannot split them.
     */
    private URI serve(byte[] aBody, boolean aGzipHeader) throws IOException
    {
        InetAddress loopback = InetAddress.getLoopbackAddress();
        HttpServer server = HttpServer.create(new InetSocketAddress(loopback, 0), 0);
        server.createContext("/t.xpt", exchange ->
        {
            if (aGzipHeader)
            {
                exchange.getResponseHeaders().add("Content-Encoding", "gzip");
            }
            exchange.sendResponseHeaders(200, aBody.length);
            try (OutputStream os = exchange.getResponseBody())
            {
                os.write(aBody);
            }
        });
        server.start();
        servers.add(server);
        String host = loopback.getHostAddress().contains(":")
                ? "[" + loopback.getHostAddress() + "]"
                : loopback.getHostAddress();
        return URI.create("http://" + host + ":" + server.getAddress().getPort() + "/t.xpt");
    }
}
