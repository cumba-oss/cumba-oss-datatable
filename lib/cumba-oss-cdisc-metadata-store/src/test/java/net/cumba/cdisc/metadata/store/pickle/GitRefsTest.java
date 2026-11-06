package net.cumba.cdisc.metadata.store.pickle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * {@link GitRefs} against a synthetic smart-HTTP advertisement larger than the 64 KiB
 * {@link GitRefDiscovery} reads for {@code HEAD}. The advertisement is generated here, never
 * recorded from a real forge. No network.
 */
class GitRefsTest
{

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
        byte[] body = advertisement();
        List<String> tags = GitRefs.parseTags(GitRefs.readCapped(new ByteArrayInputStream(body),
                GitRefs.MAX_ADVERTISEMENT_BYTES));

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


    @Test
    void aBodyLargerThanTheCapIsRefusedNotTruncated()
    {
        byte[] body = new byte[GitRefs.MAX_ADVERTISEMENT_BYTES + 1];
        IOException e = assertThrows(IOException.class, () -> GitRefs
                .readCapped(new ByteArrayInputStream(body), GitRefs.MAX_ADVERTISEMENT_BYTES));
        assertTrue(e.getMessage().contains("exceeds"), e.getMessage());
    }


    @Test
    void aBodyOfExactlyTheCapIsRead() throws IOException
    {
        byte[] body = new byte[GitRefs.MAX_ADVERTISEMENT_BYTES];
        assertEquals(body.length, GitRefs.readCapped(new ByteArrayInputStream(body),
                GitRefs.MAX_ADVERTISEMENT_BYTES).length);
    }


    @Test
    void anHttpRepositoryIsRefusedBeforeAnyRequest()
    {
        assertThrows(IllegalArgumentException.class, () -> GitRefs
                .listTags(URI.create("http://github.com/cdisc-org/x"), Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class,
                () -> GitRefs.listTags(URI.create("file:/tmp/repo"), Duration.ofSeconds(1)));
    }


    @Test
    void anAdvertisementWithoutTagsListsNothing()
    {
        String body = pkt("# service=git-upload-pack\n") + "0000"
                + pkt(sha(1) + " HEAD\0symref=HEAD:refs/heads/main\n")
                + pkt(sha(1) + " refs/heads/main\n") + "0000";
        assertEquals(List.of(), GitRefs.parseTags(body.getBytes(StandardCharsets.UTF_8)));
    }
}
