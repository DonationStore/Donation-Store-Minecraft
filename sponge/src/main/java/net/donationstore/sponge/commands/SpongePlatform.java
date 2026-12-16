package net.donationstore.sponge.commands;

import net.donationstore.commands.CommandService;
import net.donationstore.http.WebstoreConnection;
import net.donationstore.sponge.config.FileConfiguration;
import net.donationstore.sponge.logging.Log;

import java.util.concurrent.Executor;

public class SpongePlatform implements CommandService.Platform {

    private final FileConfiguration fileConfiguration;
    private final Executor serverThread;

    public SpongePlatform(FileConfiguration fileConfiguration, Executor serverThread) {
        this.fileConfiguration = fileConfiguration;
        this.serverThread = serverThread;
    }

    @Override
    public void run(Runnable task) {
        serverThread.execute(task);
    }

    @Override
    public WebstoreConnection getConnection() {
        return fileConfiguration.getConnection()
                .map(connection -> WebstoreConnection.of(connection.secretKey(), connection.webstoreApiLocation()))
                .orElse(null);
    }

    @Override
    public void saveConnection(WebstoreConnection connection) {
        fileConfiguration.saveConnection(connection.getSecretKey(), connection.getApiLocation());
    }

    @Override
    public void log(String message) {
        Log.toConsole(message);
    }
}
