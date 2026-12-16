package net.donationstore.velocity.commands;

import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import net.donationstore.commands.CommandSource;
import net.donationstore.velocity.logging.Log;

import java.util.UUID;

public class VelocityCommandSource implements CommandSource {

    private final com.velocitypowered.api.command.CommandSource source;

    public VelocityCommandSource(com.velocitypowered.api.command.CommandSource source) {
        this.source = source;
    }

    @Override
    public String getName() {
        return source instanceof Player ? ((Player) source).getUsername() : "CONSOLE";
    }

    @Override
    public UUID getPlayerId() {
        return source instanceof Player ? ((Player) source).getUniqueId() : null;
    }

    @Override
    public boolean isConsole() {
        return source instanceof ConsoleCommandSource;
    }

    @Override
    public boolean hasPermission(String permission) {
        return source.hasPermission(permission);
    }

    @Override
    public void sendMessage(String message) {
        Log.send(source, message);
    }
}
