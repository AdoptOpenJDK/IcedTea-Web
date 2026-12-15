package net.adoptopenjdk.icedteaweb.resources;

import java.io.IOException;
import java.net.URL;

/**
 * Signals that a server answered a request with a non-successful (non 2xx) HTTP status code.
 */
public class HttpStatusException extends IOException {

    private final URL url;
    private final int statusCode;

    public HttpStatusException(final URL url, final int statusCode) {
        super("Request returned " + statusCode + " for URL " + url);
        this.url = url;
        this.statusCode = statusCode;
    }

    public URL getUrl() {
        return url;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public boolean isClientError() {
        return statusCode >= 400 && statusCode < 500;
    }

    public boolean isServerError() {
        return statusCode >= 500 && statusCode < 600;
    }
}
