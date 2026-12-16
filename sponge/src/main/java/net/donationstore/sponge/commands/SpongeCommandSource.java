package net.donationstore.sponge.commands;

import net.donationstore.commands.CommandSource;
import net.donationstore.sponge.logging.Log;
import org.spongepowered.api.command.CommandCause;
import org.spongepowered.api.entity.living.player.server.ServerPlayer;

import java.util.UUID;

public class SpongeCommandSource implements CommandSource {

    private final CommandCause cause;
    private final ServerPlayer player;

    public SpongeCommandSource(CommandCause cause) {
        this.cause = cause;
        this.player = cause.first(ServerPlayer.class).orElse(null);
    }

    @Override
    public String getName() {
        return cause.friendlyIdentifier().orElseGet(cause::identifier);
    }

    @Override
    public UUID getPlayerId() {
        return player == null ? null : player.uniqueId();
    }

    @Override
    public boolean isConsole() {
        // Players, command blocks and signs have a location. The console and RCON do not.
        return player == null && !cause.location().isPresent();
    }

    @Override
    public boolean hasPermission(String permission) {
        return cause.hasPermission(permission);
    }

    @Override
    public void sendMessage(String message) {
        Log.send(player == null ? cause.audience() : player, message);
    }
}
