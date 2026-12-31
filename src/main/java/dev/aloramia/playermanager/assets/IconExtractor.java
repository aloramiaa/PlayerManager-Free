package dev.aloramia.playermanager.assets;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.aloramia.playermanager.compat.MathCompat;
import dev.aloramia.playermanager.compat.PotionCompat;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Extracts flat 16x16 item icons from a Minecraft client jar. The extractor
 * understands the vanilla item model definition format (model nodes, select,
 * condition, range dispatch, composite and special models), model parent
 * chains, tint sources and the few special-rendered items (banners, shields,
 * chests, shulker boxes, heads, copper golem statues, conduit and decorated
 * pots). Everything runs against the jar alone; no Minecraft classes are
 * touched.
 */
public final class IconExtractor {

    public record Result(int itemDefinitions, int icons, int potionVariants, List<String> files) {
    }

    private static final String ITEM_PREFIX = "assets/minecraft/items/";
    private static final String MODEL_PREFIX = "assets/minecraft/models/";
    private static final String MODEL_ITEM_PREFIX = MODEL_PREFIX + "item/";
    private static final String TEXTURE_PREFIX = "assets/minecraft/textures/";
    private static final String GRASS_COLORMAP = "assets/minecraft/textures/colormap/grass.png";
    private static final String FOLIAGE_COLORMAP = "assets/minecraft/textures/colormap/foliage.png";
    private static final int LEATHER_COLOR = 0xFFA06540;

    private static final List<String> POTION_ITEMS = List.of(
            "potion", "splash_potion", "lingering_potion", "tipped_arrow");

    private static final Pattern LAYER_KEY = Pattern.compile("^layer(\\d+)$");
    private static final Pattern SAFE_NAME = Pattern.compile("[a-z0-9_]+");

    private static final Map<String, Integer> BANNER_COLORS = Map.ofEntries(
            Map.entry("white", 0xF9FFFE),
            Map.entry("orange", 0xF9801D),
            Map.entry("magenta", 0xC74EBD),
            Map.entry("light_blue", 0x3AB3DA),
            Map.entry("yellow", 0xFED83D),
            Map.entry("lime", 0x80C71F),
            Map.entry("pink", 0xF38BAA),
            Map.entry("gray", 0x474F52),
            Map.entry("light_gray", 0x9D9D97),
            Map.entry("cyan", 0x169C9C),
            Map.entry("purple", 0x8932B8),
            Map.entry("blue", 0x3C44AA),
            Map.entry("brown", 0x835432),
            Map.entry("green", 0x5E7C16),
            Map.entry("red", 0xB02E26),
            Map.entry("black", 0x1D1D21));

    private static final Map<String, String> HEAD_TEXTURES = Map.of(
            "creeper", "assets/minecraft/textures/entity/creeper/creeper.png",
            "skeleton", "assets/minecraft/textures/entity/skeleton/skeleton.png",
            "wither_skeleton", "assets/minecraft/textures/entity/skeleton/wither_skeleton.png",
            "zombie", "assets/minecraft/textures/entity/zombie/zombie.png",
            "piglin", "assets/minecraft/textures/entity/piglin/piglin.png");

    private final ZipFile zip;
    private final Set<String> entries;
    private final Map<String, JsonObject> modelCache = new LinkedHashMap<>();
    private final Set<String> missingModels = new HashSet<>();
    private final BufferedImage grassColormap;
    private final BufferedImage foliageColormap;

    private IconExtractor(ZipFile zip) {
        this.zip = zip;
        this.entries = new HashSet<>();
        var enumeration = zip.entries();
        while (enumeration.hasMoreElements()) {
            entries.add(enumeration.nextElement().getName());
        }
        this.grassColormap = loadRawImage(GRASS_COLORMAP);
        this.foliageColormap = loadRawImage(FOLIAGE_COLORMAP);
    }

    public static Result extract(Path clientJar, Path outputDir, Map<String, Integer> potionColors) throws IOException {
        try (ZipFile zip = new ZipFile(clientJar.toFile())) {
            return new IconExtractor(zip).run(outputDir, potionColors == null ? Map.of() : potionColors);
        }
    }

