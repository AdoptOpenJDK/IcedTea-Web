package net.sourceforge.jnlp.signing;

import net.adoptopenjdk.icedteaweb.testing.tools.CodeSignerCreator;
import net.sourceforge.jnlp.tools.CertInformation;
import org.junit.Test;

import java.io.File;
import java.security.CodeSigner;
import java.security.Timestamp;
import java.security.cert.CertPath;
import java.security.cert.X509Certificate;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.Date;
import java.util.Optional;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SignVerifyUtilsTest {

    private static final String DN_PARTIAL = ", OU=JarCertVerifier Unit Test, O=IcedTea, L=Toronto, ST=Ontario, C=CA";

    private static final ZonedDateTime NOW = ZonedDateTime.now();

    @Test(expected = NullPointerException.class)
    public void testFailOnNullResource() {
        SignVerifyUtils.determineCertificatesFullySigningThe(null);
    }

    @Test
    public void validCertificateWithoutTimestampHasNoIssues() throws Exception {
        final X509Certificate signingCert = cert("CN=Valid Signer", yearsAgo(1), 3 * 365);

        final CertInformation info = checkExpiration(signingCert, Optional.empty(), true);

        assertFalse(info.hasSigningIssues());
    }

    @Test
    public void expiredCertificateWithoutTimestampIsExpired() throws Exception {
        final X509Certificate signingCert = cert("CN=Expired Signer", yearsAgo(3), 365);

        final CertInformation info = checkExpiration(signingCert, Optional.empty(), true);

        assertTrue(info.hasSigningIssues());
    }

    @Test
    public void expiredCertificateWithTrustedTimestampWithinValidityHasNoIssues() throws Exception {
        final X509Certificate signingCert = cert("CN=Expired Signer", yearsAgo(3), 365);
        final Timestamp timestamp = new Timestamp(yearsAgo(2.5), tsaCertPath());

        final CertInformation info = checkExpiration(signingCert, Optional.of(timestamp), true);

        assertFalse(info.hasSigningIssues());
    }

    @Test
    public void expiredCertificateWithUntrustedTimestampIsExpired() throws Exception {
        final X509Certificate signingCert = cert("CN=Expired Signer", yearsAgo(3), 365);
        final Timestamp timestamp = new Timestamp(yearsAgo(2.5), tsaCertPath());

        final CertInformation info = checkExpiration(signingCert, Optional.of(timestamp), false);

        assertTrue(info.hasSigningIssues());
    }

    @Test
    public void certificateTimestampedAfterExpirationIsExpired() throws Exception {
        final X509Certificate signingCert = cert("CN=Expired Signer", yearsAgo(3), 365);
        final Timestamp timestamp = new Timestamp(yearsAgo(1), tsaCertPath());

        final CertInformation info = checkExpiration(signingCert, Optional.of(timestamp), true);

        assertTrue(info.hasSigningIssues());
    }

    @Test
    public void certificateTimestampedBeforeValidityIsNotYetValid() throws Exception {
        final X509Certificate signingCert = cert("CN=Future Signer", yearsAgo(1), 3 * 365);
        final Timestamp timestamp = new Timestamp(yearsAgo(2), tsaCertPath());

        final CertInformation info = checkExpiration(signingCert, Optional.of(timestamp), true);

        assertTrue(info.hasSigningIssues());
    }

    @Test
    public void expiredCertificateWithExpiredTrustedTsaIsExpired() throws Exception {
        final X509Certificate signingCert = cert("CN=Expired Signer", yearsAgo(3), 365);
        final CertPath expiredTsa = CodeSignerCreator.getOneCodeSigner("CN=Expired TSA" + DN_PARTIAL, yearsAgo(4), 2 * 365).getSignerCertPath();
        final Timestamp timestamp = new Timestamp(yearsAgo(2.5), expiredTsa);

        final CertInformation info = checkExpiration(signingCert, Optional.of(timestamp), true);

        assertTrue(info.hasSigningIssues());
    }

    @Test
    public void timestampOfSignerIsProvidedPerJar() throws Exception {
        final CodeSigner signer = CodeSignerCreator.getOneCodeSigner("CN=Signer" + DN_PARTIAL, yearsAgo(1), 365);
        final CodeSigner otherSigner = CodeSignerCreator.getOneCodeSigner("CN=Other Signer" + DN_PARTIAL, yearsAgo(1), 365);
        final CertPath certPath = signer.getSignerCertPath();

        final CertificatesFullySigningTheJar certs = new CertificatesFullySigningTheJar(new File("test.jar"),
                Collections.singleton(certPath), Collections.singletonMap(certPath, signer.getTimestamp()));

        assertEquals(Optional.of(signer.getTimestamp()), certs.getTimestamp(certPath.getCertificates().get(0)));
        assertEquals(Optional.empty(), certs.getTimestamp(otherSigner.getSignerCertPath().getCertificates().get(0)));
    }

    private static CertInformation checkExpiration(final X509Certificate signingCert, final Optional<Timestamp> timestamp, final boolean tsaTrusted) {
        final CertInformation info = new CertInformation();
        SignVerifyUtils.checkExpiration(signingCert, timestamp, certPath -> tsaTrusted, NOW, info);
        return info;
    }

    private static CertPath tsaCertPath() throws Exception {
        return CodeSignerCreator.getOneCodeSigner("CN=TSA" + DN_PARTIAL, yearsAgo(10), 20 * 365).getSignerCertPath();
    }

    private static X509Certificate cert(final String cn, final Date notBefore, final int validityInDays) throws Exception {
        return (X509Certificate) CodeSignerCreator.getOneCodeSigner(cn + DN_PARTIAL, notBefore, validityInDays)
                .getSignerCertPath().getCertificates().get(0);
    }

    private static Date yearsAgo(final double years) {
        return Date.from(NOW.minusDays((long) (years * 365)).toInstant());
    }
}
