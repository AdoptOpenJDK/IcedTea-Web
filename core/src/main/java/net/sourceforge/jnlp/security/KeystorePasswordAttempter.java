/* CertificatePane.java
 Copyright (C) 2015 Red Hat, Inc.

 This file is part of IcedTea.

IcedTea is free software; you can redistribute it and/or modify it under the
terms of the GNU General Public License as published by the Free Software
Foundation, version 2.

IcedTea is distributed in the hope that it will be useful, but WITHOUT ANY
WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
PARTICULAR PURPOSE. See the GNU General Public License for more details.

You should have received a copy of the GNU General Public License along with
IcedTea; see the file COPYING. If not, write to the
Free Software Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA
02110-1301 USA.

Linking this library statically or dynamically with other modules is making a
combined work based on this library. Thus, the terms and conditions of the GNU
General Public License cover the whole combination.

As a special exception, the copyright holders of this library give you
permission to link this library with independent modules to produce an
executable, regardless of the license terms of these independent modules, and
to copy and distribute the resulting executable under terms of your choice,
provided that you also meet, for each linked independent module, the terms and
conditions of the license of that module. An independent module is a module
which is not derived from or based on this library. If you modify this library,
you may extend this exception to your version of the library, but you are not
obligated to do so. If you do not wish to do so, delete this exception
statement from your version.
*/
package net.sourceforge.jnlp.security;

import net.adoptopenjdk.icedteaweb.IcedTeaWebConstants;
import net.adoptopenjdk.icedteaweb.i18n.Translator;
import net.adoptopenjdk.icedteaweb.logging.Logger;
import net.adoptopenjdk.icedteaweb.logging.LoggerFactory;
import net.sourceforge.jnlp.config.ConfigurationConstants;
import net.sourceforge.jnlp.runtime.JNLPRuntime;
import net.sourceforge.jnlp.util.logging.OutputController;

import javax.net.ssl.KeyManagerFactory;
import javax.swing.JOptionPane;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.Key;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.UnrecoverableEntryException;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

class KeystorePasswordAttempter {

    private static final Logger LOG = LoggerFactory.getLogger(KeystorePasswordAttempter.class);

    private static final char[] DEFAULT_PASSWORD = "changeit".toCharArray();

    static char[] getTrustedCertsPassword() {
        return DEFAULT_PASSWORD.clone();
    }

    static class SavedPassword {

        private final char[] pass;

        public SavedPassword(char[] pass) {
            this.pass = pass;
        }
    }

    abstract static class KeystoreOperation {

        protected final KeyManagerFactory kmf;
        protected final KeyStore ks;
        protected final String alias;
        protected final Key key;
        protected final Certificate[] certChain;
        protected final File f;

        public KeystoreOperation(KeyStore ks, File f) {
            this(null, ks, null, null, null, f);
        }

        public KeystoreOperation(KeyStore ks, String alias, Key key, Certificate[] certChain) {
            this(null, ks, alias, key, certChain, null);
        }

        public KeystoreOperation(KeyManagerFactory kmf, KeyStore ks) {
            this(kmf, ks, null, null, null, null);
        }

        public KeystoreOperation(KeyManagerFactory kmf, KeyStore ks, String alias, Key key, Certificate[] certChain, File f) {
            this.kmf = kmf;
            this.ks = ks;
            this.alias = alias;
            this.key = key;
            this.certChain = certChain;
            this.f = f;
        }

        boolean isLoad() {
            return false;
        }

        boolean isStore() {
            return false;
        }

        abstract Key operateKeystore(char[] pass) throws KeyStoreException, NoSuchAlgorithmException, UnrecoverableKeyException, IOException, CertificateException;

        abstract String getId();

    }

    static final KeystorePasswordAttempter INSTANCE = new KeystorePasswordAttempter(new SavedPassword(getTrustedCertsPassword()));
    private final List<SavedPassword> passes;
    private final Map<String, SavedPassword> successfulPerKeystore = new ConcurrentHashMap<>();
    /**
     * Keystores loaded without password, mapped to the aliases which were visible after that load.
     * Entries which are encrypted in the file (e.g. certificates in a PKCS12 file) are not visible then and must be
     * restored from the file before such a keystore is stored, otherwise they would be lost.
     * KeyStore does not override equals/hashCode, so this map works on identity and does not keep keystores alive.
     */
    private final Map<KeyStore, Set<String>> loadedWithoutPassword = Collections.synchronizedMap(new WeakHashMap<>());

