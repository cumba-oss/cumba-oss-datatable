package net.cumba.datatable.provider.sas.xpt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import net.cumba.datatable.io.Property;
import org.junit.jupiter.api.Test;

class XptTableProviderCharsetTest
{

    // ==================== Default charset ====================

    @Test
    void testDefaultCharsetIsUtf8()
    {
        XptTableProvider provider = new XptTableProvider();
        assertEquals(StandardCharsets.UTF_8, provider.getCharset());
    }


    @Test
    void testSetCharset()
    {
        XptTableProvider provider = new XptTableProvider();
        provider.setCharset(StandardCharsets.ISO_8859_1);
        assertEquals(StandardCharsets.ISO_8859_1, provider.getCharset());
    }


    @Test
    void testDefaultCharsetMatchesIteratorDefault()
    {
        XptTableProvider provider = new XptTableProvider();
        assertEquals(ObservationIteratorXpt.DEFAULT_CHARSET, provider.getCharset());
    }

    // ==================== F-D21: resolveCharset ====================


    @Test
    void testResolveCharsetWithNullPropertiesReturnsDefault() throws IOException
    {
        assertEquals(ObservationIteratorXpt.DEFAULT_CHARSET, XptTableProvider.resolveCharset(null));
    }


    @Test
    void testResolveCharsetWithBlankPropertyFallsBackToDefault() throws IOException
    {
        Map<Property, String> props = Map.of(XptTableProvider.PROP_CHARSET, "");
        assertEquals(Charset.forName(XptTableProvider.PROP_CHARSET.defaultValue()),
                XptTableProvider.resolveCharset(props));
    }


    @Test
    void testResolveCharsetWithSupportedNameReturnsThatCharset() throws IOException
    {
        Map<Property, String> props = Map.of(XptTableProvider.PROP_CHARSET, "ISO-8859-1");
        assertEquals(StandardCharsets.ISO_8859_1, XptTableProvider.resolveCharset(props));
    }


    @Test
    void testResolveCharsetWithUnsupportedNameFailsNamingIt()
    {
        // XU-Q2 (owner 2026-10-30): the user's choice is never silently replaced; an unsupported
        // name fails the load naming it and the option (it used to fall back to UTF-8).
        Map<Property, String> props = Map.of(XptTableProvider.PROP_CHARSET, "NoSuchCharsetX-99");
        IOException e = assertThrows(IOException.class,
                () -> XptTableProvider.resolveCharset(props));
        assertTrue(e.getMessage().contains("NoSuchCharsetX-99")
                && e.getMessage().contains("\"Charset\""), e.getMessage());
    }
}
