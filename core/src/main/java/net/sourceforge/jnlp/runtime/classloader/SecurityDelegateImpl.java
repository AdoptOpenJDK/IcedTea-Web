package net.sourceforge.jnlp.runtime.classloader;

import net.adoptopenjdk.icedteaweb.IcedTeaWebConstants;
import net.adoptopenjdk.icedteaweb.client.parts.dialogs.security.appletextendedsecurity.UnsignedAppletTrustConfirmation;
import net.adoptopenjdk.icedteaweb.jnlp.element.resource.JARDesc;
import net.adoptopenjdk.icedteaweb.jnlp.element.security.AppletPermissionLevel;
import net.adoptopenjdk.icedteaweb.jnlp.element.security.SecurityDesc;
import net.adoptopenjdk.icedteaweb.logging.Logger;
import net.adoptopenjdk.icedteaweb.logging.LoggerFactory;
import net.sourceforge.jnlp.JNLPFile;
import net.sourceforge.jnlp.LaunchException;
import net.sourceforge.jnlp.config.ConfigurationConstants;
import net.sourceforge.jnlp.runtime.JNLPRuntime;
import net.sourceforge.jnlp.runtime.JvmRuntimeSupport;
import net.sourceforge.jnlp.security.PluginAppVerifier;
import net.sourceforge.jnlp.tools.JarCertVerifier;

import java.net.URL;
import java.security.Permission;
import java.util.Collection;

import static net.adoptopenjdk.icedteaweb.i18n.Translator.R;
import static net.sourceforge.jnlp.LaunchException.FATAL;

/**
 * Handles security decision logic for the JNLPClassLoader, eg which
 * permission level to assign to JARs.
 */
public class SecurityDelegateImpl implements SecurityDelegate {

    private static final Logger LOG = LoggerFactory.getLogger(SecurityDelegateImpl.class);

    private final JNLPClassLoader classLoader;
    private boolean runInSandbox;
    private boolean promptedForPartialSigning;

    SecurityDelegateImpl(final JNLPClassLoader classLoader) {
        this.classLoader = classLoader;
        runInSandbox = false;
    }

    boolean isPluginApplet() {
        return false;
    }

    @Override
    public SecurityDesc getCodebaseSecurityDesc(final JARDesc jarDesc, final URL codebaseHost) {
        if (runInSandbox) {
            return new SecurityDesc(classLoader.getJNLPFile(), AppletPermissionLevel.NONE,
                    SecurityDesc.SANDBOX_PERMISSIONS,
                    codebaseHost);
        } else if (isPluginApplet()) {
            try {
                if (JarCertVerifier.isJarSigned(jarDesc, new PluginAppVerifier(), classLoader.getTracker())) {
                    return new SecurityDesc(classLoader.getJNLPFile(), AppletPermissionLevel.NONE,
                            SecurityDesc.ALL_PERMISSIONS,
                            codebaseHost);
                } else {
                    return new SecurityDesc(classLoader.getJNLPFile(), AppletPermissionLevel.NONE,
                            SecurityDesc.SANDBOX_PERMISSIONS,
                            codebaseHost);
                }
            } catch (final Exception e) {
                LOG.error(IcedTeaWebConstants.DEFAULT_ERROR_MESSAGE, e);
                return new SecurityDesc(classLoader.getJNLPFile(), AppletPermissionLevel.NONE,
                        SecurityDesc.SANDBOX_PERMISSIONS,
                        codebaseHost);
            }
        } else {
            return classLoader.getJNLPFile().getSecurity();
        }
    }