    private Result run(Path outputDir, Map<String, Integer> potionColors) throws IOException {
        Files.createDirectories(outputDir);

        List<String> itemEntries = new ArrayList<>();
        for (String entry : entries) {
            if (entry.startsWith(ITEM_PREFIX) && entry.endsWith(".json")) {
                itemEntries.add(entry);
            }
        }
        itemEntries.sort(Comparator.naturalOrder());
        if (itemEntries.isEmpty()) {
            return runLegacy(outputDir, potionColors);
        }

        Map<String, JsonObject> guiLeaves = new LinkedHashMap<>();
        for (String entry : itemEntries) {
            String itemId = entry.substring(ITEM_PREFIX.length(), entry.length() - ".json".length());
            if (!SAFE_NAME.matcher(itemId).matches()) {
                continue;
            }
            JsonObject root = readJson(entry);
            if (root == null) {
                continue;
            }
            JsonObject leaf = guiNode(root.get("model"), 0);
            if (leaf != null) {
                guiLeaves.put(itemId, leaf);
            }
        }

        Map<String, String> written = new LinkedHashMap<>();
        int fallbacks = 0;
        for (Map.Entry<String, JsonObject> entry : guiLeaves.entrySet()) {
            String itemId = entry.getKey();
            BufferedImage icon = render(entry.getValue(), null);
            if (icon == null) {
                icon = fallbackIcon(itemId);
                fallbacks++;
            }
            String fileName = "minecraft__" + itemId + ".png";
            writeIcon(outputDir, fileName, icon);
            written.put(fileName, itemId);
        }

        int variants = 0;
        if (!potionColors.isEmpty()) {
            for (String base : POTION_ITEMS) {
                JsonObject leaf = guiLeaves.get(base);
                if (leaf == null) {
                    continue;
                }
                for (Map.Entry<String, Integer> potion : new TreeMap<>(potionColors).entrySet()) {
                    String potionId = potion.getKey();
                    if (potionId == null || !SAFE_NAME.matcher(potionId).matches()) {
                        continue;
                    }
                    BufferedImage icon = render(leaf, potion.getValue());
                    if (icon == null) {
                        continue;
                    }
                    String fileName = "minecraft__" + base + "__" + potionId + ".png";
                    writeIcon(outputDir, fileName, icon);
                    written.put(fileName, base);
                    variants++;
                }
            }
        }

        List<String> files = new ArrayList<>(written.keySet());
        files.sort(Comparator.naturalOrder());
        return new Result(itemEntries.size(), guiLeaves.size(), variants, List.copyOf(files));
    }

    // ------------------------------------------------------------------
    // Item model node resolution
    // ------------------------------------------------------------------

    private JsonObject guiNode(JsonElement element, int depth) {
        if (element == null || !element.isJsonObject() || depth > 16) {
            return null;
        }
        JsonObject node = element.getAsJsonObject();
        String type = string(node, "type", "");
        return switch (type) {
            case "minecraft:model", "minecraft:special" -> node;
            case "minecraft:select" -> resolveSelect(node, depth);
            case "minecraft:condition" -> {
                JsonObject onFalse = guiNode(node.get("on_false"), depth + 1);
                yield onFalse != null ? onFalse : guiNode(node.get("on_true"), depth + 1);
            }
            case "minecraft:range_dispatch" -> resolveRange(node, depth);
            case "minecraft:composite" -> {
                JsonElement models = node.get("models");
                if (models != null && models.isJsonArray()) {
                    for (JsonElement child : models.getAsJsonArray()) {
                        JsonObject resolved = guiNode(child, depth + 1);
                        if (resolved != null) {
                            yield resolved;
                        }
                    }
                }
                yield null;
            }
            default -> null;
        };
    }

    private JsonObject resolveSelect(JsonObject node, int depth) {
        JsonArray cases = array(node, "cases");
        boolean displayContext = "minecraft:display_context".equals(string(node, "property", ""));
        if (displayContext && cases != null) {
            for (JsonElement entry : cases) {
                if (!entry.isJsonObject()) {
                    continue;
                }
                JsonObject child = entry.getAsJsonObject();
                if (whenIncludesGui(child.get("when"))) {
                    JsonObject resolved = guiNode(child.get("model"), depth + 1);
                    if (resolved != null) {
                        return resolved;
                    }
                }
            }
        }
        JsonObject fallback = guiNode(node.get("fallback"), depth + 1);
        if (fallback != null) {
            return fallback;
        }
        if (cases != null) {
            for (JsonElement entry : cases) {
                if (!entry.isJsonObject()) {
                    continue;
                }
                JsonObject resolved = guiNode(entry.getAsJsonObject().get("model"), depth + 1);
                if (resolved != null) {
                    return resolved;
                }
            }
        }
        return null;
    }

    private static boolean whenIncludesGui(JsonElement when) {
        if (when == null) {
            return false;
        }
        if (when.isJsonPrimitive()) {
            return "gui".equals(when.getAsString());
        }
        if (when.isJsonArray()) {
            for (JsonElement entry : when.getAsJsonArray()) {
                if (entry.isJsonPrimitive() && "gui".equals(entry.getAsString())) {
                    return true;
                }
            }
        }
        return false;
    }

