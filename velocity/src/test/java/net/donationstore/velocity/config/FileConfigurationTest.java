package net.donationstore.velocity.config;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class FileConfigurationTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void savedValuesAreReadAgainTest() {
        Path directory = folder.getRoot().toPath().resolve("donationstore");

        FileConfiguration configuration = new FileConfiguration(directory);
        assertNull(configuration.getString("secret-key"));
        assertEquals(0, configuration.getInt("queue-delay"));

        configuration.set("secret-key", "secret");
        configuration.set("queue-delay", 180);
        configuration.save();

        FileConfiguration saved = new FileConfiguration(directory);
        assertEquals("secret", saved.getString("secret-key"));
        assertEquals(180, saved.getInt("queue-delay"));
    }

    @Test
    public void fileOfAnOlderPluginVersionIsReadTest() throws Exception {
        // Written by plugin version 2.2, which used Configurate 3
        Files.write(folder.getRoot().toPath().resolve("config.conf"), ("queue-delay=180\nsecret-key=secret\n"
                + "webstore-api-location=\"https://example.com/api\"\n").getBytes(StandardCharsets.UTF_8));

        FileConfiguration configuration = new FileConfiguration(folder.getRoot().toPath());

        assertEquals("secret", configuration.getString("secret-key"));
        assertEquals("https://example.com/api", configuration.getString("webstore-api-location"));
        assertEquals(180, configuration.getInt("queue-delay"));
    }
}
