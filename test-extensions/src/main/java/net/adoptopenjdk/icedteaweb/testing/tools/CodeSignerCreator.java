/*
 * Copyright (c) 1997, 2012, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores, CA 94065 USA
 * or visit www.oracle.com if you need additional information or have any
 * questions.
 */

package net.adoptopenjdk.icedteaweb.testing.tools;

import net.adoptopenjdk.icedteaweb.JavaSystemProperties;
import sun.security.x509.AlgorithmId;
import sun.security.x509.CertificateAlgorithmId;
import sun.security.x509.CertificateSerialNumber;
import sun.security.x509.CertificateValidity;
import sun.security.x509.CertificateVersion;
import sun.security.x509.X500Name;
import sun.security.x509.X509CertImpl;
import sun.security.x509.X509CertInfo;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.CodeSigner;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.Timestamp;
import java.security.cert.CertPath;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Date;


public class CodeSignerCreator {

    /**
     * Create an X509 Certificate signed using SHA1withRSA with a 2048 bit key.
     *
     * @param dname     Domain Name to represent the certificate
     * @param notBefore The date by which the certificate starts being valid. Cannot be null.
     * @param validity  The number of days the certificate is valid after notBefore.
     * @return An X509 certificate setup with properties using the specified parameters.
     * @throws IllegalArgumentException if a parameter is null or the validity is negative
     */
    private static X509Certificate createCert(final String dname, final Date notBefore, final int validity)
            throws IOException, GeneralSecurityException, ReflectiveOperationException {
        final int keysize = 2048;
        final String keyAlgName = "RSA";
        final String sigAlgName = "SHA1withRSA";

        if (dname == null) {
            throw new IllegalArgumentException("Required DN is null. Please specify cert Domain Name via dname");
        }
        if (notBefore == null) {
            throw new IllegalArgumentException("Required start date is null. Please specify the date at which the cert is valid via notBefore");
        }
        if (validity < 0) {
            throw new IllegalArgumentException("Required validity is negative. Please specify the number of days for which the cert is valid after the start date.");
        }

        // KeyTool#doGenKeyPair
        final X500Name x500Name = new X500Name(dname);

        final KeyPair keyPair = new KeyPair(keyAlgName, sigAlgName, keysize);
        final PrivateKey privKey = keyPair.getPrivateKey();

        final X509Certificate oldCert = keyPair.getSelfCertificate(x500Name, notBefore, validity);

        // KeyTool#doSelfCert
        final byte[] encoded = oldCert.getEncoded();
        final X509CertImpl certImpl = new X509CertImpl(encoded);
        final X509CertInfo certInfo = getCertInfo(certImpl);

        final Date notAfter = new Date(notBefore.getTime() + validity * 1000L * 24L * 60L * 60L);

        final CertificateValidity interval = new CertificateValidity(notBefore,
                notAfter);

        setCertInfo(certInfo, X509CertInfo.VALIDITY, "setValidity", interval);
        setCertInfo(certInfo, X509CertInfo.SERIAL_NUMBER, "setSerialNumber", new CertificateSerialNumber(
                new java.util.Random().nextInt() & 0x7fffffff));
        setCertInfo(certInfo, X509CertInfo.SUBJECT, "setSubject", x500Name);
        setCertInfo(certInfo, X509CertInfo.ISSUER, "setIssuer", x500Name);

        // The inner and outer signature algorithms have to match.
        // The way we achieve that is really ugly, but there seems to be no
        // other solution: We first sign the cert, then retrieve the
        // outer sigalg and use it to set the inner sigalg
        final X509CertImpl newCert = signCert(certInfo, privKey, sigAlgName);
        final AlgorithmId sigAlgid = AlgorithmId.get(newCert.getSigAlgName());
        setCertInfo(certInfo, X509CertInfo.ALGORITHM_ID, "setAlgorithmId", new CertificateAlgorithmId(sigAlgid));

        setCertInfo(certInfo, X509CertInfo.VERSION, "setVersion", new CertificateVersion(CertificateVersion.V3));

        // FIXME Figure out extensions

        return signCert(certInfo, privKey, sigAlgName);
    }

    // The methods of X509CertImpl and X509CertInfo differ between Java 17 and 21.
    // Use reflection to call the ones of the running Java.

    private static X509CertInfo getCertInfo(final X509CertImpl cert) throws ReflectiveOperationException {
        if (hasMethod(X509CertImpl.class, "getInfo")) {
            return (X509CertInfo) X509CertImpl.class.getMethod("getInfo").invoke(cert);
        }
        return (X509CertInfo) X509CertImpl.class.getMethod("get", String.class).invoke(cert, "x509.info");
    }

