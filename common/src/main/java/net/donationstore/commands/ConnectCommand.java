package net.donationstore.commands;

import net.donationstore.config.PluginConfig;
import net.donationstore.enums.CommandType;
import net.donationstore.enums.HttpMethod;
import net.donationstore.exception.ClientException;
import net.donationstore.exception.InvalidCommandUseException;
import net.donationstore.http.WebstoreConnection;
import net.donationstore.models.response.InformationResponse;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class ConnectCommand extends Command {

    public ConnectCommand() {
        super("connect", "Connects the plugin to your webstore", "donationstore.admin", CommandType.CONSOLE,
                "secret-key", "webstore-api-location");
    }

    @Override
    public WebstoreConnection selectConnection(WebstoreConnection current, List<String> arguments) {
        if (WebstoreConnection.of(arguments.get(0), arguments.get(1)) == null) {
            throw new InvalidCommandUseException(Collections.singletonList("The secret key and the API location may not be empty."));
        }
        try {
            // Before the key is sent to the API location
            return PluginConfig.DEFAULT.withConnection(arguments.get(0), arguments.get(1)).getConnection();
        } catch (ClientException exception) {
            throw new InvalidCommandUseException(Collections.singletonList(exception.getMessage()));
        }
    }

    @Override
    public Call prepare(CommandSource source, List<String> arguments) {
        return client -> {
            InformationResponse information = client.sendRequest(
                    client.buildDefaultRequest("information", HttpMethod.GET, null), InformationResponse.class).getBody();
            if (information == null || information.getWebstore() == null) {
                throw new ClientException("The webstore API location did not answer like a Donation Store webstore.");
            }

            return Arrays.asList(
                    String.format("Connected to webstore %s", information.getWebstore().get("name")),
                    "Donation Store will now start retrieving commands occasionally");
        };
    }
}
