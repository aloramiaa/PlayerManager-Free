package dev.aloramia.playermanager.inventory;

import dev.aloramia.playermanager.actions.ActionRules;
import dev.aloramia.playermanager.assets.IconCatalog;
import dev.aloramia.playermanager.compat.PotionCompat;
import dev.aloramia.playermanager.compat.TextCompat;
import dev.aloramia.playermanager.web.ApiException;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.BlockState;
import org.bukkit.block.ShulkerBox;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts Paper item stacks to panel JSON and builds stacks from validated
 * edit payloads. Uses only the stable legacy Bukkit ItemMeta API family,
 * which exists unchanged from Paper 1.20 through 26.4.1, and hides potion
 * metadata differences behind {@link PotionCompat}. All methods that touch
 * items run on the Paper main thread.
 */
public final class ItemCodec {

    private ItemCodec() {
    }

    public static Map<String, Object> describe(ItemStack stack) {
        return describe(stack, 0);
    }

    private static Map<String, Object> describe(ItemStack stack, int depth) {
        if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
            return null;
        }
        Material type = stack.getType();
        ItemMeta meta = stack.getItemMeta();
        String material = type.getKey().toString();
        String label = ActionRules.prettyKey(material);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("material", material);
        out.put("label", label);
        out.put("amount", stack.getAmount());
        out.put("maxStackSize", stack.getMaxStackSize());
        out.put("icon", iconFile(stack));

        if (meta != null && meta.hasDisplayName()) {
            String rawName = meta.getDisplayName();
            if (rawName != null) {
                String plain = TextCompat.stripLegacyColors(rawName);
                out.put("customName", plain);
                out.put("name", plain);
            } else {
                out.put("name", label);
            }
        } else {
            out.put("name", label);
        }

        List<String> lore = new ArrayList<>();
        if (meta != null && meta.hasLore()) {
            List<String> rawLore = meta.getLore();
            if (rawLore != null) {
                for (String line : rawLore) {
                    lore.add(TextCompat.stripLegacyColors(line));
                }
            }
        }
        if (!lore.isEmpty()) {
            out.put("lore", lore);
        }

        boolean stored = type == Material.ENCHANTED_BOOK;
        Map<Enchantment, Integer> enchantmentData = null;
        if (stored && meta instanceof EnchantmentStorageMeta storageMeta && storageMeta.hasStoredEnchants()) {
            Map<Enchantment, Integer> storedEnchants = storageMeta.getStoredEnchants();
            if (!storedEnchants.isEmpty()) {
                enchantmentData = storedEnchants;
            }
        }
        if (meta != null && meta.hasEnchants()) {
            Map<Enchantment, Integer> normalEnchants = meta.getEnchants();
            if (enchantmentData == null && !normalEnchants.isEmpty()) {
                enchantmentData = normalEnchants;
                stored = false;
            }
        }
        List<Map<String, Object>> enchantments = new ArrayList<>();
        if (enchantmentData != null) {
            List<Map.Entry<Enchantment, Integer>> entries = new ArrayList<>(enchantmentData.entrySet());
            entries.sort(Comparator.comparing(entry -> String.valueOf(entry.getKey().getKey())));
            for (Map.Entry<Enchantment, Integer> entry : entries) {
                NamespacedKey key = entry.getKey().getKey();
                if (key == null) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", key.toString());
                item.put("level", entry.getValue());
                enchantments.add(item);
            }
        }
        out.put("enchantments", enchantments);
        out.put("storedEnchantments", stored);

        if (meta instanceof ArmorMeta armorMeta && armorMeta.hasTrim()) {
            ArmorTrim trim = armorMeta.getTrim();
            if (trim != null && trim.getPattern() != null && trim.getMaterial() != null) {
                Map<String, Object> trimMap = new LinkedHashMap<>();
                trimMap.put("pattern", trim.getPattern().getKey().toString());
                trimMap.put("material", trim.getMaterial().getKey().toString());
                out.put("trim", trimMap);
            }
        }

        int maxDamage = type.getMaxDurability();
        if (maxDamage > 0) {
            int damage = 0;
            if (meta instanceof Damageable damageable && damageable.hasDamage()) {
                damage = damageable.getDamage();
            }
            out.put("damage", damage);
            out.put("maxDamage", maxDamage);
        }
        out.put("unbreakable", meta != null && meta.isUnbreakable());
        out.put("trimmable", meta instanceof ArmorMeta);

        if (meta instanceof PotionMeta potionMeta) {
            String potionKey = PotionCompat.keyOf(potionMeta);
            if (potionKey != null && !potionKey.isBlank()) {
                out.put("potion", potionKey.contains(":") ? potionKey : "minecraft:" + potionKey);
            }
        }