    private KeystorePasswordAttempter(SavedPassword... initialPasswords) {
        //read on every keystore operation, written only when the user enters a new password
        passes = new CopyOnWriteArrayList<>(initialPasswords);
    }

    /**
     * Forgets all passwords entered by the user. Intended for tests, as the attempter is a shared singleton.
     */
    void reset() {
        passes.clear();
        passes.add(new SavedPassword(getTrustedCertsPassword()));
        successfulPerKeystore.clear();
        loadedWithoutPassword.clear();
    }

    Key unlockKeystore(KeystoreOperation operation) throws KeyStoreException, NoSuchAlgorithmException, UnrecoverableKeyException, IOException, CertificateException {
        final String keyStorePath = operation.f != null ? operation.f.getCanonicalPath() : "Unknown";
        final SavedPassword successfulKey = successfulPerKeystore.get(keyStorePath);
        final boolean checkIntegrity = Boolean.parseBoolean(JNLPRuntime.getConfiguration().getProperty(ConfigurationConstants.KEY_SECURITY_CHECK_KEYSTORE_INTEGRITY_WITH_PASSWORD));

        if (!checkIntegrity && operation.isLoad()) {
            //loading without password skips the integrity check, so a wrong password can not be the cause of a failure - do not prompt
            //beware: encrypted entries (e.g. certificates in a PKCS12 file) are not readable without password
            LOG.debug("Loading keystore {} without password integrity verification", keyStorePath);
            final Key result = operation.operateKeystore(null);
            loadedWithoutPassword.put(operation.ks, new HashSet<>(Collections.list(operation.ks.aliases())));
            return result;
        }

        Exception firstEx = null;
        String messages = "";
        final List<SavedPassword> localPasses = new ArrayList<>();
        if (successfulKey != null) {
            //successful must be first. If it is not, then writing to keystore by illegal password, will kill keystore's integrity
            localPasses.add(successfulKey);
        }
        addIfAbsent(localPasses, new SavedPassword(getTrustedCertsPassword()));
        //passwords the user entered for other keystores; safe to try, as a store verifies the password before writing
        for (SavedPassword known : passes) {
            addIfAbsent(localPasses, known);
        }
        for (int i = 0; i < localPasses.size(); i++) {
            final SavedPassword pass = localPasses.get(i);
            boolean passwordVerified = false;
            try {
                if (operation.isStore()) {
                    final KeyStore onDisk = verifyPassword(operation, pass);
                    passwordVerified = true;
                    if (onDisk != null) {
                        LOG.debug("Verified password for keystore {}; proceeding with save", keyStorePath);
                        restoreEntriesHiddenByPasswordlessLoad(operation.ks, onDisk, pass, keyStorePath);
                    }
                }
                final Key result = operation.operateKeystore(pass.pass);
                if (operation.f != null) {
                    successfulPerKeystore.put(keyStorePath, pass);
                }
                if (operation.isLoad() || operation.isStore()) {
                    //loaded with password, or stored after restoring hidden entries: the keystore holds every entry of the file
                    loadedWithoutPassword.remove(operation.ks);
                }
                if (operation.isStore()) {
                    LOG.debug("Saved keystore {}", keyStorePath);
                }
                return result;
            } catch (KeyStoreException | NoSuchAlgorithmException | UnrecoverableKeyException | IOException | CertificateException ex) {
                if (operation.isStore() && (passwordVerified || !(ex instanceof IOException)
                        || !(ex.getCause() instanceof UnrecoverableKeyException))) {
                    if (passwordVerified) {
                        LOG.error("Failed to save keystore {} after password verification: {}", keyStorePath, ex.getMessage());
                    } else {
                        LOG.error("Cannot verify the password of keystore {} for reasons other than a wrong password; not saving: {}", keyStorePath, ex.getMessage());
                    }
                    throw ex;
                }
                if (firstEx == null) {
                    firstEx = ex;
                }
                messages += "\n'" + ex.getMessage() + "'";
                LOG.error(IcedTeaWebConstants.DEFAULT_ERROR_MESSAGE, ex);
                //tried all known, ask for new or finally die
                if (i + 1 == localPasses.size()) {
                    String s1 = Translator.R("KSresultUntilNow", messages, operation.getId(), keyStorePath, localPasses.size());
                    LOG.info(s1);
                    LOG.debug("Keystore {} attempt failed; prompting for a password", keyStorePath);
                    if (JNLPRuntime.isHeadless()) {
                        OutputController.getLogger().printOutLn(s1 + "\n" + Translator.R("KSheadlesWarning"));
                        final String s = OutputController.getLogger().readLine();
                        if (s == null || s.trim().isEmpty()) {
                            LOG.debug("Password prompt cancelled for keystore {}", keyStorePath);
                            finish(firstEx);
                        } else {
                            addNewPassword(s, localPasses);
                        }
                    } else {
                        final String s = JOptionPane.showInputDialog(null, s1 + "\n" + Translator.R("KSnwPassHelp"), Translator.R("KSTitle"), JOptionPane.OK_CANCEL_OPTION);
                        if (s == null) {
                            LOG.debug("Password prompt cancelled for keystore {}", keyStorePath);
                            finish(firstEx);
                        } else {
                            addNewPassword(s, localPasses);
                        }
                    }
                    //user already read all messages, now show only last one
                    messages = "";
                }
            }
        }
        return null;
    }

