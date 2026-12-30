package dev.aloramia.playermanager.inventory;

import com.google.gson.reflect.TypeToken;
import dev.aloramia.playermanager.actions.ActionRules;
import dev.aloramia.playermanager.web.ApiException;
import dev.aloramia.playermanager.web.Json;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemArmorTrim;
import io.papermc.paper.datacomponent.item.ItemContainerContents;
import io.papermc.paper.datacomponent.item.ItemEnchantments;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.PotionContents;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;

import java.io.InputStream;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Converts Paper item stacks to panel JSON via the data component API and
 * builds stacks from validated edit payloads. All methods that touch item
 * components run on the Paper main thread.
 */
public final class ItemCodec {

    private static final Type INDEX_TYPE = new TypeToken<Map<String, Object>>() {
    }.getType();

    private static volatile Set<String> iconFiles;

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
        String material = type.getKey().toString();
        String label = ActionRules.prettyKey(material);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("material", material);
        out.put("label", label);
        out.put("amount", stack.getAmount());
        out.put("maxStackSize", stack.getMaxStackSize());
        out.put("icon", iconFile(stack));

        Component customName = stack.hasData(DataComponentTypes.CUSTOM_NAME)
                ? stack.getData(DataComponentTypes.CUSTOM_NAME) : null;
        if (customName != null) {
            String plain = plainText(customName);
            out.put("customName", plain);
            out.put("name", plain);
        } else {
            out.put("name", label);
        }

        List<String> lore = new ArrayList<>();
        if (stack.hasData(DataComponentTypes.LORE)) {
            ItemLore loreComponent = stack.getData(DataComponentTypes.LORE);
            if (loreComponent != null) {
                for (Component line : loreComponent.lines()) {
                    lore.add(plainText(line));
                }
            }
        }
        if (!lore.isEmpty()) {
            out.put("lore", lore);
        }

