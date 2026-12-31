package dev.aloramia.playermanager;

import dev.aloramia.playermanager.assets.PotionColors;
import dev.aloramia.playermanager.compat.AttributeCompat;
import dev.aloramia.playermanager.compat.MathCompat;
import dev.aloramia.playermanager.compat.PotionCompat;
import dev.aloramia.playermanager.compat.RegistryCompat;
import dev.aloramia.playermanager.compat.ServerCompat;
import dev.aloramia.playermanager.compat.TextCompat;
import dev.aloramia.playermanager.compat.ThreadCompat;
import dev.aloramia.playermanager.inventory.ItemCodec;
import dev.aloramia.playermanager.web.ApiException;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.ShulkerBox;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Built-in cross-version self-test. Runs only when the JVM system property
 * {@code playermanager.selftest} is {@code true} (used by the release test
 * matrix, never in production). Exercises the version-sensitive surfaces of
 * the plugin against the live server so a passing run means the plugin's
 * item codec, potion compatibility layer, registries, commands and update
 * tooling actually work on this exact server build.
 *
 * <p>Checks log one {@code [SelfTest] PASS/FAIL} line each and a final
 * {@code [SelfTest] SELF-TEST PASSED|FAILED} summary line.
 */
public final class SelfTest {

    private final List<String> failures = new ArrayList<>();
    private int passed;

