package net.donationstore.http;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import net.donationstore.enums.HttpMethod;
import net.donationstore.exception.WebstoreRequestException;
import net.donationstore.exception.WebstoreRequestException.Type;
import net.donationstore.models.error.Error;
import net.donationstore.models.request.GatewayRequest;
import net.donationstore.models.response.GatewayResponse;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static net.donationstore.enums.HttpMethod.POST;

public class WebstoreHTTPClient {

    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private static final long MAX_RESPONSE_BYTES = 8 * 1024 * 1024;
    private static final long MAX_ERROR_BYTES = 64 * 1024;
    private static final int MAX_ERROR_MESSAGE_LENGTH = 200;
    private static final int MAX_REDIRECTS = 5;

    private static final int MAX_ATTEMPTS = 3;
    private static final long FIRST_RETRY_DELAY_MILLIS = 1000;
    private static final long MAX_RETRY_AFTER_SECONDS = 60;

    private final HttpService httpService;
    private String secretKey;
    public ObjectMapper objectMapper;
    private String webstoreAPILocation;

    public WebstoreHTTPClient(HttpService httpService) {
        this.httpService = httpService;
        objectMapper = new ObjectMapper();
        objectMapper.registerModule(new Jdk8Module());
        objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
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
        Request httpRequest = buildHttpRequest(request);

        for (int attempt = 1; ; attempt++) {
            try {
                GatewayResponse<T> gatewayResponse = new GatewayResponse<>();
                gatewayResponse.setBody(parse(send(httpRequest), responseClass, request.isEmptyResponseAllowed()));
                return gatewayResponse;
            } catch (WebstoreRequestException exception) {
                if (!request.isRetryable() || attempt == MAX_ATTEMPTS || !isTemporary(exception)) {
                    throw exception;
                }
                pause(getRetryDelayMillis(exception, attempt));
            }
        }
    }

    private Request buildHttpRequest(GatewayRequest request) {
        Request.Builder httpRequestBuilder = new Request.Builder().url(request.getUri().toString());

        if (request.getMethod() == POST) {
            try {
                httpRequestBuilder.post(new JsonBody(objectMapper.writeValueAsBytes(request.getBody()), !request.isRetryable()));
            } catch (JsonProcessingException exception) {
                throw new WebstoreRequestException(Type.VALIDATION, "Could not create the request for the webstore API", exception);
            }
        }

        try {
            for (Map.Entry<String, String> headerEntry : request.getHeaders().entrySet()) {
                httpRequestBuilder.addHeader(headerEntry.getKey(), headerEntry.getValue());
            }
        } catch (IllegalArgumentException exception) {
            // No cause, because its message contains the secret key
            throw new WebstoreRequestException(Type.VALIDATION, "The secret key contains invalid characters");
        }
        return httpRequestBuilder.build();
    }

    private String send(Request request) {
        try {
            return sendHttpRequest(request);
        } catch (IOException exception) {
            if (Thread.currentThread().isInterrupted() || httpService.isCancelled(request)) {
                throw cancelled();
            }
            if (exception instanceof InterruptedIOException) {
                throw new WebstoreRequestException(Type.TIMEOUT, "The webstore API did not answer in time", exception);
            }
            throw new WebstoreRequestException(Type.TRANSPORT, "Could not reach the webstore API", exception);
        } finally {
            httpService.releaseConnections();
        }
    }

    public String sendHttpRequest(Request request) throws IOException {
        for (int redirects = 0; ; redirects++) {
            try (Response response = httpService.execute(request)) {
                HttpUrl redirect = redirects < MAX_REDIRECTS ? getPostRedirect(response) : null;
                if (redirect == null) {
                    return readBody(response);
                }
                request = request.newBuilder().url(redirect).build();
            }
        }
    }

    // OkHttp follows every other redirect, but not this one when the body is one-shot.
    private HttpUrl getPostRedirect(Response response) {
        String location = response.header("Location");
        boolean keepsMethod = response.code() == 307 || response.code() == 308;
        HttpUrl url = response.request().url();
        HttpUrl redirect = keepsMethod && location != null ? url.resolve(location) : null;
        // See followSslRedirects in HttpService
        return redirect != null && redirect.scheme().equals(url.scheme()) ? redirect : null;
    }

    private String readBody(Response response) throws IOException {
        if (!response.isSuccessful()) {
            throw getErrorResponse(response);
        }

        ResponseBody body = response.peekBody(MAX_RESPONSE_BYTES + 1);
        if (body.contentLength() > MAX_RESPONSE_BYTES) {
            throw new WebstoreRequestException(Type.PARSE, "The response of the webstore API is too large");
        }
        return body.string();
    }

