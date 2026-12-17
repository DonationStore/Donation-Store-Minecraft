package net.donationstore.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.donationstore.exception.ClientException;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Reads and writes the configuration file. The file is written here for every platform, so that the comments, the
 * file permissions and the atomic replacement are the same everywhere. Only parsing is left to the platform.
 */
public class ConfigFile {

    public enum Format {
        /** Keys look like queue_delay */
        YAML(": ", "_"),
        /** Keys look like queue-delay */
        HOCON("=", "-");

        private final String assignment;
        private final String wordSeparator;

        Format(String assignment, String wordSeparator) {
            this.assignment = assignment;
            this.wordSeparator = wordSeparator;
        }
    }

    public interface Parser {
        /** Gives the top level keys and values of the file. */
        Map<String, Object> parse(String text) throws Exception;
    }

    private final Path file;
    private final Format format;
    private final Parser parser;
    private final Consumer<String> log;

    public ConfigFile(Path file, Format format, Parser parser, Consumer<String> log) {
        this.file = file;
        this.format = format;
        this.parser = parser;
        this.log = log;
    }

    /**
     * Reads the file. Creates it when it does not exist or is empty, and rewrites a file of an older plugin version.
     *
     * @throws ClientException when the file can not be used. It is left as it is.
     */
    public PluginConfig load() {
        String text;
        try {
            text = Files.exists(file) ? new String(Files.readAllBytes(file), StandardCharsets.UTF_8) : "";
        } catch (IOException exception) {
            throw new ClientException(String.format("Could not read %s: %s", file, exception), exception);
        }
        if (text.trim().isEmpty()) {
            return saveIfPossible(PluginConfig.DEFAULT);
        }

        Map<String, Object> values;
        try {
            values = parser.parse(text);
        } catch (Exception exception) {
            // Parsers quote the faulty line, which may be the one with the secret key
            throw new ClientException(String.format("%s is not a valid %s file. Correct it, or delete it to start again.", file, format));
        }

        int version = getInt(values, "config_version", 0);
        if (version < 0 || version > PluginConfig.VERSION) {
            throw new ClientException(String.format("%s has config version %d, but this plugin supports version %d.",
                    file, version, PluginConfig.VERSION));
        }

        int queueDelay = getInt(values, "queue_delay", PluginConfig.DEFAULT_QUEUE_DELAY);
        if (version == 0) {
            queueDelay = migrateQueueDelay(queueDelay);
        } else if (queueDelay < PluginConfig.MIN_QUEUE_DELAY || queueDelay > PluginConfig.MAX_QUEUE_DELAY) {
            throw new ClientException(String.format("%s in %s must be from %d to %d seconds.",
                    key("queue_delay"), file, PluginConfig.MIN_QUEUE_DELAY, PluginConfig.MAX_QUEUE_DELAY));
        }

        PluginConfig config = new PluginConfig(getString(values, "secret_key"), getString(values, "webstore_api_location"), queueDelay);
        return version == 0 ? saveIfPossible(config) : config;
    }

    /**
     * Replaces the file in one step. When this fails, the old file is still there.
     */
    public void save(PluginConfig config) {
        try {
            // Keeps a symbolic link to the file in place
            Path target = Files.exists(file) ? file.toRealPath() : file.toAbsolutePath();
            if (!Files.isDirectory(target.getParent())) {
                Files.createDirectories(target.getParent());
            }

            // Only the owner can read a temporary file on POSIX systems, and it keeps those permissions when moved
            Path temporary = Files.createTempFile(target.getParent(), "config", ".tmp");
            try {
                try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                    ByteBuffer content = ByteBuffer.wrap(render(config).getBytes(StandardCharsets.UTF_8));
                    while (content.hasRemaining()) {
                        channel.write(content);
                    }
                    channel.force(true);
                }
                try {
                    Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException exception) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException exception) {
            throw new ClientException(String.format("Could not save %s: %s", file, exception), exception);
        }
    }

    // The settings are usable without the file, for example on a server with read-only configuration files
    private PluginConfig saveIfPossible(PluginConfig config) {
        try {
            save(config);
        } catch (ClientException exception) {
            log.accept(exception.getMessage());
        }
        return config;
    }

    private int migrateQueueDelay(int queueDelay) {
        int migrated = queueDelay <= 0 ? PluginConfig.DEFAULT_QUEUE_DELAY
                : Math.max(PluginConfig.MIN_QUEUE_DELAY, Math.min(PluginConfig.MAX_QUEUE_DELAY, queueDelay));
        if (migrated != queueDelay) {
            log.accept(String.format("Changed %s from %d to %d seconds.", key("queue_delay"), queueDelay, migrated));
        }
        return migrated;
    }

    private String render(PluginConfig config) throws IOException {
        return "# Donation Store configuration\n"
                + "# The secret key gives access to your webstore. Do not share this file.\n"
                + "\n"
                + "# Version of the layout of this file. Do not change it.\n"
                + line("config_version", PluginConfig.VERSION)
                + "\n"
                + "# Set both from the server console: /ds connect <secret_key> <webstore_api_location>\n"
                + "# The API location must start with https://\n"
                + line("secret_key", config.getSecretKey())
                + line("webstore_api_location", config.getWebstoreApiLocation())
                + "\n"
                + String.format("# Seconds between two checks for purchases, from %d to %d. Default: %d\n",
                        PluginConfig.MIN_QUEUE_DELAY, PluginConfig.MAX_QUEUE_DELAY, PluginConfig.DEFAULT_QUEUE_DELAY)
                + "# Run /ds reload from the server console after you change this file.\n"
                + line("queue_delay", config.getQueueDelay());
    }

    private String line(String name, Object value) throws IOException {
        // A JSON value is also a valid YAML and HOCON value
        return key(name) + format.assignment + new ObjectMapper().writeValueAsString(value) + "\n";
    }

    private String key(String name) {
        return name.replace("_", format.wordSeparator);
    }

    private String getString(Map<String, Object> values, String name) {
        Object value = values.get(key(name));
        return value == null ? "" : value.toString().trim();
    }

    private int getInt(Map<String, Object> values, String name, int defaultValue) {
        String value = getString(values, name);
        try {
            return value.isEmpty() ? defaultValue : Integer.parseInt(value);
        } catch (NumberFormatException exception) {
            throw new ClientException(String.format("%s in %s must be a whole number.", key(name), file));
        }
    }
}
