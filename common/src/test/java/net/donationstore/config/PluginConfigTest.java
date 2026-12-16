package net.donationstore.config;

import net.donationstore.exception.ClientException;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class PluginConfigTest {

    @After
    public void clearProperty() {
        System.clearProperty(PluginConfig.ALLOW_HTTP_PROPERTY);
    }

    @Test
    public void connectionIsNormalizedTest() {
        PluginConfig config = PluginConfig.DEFAULT.withConnection(" key ", " HTTPS://Store.Example.com:8443/Api// ");

        assertEquals("key", config.getSecretKey());
        assertEquals("https://store.example.com:8443/Api", config.getWebstoreApiLocation());
        assertTrue(config.isConnected());
        assertFalse(config.isInsecure());
        assertFalse(config.withoutConnection().isConnected());
    }

    @Test
    public void invalidLocationsAreRejectedTest() {
        for (String location : new String[]{"", "shop.test/api", "/api", "ftp://shop.test", "file:///etc/passwd", "https://",
                "https:shop.test", "https://user:password@shop.test", "https://shop.test/api?a=b", "https://shop.test/#a",
                "https://sh op.com", "http://shop.test/api", "http://localhost/api"}) {
            ClientException exception = assertThrows(location, ClientException.class,
                    () -> PluginConfig.DEFAULT.withConnection("key", location));
            assertTrue(location.length() < 9 || !exception.getMessage().contains(location));
        }
    }

    @Test
    public void invalidSecretKeysAreRejectedWithoutShowingThemTest() {
        for (String secretKey : new String[]{"", "  ", "secret key", "secret\nkey", "secrét"}) {
            ClientException exception = assertThrows(ClientException.class,
                    () -> PluginConfig.DEFAULT.withConnection(secretKey, "https://example.com"));
            assertFalse(exception.getMessage().contains("secrét"));
        }
    }

    @Test
    public void httpIsOnlyAllowedWithThePropertyTest() {
        System.setProperty(PluginConfig.ALLOW_HTTP_PROPERTY, "true");

        assertTrue(PluginConfig.DEFAULT.withConnection("key", "http://localhost:8000/api").isInsecure());
    }
}