        if (depth == 0 && meta instanceof BlockStateMeta blockStateMeta && blockStateMeta.hasBlockState()) {
            try {
                BlockState state = blockStateMeta.getBlockState();
                if (state instanceof ShulkerBox shulkerBox) {
                    Inventory boxInventory = shulkerBox.getInventory();
                    int size = Math.min(27, boxInventory.getSize());
                    List<Map<String, Object>> slots = new ArrayList<>(27);
                    int count = 0;
                    for (int i = 0; i < 27; i++) {
                        ItemStack nested = i < size ? boxInventory.getItem(i) : null;
                        Map<String, Object> nestedView = describe(nested, 1);
                        if (nestedView != null) {
                            count++;
                        }
                        slots.add(nestedView);
                    }
                    Map<String, Object> shulker = new LinkedHashMap<>();
                    shulker.put("count", count);
                    shulker.put("slots", slots);
                    out.put("shulker", shulker);
                }
            } catch (RuntimeException ignored) {
                // A malformed block state should not hide the rest of the item.
            }
        }
        return out;
    }

    public static ItemStack buildStack(String materialKey, int amount, Map<String, Integer> enchantments,
                                       String trimPattern, String trimMaterial) {
        Material material = Material.matchMaterial(materialKey, false);
        if (material == null || !material.isItem() || material.isAir()) {
            throw ApiException.badRequest("'" + materialKey + "' is not a valid item.");
        }
        int maxStack = Math.max(1, Math.min(InventoryRules.MAX_AMOUNT, material.getMaxStackSize()));
        if (amount < 1 || amount > maxStack) {
            throw ApiException.badRequest("Amount must be between 1 and " + maxStack + " for that item.");
        }
        ItemStack stack = new ItemStack(material, amount);
        applyEnchantments(stack, enchantments == null ? Map.of() : enchantments);
        if (trimPattern != null && !trimPattern.isBlank() || trimMaterial != null && !trimMaterial.isBlank()) {
            applyTrim(stack, trimPattern, trimMaterial);
        }
        return stack;
    }

    public static void applyEnchantments(ItemStack stack, Map<String, Integer> spec) {
        Map<Enchantment, Integer> resolved = new LinkedHashMap<>();
        if (spec != null) {
            for (Map.Entry<String, Integer> entry : spec.entrySet()) {
                Enchantment enchantment = resolveEnchantment(entry.getKey());
                if (enchantment == null) {
                    throw ApiException.badRequest("'" + entry.getKey() + "' is not a valid enchantment.");
                }
                Integer level = entry.getValue();
                if (level == null || level < 1 || level > InventoryRules.MAX_ENCHANTMENT_LEVEL) {
                    throw ApiException.badRequest("Enchantment levels must be between 1 and "
                            + InventoryRules.MAX_ENCHANTMENT_LEVEL + ".");
                }
                resolved.put(enchantment, level);
            }
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return;
        }
        if (stack.getType() == Material.ENCHANTED_BOOK && meta instanceof EnchantmentStorageMeta storageMeta) {
            for (Enchantment existing : new ArrayList<>(storageMeta.getStoredEnchants().keySet())) {
                storageMeta.removeStoredEnchant(existing);
            }
            for (Map.Entry<Enchantment, Integer> entry : resolved.entrySet()) {
                storageMeta.addStoredEnchant(entry.getKey(), entry.getValue(), true);
            }
            stack.setItemMeta(storageMeta);
            return;
        }
        for (Enchantment existing : new ArrayList<>(meta.getEnchants().keySet())) {
            meta.removeEnchant(existing);
        }
        for (Map.Entry<Enchantment, Integer> entry : resolved.entrySet()) {
            meta.addEnchant(entry.getKey(), entry.getValue(), true);
        }
        stack.setItemMeta(meta);
    }

    public static void applyTrim(ItemStack stack, String patternKey, String materialKey) {
        boolean emptyPattern = patternKey == null || patternKey.isBlank();
        boolean emptyMaterial = materialKey == null || materialKey.isBlank();
        if (emptyPattern && emptyMaterial) {
            ItemMeta meta = stack.getItemMeta();
            if (meta instanceof ArmorMeta armorMeta && armorMeta.hasTrim()) {
                armorMeta.setTrim(null);
                stack.setItemMeta(armorMeta);
            }
            return;
        }
        if (emptyPattern || emptyMaterial) {
            throw ApiException.badRequest("Choose both a trim pattern and a trim material, or leave both empty.");
        }
        ItemMeta meta = stack.getItemMeta();
        if (!(meta instanceof ArmorMeta armorMeta)) {
            throw ApiException.badRequest("Armor trims can only be applied to armor.");
        }
        TrimPattern pattern = resolveTrimPattern(patternKey);
        if (pattern == null) {
            throw ApiException.badRequest("'" + patternKey + "' is not a valid armor trim pattern.");
        }
        TrimMaterial material = resolveTrimMaterial(materialKey);
        if (material == null) {
            throw ApiException.badRequest("'" + materialKey + "' is not a valid armor trim material.");
        }
        armorMeta.setTrim(new ArmorTrim(material, pattern));
        stack.setItemMeta(armorMeta);
    }

    public static ItemStack replaceStack(ItemStack source, String targetMaterialKey) {
        Material target = Material.matchMaterial(targetMaterialKey, false);
        if (target == null || !target.isItem() || target.isAir()) {
            throw ApiException.badRequest("'" + targetMaterialKey + "' is not a valid item.");
        }
        ItemStack replacement = new ItemStack(target, source.getAmount());

        Map<String, Integer> enchantments = enchantmentsFromStack(source);
        if (!enchantments.isEmpty()) {
            try {
                applyEnchantments(replacement, enchantments);
            } catch (ApiException ignored) {
                // Keep the replacement even if an enchantment cannot be carried over.
            }
        }
        Map<String, Object> sourceView = describe(source, 1);
        Object trimValue = sourceView == null ? null : sourceView.get("trim");
        if (trimValue instanceof Map<?, ?> existingTrim && replacement.getItemMeta() instanceof ArmorMeta) {
            Object pattern = existingTrim.get("pattern");
            Object material = existingTrim.get("material");
            if (pattern != null && material != null) {
                try {
                    applyTrim(replacement, pattern.toString(), material.toString());
                } catch (ApiException ignored) {
                    // Trim only carries over to armor.
                }
            }
        }
        ItemMeta sourceMeta = source.getItemMeta();
        ItemMeta replacementMeta = replacement.getItemMeta();
        if (sourceMeta != null && replacementMeta != null) {
            if (sourceMeta.hasDisplayName()) {
                replacementMeta.setDisplayName(sourceMeta.getDisplayName());
            }
            if (sourceMeta.hasLore()) {
                replacementMeta.setLore(sourceMeta.getLore());
            }
            replacement.setItemMeta(replacementMeta);
        }
        return replacement;
    }

    public static Map<String, Integer> enchantmentsFromStack(ItemStack stack) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (stack == null) {
            return result;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return result;
        }
        if (stack.getType() == Material.ENCHANTED_BOOK && meta instanceof EnchantmentStorageMeta storageMeta
                && storageMeta.hasStoredEnchants()) {
            storageMeta.getStoredEnchants().forEach((enchantment, level) -> {
                NamespacedKey key = enchantment.getKey();
                if (key != null) {
                    result.put(key.toString(), level);
                }
            });
        }
        if (result.isEmpty() && meta.hasEnchants()) {
            meta.getEnchants().forEach((enchantment, level) -> {
                NamespacedKey key = enchantment.getKey();
                if (key != null) {
                    result.put(key.toString(), level);
                }
            });
        }
        return result;
    }

    public static boolean isMaterial(ItemStack stack, String materialKey) {
        return stack != null && !stack.getType().isAir()
                && stack.getType().getKey().toString().equals(materialKey);
    }

    public static Enchantment resolveEnchantment(String rawKey) {
        NamespacedKey namespaced = key(rawKey);
        return namespaced == null ? null : Registry.ENCHANTMENT.get(namespaced);
    }

    public static TrimPattern resolveTrimPattern(String rawKey) {
        NamespacedKey namespaced = key(rawKey);
        return namespaced == null ? null : Registry.TRIM_PATTERN.get(namespaced);
    }

    public static TrimMaterial resolveTrimMaterial(String rawKey) {
        NamespacedKey namespaced = key(rawKey);
        return namespaced == null ? null : Registry.TRIM_MATERIAL.get(namespaced);
    }

    private static NamespacedKey key(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String key = rawKey.contains(":") ? rawKey : "minecraft:" + rawKey;
        try {
            return NamespacedKey.fromString(key);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public static String encode(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
            return "";
        }
        return Base64.getEncoder().encodeToString(stack.serializeAsBytes());
    }

    public static ItemStack decode(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return null;
        }
        try {
            ItemStack stack = ItemStack.deserializeBytes(Base64.getDecoder().decode(encoded));
            return stack == null || stack.getType().isAir() ? null : stack;
        } catch (RuntimeException e) {
            return null;
        }
    }

    public static String iconFile(ItemStack stack) {
        String base = stack.getType().getKey().getKey();
        String plain = "minecraft__" + base + ".png";
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof PotionMeta potionMeta) {
            String potionKey = PotionCompat.keyOf(potionMeta);
            if (potionKey != null && !potionKey.isBlank()) {
                String path = potionKey.contains(":") ? potionKey.substring(potionKey.indexOf(':') + 1) : potionKey;
                String variant = "minecraft__" + base + "__" + path + ".png";
                if (IconCatalog.contains(variant)) {
                    return variant;
                }
            }
        }
        return plain;
    }
}
