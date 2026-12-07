# Nikman's Inventory Tweaks

<img src="src/main/resources/assets/nikmans-inventory-tweaks/icon.png"
alt="Nikman's Inventory Tweaks icon" width="72" />

An inventory tweaks & QoL mod for modern Minecraft. It borrows and combines
ideas from classic inventory mods like
[Inventory Tweaks](https://www.curseforge.com/minecraft/mc-mods/inventory-tweaks)
and [Mouse Tweaks](https://modrinth.com/mod/mouse-tweaks), aiming for a clean,
vanilla-first feel without clutter.

- **Minecraft:** 26.3
- **Loader:** Fabric
- **Environment:** Client + Server (client-only fallback where applicable)

## Features

1. **Hotbar Swap / Auto-Refill:** Refill depleted hotbar/offhand items from
   inventory and nested containers.
2. **Quick Item Transfer:** Mouse wheel, `Shift` + drag, and `Space` bulk
   transfer across containers.
3. **In-Inventory Container UI:** Color-matched floating UI for Shulker Boxes
   and Ender Chests with stackable `Alt` pinning.
4. **Inventory Auto-Sort Hotkey:** One-key A-Z sorting for hovered inventories
   (no GUI buttons).
5. **Portable Stateless Workstations:** Right-click any stateless workstation
   (Crafting Table, Stonecutter, Loom, Smithing Table, Cartography Table,
   Grindstone) in the air to open, or access carried/nested ones from the
   inventory UI.
6. **Quick Container Insert & Highlights:** Bundle-style right-click insertion
   with recursive Green/White/Red space indicators.
7. **Recursive Survival Pick-Block:** Pull middle-clicked blocks from nested
   containers using the vanilla Pick Block keybind.

See [FEATURES.md](FEATURES.md) for full specifications and implementation
status.

## Showcase

### In-Inventory Container UI & Nested Pinning

![In-Inventory Container UI and nested pinning](docs/media/nested-container-ui.gif)

### Quick Container Insert & Highlights

![Quick container insert and Green/White/Red indicators](docs/media/quick-insert.gif)

### Inventory Auto-Sort & Quick Item Transfer

![Inventory auto-sort and quick item transfer](docs/media/quick-transfer-and-sort.gif)

### Portable Stateless Workstations

![Portable stateless workstations inventory strip](docs/media/workstations.png)

## Building & Testing

Requires no global JDK setup (`./gradlew` auto-provisions Java 25).

```bash
./gradlew build
./gradlew runClientGametest
```

## License

MIT License. See [LICENSE](LICENSE).
