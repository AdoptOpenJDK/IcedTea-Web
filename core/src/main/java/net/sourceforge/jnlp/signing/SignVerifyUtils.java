package net.sourceforge.jnlp.signing;

import net.adoptopenjdk.icedteaweb.Assert;
import net.adoptopenjdk.icedteaweb.logging.Logger;
import net.adoptopenjdk.icedteaweb.logging.LoggerFactory;
import net.sourceforge.jnlp.security.CertificateUtils;
import net.sourceforge.jnlp.security.KeyStores;
import net.sourceforge.jnlp.tools.CertInformation;
import net.sourceforge.jnlp.util.JarFile;
import sun.security.util.DerInputStream;
import sun.security.util.DerValue;
import sun.security.x509.NetscapeCertTypeExtension;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.security.CodeSigner;
import java.security.KeyStore;
import java.security.Timestamp;
import java.security.cert.CertPath;
import java.security.cert.CertPathValidator;
import java.security.cert.Certificate;
import java.security.cert.PKIXParameters;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.jar.JarEntry;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipException;

import static java.lang.Boolean.TRUE;
import static java.time.temporal.ChronoUnit.MONTHS;

public class SignVerifyUtils {

    private static final Logger LOG = LoggerFactory.getLogger(SignVerifyUtils.class);

    private static final String META_INF = "META-INF/";

    private static final Pattern SIG = Pattern.compile(".*" + META_INF + "SIG-.*");

    /**
     * Returns whether a file is in META-INF, and thus does not require signing.
     * <p>
     * Signature-related files under META-INF include: . META-INF/MANIFEST.MF . META-INF/SIG-* . META-INF/*.SF . META-INF/*.DSA . META-INF/*.RSA . META-INF/*.EC
     */
    static boolean isMetaInfFile(final String name) {
        if (name.endsWith("class")) {
            return false;
        }
        return name.startsWith(META_INF) && (
                name.endsWith(".MF") ||
                        name.endsWith(".SF") ||
                        name.endsWith(".DSA") ||
                        name.endsWith(".RSA") ||
                        name.endsWith(".EC") ||
                        SIG.matcher(name).matches()
        );
    }

    static CertificatesFullySigningTheJar determineCertificatesFullySigningThe(final File file) {
        Assert.requireNonNull(file, "file");

        try (final JarFile jarFile = new JarFile(file)) {
            final List<JarEntry> entries = new ArrayList<>();
            final byte[] buffer = new byte[8192];

            //CHECK: Read full Jar and see if a SecurityException happens

            final Enumeration<JarEntry> entriesEnum = jarFile.entries();
            while (entriesEnum.hasMoreElements()) {
                final JarEntry entry = entriesEnum.nextElement();
                entries.add(entry);

                try (InputStream is = jarFile.getInputStream(entry)) {
                    //noinspection StatementWithEmptyBody
                    while (is.read(buffer, 0, buffer.length) != -1) {
                        // we just read. this will throw a SecurityException
                        // if a signature/digest check fails.
                    }
                }
            }

            //Now we handle the certs
            final Map<CertPath, Integer> jarSignCount = new HashMap<>();
            final Map<CertPath, Timestamp> timestamps = new HashMap<>();
            int numSignableEntriesInJar = 0;
            final boolean jarHasManifest = jarFile.getManifest() != null;

            if (jarHasManifest) {
                for (JarEntry je : entries) {
                    final boolean isSignable = !je.isDirectory() && !isMetaInfFile(je.getName());
                    if (isSignable) {
                        numSignableEntriesInJar++;
                        final CodeSigner[] signers = je.getCodeSigners();
                        if (signers != null) {
                            for (final CodeSigner signer : signers) {
                                final CertPath certPath = signer.getSignerCertPath();
                                jarSignCount.putIfAbsent(certPath, 0);
                                jarSignCount.computeIfPresent(certPath, (cp, count) -> count + 1);
                                if (signer.getTimestamp() != null) {
                                    timestamps.putIfAbsent(certPath, signer.getTimestamp());
                                }
                            }
                        }
                    }
                }
            } else {
                // set to 1 so that unsigned jars with no manifests can't sneak in
                numSignableEntriesInJar = 1;
            }

            // Find all signers that have signed every signable entry in this jar.
            final int x = numSignableEntriesInJar;
            final Set<CertPath> result = jarSignCount.entrySet().stream()
                    .filter(entry -> entry.getValue() == x)
                    .map(Map.Entry::getKey)
                    .collect(Collectors.toSet());

            final Map<CertPath, Timestamp> resultTimestamps = timestamps.entrySet().stream()
                    .filter(entry -> result.contains(entry.getKey()))
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

            return new CertificatesFullySigningTheJar(file, result, resultTimestamps);
        } catch (ZipException e) {
            throw handleCorruptedJar(file, e);
        } catch (Exception e) {
            final String msg = "Error in verify jar " + file;
            LOG.error(msg, e);
            throw new RuntimeException(msg, e);
        }
    }

