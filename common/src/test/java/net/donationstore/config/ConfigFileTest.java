package net.donationstore.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.donationstore.exception.ClientException;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class ConfigFileTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private Path file;
    private ConfigFile configFile;
    private List<String> logs;

    @Before
    public void setup() {
        logs = new ArrayList<>();
        file = folder.getRoot().toPath().resolve("plugin").resolve("config.yml");
        configFile = new ConfigFile(file, ConfigFile.Format.YAML, text -> parse(text, ": "), logs::add);
    }

    /** Stands in for the parser of the platform. Reads what the plugin writes. */
    public static Map<String, Object> parse(String text, String assignment) throws IOException {
        Map<String, Object> values = new HashMap<>();
        for (String line : text.split("\n")) {
            if (!line.isEmpty() && !line.startsWith("#")) {
                String[] parts = line.split(assignment, 2);
                values.put(parts[0], new ObjectMapper().readValue(parts[1], Object.class));
            }
        }
        return values;
    }

    private void write(String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private String read() throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private void assertRejected(String text, String message) throws IOException {
        write(text);
        ClientException exception = assertThrows(ClientException.class, () -> configFile.load());
        assertTrue(exception.getMessage(), exception.getMessage().contains(message));
        assertFalse(exception.getMessage().contains("s3cret"));
        assertNull(exception.getCause());
        assertEquals(text, read());
    }

    @Test
    public void freshInstallCreatesADocumentedFileTest() throws IOException {
        PluginConfig config = configFile.load();

        assertFalse(config.isConnected());
        assertEquals(180, config.getQueueDelay());
        assertTrue(read().contains("# Seconds between two checks for purchases, from 5 to 86400. Default: 180"));
        assertTrue(read().contains("config_version: 1\n"));
        assertTrue(read().contains("queue_delay: 180\n"));
        assertEquals(180, configFile.load().getQueueDelay());
        assertTrue(logs.isEmpty());
    }

    @Test
    public void savedSettingsAreReadBackTest() {
        configFile.save(PluginConfig.DEFAULT.withConnection("a\"b\\c#: d".replace(" ", ""), "https://example.com/api"));

        assertEquals("a\"b\\c#:d", configFile.load().getSecretKey());
        assertEquals("https://example.com/api", configFile.load().getWebstoreApiLocation());
    }

    @Test
    public void hoconKeysUseHyphensTest() throws IOException {
        ConfigFile hocon = new ConfigFile(file, ConfigFile.Format.HOCON, text -> parse(text, "="), logs::add);
        hocon.save(PluginConfig.DEFAULT.withConnection("key", "https://example.com"));

        assertTrue(read().contains("\nsecret-key=\"key\"\n"));
        assertTrue(read().contains("\nqueue-delay=180\n"));
        assertEquals("https://example.com", hocon.load().getWebstoreApiLocation());
    }

    @Test
    public void fileIsOnlyReadableByTheOwnerTest() throws IOException {
        Assume.assumeTrue(folder.getRoot().toPath().getFileSystem().supportedFileAttributeViews().contains("posix"));
        write("queue_delay: 60\n");
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));

        configFile.load();

        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
        assertArrayEquals(new String[]{"config.yml"}, file.getParent().toFile().list());
    }

    @Test
    public void symbolicLinkIsKeptTest() throws IOException {
        Path target = folder.getRoot().toPath().resolve("shared.yml");
        Files.write(target, "queue_delay: 60\n".getBytes(StandardCharsets.UTF_8));
        Files.createDirectories(file.getParent());
        Files.createSymbolicLink(file, target);

        configFile.load();

        assertTrue(Files.isSymbolicLink(file));
        assertTrue(new String(Files.readAllBytes(target), StandardCharsets.UTF_8).contains("config_version: 1"));
    }

    @Test
    public void olderFileIsMigratedTest() throws IOException {
        write("secret_key: \"key\"\nwebstore_api_location: \"https://example.com/api\"\nqueue_delay: 60\n");

        PluginConfig config = configFile.load();

        assertEquals("key", config.getSecretKey());
        assertEquals("https://example.com/api", config.getWebstoreApiLocation());
        assertEquals(60, config.getQueueDelay());
        assertTrue(read().contains("config_version: 1"));
        assertTrue(logs.isEmpty());
    }

    @Test
    public void olderFileWithAnUnusableDelayIsMigratedTest() throws IOException {
        int[][] delays = {{0, 180}, {1, 5}, {-30, 180}, {1000000, 86400}};
        for (int[] delay : delays) {
            write("queue_delay: " + delay[0] + "\n");
            assertEquals(delay[1], configFile.load().getQueueDelay());
        }
        assertEquals(delays.length, logs.size());
    }

    @Test
    public void blankValuesAreMissingTest() throws IOException {
        write("config_version: 1\nsecret_key: \"  \"\nwebstore_api_location: null\nqueue_delay: \"\"\n");

        assertFalse(configFile.load().isConnected());
        assertEquals(180, configFile.load().getQueueDelay());
    }

    @Test
    public void invalidFilesAreRejectedAndKeptTest() throws IOException {
        assertRejected("config_version: 1\nqueue_delay: 0\n", "must be from 5 to 86400 seconds");
        assertRejected("config_version: 1\nqueue_delay: -5\n", "must be from 5 to 86400 seconds");
        assertRejected("config_version: 1\nqueue_delay: 86401\n", "must be from 5 to 86400 seconds");
        assertRejected("config_version: 1\nqueue_delay: 99999999999\n", "must be a whole number");
        assertRejected("config_version: 1\nqueue_delay: \"soon\"\n", "must be a whole number");
        assertRejected("config_version: 2\n", "config version 2");
        assertRejected("secret_key: \"s3cret\n", "is not a valid YAML file");
    }

    @Test
    public void failedSaveKeepsTheOldFileTest() throws IOException {
        Assume.assumeFalse("root".equals(System.getProperty("user.name")));
        write("config_version: 1\nqueue_delay: 60\n");
        assertTrue(file.getParent().toFile().setWritable(false));
        try {
            assertThrows(ClientException.class, () -> configFile.save(PluginConfig.DEFAULT));
            assertEquals(60, configFile.load().getQueueDelay());
        } finally {
            assertTrue(file.getParent().toFile().setWritable(true));
        }
    }

    @Test
    public void settingsAreUsedWhenTheMigrationCanNotBeSavedTest() throws IOException {
        Assume.assumeFalse("root".equals(System.getProperty("user.name")));
        write("queue_delay: 60\n");
        assertTrue(file.getParent().toFile().setWritable(false));
        try {
            assertEquals(60, configFile.load().getQueueDelay());
            assertEquals(1, logs.size());
        } finally {
            assertTrue(file.getParent().toFile().setWritable(true));
        }
    }
}
