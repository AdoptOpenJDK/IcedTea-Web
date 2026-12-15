package net.adoptopenjdk.icedteaweb.client;

import net.sourceforge.jnlp.JnlpFileLoadException;
import org.junit.Test;

import java.net.URL;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.ResourceBundle;

import static net.adoptopenjdk.icedteaweb.i18n.Translator.R;
import static net.sourceforge.jnlp.JnlpFileLoadException.Kind.OTHER;
import static net.sourceforge.jnlp.JnlpFileLoadException.Kind.SERVER_NOT_REACHABLE;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class JnlpFileLoadErrorDialogTest {

    private static final String BUNDLE = "net.adoptopenjdk.icedteaweb.i18n.Messages";
    private static final String URL_STRING = "https://volta.example.com/volta/launcher.jnlp";
    private static final URL LOCATION = url(URL_STRING);

    @Test
    public void displayNameIsApplicationNameIfKnown() {
        assertEquals("VOLTA Dev", JnlpFileLoadErrorDialog.getDisplayName(LOCATION, "  VOLTA Dev "));
    }

    @Test
    public void displayNameIsLocationIfApplicationNameIsUnknown() {
        assertEquals(URL_STRING, JnlpFileLoadErrorDialog.getDisplayName(LOCATION, null));
        assertEquals(URL_STRING, JnlpFileLoadErrorDialog.getDisplayName(LOCATION, " "));
    }

    @Test
    public void messageContainsDisplayName() {
        final String message = JnlpFileLoadErrorDialog.createMessage(SERVER_NOT_REACHABLE, "VOLTA Dev");
        assertEquals(R("JLEServerNotReachable", "VOLTA Dev"), message);
        assertTrue(message.startsWith("VOLTA Dev"));
    }

    @Test
    public void displayNameIsNotInterpretedAsMessageFormat() {
        assertTrue(JnlpFileLoadErrorDialog.createMessage(OTHER, "App's {1} name").startsWith("App's {1} name"));
    }

    @Test
    public void titleIsGeneric() {
        assertEquals(R("JLETitle"), JnlpFileLoadErrorDialog.getTitle());
        assertFalse(JnlpFileLoadErrorDialog.getTitle().contains("{0}"));
    }

    @Test
    public void everyKindHasItsOwnMessage() {
        for (JnlpFileLoadException.Kind kind : JnlpFileLoadException.Kind.values()) {
            for (JnlpFileLoadException.Kind other : JnlpFileLoadException.Kind.values()) {
                if (kind != other) {
                    assertNotEquals(JnlpFileLoadErrorDialog.getMessageKey(kind), JnlpFileLoadErrorDialog.getMessageKey(other));
                }
            }
        }
    }

    @Test
    public void noApplicationNameIfNotCached() {
        assertFalse(JnlpFileLoadErrorDialog.findApplicationNameInCache(null).isPresent());
        assertFalse(JnlpFileLoadErrorDialog.findApplicationNameInCache(url("file:///does/not/exist.jnlp")).isPresent());
        assertFalse(JnlpFileLoadErrorDialog.findApplicationNameInCache(url("https://not-cached.example.com/app-" + System.nanoTime() + ".jnlp")).isPresent());
    }

    @Test
    public void allMessagesAreTranslated() {
        final ResourceBundle en = ResourceBundle.getBundle(BUNDLE, Locale.ROOT);
        for (Locale locale : new Locale[]{Locale.GERMAN, Locale.FRENCH}) {
            final ResourceBundle localized = ResourceBundle.getBundle(BUNDLE, locale);
            assertEquals(locale.getLanguage(), localized.getLocale().getLanguage());
            assertNotEquals("JLETitle not translated for " + locale, en.getString("JLETitle"), localized.getString("JLETitle"));
            for (JnlpFileLoadException.Kind kind : JnlpFileLoadException.Kind.values()) {
                final String key = JnlpFileLoadErrorDialog.getMessageKey(kind);
                assertNotEquals(key + " not translated for " + locale, en.getString(key), localized.getString(key));
            }
        }
    }

    @Test
    public void serverNotReachableMessagesMatchSpecification() {
        assertEquals("VOLTA couldn’t be started because the server isn’t responding. Please try again later. If the problem persists, contact your application support or system administrator.",
                format(Locale.ROOT, "JLEServerNotReachable"));
        assertEquals("VOLTA konnte nicht gestartet werden, weil der Server nicht reagiert. Bitte versuchen Sie es später erneut. Wenn das Problem weiterhin besteht, wenden Sie sich an den Anwendungssupport oder Ihren Systemadministrator.",
                format(Locale.GERMAN, "JLEServerNotReachable"));
        assertEquals("VOLTA n’a pas pu être démarré, car le serveur ne répond pas. Veuillez réessayer plus tard. Si le problème persiste, contactez le support de votre application ou votre administrateur système.",
                format(Locale.FRENCH, "JLEServerNotReachable"));
    }

    private static String format(Locale locale, String key) {
        return MessageFormat.format(ResourceBundle.getBundle(BUNDLE, locale).getString(key), "VOLTA");
    }

    private static URL url(String s) {
        try {
            return new URL(s);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
