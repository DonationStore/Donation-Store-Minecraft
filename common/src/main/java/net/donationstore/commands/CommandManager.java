package net.donationstore.commands;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import net.donationstore.enums.HttpMethod;
import net.donationstore.http.HttpService;
import net.donationstore.http.WebstoreHTTPClient;
import net.donationstore.models.request.GatewayRequest;
import net.donationstore.models.request.UpdateCommandExecutedRequest;
import net.donationstore.models.response.GatewayResponse;
import net.donationstore.models.response.QueueResponse;
import net.donationstore.models.response.UpdateCommandExecutedResponse;

import java.util.ArrayList;
import java.util.Arrays;

public class CommandManager {

    private ArrayList<String> logs;
    private ObjectMapper objectMapper;

    private WebstoreHTTPClient webstoreHTTPClient;

    public CommandManager(String secretKey, String webstoreAPILocation, HttpService httpService) {

        logs = new ArrayList<>();
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new Jdk8Module());
        webstoreHTTPClient = new WebstoreHTTPClient(httpService);
        webstoreHTTPClient.setSecretKey(secretKey)
                .setWebstoreAPILocation(webstoreAPILocation);
    }

    public UpdateCommandExecutedResponse updateCommandsToExecuted(UpdateCommandExecutedRequest updateCommandExecutedRequest) throws Exception {
        GatewayRequest request = webstoreHTTPClient.buildDefaultRequest("commands/execute", HttpMethod.POST, updateCommandExecutedRequest);
        // Marking a command as executed twice changes nothing. The queue runner also repeats this with the next poll.
        request.setRetryable(true);
        request.setEmptyResponseAllowed(true);

        GatewayResponse gatewayResponse = webstoreHTTPClient.sendRequest(request, UpdateCommandExecutedResponse.class);

        return (UpdateCommandExecutedResponse) gatewayResponse.getBody();
    }

    public QueueResponse getCommands() throws Exception {

        GatewayRequest request = webstoreHTTPClient.buildDefaultRequest("queue", HttpMethod.GET, null);
        request.setRetryable(true);

        GatewayResponse gatewayResponse = webstoreHTTPClient.sendRequest(request, QueueResponse.class);

        return (QueueResponse) gatewayResponse.getBody();
    }

    public WebstoreHTTPClient getWebstoreHTTPClient() {
        return webstoreHTTPClient;
    }
}
