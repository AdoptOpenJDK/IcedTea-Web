package net.adoptopenjdk.icedteaweb.classloader;

import net.sourceforge.jnlp.util.UrlKey;
import java.net.URL;
import java.util.Objects;

public class Extension {

    private final URL extensionLocation;

    private final String version;

    public Extension(final URL extensionLocation, final String version) {
        this.extensionLocation = extensionLocation;
        this.version = version;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        final Extension extension = (Extension) o;
        return Objects.equals(locationKey(), extension.locationKey()) &&
                Objects.equals(version, extension.version);
    }

    @Override
    public int hashCode() {
        return Objects.hash(locationKey(), version);
    }

    /**
     * Do not use {@link URL#equals(Object)} and {@link URL#hashCode()} as they may resolve the host names.
     */
    private UrlKey locationKey() {
        return extensionLocation == null ? null : new UrlKey(extensionLocation);
    }

    @Override
    public String toString() {
        return "Extension{" +
                "extensionLocation=" + extensionLocation +
                ", version='" + version + '\'' +
                '}';
    }
}
