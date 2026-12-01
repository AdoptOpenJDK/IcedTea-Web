package net.sourceforge.jnlp.signing;

import net.adoptopenjdk.icedteaweb.Assert;

import java.io.File;
import java.security.Timestamp;
import java.security.cert.CertPath;
import java.security.cert.Certificate;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Holds the set of all {@link CertPath} which fully sign a single jar file.
 */
public class CertificatesFullySigningTheJar {

    private final File jarFile;
    private final Set<CertPath> fullySigningCertificates;
    private final Map<CertPath, Timestamp> timestamps;

    public CertificatesFullySigningTheJar(File jarFile, Set<CertPath> fullySigningCertificates) {
        this(jarFile, fullySigningCertificates, Collections.emptyMap());
    }

    public CertificatesFullySigningTheJar(File jarFile, Set<CertPath> fullySigningCertificates, Map<CertPath, Timestamp> timestamps) {
        this.jarFile = jarFile;
        this.fullySigningCertificates = fullySigningCertificates;
        this.timestamps = Assert.requireNonNull(timestamps, "timestamps");
    }

    /**
     * @param certificate the (first) certificate of a signer of the jar
     * @return the timestamp of the signature of the given signer or an empty optional if the signature has not been timestamped.
     */
    public Optional<Timestamp> getTimestamp(final Certificate certificate) {
        Assert.requireNonNull(certificate, "certificate");
        return timestamps.entrySet().stream()
                .filter(entry -> certificate.equals(entry.getKey().getCertificates().get(0)))
                .map(Map.Entry::getValue)
                .findFirst();
    }

    public Set<Certificate> getCertificates() {
        Set<Certificate> calculated = getCertificatePaths().stream()
                .map(certPath -> certPath.getCertificates().get(0))
                .collect(Collectors.toSet());
        return Collections.unmodifiableSet(calculated);
    }

    public Set<CertPath> getCertificatePaths() {
        return Collections.unmodifiableSet(fullySigningCertificates);
    }

    public boolean contains(final CertPath certPath) {
        Assert.requireNonNull(certPath, "certPath");
        return fullySigningCertificates.contains(certPath);
    }

    public boolean contains(final Certificate certificate) {
        Assert.requireNonNull(certificate, "certificate");
        return getCertificates().contains(certificate);
    }
}
