package net.donationstore.http;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import net.donationstore.enums.HttpMethod;
import net.donationstore.models.error.Error;
import net.donationstore.models.request.GatewayRequest;
import net.donationstore.models.response.GatewayResponse;
import net.donationstore.exception.ClientException;
import okhttp3.*;
import org.apache.commons.lang3.exception.ExceptionUtils;

import java.io.IOException;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static net.donationstore.enums.HttpMethod.POST;

public class WebstoreHTTPClient {

    // Shared, because every client has its own connection pool and a new WebstoreHTTPClient is made for each poll.
    private static final OkHttpClient SHARED_HTTP_CLIENT = new OkHttpClient();

    private OkHttpClient httpClient;
    private String secretKey;
    private ArrayList<String> logs;
    public ObjectMapper objectMapper;
    private String webstoreAPILocation;

    public WebstoreHTTPClient() {
        this(SHARED_HTTP_CLIENT);
    }

    public WebstoreHTTPClient(OkHttpClient httpClient) {
        this.httpClient = httpClient;
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new Jdk8Module());
        objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        logs = new ArrayList<>();
    }

    public WebstoreHTTPClient setSecretKey(String secretKey) {
        this.secretKey = secretKey;
        return this;
    }

    public WebstoreHTTPClient setWebstoreAPILocation(String webstoreAPILocation) {
        this.webstoreAPILocation = webstoreAPILocation;
        return this;
    }

    public String getSecretKey() {
        return this.secretKey;
    }

    public String getWebstoreAPILocation() {
        return this.webstoreAPILocation;
    }

    public <T> GatewayResponse<T> sendRequest(GatewayRequest request, Class<T> responseClass) {

        GatewayResponse<T> gatewayResponse = new GatewayResponse<>();

        try {
            String requestBody = objectMapper.writeValueAsString(request.getBody());

            Request.Builder httpRequestBuilder = new Request.Builder()
                    .url(request.getUri().toURL());

            if (request.getMethod() == POST) {
                httpRequestBuilder.post(RequestBody.create(requestBody, MediaType.get("application/json; charset=utf-8")));
            }
            for (Map.Entry<String, String> headerEntry : request.getHeaders().entrySet()) {
                httpRequestBuilder.addHeader(headerEntry.getKey(), headerEntry.getValue());
            }
            Request httpRequest = httpRequestBuilder.build();

            gatewayResponse.setBody(objectMapper.readValue(sendHttpRequest(httpClient, httpRequest), responseClass));

        } catch (InterruptedException | IOException exception) {
            logs.add("Exception when contacting the webstore API");
            logs.add(ExceptionUtils.getStackTrace(exception));
            throw new ClientException("Exception when contacting the webstore API", exception);
        }

        return gatewayResponse;
    }

    public String sendHttpRequest(OkHttpClient client, Request request) throws IOException, InterruptedException {
        try (Response httpResponse = client.newCall(request).execute()) {
            String body = httpResponse.body().string();

            if (httpResponse.code() != 200) {
                throw new ClientException(getErrorMessage(httpResponse.code(), body));
            }
            return body;
        }
    }

    private String getErrorMessage(int status, String body) {
        try {
            Error error = objectMapper.readValue(body, Error.class);
            if (error != null && error.getErrorMessage() != null && error.getErrorMessage().getMessage() != null) {
                return error.getErrorMessage().getMessage();
            }
        } catch (JsonProcessingException exception) {
            // Not from the webstore. Usually a wrong API location, or a proxy error page.
        }
        return String.format("The webstore API returned HTTP status %d", status);
    }

    public Map<String, String> getDefaultHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("Secret-Key", secretKey);
        return headers;
    }

    public GatewayRequest buildDefaultRequest(String resourceUrl, HttpMethod method, Object body) throws URISyntaxException {
        GatewayRequest request = new GatewayRequest();
        request.setUri(String.format("%s/%s", webstoreAPILocation, resourceUrl));
        request.setBody(body);
        request.setMethod(method);
        request.setHeaders(getDefaultHeaders());
        return request;
    }
}