    /**
     * ks.store() accepts any password, so loading the existing file is the only way to ensure
     * the keystore is not re-written with a password different from the original one.
     */
    private static KeyStore verifyPassword(KeystoreOperation operation, SavedPassword pass) throws KeyStoreException, NoSuchAlgorithmException, IOException, CertificateException {
        if (operation.f == null) {
            return null;
        }
        final KeyStore verification = KeyStore.getInstance(operation.ks.getType(), operation.ks.getProvider());
        try (FileInputStream fis = new FileInputStream(operation.f)) {
            //throws IOException if password is wrong
            verification.load(fis, pass.pass);
        }
        return verification;
    }

    /**
     * A keystore loaded without password may miss entries which are encrypted in the file. Copies those entries from
     * the file (loaded with the verified password) into the keystore about to be stored. Entries which were visible
     * at load time and are now missing were removed on purpose and are not restored.
     */
    private void restoreEntriesHiddenByPasswordlessLoad(KeyStore ks, KeyStore onDisk, SavedPassword pass, String keyStorePath) throws KeyStoreException, NoSuchAlgorithmException {
        final Set<String> visibleAtLoad = loadedWithoutPassword.get(ks);
        if (visibleAtLoad == null) {
            return;
        }
        for (String alias : Collections.list(onDisk.aliases())) {
            if (visibleAtLoad.contains(alias) || ks.containsAlias(alias)) {
                continue;
            }
            final KeyStore.ProtectionParameter protection = onDisk.isKeyEntry(alias) ? new KeyStore.PasswordProtection(pass.pass) : null;
            try {
                ks.setEntry(alias, onDisk.getEntry(alias, protection), protection);
                LOG.debug("Restored entry '{}' of keystore {} which was not readable without password", alias, keyStorePath);
            } catch (UnrecoverableEntryException ex) {
                throw new KeyStoreException("Cannot restore entry '" + alias + "' of keystore " + keyStorePath, ex);
            }
        }
    }

    private static void addIfAbsent(List<SavedPassword> list, SavedPassword candidate) {
        for (SavedPassword existing : list) {
            if (Arrays.equals(existing.pass, candidate.pass)) {
                return;
            }
        }
        list.add(candidate);
    }

    private void addNewPassword(String s, List<SavedPassword> localPases) {
        SavedPassword users = new SavedPassword(s.toCharArray());
        addIfAbsent(passes, users);
        localPases.add(users);
    }

    private void finish(Exception ex) throws KeyStoreException, NoSuchAlgorithmException, UnrecoverableKeyException, IOException, CertificateException {
        if (ex instanceof KeyStoreException) {
            throw (KeyStoreException) ex;
        } else if (ex instanceof NoSuchAlgorithmException) {
            throw (NoSuchAlgorithmException) ex;
        } else if (ex instanceof UnrecoverableKeyException) {
            throw (UnrecoverableKeyException) ex;
        } else if (ex instanceof IOException) {
            throw (IOException) ex;
        } else if (ex instanceof CertificateException) {
            throw (CertificateException) ex;
        } else {
            throw new RuntimeException("Unexpected exception", ex);
        }
    }
}