    private <T> T parse(String body, Class<T> responseClass, boolean emptyResponseAllowed) {
        T response = null;
        try {
            if (!body.trim().isEmpty()) {
                response = objectMapper.readValue(body, responseClass);
            }
        } catch (JsonProcessingException exception) {
            // No cause, because its message can contain parts of the response
            throw new WebstoreRequestException(Type.PARSE, "The response of the webstore API could not be read. Check the webstore API location.");
        }
        if (response == null && !emptyResponseAllowed) {
            throw new WebstoreRequestException(Type.PARSE, "The webstore API returned an empty response");
        }
        return response;
    }

    private WebstoreRequestException getErrorResponse(Response response) {
        int status = response.code();
        String message = getWebstoreMessage(response);

        if (status == 401 || status == 403) {
            return new WebstoreRequestException(Type.AUTHENTICATION,
                    message != null ? message : String.format("The webstore API returned HTTP status %d. Check the secret key.", status));
        }
        if (message == null) {
            message = String.format("The webstore API returned HTTP status %d", status);
        }
        Type type = status == 429 ? Type.RATE_LIMIT : status >= 500 ? Type.SERVER : Type.VALIDATION;
        return new WebstoreRequestException(type, message, getRetryAfterSeconds(response));
    }

    private String getWebstoreMessage(Response response) {
        try {
            Error error = objectMapper.readValue(response.peekBody(MAX_ERROR_BYTES).string(), Error.class);
            if (error != null && error.getErrorMessage() != null && error.getErrorMessage().getMessage() != null) {
                String message = error.getErrorMessage().getMessage().replaceAll("\\p{Cntrl}+", " ");
                if (secretKey != null && !secretKey.isEmpty()) {
                    message = message.replace(secretKey, "[secret key]");
                }
                return message.length() > MAX_ERROR_MESSAGE_LENGTH ? message.substring(0, MAX_ERROR_MESSAGE_LENGTH) + "..." : message;
            }
        } catch (IOException exception) {
            // Not from the webstore. Usually a wrong API location, or a proxy error page.
        }
        return null;
    }

    private static long getRetryAfterSeconds(Response response) {
        String retryAfter = response.header("Retry-After", "").trim();
        try {
            if (retryAfter.matches("\\d+")) {
                return Long.parseLong(retryAfter);
            }
            Instant date = ZonedDateTime.parse(retryAfter, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            return Math.max(0, Duration.between(Instant.now(), date).getSeconds() + 1);
        } catch (NumberFormatException | DateTimeParseException exception) {
            return 0;
        }
    }

    private static boolean isTemporary(WebstoreRequestException exception) {
        switch (exception.getType()) {
            case RATE_LIMIT:
            case SERVER:
            case TRANSPORT:
            case TIMEOUT:
                // The next poll comes soon enough when the webstore asks for a long wait
                return exception.getRetryAfterSeconds() <= MAX_RETRY_AFTER_SECONDS;
            default:
                return false;
        }
    }

    private static long getRetryDelayMillis(WebstoreRequestException exception, int attempt) {
        long backoff = FIRST_RETRY_DELAY_MILLIS << (attempt - 1);
        long jitter = ThreadLocalRandom.current().nextLong(backoff);
        return Math.max(backoff, exception.getRetryAfterSeconds() * 1000) + jitter;
    }

    private void pause(long millis) {
        try {
            if (httpService.pause(millis)) {
                return;
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
        throw cancelled();
    }

    private static WebstoreRequestException cancelled() {
        return new WebstoreRequestException(Type.CANCELLED, "The request to the webstore API was cancelled");
    }

    public Map<String, String> getDefaultHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("Secret-Key", secretKey);
        return headers;
    }

    public GatewayRequest buildDefaultRequest(String resourceUrl, HttpMethod method, Object body) {
        HttpUrl apiLocation = HttpUrl.parse(webstoreAPILocation);
        if (apiLocation == null) {
            throw new WebstoreRequestException(Type.VALIDATION, "The webstore API location must be a URL that starts with https:// or http://");
        }

        GatewayRequest request = new GatewayRequest();
        request.setUri(apiLocation.newBuilder().addPathSegments(resourceUrl).build().uri());
        request.setBody(body);
        request.setMethod(method);
        request.setHeaders(getDefaultHeaders());
        return request;
    }

    /**
     * OkHttp sends a request again when the connection breaks, even if the webstore may have received it.
     * A one-shot body stops that, so that currency is never given twice.
     */
    private static class JsonBody extends RequestBody {

        private final byte[] json;
        private final boolean oneShot;

        private JsonBody(byte[] json, boolean oneShot) {
            this.json = json;
            this.oneShot = oneShot;
        }

        @Override
        public MediaType contentType() {
            return JSON;
        }

        @Override
        public long contentLength() {
            return json.length;
        }

        @Override
        public boolean isOneShot() {
            return oneShot;
        }

        @Override
        public void writeTo(BufferedSink sink) throws IOException {
            sink.write(json);
        }
    }
}
