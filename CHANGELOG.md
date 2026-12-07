# Changelog

All notable changes to this project will be documented in this file.

## [1.0.1] - 2026-12-08

### Fixed
- Prevented clicks inside pinned container panels on Recipe Book screens
  (Inventory, Furnace, Crafting Table) from being treated as outside clicks.
- Fixed `Shift` + Scroll and inverted scroll direction inside pinned container
  panels.
- Fixed right-click drag insertion across containers inside pinned panels.
- Fixed drag-split inside pinned panels when starting on an incompatible slot.
- Kept portable workstation menus open while the workstation item is held on
  the cursor.

### Changed
- Deduplicated container search, insertion, and pinned panel UI/protocol logic.
- Modularized Client GameTests by feature and expanded edge-case coverage.

## [1.0.0] - 2026-12-07

### Added
- Initial release for Minecraft `26.3` (Fabric): Hotbar Swap / Auto-Refill,
  Quick Item Transfer, In-Inventory Container UI, Inventory Auto-Sort Hotkey,
  Portable Stateless Workstations, Quick Container Insert & Highlights, and
  Recursive Survival Pick-Block.
