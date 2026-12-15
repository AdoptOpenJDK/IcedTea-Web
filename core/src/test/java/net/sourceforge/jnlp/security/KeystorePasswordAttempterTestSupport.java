package net.sourceforge.jnlp.security;

/**
 * Gives tests outside this package access to the state of the shared {@link KeystorePasswordAttempter}.
 */
public final class KeystorePasswordAttempterTestSupport {

    private KeystorePasswordAttempterTestSupport() {
    }

    /**
     * Forgets all passwords entered in previous tests, so each test starts with only the default password.
     */
    public static void forgetPasswords() {
        KeystorePasswordAttempter.INSTANCE.reset();
    }
}
