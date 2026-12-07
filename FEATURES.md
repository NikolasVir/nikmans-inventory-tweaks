# Features

*Status:* `Planned` | `In Progress` | `Done`

## 1. Hotbar Swap / Auto-Refill

*Status:* `Done`

*Scope:* Client + Server (server tracks Survival hand depletion and extracts
refills from inventory/nested containers; also works server-side only for
vanilla clients using default search options, while client syncs
`maxContainerDepth` and source toggles).

- Automatically refill the active hotbar slot or offhand when an item runs out
  (all depletion triggers: block placement, consumption, projectile throw, tool
  break, dropping with `Q`, etc.; ignores manual GUI moves, hotbar switching,
  and offhand swap).
- Matches by item type (ignores durability/enchants).
- Sources: Inventory (main inventory `9..35`, leaving other hotbar slots
  untouched), Bundles, Shulker Boxes, Ender Chest.

## 2. Quick Item Transfer

*Status:* `Done`

*Scope:* Client-only (uses standard vanilla container slot clicks, works on
vanilla servers).

- **Mouse Wheel:** Down pulls items into the player inventory; up pushes items
  away from it (direction invertible in config):
  - **Scroll:** 1 item at a time from the hovered stack (preserves vanilla
    scroll selection on non-empty Bundles).
  - **`Shift` + Scroll:** All items of the same type as the hovered slot from
    that container.
- **`Shift` + Left-Click Drag:** Sweep across slots to quick-move multiple
  stacks (including different item types) in one motion.
- **`Space` + Left-Click (configurable key):** Click any item while holding
  `Space` to move that entire inventory (or as much as fits) into the receiving
  inventory (clicking main inventory or a container leaves the hotbar untouched;
  clicking directly on a hotbar item moves the hotbar; ignored while typing in
  text fields).
- Supports all containers (plus hotbar <-> main inventory on the Survival
  inventory screen), including special-slot blocks (e.g. Furnaces,
  Smokers, Blast Furnaces, Brewing Stands):
  - Only inserts valid items for each slot (e.g. an egg cannot go into fuel).
  - Prioritizes fuel over material when an item fits both (e.g. logs go into
    fuel first, then material; blaze powder into brewing fuel first).
- **Constraint:** Does not support crafting interfaces (and skips the 2x2
  crafting grid on the Survival inventory screen).

## 3. In-Inventory Container UI

*Status:* `Done`

*Scope:* Client + Server (client renders floating hover previews and pinned
panels sliced from vanilla GUI textures, degrading to preview-only on vanilla
servers; server validates container locators, applies virtual-slot actions
including drag-split and mod features, and syncs Ender Chest / inventory
updates).

Applies to Shulker Boxes & Ender Chests:

- Hovering opens a floating chest-style UI replacing the redundant vanilla
  item-list tooltip (showing a compact pin-hotkey hint tooltip when pinning is
  available), with all items visible and selectable:
  - Matches the color of the opened Shulker Box.
  - Ender Chests use a subtle End Portal-like animated UI style instead.
- Client-only fallback: preview-only when the mod is not on the server.
- Tapping `Alt` (configurable) pins the hovered floating UI onto a stack so the
  mouse can move into it to:
  - Perform all normal Minecraft UI interactions (including this mod's
    features).
  - Hover another nested container and tap `Alt` again to pin it on top.
- Closing:
  - Tapping `Alt` (when not hovering a new container) or clicking outside pops
    only the topmost pinned UI.
  - `Esc` / `E` closes all pinned UIs along with the inventory.

## 4. Inventory Auto-Sort Hotkey

*Status:* `Done`

*Scope:* Client-only (uses standard vanilla container slot clicks, works on
vanilla servers).

- Hotkey in vanilla Controls (Middle Click by default, supports keyboard or
  mouse bindings) to auto-sort whichever inventory the cursor is hovering over
  (hotbar untouched; skips non-storage slots like crafting grids, result slots,
  and Creative catalog tabs; ignored while typing in search/text fields).
- Sort order: alphabetical (A-Z), merging stacks and placing larger stacks
  first; single fixed sort mode (no cycling between modes).
