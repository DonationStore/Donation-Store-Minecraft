package net.donationstore.commands;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import net.donationstore.enums.HttpMethod;
import net.donationstore.http.WebstoreHTTPClient;
import net.donationstore.models.request.UpdateCommandExecutedRequest;
import net.donationstore.models.response.GatewayResponse;
import net.donationstore.models.response.QueueResponse;
import net.donationstore.models.response.UpdateCommandExecutedResponse;

import java.util.ArrayList;
import java.util.Arrays;

public class CommandManager {

    private ArrayList<String> logs;
    private ObjectMapper objectMapper;
    private CommandFactory commandFactory;

    private WebstoreHTTPClient webstoreHTTPClient;

    public CommandManager(String secretKey, String webstoreAPILocation) {

        commandFactory = new CommandFactory();

        logs = new ArrayList<>();
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new Jdk8Module());
        webstoreHTTPClient = new WebstoreHTTPClient();
        webstoreHTTPClient.setSecretKey(secretKey)
                .setWebstoreAPILocation(webstoreAPILocation);
    }

    public UpdateCommandExecutedResponse updateCommandsToExecuted(UpdateCommandExecutedRequest updateCommandExecutedRequest) throws Exception {
        GatewayResponse gatewayResponse = webstoreHTTPClient.sendRequest(
                webstoreHTTPClient.buildDefaultRequest("commands/execute", HttpMethod.POST, updateCommandExecutedRequest),
                UpdateCommandExecutedResponse.class
        );

        return (UpdateCommandExecutedResponse) gatewayResponse.getBody();
    }

    public QueueResponse getCommands() throws Exception {

        GatewayResponse gatewayResponse = webstoreHTTPClient.sendRequest(
                webstoreHTTPClient.buildDefaultRequest("queue", HttpMethod.GET, null),
                QueueResponse.class
        );

        return (QueueResponse) gatewayResponse.getBody();
    }

    public WebstoreHTTPClient getWebstoreHTTPClient() {
        return webstoreHTTPClient;
    }
}