    private static void setCertInfo(final X509CertInfo certInfo, final String name, final String setter, final Object value)
            throws ReflectiveOperationException {
        if (hasMethod(X509CertInfo.class, setter, value.getClass())) {
            X509CertInfo.class.getMethod(setter, value.getClass()).invoke(certInfo, value);
        } else {
            X509CertInfo.class.getMethod("set", String.class, Object.class).invoke(certInfo, name, value);
        }
    }

    private static X509CertImpl signCert(final X509CertInfo certInfo, final PrivateKey privKey, final String sigAlgName)
            throws ReflectiveOperationException {
        if (hasMethod(X509CertImpl.class, "newSigned", X509CertInfo.class, PrivateKey.class, String.class)) {
            return (X509CertImpl) X509CertImpl.class.getMethod("newSigned", X509CertInfo.class, PrivateKey.class, String.class)
                    .invoke(null, certInfo, privKey, sigAlgName);
        }
        final X509CertImpl cert = X509CertImpl.class.getConstructor(X509CertInfo.class).newInstance(certInfo);
        X509CertImpl.class.getMethod("sign", PrivateKey.class, String.class).invoke(cert, privKey, sigAlgName);
        return cert;
    }

    private static boolean hasMethod(final Class<?> klass, final String name, final Class<?>... parameterTypes) {
        try {
            klass.getMethod(name, parameterTypes);
            return true;
        } catch (final NoSuchMethodException e) {
            return false;
        }
    }

    /**
     * Create a new code signer with the specified information.
     *
     * @param domainName Domain Name to represent the certificate
     * @param notBefore  The date by which the certificate starts being valid. Cannot be null.
     * @param validity   The number of days the certificate is valid after notBefore.
     * @return A code signer with the properties passed through its parameters.
     */
    public static CodeSigner getOneCodeSigner(final String domainName, final Date notBefore, final int validity)
            throws IOException, GeneralSecurityException, ReflectiveOperationException {
        final X509Certificate jarEntryCert = createCert(domainName, notBefore, validity);

        final ArrayList<X509Certificate> certs = new ArrayList<>(1);
        certs.add(jarEntryCert);

        final CertificateFactory cf = CertificateFactory.getInstance("X.509");
        final CertPath certPath = cf.generateCertPath(certs);
        final Timestamp certTimestamp = new Timestamp(jarEntryCert.getNotBefore(), certPath);
        return new CodeSigner(certPath, certTimestamp);
    }

    /**
     * A wrapper over JDK-internal CertAndKeyGen Class.
     * <p>
     * This is an internal class whose package changed between OpenJDK 7 and 8.
     * Use reflection to access the right thing.
     */
    public static class KeyPair {

        private /* CertAndKeyGen */ Object keyPair;

        public KeyPair(final String keyAlgName, final String sigAlgName, final int keySize) {
            try {
                final Class<?> certAndKeyGenClass = Class.forName(getCertAndKeyGenClass());
                final Constructor<?> constructor = certAndKeyGenClass.getDeclaredConstructor(String.class, String.class);
                keyPair = constructor.newInstance(keyAlgName, sigAlgName);

                final Method generate = certAndKeyGenClass.getMethod("generate", int.class);
                generate.invoke(keyPair, keySize);
            } catch (final ClassNotFoundException | NoSuchMethodException | SecurityException | InstantiationException |
                    IllegalAccessException | IllegalArgumentException | InvocationTargetException certAndKeyGenClassError) {
                throw new AssertionError("Unable to use CertAndKeyGen class", certAndKeyGenClassError);
            }
        }

        public PrivateKey getPrivateKey() {
            try {
                final Class<?> klass = keyPair.getClass();
                final Method method = klass.getMethod("getPrivateKey");
                return (PrivateKey) method.invoke(keyPair);
            } catch (final NoSuchMethodException | IllegalAccessException | IllegalArgumentException | InvocationTargetException error) {
                throw new AssertionError(error);
            }
        }

        public X509Certificate getSelfCertificate(final X500Name name, final Date notBefore, final long validityInDays) {
            try {
                final Class<?> klass = keyPair.getClass();
                final Method method = klass.getMethod("getSelfCertificate", X500Name.class, Date.class, long.class);
                return (X509Certificate) method.invoke(keyPair, name, notBefore, validityInDays * 24L * 60L * 60L);
            } catch (final InvocationTargetException ite) {
                throw new IllegalStateException(ite.getCause());
            } catch (final NoSuchMethodException | IllegalAccessException | IllegalArgumentException error) {
                throw new AssertionError(error);
            }
        }

        private String getCertAndKeyGenClass() {
            final String javaVersion = JavaSystemProperties.getJavaVersion();
            if (javaVersion.startsWith("1.7")) {
                return "sun.security.x509.CertAndKeyGen";
            } else if (javaVersion.startsWith("1.8") ||
                       javaVersion.matches("^(9|[1-9]\\d).*")) {
                return "sun.security.tools.keytool.CertAndKeyGen";
            } else {
                throw new AssertionError("Unrecognized Java Version");
            }
        }
    }
}