    /**
     * Deletes a corrupted jar file (if possible) and creates an exception describing what happened.
     *
     * @param corruptedFile the jar which could not be read
     * @param e the exception which occurred while reading the jar
     * @return an exception to be thrown by the caller
     */
    static RuntimeException handleCorruptedJar(final File corruptedFile, final ZipException e) {
        if (corruptedFile.exists()) {
            if (corruptedFile.delete()) {
                final String msg = "Found and deleted corrupted file " + corruptedFile + ". Please retry starting the application";
                LOG.info(msg, e);
                return new RuntimeException(msg, e);
            }
            final String msg = "Found corrupted file " + corruptedFile + ". Failed to clean cache. Please clean cache manually and restart application";
            LOG.info(msg, e);
            return new RuntimeException(msg, e);
        }
        final String msg = "Found missing file " + corruptedFile + ". Please restart application";
        LOG.info(msg, e);
        return new RuntimeException(msg, e);
    }

    public static CertInformation calculateCertInformationFor(CertPath certPath, ZonedDateTime now) {
        return calculateCertInformationFor(certPath, Collections.emptyList(), now);
    }

    /**
     * Calculates the information for a certificate which (fully) signs one or more jars.
     *
     * @param certPath   the certificate path of the signer
     * @param timestamps the timestamps (if any) of the signature in each of the signed jars. An empty optional
     *                   stands for a jar in which the signature has not been timestamped. An empty list is treated
     *                   as a single signature without timestamp.
     * @param now        the current time
     * @return the information about the certificate
     */
    public static CertInformation calculateCertInformationFor(final CertPath certPath, final List<Optional<Timestamp>> timestamps, final ZonedDateTime now) {
        final CertInformation result = new CertInformation();
        final Certificate certificate = certPath.getCertificates().get(0);
        if (certificate instanceof X509Certificate) {
            final X509Certificate x509Certificate = (X509Certificate) certificate;
            checkCertUsage(x509Certificate, result);
            if (timestamps.isEmpty()) {
                checkExpiration(x509Certificate, Optional.empty(), SignVerifyUtils::isTrustedTsa, now, result);
            } else {
                // the issues of all signatures are accumulated
                timestamps.forEach(timestamp -> checkExpiration(x509Certificate, timestamp, SignVerifyUtils::isTrustedTsa, now, result));
            }
        }
        checkTrustedCerts(certPath, result);
        return result;
    }

