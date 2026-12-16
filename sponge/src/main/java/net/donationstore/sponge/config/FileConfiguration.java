package net.donationstore.sponge.config;

import net.donationstore.exception.ClientException;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.hocon.HoconConfigurationLoader;

import java.nio.file.Path;
import java.util.Optional;

// Used by the server thread and by the async scheduler
public class FileConfiguration {

    public record Connection(String secretKey, String webstoreApiLocation) {
    }

    private CommentedConfigurationNode configurationNode;
    private final HoconConfigurationLoader configurationLoader;

    public FileConfiguration(Path configurationDir) {
        configurationLoader = HoconConfigurationLoader.builder().path(configurationDir.resolve("config.conf")).build();

        try {
            // Gives an empty node when the file does not exist yet
            configurationNode = configurationLoader.load();
        } catch(ConfigurateException exception) {
            throw new ClientException(String.format("Exception when loading the Donation Store configuration %s", exception.getMessage()), exception);
        }
    }

    /**
     * @return empty when the plugin is not connected to a webstore yet
     */
    public synchronized Optional<Connection> getConnection() {
        String secretKey = configurationNode.node("secret-key").getString();
        String webstoreApiLocation = configurationNode.node("webstore-api-location").getString();
        return secretKey == null || webstoreApiLocation == null
                ? Optional.empty() : Optional.of(new Connection(secretKey, webstoreApiLocation));
    }

    public synchronized void saveConnection(String secretKey, String webstoreApiLocation) {
        // The old connection stays in use when the file cannot be written
        CommentedConfigurationNode updated = configurationNode.copy();
        updated.node("secret-key").raw(secretKey);
        updated.node("webstore-api-location").raw(webstoreApiLocation);
        save(updated);
        configurationNode = updated;
    }

    public synchronized int getInt(String node) {
        return configurationNode.node(node).getInt();
    }

    public synchronized void set(String node, Object value) {
        configurationNode.node(node).raw(value);
    }

    public synchronized void save() {
        save(configurationNode);
    }

    private void save(CommentedConfigurationNode node) {
        try {
            // Creates the folder and the file when needed
            configurationLoader.save(node);
        } catch(ConfigurateException exception) {
            throw new ClientException(String.format("Exception when saving the Donation Store configuration %s", exception.getMessage()), exception);
        }
    }
}
