package net.adoptopenjdk.icedteaweb.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class ThrowableUtils {

    private ThrowableUtils() {
        throw new RuntimeException("do not instantiate");
    }

    public static <T extends Throwable> Optional<T> findInCauseChain(final Throwable throwable, final Class<T> type) {
        final List<Throwable> visited = new ArrayList<>();
        Throwable current = throwable;
        while (current != null && !visited.contains(current)) {
            if (type.isInstance(current)) {
                return Optional.of(type.cast(current));
            }
            visited.add(current);
            current = current.getCause();
        }
        return Optional.empty();
    }
}
