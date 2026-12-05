# Agent Rules

- **Commits:** Use Conventional Commits; keep commit messages at 50 characters
  or fewer.
- **Features:** Every feature added to the mod must be specified in
  [FEATURES.md](FEATURES.md), keeping its description, implementation status,
  and client vs. server scope up to date.
- **Design & Implementation:** Keep everything DRY, clean, idiomatic, and
  vanilla-first (fits in with vanilla mechanics, textures, and sounds).
  Work client-only whenever possible and only tap into the server when a
  feature genuinely requires it. Simplicity is king: keep scope minimal and
  avoid overscoping or over-engineering.
- **Testing:** Only add JUnit tests when they cover useful pure logic, and
  write end-to-end tests using the Fabric GameTest API (`runClientGametest`)
  to cover as much feature functionality and edge cases as possible.
- **Mixins:** Prefer Fabric API events first; when Mixins are needed, use
  composable `@Inject` / MixinExtras (`@WrapOperation`) and avoid `@Overwrite`.
- **Build & JDK:** Always build/run via `./gradlew` (`gradlew.bat`), which
  auto-provisions JDK 25 privately via `gradle-daemon-jvm.properties`. Do not
  install global JDKs or modify system `PATH`. Inspect local decompiled
  Minecraft 26.3 sources in `.gradle/loom-cache` (generated via
  `./gradlew genSources`) instead of guessing vanilla APIs or Mixin targets.
- **Docs & Assets:** Keep markdown plain ASCII (no em-dashes or AI-isms).
  GitHub issues link one-way to [FEATURES.md](FEATURES.md) heading anchors.
  Never redistribute Mojang textures or assets in the repo.
