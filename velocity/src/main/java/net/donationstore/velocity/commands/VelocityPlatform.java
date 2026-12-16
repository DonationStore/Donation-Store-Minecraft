package net.donationstore.velocity.commands;

import net.donationstore.commands.CommandService;
import net.donationstore.http.WebstoreConnection;
import net.donationstore.velocity.config.FileConfiguration;
import org.slf4j.Logger;

public class VelocityPlatform implements CommandService.Platform {

    private final FileConfiguration fileConfiguration;
    private final Logger logger;

    // The configuration itself is not thread-safe
    private volatile WebstoreConnection connection;

    public VelocityPlatform(FileConfiguration fileConfiguration, Logger logger) {
        this.fileConfiguration = fileConfiguration;
        this.logger = logger;
        this.connection = WebstoreConnection.of(fileConfiguration.getString("secret-key"), fileConfiguration.getString("webstore-api-location"));
    }

    @Override
    public void run(Runnable task) {
        // A proxy has no main thread
        task.run();
    }

    @Override
    public WebstoreConnection getConnection() {
        return connection;
    }

    @Override
    public void saveConnection(WebstoreConnection connection) {
        fileConfiguration.set("secret-key", connection.getSecretKey());
        fileConfiguration.set("webstore-api-location", connection.getApiLocation());
        fileConfiguration.save();
        this.connection = connection;
    }

    @Override
    public void log(String message) {
        logger.warn(message);
    }
}