        boolean stored = type == Material.ENCHANTED_BOOK;
        Map<Enchantment, Integer> enchantmentData = null;
        if (stored) {
            if (stack.hasData(DataComponentTypes.STORED_ENCHANTMENTS)) {
                ItemEnchantments component = stack.getData(DataComponentTypes.STORED_ENCHANTMENTS);
                if (component != null && !component.enchantments().isEmpty()) {
                    enchantmentData = component.enchantments();
                }
            }
            if (enchantmentData == null && stack.hasData(DataComponentTypes.ENCHANTMENTS)) {
                ItemEnchantments component = stack.getData(DataComponentTypes.ENCHANTMENTS);
                if (component != null && !component.enchantments().isEmpty()) {
                    enchantmentData = component.enchantments();
                    stored = false;
                }
            }
        } else if (stack.hasData(DataComponentTypes.ENCHANTMENTS)) {
            ItemEnchantments component = stack.getData(DataComponentTypes.ENCHANTMENTS);
            if (component != null && !component.enchantments().isEmpty()) {
                enchantmentData = component.enchantments();
            }
        }
        List<Map<String, Object>> enchantments = new ArrayList<>();
        if (enchantmentData != null) {
            List<Map.Entry<Enchantment, Integer>> entries = new ArrayList<>(enchantmentData.entrySet());
            entries.sort(Comparator.comparing(entry -> entry.getKey().getKey().toString()));
            for (Map.Entry<Enchantment, Integer> entry : entries) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", entry.getKey().getKey().toString());
                item.put("level", entry.getValue());
                enchantments.add(item);
            }
        }
        out.put("enchantments", enchantments);
        out.put("storedEnchantments", stored);

        if (stack.hasData(DataComponentTypes.TRIM)) {
            ItemArmorTrim component = stack.getData(DataComponentTypes.TRIM);
            if (component != null && component.armorTrim() != null) {
                ArmorTrim trim = component.armorTrim();
                Map<String, Object> trimMap = new LinkedHashMap<>();
                trimMap.put("pattern", Registry.TRIM_PATTERN.getKeyOrThrow(trim.getPattern()).toString());
                trimMap.put("material", Registry.TRIM_MATERIAL.getKeyOrThrow(trim.getMaterial()).toString());
                out.put("trim", trimMap);
            }
        }

        int maxDamage = type.getMaxDurability();
        if (maxDamage > 0) {
            int damage = 0;
            if (stack.hasData(DataComponentTypes.DAMAGE)) {
                Integer value = stack.getData(DataComponentTypes.DAMAGE);
                if (value != null) {
                    damage = value;
                }
            }
            out.put("damage", damage);
            out.put("maxDamage", maxDamage);
        }
        out.put("unbreakable", stack.hasData(DataComponentTypes.UNBREAKABLE));
        out.put("trimmable", stack.getItemMeta() instanceof ArmorMeta);

        if (stack.hasData(DataComponentTypes.POTION_CONTENTS)) {
            PotionContents contents = stack.getData(DataComponentTypes.POTION_CONTENTS);
            if (contents != null && contents.potion() != null) {
                out.put("potion", contents.potion().getKey().toString());
            }
        }

        if (depth == 0 && stack.hasData(DataComponentTypes.CONTAINER)) {
            ItemContainerContents contents = stack.getData(DataComponentTypes.CONTAINER);
            if (contents != null) {
                List<ItemStack> storedItems = contents.contents();
                List<Map<String, Object>> slots = new ArrayList<>(27);
                int count = 0;
                for (int i = 0; i < 27; i++) {
                    ItemStack nested = i < storedItems.size() ? storedItems.get(i) : null;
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
        }
        return out;
    }

    private static String plainText(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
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
        if (stack.getType() == Material.ENCHANTED_BOOK) {
            if (resolved.isEmpty()) {
                stack.unsetData(DataComponentTypes.STORED_ENCHANTMENTS);
            } else {
                stack.setData(DataComponentTypes.STORED_ENCHANTMENTS, ItemEnchantments.itemEnchantments(resolved));
            }
        } else {
            if (resolved.isEmpty()) {
                stack.unsetData(DataComponentTypes.ENCHANTMENTS);
            } else {
                stack.setData(DataComponentTypes.ENCHANTMENTS, ItemEnchantments.itemEnchantments(resolved));
            }
        }
    }

    public static void applyTrim(ItemStack stack, String patternKey, String materialKey) {
        boolean emptyPattern = patternKey == null || patternKey.isBlank();
        boolean emptyMaterial = materialKey == null || materialKey.isBlank();
        if (emptyPattern && emptyMaterial) {
            stack.unsetData(DataComponentTypes.TRIM);
            return;
        }
        if (emptyPattern || emptyMaterial) {
            throw ApiException.badRequest("Choose both a trim pattern and a trim material, or leave both empty.");
        }
        if (!(stack.getItemMeta() instanceof ArmorMeta)) {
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
        stack.setData(DataComponentTypes.TRIM,
                ItemArmorTrim.itemArmorTrim(new ArmorTrim(material, pattern)));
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
                // Keep the replacement even if a component cannot be carried over.
            }
        }
        if (source.hasData(DataComponentTypes.TRIM) && replacement.getItemMeta() instanceof ArmorMeta) {
            ItemArmorTrim trim = source.getData(DataComponentTypes.TRIM);
            if (trim != null && trim.armorTrim() != null) {
                try {
                    applyTrim(replacement,
                            Registry.TRIM_PATTERN.getKeyOrThrow(trim.armorTrim().getPattern()).toString(),
                            Registry.TRIM_MATERIAL.getKeyOrThrow(trim.armorTrim().getMaterial()).toString());
                } catch (ApiException ignored) {
                    // Trim only carries over to armor.
                }
            }
        }
        if (source.hasData(DataComponentTypes.CUSTOM_NAME)) {
            Component name = source.getData(DataComponentTypes.CUSTOM_NAME);
            if (name != null) {
                replacement.setData(DataComponentTypes.CUSTOM_NAME, name);
            }
        }
        if (source.hasData(DataComponentTypes.LORE)) {
            ItemLore lore = source.getData(DataComponentTypes.LORE);
            if (lore != null) {
                replacement.setData(DataComponentTypes.LORE, ItemLore.lore(lore.lines()));
            }
        }
        return replacement;
    }

    public static Map<String, Integer> enchantmentsFromStack(ItemStack stack) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (stack == null) {
            return result;
        }
        boolean book = stack.getType() == Material.ENCHANTED_BOOK;
        if (book && stack.hasData(DataComponentTypes.STORED_ENCHANTMENTS)) {
            ItemEnchantments component = stack.getData(DataComponentTypes.STORED_ENCHANTMENTS);
            if (component != null) {
                component.enchantments().forEach((enchantment, level) ->
                        result.put(enchantment.getKey().toString(), level));
            }
        }
        if (result.isEmpty() && stack.hasData(DataComponentTypes.ENCHANTMENTS)) {
            ItemEnchantments component = stack.getData(DataComponentTypes.ENCHANTMENTS);
            if (component != null) {
                component.enchantments().forEach((enchantment, level) ->
                        result.put(enchantment.getKey().toString(), level));
            }
        }
        return result;
    }

    public static boolean isMaterial(ItemStack stack, String materialKey) {
        return stack != null && !stack.getType().isAir()
                && stack.getType().getKey().toString().equals(materialKey);
    }

    public static Enchantment resolveEnchantment(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String key = rawKey.contains(":") ? rawKey : "minecraft:" + rawKey;
        NamespacedKey namespaced = NamespacedKey.fromString(key);
        return namespaced == null ? null : Registry.ENCHANTMENT.get(namespaced);
    }

    public static TrimPattern resolveTrimPattern(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String key = rawKey.contains(":") ? rawKey : "minecraft:" + rawKey;
        NamespacedKey namespaced = NamespacedKey.fromString(key);
        return namespaced == null ? null : Registry.TRIM_PATTERN.get(namespaced);
    }

    public static TrimMaterial resolveTrimMaterial(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String key = rawKey.contains(":") ? rawKey : "minecraft:" + rawKey;
        NamespacedKey namespaced = NamespacedKey.fromString(key);
        return namespaced == null ? null : Registry.TRIM_MATERIAL.get(namespaced);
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
        String candidate = plain;

        if (stack.getType() == Material.ENCHANTED_BOOK
                && stack.hasData(DataComponentTypes.STORED_ENCHANTMENTS)) {
            ItemEnchantments stored = stack.getData(DataComponentTypes.STORED_ENCHANTMENTS);
            if (stored != null && stored.enchantments().size() == 1) {
                Map.Entry<Enchantment, Integer> entry = stored.enchantments().entrySet().iterator().next();
                candidate = "minecraft__enchanted_book__{'minecraft__stored_enchantments'__{'minecraft__"
                        + entry.getKey().getKey().getKey() + "'__" + entry.getValue() + "}}.png";
            }
        } else if (stack.hasData(DataComponentTypes.POTION_CONTENTS)) {
            PotionContents contents = stack.getData(DataComponentTypes.POTION_CONTENTS);
            if (contents != null && contents.potion() != null) {
                candidate = "minecraft__" + base + "__{'minecraft__potion_contents'__{potion__'minecraft__"
                        + contents.potion().getKey().getKey() + "'}}.png";
            }
        }

        Set<String> files = iconFiles();
        if (files.isEmpty() || files.contains(candidate)) {
            return candidate;
        }
        if (!files.contains(plain)) {
            String fallback = switch (base) {
                case "potion", "splash_potion", "lingering_potion" -> "minecraft__glass_bottle.png";
                case "tipped_arrow" -> "minecraft__arrow.png";
                case "enchanted_book" -> "minecraft__book.png";
                case "suspicious_stew" -> "minecraft__mushroom_stew.png";
                default -> "minecraft__diamond.png";
            };
            if (files.contains(fallback)) {
                return fallback;
            }
        }
        return plain;
    }

    private static Set<String> iconFiles() {
        Set<String> cached = iconFiles;
        if (cached != null) {
            return cached;
        }
        synchronized (ItemCodec.class) {
            if (iconFiles != null) {
                return iconFiles;
            }
            Set<String> loaded = new HashSet<>();
            try (InputStream stream = ItemCodec.class.getResourceAsStream("/web/icons/index.json")) {
                if (stream != null) {
                    String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                    Map<String, Object> parsed = Json.GSON.fromJson(json, INDEX_TYPE);
                    if (parsed != null && parsed.get("files") instanceof List<?> list) {
                        for (Object entry : list) {
                            if (entry != null) {
                                loaded.add(String.valueOf(entry));
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                // Fall back to the default candidate names if the index is unavailable.
            }
            iconFiles = loaded;
            return loaded;
        }
    }

    // Package-visible for tests: reset the cached index lookup.
    static void resetIconCache() {
        iconFiles = null;
    }
}