    private JsonObject resolveRange(JsonObject node, int depth) {
        JsonObject fallback = guiNode(node.get("fallback"), depth + 1);
        if (fallback != null) {
            return fallback;
        }
        JsonArray entries = array(node, "entries");
        if (entries != null) {
            for (JsonElement entry : entries) {
                if (!entry.isJsonObject()) {
                    continue;
                }
                JsonObject resolved = guiNode(entry.getAsJsonObject().get("model"), depth + 1);
                if (resolved != null) {
                    return resolved;
                }
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Legacy (1.20-1.21.3) item model support
    // ------------------------------------------------------------------

    private Result runLegacy(Path outputDir, Map<String, Integer> potionColors) throws IOException {
        List<String> itemEntries = new ArrayList<>();
        for (String entry : entries) {
            if (entry.startsWith(MODEL_ITEM_PREFIX) && entry.endsWith(".json")) {
                itemEntries.add(entry);
            }
        }
        itemEntries.sort(Comparator.naturalOrder());

        Map<String, String> written = new LinkedHashMap<>();
        int fallbacks = 0;
        List<String> itemIds = new ArrayList<>();
        for (String entry : itemEntries) {
            String itemId = entry.substring(MODEL_ITEM_PREFIX.length(), entry.length() - ".json".length());
            if (!SAFE_NAME.matcher(itemId).matches()) {
                continue;
            }
            itemIds.add(itemId);
            BufferedImage icon = renderLegacyIcon(itemId, null, potionColors);
            if (icon == null) {
                icon = fallbackIcon(itemId);
                fallbacks++;
            }
            String fileName = "minecraft__" + itemId + ".png";
            writeIcon(outputDir, fileName, icon);
            written.put(fileName, itemId);
        }

        int variants = 0;
        if (!potionColors.isEmpty()) {
            for (String base : POTION_ITEMS) {
                if (!itemIds.contains(base)) {
                    continue;
                }
                for (Map.Entry<String, Integer> potion : new TreeMap<>(potionColors).entrySet()) {
                    String potionId = potion.getKey();
                    if (potionId == null || !SAFE_NAME.matcher(potionId).matches()) {
                        continue;
                    }
                    BufferedImage icon = renderLegacyIcon(base, potion.getValue(), potionColors);
                    if (icon == null) {
                        continue;
                    }
                    String fileName = "minecraft__" + base + "__" + potionId + ".png";
                    writeIcon(outputDir, fileName, icon);
                    written.put(fileName, base);
                    variants++;
                }
            }
        }

        List<String> files = new ArrayList<>(written.keySet());
        files.sort(Comparator.naturalOrder());
        return new Result(itemIds.size(), itemIds.size(), variants, List.copyOf(files));
    }

    private BufferedImage renderLegacyIcon(String itemId, Integer potionOverride,
                                           Map<String, Integer> potionColors) {
        ResolvedModel model = resolveModel("item/" + itemId);
        if (model != null) {
            List<TintResolver.Tint> tints = legacyTints(itemId, model, potionColors, potionOverride);
            BufferedImage icon = renderResolvedModel("item/" + itemId, model, tints);
            if (icon != null) {
                return icon;
            }
        }
        return renderLegacySpecial(itemId);
    }

    private BufferedImage renderResolvedModel(String modelId, ResolvedModel model,
                                              List<TintResolver.Tint> tints) {
        if (model.elements() != null) {
            BufferedImage block = renderBlock(model, tints, modelId);
            if (block != null) {
                return block;
            }
        }
        BufferedImage layers = renderLayers(model.textures(), tints);
        if (layers != null) {
            return layers;
        }
        return renderTextureFallback(model.textures(), tints);
    }

    /**
     * Legacy models carry no tint metadata, so infer the vanilla tint rules
     * from the item identity and texture references. Unknown items simply
     * render untinted, which matches their vanilla appearance for the large
     * majority of items.
     */
    private List<TintResolver.Tint> legacyTints(String itemId, ResolvedModel model,
                                                Map<String, Integer> potionColors,
                                                Integer potionOverride) {
        List<TintResolver.Tint> tints = new ArrayList<>();
        if (POTION_ITEMS.contains(itemId)) {
            int color = potionOverride != null ? potionOverride
                    : potionColors.getOrDefault("water", PotionCompat.DEFAULT_WATER_COLOR);
            tints.add(new TintResolver.Tint("minecraft:potion", 0xFF000000 | (color & 0xFFFFFF)));
            return tints;
        }
        String id = itemId == null ? "" : itemId;
        String textures = model.textures().isEmpty() ? "" : String.join(" ", model.textures().values())
                .toLowerCase(java.util.Locale.ROOT);
        if (id.startsWith("leather_")) {
            tints.add(new TintResolver.Tint("minecraft:dye", LEATHER_COLOR));
            return tints;
        }
        if (isFoliageItem(id, textures)) {
            tints.add(new TintResolver.Tint("minecraft:foliage",
                    grassColorWithMap(0.5, 1.0, foliageColormap)));
            return tints;
        }
        if (isGrassItem(id, textures)) {
            tints.add(new TintResolver.Tint("minecraft:grass",
                    grassColorWithMap(0.5, 1.0, grassColormap)));
            return tints;
        }
        return tints;
    }

    private static boolean isGrassItem(String id, String textures) {
        return id.contains("grass") || id.contains("fern") || id.contains("lily_pad") || id.contains("moss")
                || textures.contains("grass_block_top") || textures.contains("/grass")
                || textures.contains("/tall_grass") || textures.contains("/fern");
    }

    private static boolean isFoliageItem(String id, String textures) {
        return id.contains("leaves") || id.contains("vine") || id.contains("bush") || id.contains("berry")
                || id.equals("lily_pad") == false && (textures.contains("foliage") || textures.contains("leaves"))
                || textures.contains("azalea_leaves") || textures.contains("oak_leaves");
    }

    private static int grassColorWithMap(double temperature, double downfall, BufferedImage colormap) {
        return TintResolver.grassColor(temperature, downfall, colormap);
    }

    private boolean isBuiltinEntityModel(String modelId) {
        String current = normalize(modelId);
        Set<String> seen = new HashSet<>();
        while (current != null && seen.add(current)) {
            if ("builtin/entity".equals(current)) {
                return true;
            }
            JsonObject model = loadModel(current);
            if (model == null) {
                return false;
            }
            String parent = normalize(string(model, "parent", null));
            if ("builtin/entity".equals(parent)) {
                return true;
            }
            current = parent;
        }
        return false;
    }

    private BufferedImage renderLegacySpecial(String itemId) {
        if (itemId.endsWith("_banner") || "banner".equals(itemId)) {
            String color = "banner".equals(itemId)
                    ? "light_gray"
                    : itemId.substring(0, itemId.length() - "_banner".length());
            return BANNER_COLORS.containsKey(color) ? renderBanner(color) : renderBanner("white");
        }
        if ("shield".equals(itemId)) {
            return renderShield();
        }
        if ("chest".equals(itemId)) {
            return renderChest("normal");
        }
        if ("trapped_chest".equals(itemId)) {
            return renderChest("trapped");
        }
        if ("ender_chest".equals(itemId)) {
            return renderChest("ender");
        }
        if ("shulker_box".equals(itemId)) {
            return renderShulker("shulker");
        }
        if (itemId.endsWith("_shulker_box")) {
            String color = itemId.substring(0, itemId.length() - "_shulker_box".length());
            if (BANNER_COLORS.containsKey(color)) {
                return renderShulker(color);
            }
        }
        if ("player_head".equals(itemId) || "player_skull".equals(itemId)) {
            return cropTexture("assets/minecraft/textures/entity/player/wide/steve.png", 8, 8, 16, 16);
        }
        if (itemId.endsWith("creeper_head") || itemId.endsWith("creeper_skull")) {
            return renderHead("creeper");
        }
        if (itemId.endsWith("zombie_head") || itemId.endsWith("zombie_skull")) {
            return renderHead("zombie");
        }
        if (itemId.endsWith("skeleton_skull") || itemId.endsWith("skeleton_head")) {
            return renderHead("skeleton");
        }
        if (itemId.endsWith("wither_skeleton_skull") || itemId.endsWith("wither_skeleton_head")) {
            return renderHead("wither_skeleton");
        }
        if ("piglin_head".equals(itemId)) {
            return renderHead("piglin");
        }
        if ("dragon_head".equals(itemId) || "dragon_skull".equals(itemId)) {
            return renderHead("dragon");
        }
        if ("conduit".equals(itemId)) {
            return loadIconTexture("assets/minecraft/textures/block/conduit.png");
        }
        if ("decorated_pot".equals(itemId)) {
            return loadIconTexture("assets/minecraft/textures/entity/decorated_pot/decorated_pot_side.png");
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Rendering
    // ------------------------------------------------------------------

    private BufferedImage render(JsonObject leaf, Integer potionOverride) {
        String type = string(leaf, "type", "");
        if ("minecraft:model".equals(type)) {
            return renderModel(leaf, potionOverride);
        }
        if ("minecraft:special".equals(type)) {
            return renderSpecial(leaf);
        }
        return null;
    }

    private BufferedImage renderModel(JsonObject leaf, Integer potionOverride) {
        String modelId = normalize(string(leaf, "model", null));
        if (modelId == null) {
            return null;
        }
        ResolvedModel model = resolveModel(modelId);
        if (model == null) {
            return null;
        }
        List<TintResolver.Tint> tints = parseTints(leaf, potionOverride);
        if (model.elements() != null) {
            BufferedImage block = renderBlock(model, tints, modelId);
            if (block != null) {
                return block;
            }
        }
        BufferedImage layers = renderLayers(model.textures(), tints);
        if (layers != null) {
            return layers;
        }
        return renderTextureFallback(model.textures(), tints);
    }

    private List<TintResolver.Tint> parseTints(JsonObject node, Integer potionOverride) {
        JsonElement element = node.get("tints");
        if (element == null || !element.isJsonArray()) {
            return List.of();
        }
        List<TintResolver.Tint> out = new ArrayList<>();
        for (JsonElement entry : element.getAsJsonArray()) {
            if (!entry.isJsonObject()) {
                continue;
            }
            TintResolver.Tint tint = TintResolver.parse(entry.getAsJsonObject(), grassColormap);
            if (potionOverride != null && "minecraft:potion".equals(tint.type())) {
                tint = new TintResolver.Tint(tint.type(), 0xFF000000 | (potionOverride & 0xFFFFFF));
            }
            out.add(tint);
        }
        return out;
    }

    private ResolvedModel resolveModel(String modelId) {
        List<JsonObject> chain = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String current = modelId;
        while (current != null && seen.add(current)) {
            JsonObject model = loadModel(current);
            if (model == null) {
                break;
            }
            chain.add(model);
            current = normalize(string(model, "parent", null));
        }
        if (chain.isEmpty()) {
            return null;
        }
        Map<String, String> textures = new LinkedHashMap<>();
        JsonArray elements = null;
        for (int i = chain.size() - 1; i >= 0; i--) {
            JsonObject model = chain.get(i);
            JsonObject textureObject = object(model, "textures");
            if (textureObject != null) {
                for (Map.Entry<String, JsonElement> entry : textureObject.entrySet()) {
                    JsonElement value = entry.getValue();
                    if (value.isJsonPrimitive()) {
                        textures.put(entry.getKey(), value.getAsString());
                    } else if (value.isJsonObject()) {
                        JsonObject valueObject = value.getAsJsonObject();
                        String sprite = string(valueObject, "sprite", string(valueObject, "texture", null));
                        if (sprite != null) {
                            textures.put(entry.getKey(), sprite);
                        }
                    }
                }
            }
            JsonElement elementData = model.get("elements");
            if (elementData != null && elementData.isJsonArray()) {
                elements = elementData.getAsJsonArray();
            }
        }
        return new ResolvedModel(textures, elements);
    }

    private BufferedImage renderLayers(Map<String, String> textures, List<TintResolver.Tint> tints) {
        Map<Integer, String> layers = new TreeMap<>();
        for (Map.Entry<String, String> entry : textures.entrySet()) {
            Matcher matcher = LAYER_KEY.matcher(entry.getKey());
            if (matcher.matches()) {
                try {
                    layers.put(Integer.parseInt(matcher.group(1)), entry.getValue());
                } catch (NumberFormatException ignored) {
                    // Ignore malformed layer keys.
                }
            }
        }
        if (layers.isEmpty()) {
            return null;
        }
        BufferedImage canvas = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = canvas.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        boolean drawn = false;
        try {
            for (Map.Entry<Integer, String> layer : layers.entrySet()) {
                int index = layer.getKey();
                String path = resolveTextureReference(layer.getValue(), textures, 0);
                BufferedImage image = loadIconTexture(path);
                if (image == null) {
                    continue;
                }
                if (index >= 0 && index < tints.size()) {
                    image = TintResolver.apply(image, tints.get(index));
                }
                graphics.drawImage(image, 0, 0, null);
                drawn = true;
            }
        } finally {
            graphics.dispose();
        }
        return drawn ? canvas : null;
    }

    private BufferedImage renderBlock(ResolvedModel model, List<TintResolver.Tint> tints, String modelId) {
        String[] priority = modelId != null && modelId.endsWith("_bed_head")
                ? new String[]{"up", "north", "south", "east", "west", "down"}
                : new String[]{"north", "south", "east", "west", "up", "down"};
        for (String direction : priority) {
            for (JsonElement element : model.elements()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject faces = object(element.getAsJsonObject(), "faces");
                if (faces == null) {
                    continue;
                }
                JsonObject face = object(faces, direction);
                if (face == null) {
                    continue;
                }
                String reference = string(face, "texture", null);
                if (reference == null) {
                    continue;
                }
                String path = resolveTextureReference(reference, model.textures(), 0);
                BufferedImage image = loadIconTexture(path);
                if (image == null) {
                    continue;
                }
                int tintIndex = integer(face, "tintindex", -1);
                if (tintIndex >= 0 && tintIndex < tints.size()) {
                    image = TintResolver.apply(image, tints.get(tintIndex));
                }
                return image;
            }
        }
        return null;
    }

    private BufferedImage renderTextureFallback(Map<String, String> textures, List<TintResolver.Tint> tints) {
        List<String> keys = new ArrayList<>(List.of(
                "particle", "all", "side", "front", "top", "end", "cross", "texture"));
        for (String key : textures.keySet()) {
            if (!keys.contains(key) && !key.startsWith("layer")) {
                keys.add(key);
            }
        }
        for (String key : keys) {
            String reference = textures.get(key);
            if (reference == null) {
                continue;
            }
            String path = resolveTextureReference(reference, textures, 0);
            BufferedImage image = loadIconTexture(path);
            if (image != null) {
                if (!tints.isEmpty() && "all".equals(key)) {
                    image = TintResolver.apply(image, tints.get(0));
                }
                return image;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Special models
    // ------------------------------------------------------------------

    private BufferedImage renderSpecial(JsonObject leaf) {
        JsonObject model = object(leaf, "model");
        if (model == null) {
            return null;
        }
        String type = normalize(string(model, "type", ""));
        if (type == null) {
            return null;
        }
        return switch (type) {
            case "banner" -> renderBanner(string(model, "color", "white"));
            case "shulker_box" -> renderShulker(string(model, "texture", "shulker"));
            case "chest" -> renderChest(string(model, "texture", "normal"));
            case "head" -> renderHead(string(model, "kind", ""));
            case "player_head" -> cropTexture("assets/minecraft/textures/entity/player/wide/steve.png", 8, 8, 16, 16);
            case "shield" -> renderShield();
            case "conduit" -> loadIconTexture("assets/minecraft/textures/block/conduit.png");
            case "decorated_pot" -> loadIconTexture("assets/minecraft/textures/entity/decorated_pot/decorated_pot_side.png");
            case "copper_golem_statue" -> renderCopperGolem(string(model, "texture", ""));
            case "trident" -> loadIconTexture("assets/minecraft/textures/item/trident.png");
            default -> null;
        };
    }

    private BufferedImage renderBanner(String colorName) {
        // Front face of the flag cube in the vanilla banner model: box 20 x 40 x 1
        // at UV (0,0), so the +Z face occupies UV (1,1)-(21,41). The texture
        // holds the whole UV unwrap plus pole/bar islands; only the cloth face
        // is useful as a flat inventory icon.
        BufferedImage cloth = cropRawAny(new String[]{
                "assets/minecraft/textures/entity/banner/banner_base.png",
                "assets/minecraft/textures/entity/banner_base.png"}, 1, 1, 21, 41);
        if (cloth == null) {
            return null;
        }
        Integer rgb = BANNER_COLORS.get(colorName);
        if (rgb != null) {
            cloth = TintResolver.apply(cloth, new TintResolver.Tint("minecraft:dye", 0xFF000000 | rgb));
        }
        return fitSquare(cloth, 16);
    }

    private BufferedImage renderShulker(String textureName) {
        String value = normalize(textureName);
        if (value == null) {
            return null;
        }
        String file;
        if ("shulker".equals(value)) {
            file = "shulker_box";
        } else if (value.startsWith("shulker_")) {
            file = value.substring("shulker_".length()) + "_shulker_box";
        } else if (value.endsWith("_shulker_box")) {
            file = value;
        } else {
            file = value + "_shulker_box";
        }
        return loadIconTexture("assets/minecraft/textures/block/" + file + ".png");
    }

    private BufferedImage renderChest(String textureName) {
        String value = normalize(textureName);
        if (value == null) {
            return null;
        }
        BufferedImage sheet = loadRawImage("assets/minecraft/textures/entity/chest/" + value + ".png");
        if (sheet == null) {
            return null;
        }
        // Front view: lid front (14x5) over body front (14x10) = 14x15.
        BufferedImage composite = new BufferedImage(14, 15, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = composite.createGraphics();
        try {
            graphics.drawImage(sheet.getSubimage(14, 14, 14, 5), 0, 0, null);
            graphics.drawImage(sheet.getSubimage(14, 33, 14, 10), 0, 5, null);
        } finally {
            graphics.dispose();
        }
        return fitCanvas(composite, 16);
    }

    private BufferedImage renderHead(String kind) {
        if ("dragon".equals(kind)) {
            return cropTexture("assets/minecraft/textures/entity/enderdragon/dragon.png", 128, 46, 144, 62);
        }
        String texture = HEAD_TEXTURES.get(kind);
        if (texture == null) {
            return null;
        }
        return cropTexture(texture, 8, 8, 16, 16);
    }

    private BufferedImage renderShield() {
        // Front face of the shield plate (12 x 22 x 1 at UV 0,0): UV (1,1)-(13,23)
        // in shield_base.png, which carries the wooden face and metal rim.
        // base.png is only the pattern canvas overlay, not a complete shield.
        BufferedImage face = cropRawAny(new String[]{
                "assets/minecraft/textures/entity/shield/shield_base.png",
                "assets/minecraft/textures/entity/shield_base.png"}, 1, 1, 13, 23);
        if (face == null) {
            return null;
        }
        return fitCanvas(face, 16);
    }

    private BufferedImage renderCopperGolem(String texture) {
        String entry = normalize(texture);
        if (entry == null) {
            return null;
        }
        if (!entry.startsWith("textures/")) {
            entry = "textures/" + entry;
        }
        return cropTexture("assets/minecraft/" + entry, 8, 8, 16, 16);
    }

    // ------------------------------------------------------------------
    // Image helpers
    // ------------------------------------------------------------------

    private BufferedImage loadIconTexture(String path) {
        if (path == null) {
            return null;
        }
        BufferedImage raw = loadRawImage(path);
        if (raw == null) {
            return null;
        }
        BufferedImage frame = firstFrame(raw);
        if (frame.getWidth() == 16 && frame.getHeight() == 16) {
            return toArgb(frame);
        }
        return scaleNearest(frame, 16, 16);
    }

    private BufferedImage loadRawImage(String path) {
        if (path == null || !entries.contains(path)) {
            return null;
        }
        ZipEntry entry = zip.getEntry(path);
        if (entry == null) {
            return null;
        }
        try (InputStream input = zip.getInputStream(entry)) {
            BufferedImage image = ImageIO.read(input);
            return image == null ? null : toArgb(image);
        } catch (IOException e) {
            return null;
        }
    }

    private BufferedImage cropRaw(String path, int x0, int y0, int x1, int y1) {
        BufferedImage raw = loadRawImage(path);
        if (raw == null) {
            return null;
        }
        int x = MathCompat.clamp(x0, 0, raw.getWidth());
        int y = MathCompat.clamp(y0, 0, raw.getHeight());
        int right = MathCompat.clamp(x1, x, raw.getWidth());
        int bottom = MathCompat.clamp(y1, y, raw.getHeight());
        if (right <= x || bottom <= y) {
            return null;
        }
        BufferedImage copy = new BufferedImage(right - x, bottom - y, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = copy.createGraphics();
        try {
            graphics.drawImage(raw.getSubimage(x, y, right - x, bottom - y), 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return copy;
    }

    private BufferedImage cropRawAny(String[] paths, int x0, int y0, int x1, int y1) {
        for (String path : paths) {
            BufferedImage image = cropRaw(path, x0, y0, x1, y1);
            if (image != null) {
                return image;
            }
        }
        return null;
    }

    private BufferedImage cropTexture(String path, int x0, int y0, int x1, int y1) {
        BufferedImage crop = cropRaw(path, x0, y0, x1, y1);
        if (crop == null) {
            return null;
        }
        if (crop.getWidth() == 16 && crop.getHeight() == 16) {
            return crop;
        }
        return scaleNearest(crop, 16, 16);
    }

    /** Takes the first frame of an animated vertical strip. */
    private static BufferedImage firstFrame(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        if (height > width && height % width == 0) {
            BufferedImage frame = new BufferedImage(width, width, BufferedImage.TYPE_INT_ARGB);
            Graphics2D graphics = frame.createGraphics();
            try {
                graphics.drawImage(image.getSubimage(0, 0, width, width), 0, 0, null);
            } finally {
                graphics.dispose();
            }
            return frame;
        }
        return image;
    }

    /** Scales a texture to 16x16 without smoothing. */
    private static BufferedImage scaleNearest(BufferedImage source, int width, int height) {
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = scaled.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return scaled;
    }

    /** Center-fits an image into a 16x16 canvas, preserving aspect ratio. */
    private static BufferedImage fitCanvas(BufferedImage source, int canvasSize) {
        int width = source.getWidth();
        int height = source.getHeight();
        if (width == canvasSize && height == canvasSize) {
            return source;
        }
        double scale = Math.min((double) canvasSize / width, (double) canvasSize / height);
        int targetWidth = Math.max(1, (int) Math.round(width * scale));
        int targetHeight = Math.max(1, (int) Math.round(height * scale));
        BufferedImage scaled = scaleNearest(source, targetWidth, targetHeight);
        BufferedImage canvas = new BufferedImage(canvasSize, canvasSize, BufferedImage.TYPE_INT_ARGB);
        int offsetX = (canvasSize - targetWidth) / 2;
        int offsetY = (canvasSize - targetHeight) / 2;
        Graphics2D graphics = canvas.createGraphics();
        try {
            graphics.drawImage(scaled, offsetX, offsetY, null);
        } finally {
            graphics.dispose();
        }
        return canvas;
    }

    private static BufferedImage fitSquare(BufferedImage source, int size) {
        return fitCanvas(source, size);
    }

    private static BufferedImage toArgb(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_INT_ARGB) {
            return source;
        }
        BufferedImage copy = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = copy.createGraphics();
        try {
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        return copy;
    }

    /** A simple ember-gray cube for the vanishingly rare completely unresolved item. */
    private static BufferedImage fallbackIcon(String itemId) {
        BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        int base = itemId != null && !itemId.equals("air")
                ? (0xD8D8D8 | (itemId.hashCode() & 0x1F1F1F))
                : 0;
        if (itemId != null && itemId.equals("air")) {
            return image;
        }
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                boolean border = x == 0 || y == 0 || x == 15 || y == 15;
                float shade = 0.55F + 0.35F * (float) (x + y) / 30.0F;
                int r = Math.min(255, (int) (((base >> 16) & 0xFF) * shade));
                int g = Math.min(255, (int) (((base >> 8) & 0xFF) * shade));
                int b = Math.min(255, (int) ((base & 0xFF) * shade));
                image.setRGB(x, y, border ? 0xFF3A2A22 : (0xFF000000 | (r << 16) | (g << 8) | b));
            }
        }
        return image;
    }

    private static void writeIcon(Path dir, String fileName, BufferedImage image) throws IOException {
        BufferedImage argb = toArgb(image);
        ImageIO.write(argb, "png", dir.resolve(fileName).toFile());
    }

    // ------------------------------------------------------------------
    // JSON / zip helpers
    // ------------------------------------------------------------------

    private String resolveTextureReference(String reference, Map<String, String> textures, int depth) {
        if (reference == null || depth > 16) {
            return null;
        }
        if (reference.startsWith("#")) {
            return resolveTextureReference(textures.get(reference.substring(1)), textures, depth + 1);
        }
        String value = normalize(reference);
        if (value == null || value.isEmpty()) {
            return null;
        }
        String path = "assets/minecraft/textures/" + value + ".png";
        if (entries.contains(path)) {
            return path;
        }
        if (!value.contains("/")) {
            for (String prefix : List.of("item/", "block/", "entity/")) {
                String candidate = "assets/minecraft/textures/" + prefix + value + ".png";
                if (entries.contains(candidate)) {
                    return candidate;
                }
            }
        }
        return null;
    }

    private JsonObject loadModel(String modelId) {
        if (missingModels.contains(modelId)) {
            return null;
        }
        JsonObject cached = modelCache.get(modelId);
        if (cached != null) {
            return cached;
        }
        JsonObject model = readJson(MODEL_PREFIX + modelId + ".json");
        if (model == null) {
            missingModels.add(modelId);
            return null;
        }
        modelCache.put(modelId, model);
        return model;
    }

    private JsonObject readJson(String path) {
        if (!entries.contains(path)) {
            return null;
        }
        ZipEntry entry = zip.getEntry(path);
        if (entry == null) {
            return null;
        }
        try (InputStream input = zip.getInputStream(entry)) {
            JsonElement parsed = JsonParser.parseString(new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            return parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String normalize(String id) {
        if (id == null) {
            return null;
        }
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    private static String string(JsonObject object, String key, String fallback) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : fallback;
    }

    private static int integer(JsonObject object, String key, int fallback) {
        JsonElement value = object == null ? null : object.get(key);
        if (value == null || !value.isJsonPrimitive()) {
            return fallback;
        }
        try {
            return value.getAsInt();
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    private static JsonObject object(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : null;
    }

    private static JsonArray array(JsonObject object, String key) {
        JsonElement value = object == null ? null : object.get(key);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : null;
    }

    private record ResolvedModel(Map<String, String> textures, JsonArray elements) {
    }
}
