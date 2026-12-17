package net.donationstore.http;

import okhttp3.Call;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

import java.io.Closeable;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The connections to the webstore. A plugin makes one when it is enabled, and closes it when it is disabled.
 */
public class HttpService implements Closeable {

    private final OkHttpClient client;
    private final CountDownLatch closed = new CountDownLatch(1);

    public HttpService() {
        this(Duration.ofSeconds(30));
    }

    HttpService(Duration callTimeout) {
        client = new OkHttpClient.Builder()
                .connectTimeout(Duration.ofSeconds(10))
                .readTimeout(Duration.ofSeconds(10))
                .writeTimeout(Duration.ofSeconds(10))
                .callTimeout(callTimeout)
                // A redirect from HTTPS to HTTP would send the secret key without encryption
                .followSslRedirects(false)
                // An interceptor, because close() can already see and cancel the call when this runs
                .addInterceptor(chain -> {
                    if (isCancelled(chain.request())) {
                        throw new IOException("Canceled");
                    }
                    return chain.proceed(chain.request());
                })
                .build();
    }

    Response execute(Request request) throws IOException {
        if (request.body() != null && request.body().isOneShot()) {
            // The webstore may have closed an idle connection, and this request gets only one chance
            client.connectionPool().evictAll();
        }
        return client.newCall(request).execute();
    }

    /**
     * Waits before a retry.
     *
     * @return false when the service was closed
     */
    boolean pause(long millis) throws InterruptedException {
        return !closed.await(millis, TimeUnit.MILLISECONDS);
    }

    /**
     * Only for requests which read from the webstore. A request which changes something may finish after the
     * service is closed, because it would not be known whether the webstore already did it.
     */
    boolean isCancelled(Request request) {
        return isClosed() && request.method().equals("GET");
    }

    private boolean isClosed() {
        return closed.getCount() == 0;
    }

    @Override
    public void close() {
        closed.countDown();
        for (Call call : client.dispatcher().runningCalls()) {
            if (isCancelled(call.request())) {
                call.cancel();
            }
        }
        releaseConnections();
    }

    /**
     * Called after each request, because one which finishes after close() returns its connection to the pool.
     */
    void releaseConnections() {
        if (isClosed()) {
            client.connectionPool().evictAll();
        }
    }
}