    @Override
    public SecurityDesc getClassLoaderSecurity(final URL codebaseHost) throws LaunchException {
        if (isPluginApplet()) {
            if (!runInSandbox && classLoader.getSigning()) {
                return new SecurityDesc(classLoader.getJNLPFile(), AppletPermissionLevel.NONE,
                        SecurityDesc.ALL_PERMISSIONS,
                        codebaseHost);
            } else {
                return new SecurityDesc(classLoader.getJNLPFile(), AppletPermissionLevel.NONE,
                        SecurityDesc.SANDBOX_PERMISSIONS,
                        codebaseHost);
            }
        } else
            /*
             * Various combinations of the jars being signed and <security> tags being
             * present are possible. They are treated as follows
             *
             * Jars          JNLP File         Result
             *
             * Signed        <security>        Appropriate Permissions
             * Signed        no <security>     Sandbox
             * Unsigned      <security>        Error
             * Unsigned      no <security>     Sandbox
             *
             */
            if (!runInSandbox && !classLoader.getSigning()
                    && !classLoader.getJNLPFile().getSecurity().getSecurityType().equals(SecurityDesc.SANDBOX_PERMISSIONS)) {
                if (classLoader.jcv.allJarsSigned()) {
                    LaunchException ex = new LaunchException(classLoader.getJNLPFile(), null, FATAL, "Application Error", "The JNLP application is not fully signed by a single cert.", "The JNLP application has its components individually signed, however there must be a common signer to all entries.");
                    JNLPClassLoader.consultCertificateSecurityException(ex);
                    return consultResult(codebaseHost);
                } else {
                    LaunchException ex = new LaunchException(classLoader.getJNLPFile(), null, FATAL, "Application Error", "Cannot grant permissions to unsigned jars.", "Application requested security permissions, but jars are not signed.");
                    JNLPClassLoader.consultCertificateSecurityException(ex);
                    return consultResult(codebaseHost);
                }
            } else return consultResult(codebaseHost);
    }

    private SecurityDesc consultResult(URL codebaseHost) {
        if (!runInSandbox && classLoader.getSigning()) {
            return classLoader.getJNLPFile().getSecurity();
        } else {
            return new SecurityDesc(classLoader.getJNLPFile(), AppletPermissionLevel.NONE,
                    SecurityDesc.SANDBOX_PERMISSIONS,
                    codebaseHost);
        }
    }

    @Override
    public SecurityDesc getJarPermissions(final URL codebaseHost) {
        if (!runInSandbox && classLoader.jcv.isFullySigned()) {
            // Already trust application, nested jar should be given
            return new SecurityDesc(classLoader.getJNLPFile(), AppletPermissionLevel.NONE,
                    SecurityDesc.ALL_PERMISSIONS,
                    codebaseHost);
        } else {
            return new SecurityDesc(classLoader.getJNLPFile(), AppletPermissionLevel.NONE,
                    SecurityDesc.SANDBOX_PERMISSIONS,
                    codebaseHost);
        }
    }

    @Override
    public void setRunInSandbox() throws LaunchException {
        checkSandboxAvailable(classLoader.getJNLPFile(), "The application should run in a sandbox");

        if (runInSandbox && classLoader.getSecurity() != null
                && !classLoader.jarLocationSecurityMap.isEmpty()) {
            throw new LaunchException(classLoader.getJNLPFile(), null, FATAL, "Initialization Error", "Run in Sandbox call performed too late.", "The classloader was notified to run the applet sandboxed, but security settings were already initialized.");
        }

        JNLPRuntime.reloadPolicy();
        // ensure that we have the most up-to-date custom policy loaded since the user may have just launched PolicyEditor
        // to create a custom policy for the applet they are about to run
        this.runInSandbox = true;
    }

    /**
     * @param securityManagerSupported whether a SecurityManager can be installed (false on Java 24+, JEP 486)
     * @param noSandbox                whether running without sandbox was accepted (-java24nosandbox or
     *                                 {@link ConfigurationConstants#KEY_NOSANDBOX}), see {@link JNLPRuntime#isNoSandbox()}
     * @param securityDisabledByUser   whether the user disabled security explicitly (-nosecurity or
     *                                 {@link ConfigurationConstants#KEY_NOSECURITY}), see {@link JNLPRuntime#isSecurityDisabledByUser()}
     * @return true if code which would need a sandbox may run
     */
    static boolean isRunInSandboxPermitted(final boolean securityManagerSupported, final boolean noSandbox,
                                           final boolean securityDisabledByUser) {
        return securityManagerSupported || securityDisabledByUser || noSandbox;
    }

