package net.donationstore.commands;

import java.util.UUID;

/**
 * Whoever ran a command. A source which is neither a player nor the console, such as a command block, may only run
 * commands that are open to any sender.
 */
public interface CommandSource {

    /**
     * @return the name for the server log
     */
    String getName();

    /**
     * @return null when the source is not a player
     */
    UUID getPlayerId();

    boolean isConsole();

    boolean hasPermission(String permission);

    void sendMessage(String message);
}
