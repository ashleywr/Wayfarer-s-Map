# NeoForge 1.21.1 port (work in progress)

This directory is an isolated NeoForge build. It currently contains only a loader bootstrap; it does not provide a map, minimap, waypoints, data migration, or any upstream features and is not usable as a replacement for Wayfarer's Map. The 1.7.10 source remains at the repository root.

Build with Java 21: `cd neoforge && ./gradlew build`. The original project is MIT licensed; see `src/main/resources/LICENSE`. Upstream's license file contains placeholder copyright information, preserved verbatim.

Porting requires new client-side chunk sampling and dimension identifiers, map storage with modern world heights, GUI and texture rendering, waypoint persistence and item components, input/events, networking and server permissions. The 1.7.10 GTNH integrations need independent replacements for available 1.21.1 counterparts. The original 3D rendering and export pipeline also depend heavily on the old renderer.
