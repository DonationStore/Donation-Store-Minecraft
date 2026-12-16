package net.donationstore.bungeecord.logging;

import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.TextComponent;

import java.util.List;

public class Log {

    public static void send(CommandSender sender, String log) {
        TextComponent message = new TextComponent("[Donation Store]");
        message.setColor(ChatColor.GREEN);

        TextComponent text = new TextComponent(": " + log);
        text.setColor(ChatColor.WHITE);
        message.addExtra(text);

        sender.sendMessage(message);
    }

    public static void displayLogs(CommandSender sender, List<String> logs) {
        for(String log: logs) {
            Log.send(sender, log);
        }
    }
}