- **Constraint:** Hotkey only, no GUI button.

## 5. Portable Stateless Workstations

*Status:* `Done`

*Scope:* Client + Server (server required to open workstation menus without a
placed block and to sync Ender Chest contents; air right-click also works with
the mod installed server-side only, while the attached inventory UI requires
client + server).

Applies to all 6 stateless workstations: Crafting Table, Stonecutter, Loom,
Smithing Table, Cartography Table, and Grindstone.

- Right-clicking a stateless workstation into the air (not targeting a
  placeable block) opens its UI without placing it down.
- **Optional (configurable, more intrusive):** Detecting any supported
  workstation in the player's inventory or nested containers (Bundles, Shulker
  Boxes, Ender Chest) exposes it alongside both the Survival and Creative
  inventory UIs as inventory-slot-sized (18x18) vanilla-styled buttons
  (attached outside the main inventory texture to preserve resource pack
  compatibility) to open its normal vanilla UI directly, with a matching Back
  button on the opened workstation screen to return to the inventory. Moves
  above the Survival inventory when the recipe book is open.

## 6. Quick Container Insert & Highlights

*Status:* `Done`

*Scope:* Client + Server (server required to mutate Shulker Box, Ender Chest,
and nested container contents and sync Ender Chest state; right-click quick
insert also works server-side only for vanilla clients, while client renders
held-item indicators and degrades to vanilla clicks on servers without the
mod).

Applies to Ender Chests, Shulker Boxes, and Bundles:

- **Quick-insert (both directions, bundle-style):**
  - Right-clicking (or right-click dragging across) a container while holding
    an item on the cursor inserts the item if it fits.
  - Right-clicking (or right-click dragging across) items while holding a
    container on the cursor pulls the items into the container if space is
    available.
  - If full / doesn't fit, plays `SoundEvents.BUNDLE_INSERT_FAIL`
    (`item.bundle.insert_fail`, no custom sound).
- **Held-item container indicators & recursive insert:** Holding an item on the
  cursor checks containers recursively and shows a small square in the
  bottom-right corner:
  - **Green:** Item exists in the container (or a nested container inside it)
    and space is available in that container or any parent above it.
    Quick-insert places it into the matched container, bubbling upward to
    parent containers if full.
  - **White:** Item not present, but space is available.
  - **Red:** No space available (neither in the matched container nor any
    parent above it).

## 7. Recursive Survival Pick-Block

*Status:* `Done`

*Scope:* Client + Server (server required to extract items from nested
containers and update hotbar; also works server-side only for vanilla clients
using default search options, while client syncs `maxContainerDepth` and
source toggles).

- Reuses Minecraft's vanilla Pick Block keybind (middle-click by default).
- If the targeted block isn't in the player's direct inventory, pulls it into
  the hotbar from nested containers (Bundles, Shulker Boxes, Ender Chest) using
  the same breadth-first lookup as Auto-Refill.
- Displaced hotbar items move to a free inventory slot, or atomically swap back
  into the vacated container slot/bundle when the 36-slot inventory is full
  (never destroying or self-nesting items).

## Notes

- **Resource pack compatibility:** Custom UI panels (floating Shulker Box UI,
  attached workstation UI elements) should slice/render from vanilla GUI
  textures (e.g. `crafting_table.png`, container textures) so they inherit
  active GUI resource packs (such as dark mode).
- **Container nesting (`Ender Chest -> Shulker Box -> Bundle`):**
  - Strictly honors vanilla nesting restrictions (e.g. no Shulker Box inside a
    Shulker Box or Bundle) and guards against cyclic containers.
  - Traversing the player's Ender Chest requires carrying an Ender Chest item
    in the player's inventory (directly or nested inside another container);
    Ender Chest contents are synced from the server to the client when the mod
    is present on both sides.
  - **In-Inventory UI:** Recursive support through the full chain.
  - **Auto-Refill, Recursive Pick-Block & Portable Workstations:** Breadth-first
    search, infinite depth by default.
    - Configurable max depth (`0` = infinite, up to `N`).
    - Configurable enabled container sources (default: all).
