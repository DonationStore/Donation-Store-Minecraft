package net.donationstore.commands;

import net.donationstore.enums.CommandType;
import net.donationstore.enums.HttpMethod;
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
        WebstoreConnection connection = WebstoreConnection.of(arguments.get(0), arguments.get(1));
        if (connection == null) {
            throw new InvalidCommandUseException(Collections.singletonList("The secret key and the API location may not be empty."));
        }
        return connection;
    }

    @Override
    public Call prepare(CommandSource source, List<String> arguments) {
        return client -> {
            InformationResponse information = client.sendRequest(
                    client.buildDefaultRequest("information", HttpMethod.GET, null), InformationResponse.class).getBody();

            return Arrays.asList(
                    String.format("Connected to webstore %s", information.getWebstore().get("name")),
                    "Donation Store will now start retrieving commands occasionally");
        };
    }
}
