# Agent Rules

- **Commits:** Conventional Commits, <= 50 characters.
- **Features:** Specify every feature in [FEATURES.md](FEATURES.md) and keep
  its description, status, and client vs. server scope current (fill in or
  update scope during implementation as client vs. server limits are verified).
- **Design:** DRY, idiomatic, minimal, vanilla-first (mechanics, textures,
  sounds). Stay client-only unless a feature genuinely needs the server; avoid
  overscoping or over-engineering.
- **Config & Keybinds:** Keep Mod Menu and Cloth Config optional (isolate
  Cloth Config imports in `ModConfigScreen` behind `isModLoaded("cloth-config")`).
  Put feature keybinds in vanilla Controls (`KeyBindingHelper`), not Cloth Config.
- **Mixins:** Prefer Fabric API events; when needed, use composable `@Inject` /
  `@WrapOperation` and avoid `@Overwrite`.
- **Testing:** Add JUnit tests only for useful pure logic; write Fabric GameTest
  E2E tests (`runClientGametest`, local-only) to cover feature functionality
  and edge cases.
- **Build & 26.3 Sources:** Always run via `./gradlew` (auto-provisions JDK 25;
  never install global JDKs or edit `PATH`). Use unobfuscated MC 26.3 Mojang
  mappings and Loom 1.19 configs (`implementation`, not `modImplementation`),
  and inspect `.gradle/loom-cache` (`./gradlew genSources`) instead of guessing
  APIs or Mixin targets.
- **Docs & Assets:** Plain ASCII markdown (no em-dashes or AI-isms). GitHub
  issues link one-way to [FEATURES.md](FEATURES.md) anchors. Never redistribute
  Mojang assets.

## Architecture & 26.3 Notes

- **Shared Foundations:** Reuse `ContainerSearch` (BFS `searchPaths`, atomic
  `extractFirst` for Shulker/Bundle/Ender Chest), `ModNetworking` (dirty-tracked
  Ender Chest S2C sync + C2S search options), and `AbstractContainerScreenMixin`
  duck interfaces (`ContainerPos`, `ScreenAccess`).
- **Auto-Refill & Sync Invariants:** Any server-side mutation that empties a
  hand/hotbar slot (e.g. new C2S packets or test setup) must call
  `AutoRefill.syncSnapshot(player)`. Keep `AutoRefill.register()` before
  `ModNetworking.register()` for same-tick Ender Chest sync. Server-side
  `Inventory.setSelectedSlot` needs `ClientboundSetHeldSlotPacket` +
  `inventoryMenu.broadcastChanges()`.
- **MC 26.3 Quirks:** `ContainerInput` replaces `ClickType`; active screen is
  `Minecraft.gui.screen()`. `ItemStack` and `ItemStackTemplate` share
  `ItemInstance`; `ItemContainerContents.itemCopies()` preserves sparse indices.
  `PICKUP` clicking a Bundle onto a bundleable item (or vice versa) inserts
  instead of swapping (stage via empty slot or `SWAP`). `handlePlayerAction`
  has early `return`s (inject `@At("RETURN")`, not `@At("TAIL")`).
- **Client GameTest:** Wrap anything touching `Minecraft.getInstance()` (e.g.
  `ModConfig.save()`) in `context.runOnClient(...)`. Return carried cursor
  stacks before closing screens so dropped items do not leak into later tests.
