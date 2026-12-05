# Agent Rules

- **Commits:** Use Conventional Commits; keep commit messages at 50 characters
  or fewer.
- **Features:** Every feature added to the mod must be specified in
  [FEATURES.md](FEATURES.md), keeping its description and implementation status
  up to date.
- **Design & Implementation:** Keep everything DRY, clean, idiomatic, and
  vanilla-first (fits in with vanilla mechanics, textures, and sounds).
  Simplicity is king.
- **Mixins:** Prefer Fabric API events first; when Mixins are needed, use
  composable `@Inject` / MixinExtras (`@WrapOperation`) and avoid `@Overwrite`.
- **Build & JDK:** Always build/run via `./gradlew` (`gradlew.bat`), which
  auto-provisions JDK 25 privately via `gradle-daemon-jvm.properties`. Do not
  install global JDKs or modify system `PATH`.
- **Docs & Assets:** Keep markdown plain ASCII (no em-dashes or AI-isms).
  GitHub issues link one-way to [FEATURES.md](FEATURES.md) heading anchors.
  Never redistribute Mojang textures or assets in the repo.