    /**
     * Checks the validity period of the signing certificate.
     * If the signature has been timestamped by a trusted TSA the signing certificate only needs to be valid at the
     * time of signing (as long as the TSA certificate is still valid). Otherwise the signing certificate needs to be
     * valid now.
     */
    static void checkExpiration(final X509Certificate cert, final Optional<Timestamp> timestamp, final Predicate<CertPath> isTrustedTsa,
                                final ZonedDateTime now, final CertInformation certInfo) {
        final ZonedDateTime notBefore = zonedDateTime(cert.getNotBefore());
        final ZonedDateTime notAfter = zonedDateTime(cert.getNotAfter());
        final ZonedDateTime expiresSoon = now.plus(6, MONTHS);

        final CertPath tsaCertPath = timestamp
                .map(Timestamp::getSignerCertPath)
                .orElse(null);

        final X509Certificate tsaCertificate = Optional.ofNullable(tsaCertPath)
                .map(CertPath::getCertificates)
                .filter(certs -> !certs.isEmpty())
                .map(certs -> certs.get(0))
                .filter(c -> c instanceof X509Certificate)
                .map(c -> (X509Certificate) c)
                .orElse(null);

        if (tsaCertificate != null && isTrustedTsa.test(tsaCertPath)) {
            final ZonedDateTime tsaNotBefore = zonedDateTime(tsaCertificate.getNotBefore());
            final ZonedDateTime tsaNotAfter = zonedDateTime(tsaCertificate.getNotAfter());
            final ZonedDateTime signedAt = zonedDateTime(timestamp.get().getTimestamp());

            if (signedAt.isBefore(tsaNotBefore) || now.isBefore(tsaNotBefore)) {
                certInfo.setNotYetValidCert();
            }
            if (now.isAfter(tsaNotAfter) && now.isAfter(notAfter)) {
                certInfo.setHasExpiredCert();
            } else if (expiresSoon.isAfter(tsaNotAfter)) {
                certInfo.setHasExpiringCert();
            }

            if (signedAt.isBefore(notBefore)) {
                certInfo.setNotYetValidCert();
            }
            if (signedAt.isAfter(notAfter)) {
                certInfo.setHasExpiredCert();
            }
        } else {
            if (now.isBefore(notBefore)) {
                certInfo.setNotYetValidCert();
            }
            if (now.isAfter(notAfter)) {
                certInfo.setHasExpiredCert();
            } else if (expiresSoon.isAfter(notAfter)) {
                certInfo.setHasExpiringCert();
            }
        }
    }

    /**
     * Checks if the certificate of a timestamping authority (TSA) is trusted.
     * This is the case if one of the certificates of the path, or the (missing) root CA of the path,
     * is in one of the trusted CA key stores.
     *
     * @param certPath the cert path of the TSA
     * @return {@code true} if the TSA is trusted
     */
    public static boolean isTrustedTsa(final CertPath certPath) {
        if (certPath == null) {
            return false;
        }
        final List<KeyStore> caKeyStores = KeyStores.getCAKeyStores();
        // Check entire cert path for a trusted CA
        for (final Certificate c : certPath.getCertificates()) {
            if (c instanceof X509Certificate) {
                final X509Certificate x509 = (X509Certificate) c;
                if (CertificateUtils.inKeyStores(x509, caKeyStores)) {
                    return true;
                }
            }
        }
        if (isAnchoredInKeyStores(certPath, caKeyStores)) {
            return true;
        }
        LOG.warn("Unable to validate root ca cert in TSA certpath.");
        return false;
    }

    private static ZonedDateTime zonedDateTime(final Date date) {
        return date.toInstant().atZone(ZoneId.systemDefault());
    }

    private static void checkCertUsage(final X509Certificate userCert, final CertInformation certInformation) {

        // Can act as a signer?
        // 1. if KeyUsage, then [0] should be true
        // 2. if ExtendedKeyUsage, then should contains ANY or CODE_SIGNING
        // 3. if NetscapeCertType, then should contains OBJECT_SIGNING
        // 1,2,3 must be true

        final boolean[] keyUsage = userCert.getKeyUsage();
        if (keyUsage != null) {
            if (keyUsage.length < 1 || !keyUsage[0]) {
                certInformation.setBadKeyUsage();
            }
        }

        try {
            final List<String> xKeyUsage = userCert.getExtendedKeyUsage();
            if (xKeyUsage != null) {
                if (!xKeyUsage.contains("2.5.29.37.0") // anyExtendedKeyUsage
                        && !xKeyUsage.contains("1.3.6.1.5.5.7.3.3")) { // codeSigning
                    certInformation.setBadExtendedKeyUsage();
                }
            }
        } catch (java.security.cert.CertificateParsingException e) {
            // shouldn't happen
        }

        try {
            // OID_NETSCAPE_CERT_TYPE
            final byte[] netscapeEx = userCert.getExtensionValue("2.16.840.1.113730.1.1");
            if (netscapeEx != null) {
                final DerInputStream in = new DerInputStream(netscapeEx);
                final byte[] raw = in.getOctetString();
                final byte[] encoded = new DerValue(raw).getUnalignedBitString().toByteArray();

                final NetscapeCertTypeExtension extn = new NetscapeCertTypeExtension(encoded);

                if (!hasObjectSigningExtension(extn)) {
                    certInformation.setBadNetscapeCertType();
                }
            }
        } catch (IOException e) {
            //
        }
    }

