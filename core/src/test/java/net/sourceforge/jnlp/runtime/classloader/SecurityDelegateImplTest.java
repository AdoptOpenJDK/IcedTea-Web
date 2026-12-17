package net.sourceforge.jnlp.runtime.classloader;

import net.adoptopenjdk.icedteaweb.jnlp.element.security.SecurityDesc;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SecurityDelegateImplTest {

    @Test
    public void runInSandboxIsPermittedWhenSecurityManagerIsSupported() {
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(true, null, false));
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(true, "false", false));
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(true, "true", false));
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(true, null, true));
    }

    @Test
    public void runInSandboxWithoutSecurityManagerRequiresNoSandboxProperty() {
        assertFalse(SecurityDelegateImpl.isRunInSandboxPermitted(false, null, false));
        assertFalse(SecurityDelegateImpl.isRunInSandboxPermitted(false, "", false));
        assertFalse(SecurityDelegateImpl.isRunInSandboxPermitted(false, "false", false));
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(false, "true", false));
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(false, "TRUE", false));
    }

    @Test
    public void runInSandboxWithoutSecurityManagerIsPermittedIfUserDisabledSecurity() {
        // -nosecurity / deployment.nosecurity: no sandbox, as with older Java versions
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(false, null, true));
        assertTrue(SecurityDelegateImpl.isRunInSandboxPermitted(false, "false", true));
    }

    @Test
    public void signedApplicationRequestingAllPermissionsDoesNotRequireSandbox() {
        assertFalse(SecurityDelegateImpl.requiresSandbox(SecurityDesc.ALL_PERMISSIONS, true));
    }

    @Test
    public void unsignedOrPartiallySignedCodeRequiresSandbox() {
        // unsigned code is sandboxed by JNLPClassLoader.getPermissions even if the JNLP file requests all-permissions
        assertTrue(SecurityDelegateImpl.requiresSandbox(SecurityDesc.ALL_PERMISSIONS, false));
        assertTrue(SecurityDelegateImpl.requiresSandbox(SecurityDesc.SANDBOX_PERMISSIONS, false));
    }

    @Test
    public void applicationNotRequestingAllPermissionsRequiresSandbox() {
        assertTrue(SecurityDelegateImpl.requiresSandbox(SecurityDesc.SANDBOX_PERMISSIONS, true));
        assertTrue(SecurityDelegateImpl.requiresSandbox(SecurityDesc.J2EE_PERMISSIONS, true));
        assertTrue(SecurityDelegateImpl.requiresSandbox((Object) null, true));
        assertTrue(SecurityDelegateImpl.requiresSandbox((SecurityDesc) null, true));
    }
}
