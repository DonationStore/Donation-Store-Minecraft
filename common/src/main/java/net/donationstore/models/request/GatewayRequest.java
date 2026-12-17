package net.donationstore.models.request;

import net.donationstore.enums.HttpMethod;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;

public class GatewayRequest {

    private URI uri;
    private Object body;
    private HttpMethod method;
    private Map<String, String> headers;
    private boolean retryable;
    private boolean emptyResponseAllowed;

    public URI getUri() {
        return uri;
    }

    public void setUri(URI uri) {
        this.uri = uri;
    }

    public void setUri(String uri) throws URISyntaxException {
        this.uri = new URI(uri);
    }

    public Object getBody() {
        return body;
    }

    public void setBody(Object body) {
        this.body = body;
    }

    public HttpMethod getMethod() {
        return method;
    }

    public void setMethod(HttpMethod method) {
        this.method = method;
    }

    public Map<String, String> getHeaders() {
        return headers;
    }

    public void setHeaders(Map<String, String> headers) {
        this.headers = headers;
    }

    public boolean isRetryable() {
        return retryable;
    }

    /**
     * Only for a request which may reach the webstore twice, and which does not block the thread of a player
     * or of the server while it waits for the next attempt.
     */
    public void setRetryable(boolean retryable) {
        this.retryable = retryable;
    }

    public boolean isEmptyResponseAllowed() {
        return emptyResponseAllowed;
    }

    public void setEmptyResponseAllowed(boolean emptyResponseAllowed) {
        this.emptyResponseAllowed = emptyResponseAllowed;
    }
}