    /**
     * Checks the user's trusted.certs file and the cacerts file to see if a
     * publisher's and/or CA's certificate exists there.
     *
     * @param certPath The cert path of the signer being checked for trust.
     */
    private static void checkTrustedCerts(final CertPath certPath, final CertInformation info) {
        try {
            final X509Certificate publisher = (X509Certificate) certPath.getCertificates().get(0);
            final List<KeyStore> certKeyStores = KeyStores.getCertKeyStores();
            if (CertificateUtils.inKeyStores(publisher, certKeyStores)) {
                info.setAlreadyTrustPublisher();
            }
            final List<KeyStore> caKeyStores = KeyStores.getCAKeyStores();
            // Check entire cert path for a trusted CA
            for (final Certificate c : certPath.getCertificates()) {
                if (c instanceof X509Certificate) {
                    final X509Certificate x509 = (X509Certificate) c;
                    if (CertificateUtils.inKeyStores(x509, caKeyStores)) {
                        info.setRootInCacerts();
                        return;
                    }
                }
            }
            // the root CA may be missing in the cert path. Check if the path can be anchored in a trusted CA
            if (isAnchoredInKeyStores(certPath, caKeyStores)) {
                info.setRootInCacerts();
                return;
            }
            LOG.warn("Unable to validate root ca cert.");
        } catch (Exception e) {
            LOG.warn("Unable to read through cert store files.");
            throw e;
        }

        // Otherwise a parent cert was not found to be trusted.
        info.setUntrusted();
    }

    /**
     * Checks if the given cert path can be validated against a trust anchor in one of the given key stores.
     * This is the case if the root CA of the cert path is in one of the key stores even if the root CA is not
     * part of the cert path itself.
     */
    static boolean isAnchoredInKeyStores(final CertPath certPath, final List<KeyStore> caKeyStores) {
        for (final KeyStore caKeyStore : caKeyStores) {
            try {
                final Set<TrustAnchor> anchors = new HashSet<>();

                for (Enumeration<String> e = caKeyStore.aliases(); e.hasMoreElements(); ) {
                    final String alias = e.nextElement();
                    final Certificate c = caKeyStore.getCertificate(alias);
                    if (c instanceof X509Certificate) {
                        anchors.add(new TrustAnchor((X509Certificate) c, null));
                    }
                }

                final PKIXParameters params = new PKIXParameters(anchors);
                params.setRevocationEnabled(false); // disable CRL/OCSP for this presence/anchoring check

                final CertPathValidator validator = CertPathValidator.getInstance("PKIX");
                validator.validate(certPath, params);
                return true;
            } catch (Exception ignore) {
                // try next key store
            }
        }
        return false;
    }

    static boolean hasObjectSigningExtension(final NetscapeCertTypeExtension extn) {
        // method return type of "NetscapeCertTypeExtension.get()" has changed from Boolean to boolean with Java 21
        try {
            final Method getMethod = NetscapeCertTypeExtension.class.getDeclaredMethod("get", String.class);
            final Object result = getMethod.invoke(extn, NetscapeCertTypeExtension.OBJECT_SIGNING);
            return result == TRUE;
        } catch (Exception e) {
            LOG.error("Failed to get object_signing from extension", e);
            return false;
        }
    }
}
