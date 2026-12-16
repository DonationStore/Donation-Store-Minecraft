package net.donationstore.bukkit.logging;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

public class Log {

    /**
     * Must be called on the server thread. Use the logger of the plugin for anything which is not an answer to a command.
     */
    public static void send(CommandSender sender, String log) {
        sender.sendMessage(String.format("%s[Donation Store]%s: %s", ChatColor.GREEN, ChatColor.WHITE, log));
    }
}