    /**
     * Ensures that code which would need a sandbox may run although no sandbox can be enforced.
     * <p>
     * Since Java 24 there is no SecurityManager (JEP 486). Code that would be confined to a sandbox
     * (unsigned code, code of applications not requesting all-permissions, or a sandbox chosen by the user)
     * would therefore run with the full permissions of the user. This is only allowed if the user explicitly
     * accepted it, either by setting {@link ConfigurationConstants#KEY_NOSANDBOX} to true (or the -java24nosandbox
     * command line argument) or by disabling security
     * (-nosecurity or {@link ConfigurationConstants#KEY_NOSECURITY}). The latter is consistent with older Java
     * versions, where disabling security means that no SecurityManager is installed and no sandbox is enforced.
     * Does nothing if a SecurityManager is supported (Java &lt; 24).
     *
     * @param file   the JNLP file of the application, used for the error message
     * @param reason why a sandbox would be needed, used for logging
     * @throws LaunchException if no sandbox is available and the user did not accept running without it
     */
    static void checkSandboxAvailable(final JNLPFile file, final String reason) throws LaunchException {
        final boolean securityManagerSupported = JvmRuntimeSupport.isSecurityManagerSupported();
        if (securityManagerSupported) {
            return;
        }
        final boolean noSandbox = JNLPRuntime.isNoSandbox();
        final boolean securityDisabledByUser = JNLPRuntime.isSecurityDisabledByUser();
        if (!isRunInSandboxPermitted(securityManagerSupported, noSandbox, securityDisabledByUser)) {
            LOG.error("{}, but there is no SecurityManager on Java 24+ (JEP 486), running without sandbox was not accepted"
                    + " (-java24nosandbox / {}) and security was not disabled (-nosecurity / {}). Not running it.",
                    reason, ConfigurationConstants.KEY_NOSANDBOX, ConfigurationConstants.KEY_NOSECURITY);
            throw new LaunchException(file, null, FATAL, "Launch Error",
                    R("LSandboxNotAvailable"), R("LSandboxNotAvailableInfo", ConfigurationConstants.KEY_NOSANDBOX));
        }
        LOG.warn("{}, but there is no SecurityManager on Java 24+ (JEP 486). It runs without sandbox because {}.", reason,
                securityDisabledByUser ? "security was disabled (-nosecurity / " + ConfigurationConstants.KEY_NOSECURITY + ")"
                        : "running without sandbox was accepted (-java24nosandbox / " + ConfigurationConstants.KEY_NOSANDBOX + ")");
    }

    /**
     * Returns whether code would be confined to a sandbox (with a SecurityManager).
     * <p>
     * Code only gets full permissions if it is signed and the application requests all-permissions,
     * see {@link JNLPClassLoader#getPermissions(java.security.CodeSource)}. Everything else is sandboxed;
     * this includes j2ee-application-client-permissions, which is a restricted permission set as well.
     *
     * @param security    the security descriptor of the class loader or jar (may be null)
     * @param fullySigned whether all the code concerned is signed
     * @return true if the code would need a sandbox
     */
    static boolean requiresSandbox(final SecurityDesc security, final boolean fullySigned) {
        return requiresSandbox(security == null ? null : security.getSecurityType(), fullySigned);
    }

    /**
     * @param securityType the security type of the class loader or jar, e.g. {@link SecurityDesc#ALL_PERMISSIONS} (may be null)
     * @param fullySigned  whether all the code concerned is signed
     * @return true if the code would need a sandbox
     * @see #requiresSandbox(SecurityDesc, boolean)
     */
    static boolean requiresSandbox(final Object securityType, final boolean fullySigned) {
        return !fullySigned || !SecurityDesc.ALL_PERMISSIONS.equals(securityType);
    }

    @Override
    public void promptUserOnPartialSigning() throws LaunchException {
        if (promptedForPartialSigning) {
            return;
        }
        // the unsigned part of a partially signed application would be sandboxed
        checkSandboxAvailable(classLoader.getJNLPFile(), "The application is partially signed and its unsigned code would run in a sandbox");
        promptedForPartialSigning = true;
        UnsignedAppletTrustConfirmation.checkPartiallySignedWithUserIfRequired(this, classLoader.getJNLPFile(), classLoader.jcv);
    }

    @Override
    public boolean getRunInSandbox() {
        return this.runInSandbox;
    }

    void addPermission(final Permission perm) {
        classLoader.addPermission(perm);
    }

    @Override
    public void addPermissions(final Collection<Permission> perms) {
        for (final Permission perm : perms) {
            addPermission(perm);
        }
    }

}