    public void run(JavaPlugin plugin) {
        Logger log = plugin.getLogger();
        log.info("[SelfTest] Running built-in cross-version self-test on Minecraft " + ServerCompat.minecraftVersion());

        check(log, "server version parses", () -> assertTrue(
                !ServerCompat.parseVersion(ServerCompat.minecraftVersion()).isEmpty(),
                "unparseable version: " + ServerCompat.minecraftVersion()));

        check(log, "server version in supported range (1.20 to 26.4.1)", () -> assertTrue(
                ServerCompat.isSupportedServer("1.20", "26.4.1"),
                "server " + ServerCompat.minecraftVersion() + " outside 1.20-26.4.1"));

        check(log, "max-health attribute resolves", () -> assertTrue(
                AttributeCompat.maxHealthAttribute() != null, "no max-health attribute found"));

        check(log, "effects registry resolves", () -> assertTrue(
                RegistryCompat.effects() != null, "effects registry not available"));

        check(log, "haste effect resolvable from registry", () -> assertTrue(
                RegistryCompat.effects().get(NamespacedKey.minecraft("haste")) != null,
                "minecraft:haste missing from effects registry"));

        check(log, "clamp keeps bounds", () -> {
            assertTrue(MathCompat.clamp(-5, 0, 10) == 0, "clamp(-5) != 0");
            assertTrue(MathCompat.clamp(15, 0, 10) == 10, "clamp(15) != 10");
            assertTrue(MathCompat.clamp(5, 0, 10) == 5, "clamp(5) != 5");
        });

        check(log, "legacy color codes stripped", () -> assertTrue(
                "Red Bold".equals(TextCompat.stripLegacyColors("§cRed §lBold")),
                "stripLegacyColors mismatch"));

        check(log, "diamond sword builds with enchantment", () -> {
            ItemStack stack = ItemCodec.buildStack("minecraft:diamond_sword", 1,
                    Map.of("minecraft:sharpness", 5), null, null);
            Map<String, Object> view = ItemCodec.describe(stack);
            assertTrue("minecraft:diamond_sword".equals(view.get("material")), "material mismatch: " + view.get("material"));
            assertTrue(enchantLevel(view, "minecraft:sharpness") == 5, "sharpness level mismatch");
            assertTrue(Boolean.FALSE.equals(view.get("storedEnchantments")), "sword flagged as stored enchantments");
        });

        check(log, "encode/decode round-trip preserves item", () -> {
            ItemStack stack = ItemCodec.buildStack("minecraft:diamond_sword", 1,
                    Map.of("minecraft:sharpness", 5), null, null);
            ItemStack decoded = ItemCodec.decode(ItemCodec.encode(stack));
            assertTrue(decoded != null, "decode returned null");
            Map<String, Object> view = ItemCodec.describe(decoded);
            assertTrue("minecraft:diamond_sword".equals(view.get("material")), "material mismatch after round-trip");
            assertTrue(enchantLevel(view, "minecraft:sharpness") == 5, "sharpness lost in round-trip");
        });

        check(log, "custom name and lore survive with codes stripped", () -> {
            ItemStack stack = new ItemStack(Material.DIAMOND_SWORD);
            ItemMeta meta = stack.getItemMeta();
            meta.setDisplayName("§cTest Sword");
            meta.setLore(List.of("§7line one", "plain"));
            stack.setItemMeta(meta);
            Map<String, Object> view = ItemCodec.describe(stack);
            assertTrue("Test Sword".equals(view.get("customName")), "customName mismatch: " + view.get("customName"));
            assertTrue(List.of("line one", "plain").equals(view.get("lore")), "lore mismatch: " + view.get("lore"));
        });

        check(log, "potion base type key resolves", () -> assertTrue(
                "minecraft:night_vision".equals(describePotion("night_vision")),
                "night_vision key mismatch"));

        check(log, "potion long variant resolves", () -> assertTrue(
                "minecraft:long_night_vision".equals(describePotion("long_night_vision")),
                "long_night_vision key mismatch"));

        check(log, "potion strong variant resolves", () -> assertTrue(
                "minecraft:strong_healing".equals(describePotion("strong_healing")),
                "strong_healing key mismatch"));

        check(log, "potion colours captured", () -> assertTrue(
                !PotionColors.capture().isEmpty(), "no potion colours captured"));

        check(log, "invalid potion key rejected", () -> {
            ItemStack stack = new ItemStack(Material.POTION);
            PotionMeta meta = (PotionMeta) stack.getItemMeta();
            assertTrue(!PotionCompat.applyBasePotion(meta, "definitely_not_a_potion"),
                    "invalid potion key accepted");
        });

        check(log, "potion persists through encode/decode", () -> {
            ItemStack stack = new ItemStack(Material.POTION);
            PotionMeta meta = (PotionMeta) stack.getItemMeta();
            assertTrue(PotionCompat.applyBasePotion(meta, "night_vision"), "could not set night_vision");
            stack.setItemMeta(meta);
            ItemStack decoded = ItemCodec.decode(ItemCodec.encode(stack));
            assertTrue(decoded != null, "decode returned null");
            Map<String, Object> view = ItemCodec.describe(decoded);
            assertTrue("minecraft:night_vision".equals(view.get("potion")),
                    "potion lost in round-trip: " + view.get("potion"));
        });

        check(log, "enchanted book keeps stored enchantments", () -> {
            ItemStack stack = ItemCodec.buildStack("minecraft:enchanted_book", 1,
                    Map.of("minecraft:mending", 1), null, null);
            Map<String, Object> view = ItemCodec.describe(stack);
            assertTrue(Boolean.TRUE.equals(view.get("storedEnchantments")), "book not flagged as stored enchants");
            assertTrue(enchantLevel(view, "minecraft:mending") == 1, "mending missing from book");
        });

        check(log, "armor trim applies and describes", () -> {
            ItemStack stack = ItemCodec.buildStack("minecraft:netherite_chestplate", 1, null, null, null);
            ItemCodec.applyTrim(stack, "sentry", "gold");
            Object trim = ItemCodec.describe(stack).get("trim");
            assertTrue(trim instanceof Map<?, ?>, "trim missing after apply");
            assertTrue("minecraft:sentry".equals(((Map<?, ?>) trim).get("pattern")), "trim pattern mismatch");
            assertTrue("minecraft:gold".equals(((Map<?, ?>) trim).get("material")), "trim material mismatch");
        });

        check(log, "armor trim clears", () -> {
            ItemStack stack = ItemCodec.buildStack("minecraft:netherite_chestplate", 1, null, "sentry", "gold");
            ItemCodec.applyTrim(stack, null, null);
            assertTrue(!ItemCodec.describe(stack).containsKey("trim"), "trim still present after clear");
        });

        check(log, "armor trim rejected on sword", () -> {
            ItemStack stack = ItemCodec.buildStack("minecraft:diamond_sword", 1, null, null, null);
            assertThrows(ApiException.class, () -> ItemCodec.applyTrim(stack, "sentry", "gold"));
        });

        check(log, "damage value persists", () -> {
            ItemStack stack = new ItemStack(Material.DIAMOND_PICKAXE);
            Damageable meta = (Damageable) stack.getItemMeta();
            meta.setDamage(42);
            stack.setItemMeta(meta);
            Map<String, Object> view = ItemCodec.describe(stack);
            assertTrue(Integer.valueOf(42).equals(view.get("damage")), "damage mismatch: " + view.get("damage"));
            assertTrue(((Number) view.get("maxDamage")).intValue() > 0, "maxDamage missing");
        });

        check(log, "unbreakable flag persists", () -> {
            ItemStack stack = new ItemStack(Material.DIAMOND_SWORD);
            ItemMeta meta = stack.getItemMeta();
            meta.setUnbreakable(true);
            stack.setItemMeta(meta);
            assertTrue(Boolean.TRUE.equals(ItemCodec.describe(stack).get("unbreakable")),
                    "unbreakable flag lost");
        });

        check(log, "shulker contents described", () -> {
            ItemStack stack = new ItemStack(Material.SHULKER_BOX);
            BlockStateMeta meta = (BlockStateMeta) stack.getItemMeta();
            ShulkerBox box = (ShulkerBox) meta.getBlockState();
            box.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 1));
            meta.setBlockState(box);
            stack.setItemMeta(meta);
            Object shulker = ItemCodec.describe(stack).get("shulker");
            assertTrue(shulker instanceof Map<?, ?>, "shulker summary missing");
            Map<?, ?> summary = (Map<?, ?>) shulker;
            assertTrue(Integer.valueOf(1).equals(summary.get("count")), "shulker count mismatch: " + summary.get("count"));
            assertTrue(summary.get("slots") instanceof List<?> slots && slots.size() == 27,
                    "shulker slots not 27");
            Object first = ((List<?>) summary.get("slots")).get(0);
            assertTrue(first instanceof Map<?, ?> slot
                            && "minecraft:diamond".equals(slot.get("material")),
                    "shulker slot item mismatch");
        });

        check(log, "invalid material rejected", () -> assertThrows(ApiException.class,
                () -> ItemCodec.buildStack("minecraft:definitely_not_an_item", 1, null, null, null)));

        check(log, "oversized amount rejected", () -> assertThrows(ApiException.class,
                () -> ItemCodec.buildStack("minecraft:diamond", 65, null, null, null)));

        check(log, "registries resolve enchantment and trims", () -> {
            assertTrue(ItemCodec.resolveEnchantment("minecraft:sharpness") != null, "sharpness missing");
            assertTrue(ItemCodec.resolveTrimPattern("minecraft:sentry") != null, "sentry pattern missing");
            assertTrue(ItemCodec.resolveTrimMaterial("minecraft:gold") != null, "gold material missing");
            assertTrue(Enchantment.getByKey(NamespacedKey.minecraft("sharpness")) != null,
                    "Enchantment registry lookup failed");
        });

        check(log, "replace stack carries enchants and name", () -> {
            ItemStack source = new ItemStack(Material.DIAMOND_SWORD);
            ItemMeta meta = source.getItemMeta();
            meta.setDisplayName("§6Legacy Blade");
            meta.addEnchant(Enchantment.getByKey(NamespacedKey.minecraft("sharpness")), 5, true);
            source.setItemMeta(meta);
            ItemStack replacement = ItemCodec.replaceStack(source, "minecraft:iron_sword");
            Map<String, Object> view = ItemCodec.describe(replacement);
            assertTrue("minecraft:iron_sword".equals(view.get("material")), "replacement material mismatch");
            assertTrue(enchantLevel(view, "minecraft:sharpness") == 5, "enchant lost on replace");
            assertTrue("Legacy Blade".equals(view.get("customName")),
                    "name lost on replace: " + view.get("customName"));
        });

        check(log, "air encodes to empty string and decodes to null", () -> {
            ItemStack air = new ItemStack(Material.AIR);
            assertTrue("".equals(ItemCodec.encode(air)), "air did not encode to empty string");
            assertTrue(ItemCodec.decode(null) == null, "null decoded non-null");
        });

        check(log, "describe of air returns null", () -> assertTrue(
                ItemCodec.describe(new ItemStack(Material.AIR)) == null, "air described"));

        check(log, "icon file key resolves", () -> {
            ItemStack stack = new ItemStack(Material.DIAMOND_SWORD);
            assertTrue("minecraft__diamond_sword.png".equals(ItemCodec.iconFile(stack)),
                    "iconFile mismatch: " + ItemCodec.iconFile(stack));
        });

        check(log, "panel commands registered", () -> {
            assertTrue(Bukkit.getCommandMap().getCommand("playermanager") != null,
                    "/playermanager not registered");
            assertTrue(Bukkit.getCommandMap().getCommand("report") != null,
                    "/report not registered");
        });

        check(log, "compat executor completes a task", () -> {
            ExecutorService executor = ThreadCompat.newSingleThreadExecutor("playermanager-selftest-");
            try {
                int result = executor.submit(() -> 41 + 1).get(10, TimeUnit.SECONDS);
                assertTrue(result == 42, "executor returned " + result);
            } finally {
                executor.shutdownNow();
            }
        });

        int failed = failures.size();
        log.info("[SelfTest] SELF-TEST " + (failed == 0 ? "PASSED" : "FAILED")
                + " (" + passed + " passed, " + failed + " failed)");
        for (String failure : failures) {
            log.warning("[SelfTest] FAILED: " + failure);
        }
    }

    private void check(Logger log, String name, ThrowingRunnable body) {
        try {
            body.run();
            passed++;
            log.info("[SelfTest] PASS " + name);
        } catch (Throwable t) {
            failures.add(name + " — " + t);
            log.warning("[SelfTest] FAIL " + name + " — " + t);
        }
    }

    private static int enchantLevel(Map<String, Object> view, String enchantmentKey) {
        Object raw = view.get("enchantments");
        if (!(raw instanceof List<?> list)) {
            return -1;
        }
        for (Object entry : list) {
            if (entry instanceof Map<?, ?> map && enchantmentKey.equals(String.valueOf(map.get("id")))) {
                Object level = map.get("level");
                return level instanceof Number number ? number.intValue() : -1;
            }
        }
        return -1;
    }

    private static String describePotion(String key) {
        ItemStack stack = new ItemStack(Material.POTION);
        PotionMeta meta = (PotionMeta) stack.getItemMeta();
        if (!PotionCompat.applyBasePotion(meta, key)) {
            return null;
        }
        stack.setItemMeta(meta);
        Object potion = ItemCodec.describe(stack).get("potion");
        return potion == null ? null : potion.toString();
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void assertThrows(Class<? extends Throwable> expected, ThrowingRunnable body) {
        try {
            body.run();
        } catch (Throwable t) {
            if (expected.isInstance(t)) {
                return;
            }
            throw new AssertionError("expected " + expected.getSimpleName() + " but got " + t);
        }
        throw new AssertionError("expected " + expected.getSimpleName() + " but nothing was thrown");
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
