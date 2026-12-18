# Android World Runtime Integration Audit

Date: 2026-12-18
Audited revision: `caab42a2443af131c210107212b541c50b30d309`
Scope: Android Kotlin runtime only. This audit does not describe the separate Godot runtime.

## Executive finding

The Android project contains a deterministic village mesh generator and a standalone chunk/delta utility, but the inspected runtime does not yet connect them into a persistent streamed-world pipeline. The presence of `WorldStream` APIs and a SharedPreferences payload is not evidence that player world edits survive scene reconstruction.

## Source evidence

### 1. Current scene generation is whole-village, not chunk-based

- `wan-shi-android/app/src/main/java/com/wanshi/game/ui/Village3DScene.kt`: the `LaunchedEffect(villageSeed, winter)` builds one `VillageMesh.VillageParts` value on `Dispatchers.Default`, then assigns a single pending village to the renderer.
- `wan-shi-android/app/src/main/java/com/wanshi/game/render3d/VillageFilamentController.kt`: `pendingVillage` is a single `Pair<String, VillageMesh.VillageParts>?`. On key change, the controller destroys the previous base/building assets and loads the replacement whole-village parts.
- `wan-shi-android/app/src/main/java/com/wanshi/game/render3d/VillageMesh.kt`: `buildVillageParts` returns a base mesh plus a list of building parts for one village layout. The inspected data model has no chunk coordinate or chunk ownership field.

Conclusion: current evidence supports whole-village regeneration/replacement, not independent chunk generation, activation, eviction, or reconstruction.

### 2. WorldStream is currently an isolated utility

- `wan-shi-android/app/src/main/java/com/wanshi/game/WorldStream.kt` defines 128m `ChunkCoord`, `prefetchSet`, `Lod`, `DeltaStore`, and `MemoryCache`.
- The source tree contains no runtime caller connecting `prefetchSet` to `Village3DScene` or `VillageFilamentController`.
- The inspected `MainActivity.kt` references `WorldStream.DeltaStore` only to decode the SharedPreferences payload during composition and encode it during save.
- No inspected runtime call records a world-edit event through `DeltaStore.record`, nor applies `DeltaStore.changes` when a scene/chunk is instantiated.

Conclusion: the delta payload is persisted, but actual player edit persistence and replay are not implemented/verified.

### 3. Coordinate contract is not yet joined

- `WorldStream.chunkOf(xM, yM)` uses two planar meter coordinates.
- `VillageMesh` maps normalized coordinates to world X/Z through `worldX` and `worldZ`.
- No inspected adapter maps the village's X/Z coordinates and stable entity IDs into chunk keys and back.

Conclusion: wiring deltas before defining a single coordinate/identity contract risks edits being replayed into the wrong chunk or wrong entity.

### 4. No confirmed player construction/destruction authority

The inspected Android scene and activity paths expose scene taps, crowd selection, movement, and rendering, but this audit did not locate an authoritative player-facing building placement/demolition command that mutates a persistent world entity model.

Conclusion: do not fabricate `record()` calls from renderer events. A renderer-only mutation would be lost when the scene is regenerated and would violate the authoritative-state requirement.

## Required implementation sequence

1. Define a renderer-neutral world entity/edit model with stable `worldId`, `entityId`, coordinate basis (X/Z meters), chunk coordinate, edit type, and schema version.
2. Define explicit edit operations (create/update/tombstone) that mutate the authoritative model first and emit a deterministic delta from the same transaction.
3. Add a coordinate adapter from village X/Z meter space to `WorldStream.ChunkCoord`; document origin, axis direction, units, and negative-coordinate floor behavior.
4. Change scene generation to produce chunk-owned render payloads, or explicitly defer streaming and first implement persistent whole-village edits. Do not mix the two architectures implicitly.
5. On chunk activation, regenerate the deterministic baseline, then apply validated deltas by stable entity ID before creating Filament assets.
6. On eviction, destroy only render resources; retain authoritative edits and durable deltas.
7. Add integration tests for edit -> save -> process recreation -> regenerate -> replay -> same visible entity state, including tombstones, duplicate edit idempotence, negative chunk boundaries, and schema migration.
8. Add device acceptance evidence for repeated travel across chunk boundaries and returning to edited locations.

## Acceptance gates

- Unit tests passing is necessary but not sufficient.
- A passing `DeltaStore` codec test proves only serialization behavior.
- A passing scene/mesh test proves only deterministic geometry behavior.
- Persistent-world acceptance requires an end-to-end replay test against the same entity IDs and coordinates.
- Device acceptance requires screenshots/logs from the exact tested commit and a repeatable route through the affected area.

## Evidence classification

- **S (source):** the class and call paths listed above exist at the audited revision.
- **T (test):** no end-to-end Android world-edit replay test was identified in this audit.
- **R (release):** no release APK is claimed by this audit.
- **D (device):** no physical-device acceptance is claimed.
- **A (aesthetic):** no visual-quality judgement is made here.

This document records an implementation gap; it does not claim the missing runtime functionality is complete.
