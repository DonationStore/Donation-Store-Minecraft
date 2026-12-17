package net.donationstore.bungeecord.commands;

import net.donationstore.bungeecord.logging.Log;
import net.donationstore.commands.CommandSource;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.connection.ProxiedPlayer;

import java.util.UUID;

public class BungeeCordCommandSource implements CommandSource {

    private final CommandSender sender;

    public BungeeCordCommandSource(CommandSender sender) {
        this.sender = sender;
    }

    @Override
    public String getName() {
        return sender.getName();
    }

    @Override
    public UUID getPlayerId() {
        return sender instanceof ProxiedPlayer ? ((ProxiedPlayer) sender).getUniqueId() : null;
    }

    @Override
    public boolean isConsole() {
        return sender == ProxyServer.getInstance().getConsole();
    }

    @Override
    public boolean hasPermission(String permission) {
        return sender.hasPermission(permission);
    }

    @Override
    public void sendMessage(String message) {
        Log.send(sender, message);
    }
}
