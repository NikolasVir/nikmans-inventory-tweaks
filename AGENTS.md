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
