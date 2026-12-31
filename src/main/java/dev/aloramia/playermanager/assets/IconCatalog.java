package dev.aloramia.playermanager.assets;

import java.util.Collection;
import java.util.Set;

/**
 * The set of icon files currently available at runtime. Item descriptions use
 * it to decide whether a component-specific variant (such as a coloured potion
 * icon) exists before referencing it.
 */
public final class IconCatalog {

    private static volatile Set<String> files = Set.of();

    private IconCatalog() {
    }

    public static void update(Collection<String> names) {
        files = Set.copyOf(names);
    }

    public static void clear() {
        files = Set.of();
    }

    public static boolean contains(String name) {
        return name != null && files.contains(name);
    }

    public static int size() {
        return files.size();
    }
}
