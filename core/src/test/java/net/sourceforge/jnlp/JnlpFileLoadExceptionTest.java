package net.sourceforge.jnlp;

import net.adoptopenjdk.icedteaweb.resources.HttpStatusException;
import net.adoptopenjdk.icedteaweb.resources.ResourceUnavailableException;
import net.adoptopenjdk.icedteaweb.xmlparser.ParseException;
import org.junit.Test;

import javax.net.ssl.SSLHandshakeException;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;

import static net.sourceforge.jnlp.JnlpFileLoadException.Kind.INVALID_FILE;
import static net.sourceforge.jnlp.JnlpFileLoadException.Kind.NOT_AVAILABLE_ON_SERVER;
import static net.sourceforge.jnlp.JnlpFileLoadException.Kind.OTHER;
import static net.sourceforge.jnlp.JnlpFileLoadException.Kind.SECURE_CONNECTION_FAILED;
import static net.sourceforge.jnlp.JnlpFileLoadException.Kind.SERVER_NOT_REACHABLE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class JnlpFileLoadExceptionTest {

    private static final URL LOCATION = url("https://volta.example.com/volta/launcher.jnlp");

    @Test
    public void serverNotReachable() {
        final ResourceUnavailableException cause = new ResourceUnavailableException(LOCATION, new ConnectException("Connection refused"));
        final JnlpFileLoadException ex = new JnlpFileLoadException(LOCATION, null, cause);

        assertSame(cause, ex.getCause());
        assertEquals(LOCATION, ex.getLocation());
        assertEquals("Download Error", ex.getCategory());
        assertEquals("Could not download the JNLP file at '" + LOCATION + "' (CONNECTION_FAILED).", ex.getSummary());
        assertTrue(ex.getDescription().contains("not reachable"));
    }

    @Test
    public void httpStatus() {
        final ResourceUnavailableException cause = new ResourceUnavailableException(LOCATION, new HttpStatusException(LOCATION, 404));
        final JnlpFileLoadException ex = new JnlpFileLoadException(LOCATION, null, cause);

        assertEquals("Download Error", ex.getCategory());
        assertEquals("Could not download the JNLP file at '" + LOCATION + "' (HTTP_CLIENT_ERROR, HTTP 404).", ex.getSummary());
        assertTrue(ex.getDescription().contains("did not deliver"));
    }

    @Test
    public void parseError() {
        final ParseException cause = new ParseException("invalid XML");
        final JnlpFileLoadException ex = new JnlpFileLoadException(LOCATION, null, cause);

        assertSame(cause, ex.getCause());
        assertEquals("Parse Error", ex.getCategory());
        assertEquals("Could not parse the JNLP file at '" + LOCATION + "'.", ex.getSummary());
    }

    @Test
    public void otherError() {
        final Exception cause = new IllegalStateException("something");
        final JnlpFileLoadException ex = new JnlpFileLoadException(LOCATION, null, cause);

        assertSame(cause, ex.getCause());
        assertEquals("Read Error", ex.getCategory());
        assertEquals("Could not read or parse the JNLP file at '" + LOCATION + "'.", ex.getSummary());
    }

    @Test
    public void kindServerNotReachable() {
        assertEquals(SERVER_NOT_REACHABLE, kindOf(new ConnectException("Connection refused")));
        assertEquals(SERVER_NOT_REACHABLE, kindOf(new UnknownHostException("volta.example.com")));
        assertEquals(SERVER_NOT_REACHABLE, kindOf(new SocketTimeoutException("Read timed out")));
        assertEquals(SERVER_NOT_REACHABLE, kindOf(new HttpStatusException(LOCATION, 503)));
    }

    @Test
    public void kindNotAvailableOnServer() {
        assertEquals(NOT_AVAILABLE_ON_SERVER, kindOf(new HttpStatusException(LOCATION, 404)));
        assertEquals(NOT_AVAILABLE_ON_SERVER, kindOf(new HttpStatusException(LOCATION, 403)));
    }

    @Test
    public void kindSecureConnectionFailed() {
        assertEquals(SECURE_CONNECTION_FAILED, kindOf(new SSLHandshakeException("PKIX path building failed")));
    }

    @Test
    public void kindOtherDownloadProblem() {
        assertEquals(OTHER, kindOf(new IOException("something")));
    }

    @Test
    public void kindInvalidFile() {
        assertEquals(INVALID_FILE, new JnlpFileLoadException(LOCATION, null, new ParseException("invalid XML")).getKind());
    }

    @Test
    public void kindOfOtherExceptionIsDeterminedFromCauseChain() {
        final Exception wrappedUnavailable = new RuntimeException(new ResourceUnavailableException(LOCATION, new ConnectException()));
        assertEquals(SERVER_NOT_REACHABLE, new JnlpFileLoadException(LOCATION, null, wrappedUnavailable).getKind());

        final Exception wrappedParseError = new RuntimeException(new ParseException("invalid XML"));
        assertEquals(INVALID_FILE, new JnlpFileLoadException(LOCATION, null, wrappedParseError).getKind());

        assertEquals(OTHER, new JnlpFileLoadException(LOCATION, null, new IllegalStateException("something")).getKind());
    }

    private static JnlpFileLoadException.Kind kindOf(Throwable downloadProblem) {
        return new JnlpFileLoadException(LOCATION, null, new ResourceUnavailableException(LOCATION, downloadProblem)).getKind();
    }

    private static URL url(String s) {
        try {
            return new URL(s);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
