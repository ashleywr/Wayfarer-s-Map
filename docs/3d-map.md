# How the 3D map works

The world map builds meshes from recorded chunks. The HUD diorama has its own renderer and uses the loaded world. Turning off 3D recording leaves the diorama available.

## Capture and storage

* `IsoMap` captures the loaded world's blocks on the game thread. A writer stores the chunks in `dim<id>/blocks/r.X.Z.wfb`. Region coordinates cover 32 by 32 chunks.
* The current region header is `WFB2`. A table of registry names lets the reader translate recorded block IDs when a modpack assigns different numbers. Version 5 chunks use a palette of block states with 16-bit metadata. The table and the new chunks carry checksums.
* The reader accepts old `WFB1` regions and chunk versions 1 through 4. Before upgrading a readable legacy region, the writer keeps the original as `r.X.Z.wfb.v1.bak`. **Back up the whole map before downgrading.** Older builds cannot read the new region header. Restoring an old backup loses changes made since its creation.
* The `columns/` directory holds rebuildable data. Clearing the flat map preserves these files. Clearing 3D data also clears this cache.

## Rendering and shutdown

A loader supplies recorded chunks to the builders. The renderer uploads completed meshes to vertex buffers. The interactive view and a 3D export have separate scenes and share a memory budget. A stalled export reports the affected coordinates. A cancelled export discards its staging files.

When leaving a server, the queues finish saving detached data in the background. Reopening or cleaning the same account waits for the final flat and 3D writes. Changing dimension on the same connection keeps the stores open.

## Verification

Run `./gradlew storageChecks` to exercise old and new region formats, failed reads, checksum mismatches, metadata changes and writer ordering. For a renderer test, use a copy of an existing world. Start an export, switch between the exported dimension and another dimension in the map screen, and check both the resulting picture and the active view. Record heap and graphics memory at the lowest configured budgets.

To measure HUD mesh rebuilding, enable the 3D performance log and select the diorama minimap. Keep one zoom and lighting setting. Compare a stationary interval with the same time spent walking across a mapped area. The `dioramaMesh` entry under `minimap` counts completed rebuilds and their duration. Record the terrain, view size and frame times before choosing a mesh margin.

The [earlier design notes](history/) describe previous implementations. Their performance figures do not represent the current renderer.
