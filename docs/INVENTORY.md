# Inventory editor

Browse and edit any player's inventory — online live, offline from snapshots —
without the server ever opening a `.dat` file.

## Tabs

| Tab | Slots |
| --- | --- |
| Inventory | 36 (storage rows + hotbar, separated visually) |
| Armor | 4 — feet, legs, chest, head |
| Off-hand | 1 |
| Ender chest | 27 |

Empty slots render as dark slots; hovering an editable empty slot shows a `+`.

## What you see per item

Item icons extracted at runtime from the official Minecraft client jar (see
[Item icons and the EULA](INSTALLATION.md#item-icons-and-the-eula); the jar
no longer bundles Mojang textures), plus hover details built from the Paper
data-component API: material key, custom name (italic), amount,
durability remaining, enchantments and stored enchantments, armor trim
(pattern + material), potion type, unbreakable flag, and **shulker box
contents** — all 27 nested slots previewed inside the slot dialog, with a
count chip. Enchanted items carry the classic purple glint overlay; trimmed
armor carries a trim dot.

## Editing

- **Set / clear a slot** — click it, pick an item from the server's item
  catalog (`GET /api/items`, searchable), set amount, enchantments, trim;
  place or clear. Missing icons fall back to the plugin's own placeholder
  sprite until icon extraction finishes.
- **Enchantment editing** — per-slot enchantment rows with level inputs,
  validated against the item type and the server's registry (including
  `stored_enchantments` on books), max 8 enchantments, levels 1–255.
- **Armor trim editing** — pattern + material pickers, validated against the
  trim registries and restricted to trimmable armor.
- **Search & replace** — replace every matching item across selected tabs,
  preserving stack amounts.

All mutations run through the same validation → permission → main-thread →
audit pipeline as every other action.

## Online vs offline

- **Online** — edits apply immediately on the Paper main thread; the view is
  marked `live`.
- **Offline** — you're viewing the **last snapshot** captured through the
  Paper API (on join, quit, after mutations, on plugin disable), marked
  `snapshot` with the capture time. Queued offline edits are **overlaid in
  request order** so you preview the result before the player joins — the
  header shows how many edits are queued. If nothing was ever captured, the
  tab is `empty`.

Snapshots are plain serialized `ItemStack`s in SQLite — corrupt or missing
data degrades to an empty preview, never a crash. Since v2.3 a snapshot also
records the **held hotbar slot**, so the Equipment card and the 3D model can
show the main hand after the player leaves (older snapshots simply show no
main hand rather than guessing). Icons are served from `/icons/*` out of the
runtime assets directory (single-segment names only, 404 when missing) with
`image-rendering: pixelated` for crisp 16×16 art.

## 3D model

The side panel renders the player's full skin with `skinview3d` (vendored,
MIT): drag to rotate, idle rotation with pause/resume/reset, and slim/classic
arm detection from the skin metadata. Offline players get the cached skin or
a deterministic placeholder; the model URL is the same `/skin` endpoint the
API exposes.

Since v2.3 the model also renders **equipment** (from
`GET /api/players/{uuid}/equipment`): stylized armor shells tinted per
material with a procedural plate texture (helmet, chestplate with sleeves,
leggings, boots — original approximation colors, no Mojang textures), the
player's **real held-item icon** in the right hand as a camera-facing slab,
and skinview3d's built-in **animated elytra wings** when an elytra is
equipped. Armor colors: leather, chainmail, iron, gold, diamond, netherite,
turtle, plus a pumpkin tint for carved-pumpkin helmets.

## Permissions

| Permission | Allows |
| --- | --- |
| `playermanager.inventory.view` | Viewing tabs, snapshots, tooltips, the 3D model |
| `playermanager.inventory.edit` | Setting/clearing slots, tab clears, enchantments, trims, replace |

The bulk "clear inventory" player action stays behind
`playermanager.actions.inventory`.
