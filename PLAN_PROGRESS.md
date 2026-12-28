# Wayfarer's Map implementation tracker

The review used `ee0a175`. Changes were made on top of `e5c7dab`. The table follows section 15 of `wayfarers-map-plan1.md`. A check mark records a code change for the reported fault. Each hash points to a representative commit. Use `git log --oneline --grep='A3-2:'` to find related commits for an ID.

Of 101 primary entries, 93 have an implementation for the reported fault, 7 have partial fixes and 1 optimization awaits profiling. The smaller items include additional work beyond these entries. Several changes needed follow-up commits for tests, migration and integration. The history does not have a one-to-one mapping between findings and commits.

**Release status** — pending full build and game tests. The index tracks implementation separately from validation. The smaller items and design goals are tracked by stage below the index.

## Validation

- The isolated Java 8 harness ran all 50 JUnit checks in seven test classes with zero skips or failures, including a repeat with Gradle's configuration cache. It uses selected production classes with stand-ins for unavailable game and mod APIs. These checks cover damaged files, failed writes, old formats, queue ordering, waypoint migration, bounded messages, receipt gaps, selection cancellation, background gallery scans, concurrent cache reservations, image output, test settings, the map scenario matrix, terrain, timing and archives.
- Separate smoke checks passed on Java 8, 17, 21 and 25. The configuration comparison preserved 195 entries. Java 8 syntax checks passed across the source tree. Standalone Checkstyle, Spotless import checks and the Eclipse 4.19 formatter passed on changed Java files.
- On Java 8 and 25, isolated checks of the menu handlers with simulated Forge events verified both startup screens and the button that disables test mode. Camera checks verified centering at four pitch angles and benchmark startup. Verify the actual screens and rendering in Minecraft before release.
- A Java 8 simulation of the map runner with synthetic ticks, time and pixel buffers covered all 600 scenarios. It checked the 1,200 warm-up and sampling windows and decoded all 600 PNGs from the ZIP. Separate runs exercised missing HUD frames, lighting and OpenGL errors, delayed depth checks, disabled framebuffers and unavailable chunk controls. The results are functional checks only. Real FPS, TPS, visibility and screenshot contents require a game run.
- The full build stopped before compilation. The repository for `com.gtnewhorizons.gtnhsettingsconvention:2.0.20` returned HTTP 403. The standalone full Spotless run also failed while serializing its formatter. Run `./gradlew build storageChecks checkstyleMain spotlessCheck` with GTNH repository access before merging.
- Test old and new clients against both server generations, including a player changing teams, a fresh client, an interrupted upload and a world reset at the same address. Protocol 6 negotiates extensions. The server announces its world identity before the client confirms the local map ID. Clearing all flat dimensions rotates this ID for the next connection. Clearing a single dimension or a selection leaves the ID intact.
- Test the End exit, mod render failures, simultaneous 3D export and dimension changes, graphics and heap peaks, and Windows file locking in real installations. No game session or live dedicated server was available for these checks.

**Save compatibility** — The 3D reader accepts legacy regions and chunk versions 1 to 4. Migration writes WFB2 with version 5 chunks and keeps the original WFB1 region in a `.v1.bak` file. Older builds cannot read WFB2. Keep a complete backup before upgrading. See [3D storage and rendering](docs/3d-map.md).

## Findings

| ID | Severity | Reported problem | Stage | Implementation |
|---|---|---|---|---|
| A2-1 | Critical | A flat map region that can't be read is overwritten | 1 | ✓ `5e6184f` |
| A2-2 | Critical | A failed region save is never retried | 1 | ✓ `4fa911b` |
| A3-1 | Critical | A 3D region that can't be read is overwritten | 1 | ✓ `dd91085` |
| A1-1 | High | Uploads are unpacked before any check | 3 | ✓ `7151c1f` |
| A1-2 | High | A team map region that can't be read is overwritten | 1 | ✓ `65aecf4` |
| A1-3 | High | Scanning saved chunks can lose a chunk being saved | 1 | ✓ `3352e48` |
| A1-5 | High | Leaving the End through the map | 2 | ✓ `bba5429` |
| A2-3 | High | Two queued saves share one flag | 1 | ✓ `8b6217b` |
| A2-4 and A1-7 | High | Team chunks count as delivered when they are sent | 7 | ✓ `aa038d9` |
| A2-6 | High | A server is known only by its address | 7 | ✓ `2c085e8` |
| A3-2 | High | GregTech ores look wrong in 3D | 9 | ✓ `380cb07` |
| A3-3 | High | One unreadable chunk blocks distant 3D tiles | 2 | ✓ `9f6cb2b` |
| A3-4 | High | The 3D memory limit is exceeded while unpacking | 9 | Partial `75916a6` |
| A4-1 | High | A failing block renderer can crash the next drawing | 2 | ✓ `42a3a55` |
| A4-2 | High | Two dimensions in 3D reset each other | 2 | ✓ `c836724` |
| A5-1 | High | A selection grows when another screen opens over the map | 1 | ✓ `c375113` |
| A6-1 | High | Pasting text into a color field crashes | 2 | ✓ `a2d046e` |
| A6-2 | High | Joining from a fresh install deletes your shared waypoints | 1 | ✓ `60193cc` |
| WP-1 | High | A damaged waypoints file is overwritten | 1 | ✓ `a104981` |
| A1-4 | Medium | Large picks are slow | 3 | ✓ `e854c14` |
| A1-6 | Medium | Catching up reads slowly on the server thread | 3 | ✓ `b476563` |
| A1-8 | Medium | A partly explored chunk replaces a full one | 7 | ✓ `fda12eb` |
| A1-9 | Medium | Server files are deleted before being replaced | 1 | ✓ `f303afb` |
| A1-10 | Medium | Chunks can become invisible during `/wf chunkload` | 3 | Partial `f2874d9` |
| A1-11 | Medium | No limits on some messages | 3 | ✓ `7211345` |
| A1-12 | Medium | Merging team maps blocks the server | 3 | ✓ `f666970` |
| A1-13 | Medium | Waypoints of removed players stay | 3 | ✓ `cf3dbc6` |
| A1-14 | Medium | A job goes on after losing operator rights | 3 | ✓ `cc0c8cd` |
| A1-17 | Medium | Picks silently cancel other jobs | 3 | ✓ `33cf70f` |
| A1-18 | Medium | Teleport into lava, water or the void | 2 | ✓ `66c2282` |
| A1-19 | Medium | A mod adding a tile entity could crash the server | 3 | ✓ `f035c7a` |
| A1-20 | Medium | Odd batch sizes leave stripes | 2 | ✓ `4c7ea59` |
| A2-5 | Medium | Dropped uploads count as done | 7 | ✓ `8545bf3` |
| A2-7 | Medium | A wrong clock breaks "newest wins" | 7 | ✓ `3fa8079` |
| A2-8 | Medium | Old biome numbers after deleting the 2D map | 2 | ✓ `a96d990` |
| A2-9 | Medium | New tunnels appear late on the cave map | 2 | ✓ `654d33d` |
| A2-10 | Medium | Deleting chunks is slow | 6 | ✓ `167a61e` |
| A2-11 | Medium | The JourneyMap import can take another world's map | 6 | Partial `1276bbf` |
| A2-12 | Medium | Changing dimension waits for all saves | 6 | ✓ `19f16d9` |
| A2-18 | Medium | Block colors survive a world change | 2 | ✓ `4c08b70` |
| A2-19 | Medium | Every login uploads everything in view again | 7 | ✓ `694dec4` |
| A2-20 | Medium | Heights, light and times are lost with one damaged file | 1 | ✓ `1140dad` |
| A3-5 | Medium | The most urgent tiles are thrown out first | 9 | Partial `3193eaa` |
| A3-6 | Medium | Blocks can stay grey from afar | 6 | ✓ `47adf73` |
| A3-7 | Medium | One bad length stops 3D loading | 1 | ✓ `a195d9c` |
| A3-8 | Medium | Leaving a world can freeze or damage files | 6 | ✓ `ab2e7ac` |
| A3-9 | Medium | Files aren't forced to disk | 1 | ✓ `2f88c8a` |
| A3-10 | Medium | A failing 3D job is retried without end | 2 | ✓ `16637eb` |
| A3-11 | Medium | Deleting the 2D or 3D map deletes the wrong cache | 2 | ✓ `387bbf2` |
| A3-15 | Medium | Two settings do nothing | 2 | ✓ `887f64f` |
| A4-3 | Medium | Player skins can be replaced by the missing texture | 2 | ✓ `e60dccf` |
| A4-4 | Medium | Changed machines can keep their old look | 2 | ✓ `3007f90` |
| A4-5 | Medium | The graphics memory limit isn't applied on screen | 9 | Partial `f8c7483` |
| A4-6 | Medium | Unfinished 3D pictures are saved silently | 9 | Partial `e181ddc` |
| A5-2 | Medium | Pictures replace each other | 2 | ✓ `84c9d1f` |
| A5-3 | Medium | Very large pictures can't be shown | 8 | ✓ `9eceed5` |
| A5-4 and A4-7 | Medium | The picture screen freezes | 8 | ✓ `31522b3` |
| A5-5 | Medium | Stopped exports leave files behind | 8 | ✓ `e292a17` |
| A5-6 | Medium | The dimension list doesn't scroll | 8 | ✓ `588d198` |
| A5-7 | Medium | Delete confirmation can hit the wrong picture | 2 | ✓ `70d1f14` |
| A6-3 | Medium | The wrong death markers are removed | 2 | ✓ `9d5d1fc` |
| A6-4 | Medium | Teammates' waypoints can't be deleted without the server | 7 | ✓ `4742c59` |
| A7-1 | Medium | Keys bound to a mouse button react late | 2 | ✓ `3270279` |
| A7-2 | Medium | The minimap can vanish for one frame | 2 | ✓ `b044c1b` |
| A7-3 | Medium | Diorama and mob icons aren't protected against failing renderers | 8 | ✓ `546a8e0` |
| A7-4 | Medium | Distant teammates' heads | 8 | ✓ `063d630` |
| A8-1 | Medium | Machine status falls back to the client's guess | 2 | ✓ `914121c` |
| A8-2 | Medium | The pollution overlay is rebuilt every frame | 2 | ✓ `c17f202` |
| A8-3 | Medium | Claims elsewhere can look free | 2 | ✓ `d16eb77` |
| A8-4 | Medium | Other mods' errors are caught only while drawing | 5 | Partial `a01c839` |
| A8-5 | Medium | One drag can unclaim thousands of chunks | 2 | ✓ `15ea123` |
| A8-6 | Medium | Layer files, presets and team waypoints are saved unsafely | 1 | ✓ `122544f` |
| A1-15 | Low | Chunk radii, server cleanup, machine range, waypoint quotas, byte limits and team tick errors | 3 | ✓ `9d93da7` |
| A2-13 | Low | A bad server can crash or hang the client with invalid batch bounds | 3 | ✓ `cd303f6` |
| A2-14 | Low | Your own chunks can be marked as a teammate's and left out after changing teams | 7 | ✓ `e4b9315` |
| A2-15 | Low | If an old world's folder can't be moved aside, the new world maps into it | 6 | ✓ `33d5ae1` |
| A2-17 | Low | Unbounded logs on disk and after write failures | 4 | ✓ `f28ff11` |
| A3-12 | Low | Block IDs from the previous world are kept | 2 | ✓ `d630522` |
| A3-13 | Low | A chunk deleted while being checked may not be recorded again | 9 | ✓ `eda5686` |
| A3-14 | Low | Some out-of-memory failures are remembered as success | 9 | ✓ `b9f05a9` |
| A4-8 | Low | Other mods' renderers run without restoring the graphics state, and only some errors are caught | 4 | ✓ `f4cf424` |
| A4-9 | Low | Caches keep the old world in memory after leaving it | 6 | ✓ `8815083` |
| A4-10 | Low | Building ahead stops after 1,800 chunks, in row order | 9 | ✓ `97495c0` |
| A4-11 | Low | Only 12 chunks are re-sorted per frame, so transparent blocks in pictures may blend wrongly | 9 | ✓ `8e0cca9` |
| A4-12 | Low | One error turns connected textures off for the session | 9 | ✓ `1953f86` |
| A4-13 | Low | When the texture for cut surfaces is full, it retries every frame (about 6 ms) | 9 | ✓ `0a053c5` |
| A5-8 | Low | One unreadable region stops the whole 2D export | 8 | ✓ `35fb9f3` |
| A5-9 | Low | Progress stands at 99% during a long last phase (30 s for an almost empty 46,000 × 46,000 picture) | 8 | ✓ `d28fc52` |
| A5-10 | Low | Holding the map key closes the map again | 2 | ✓ `b8ae1d4` |
| A5-11 | Low | On Windows, an export may block map saves, which then hits A2-2 | 8 | ✓ `35b3e16` |
| A6-5 | Low | The last card is cut off by 3 pixels when scrolled down | 8 | ✓ `e2a12d6` |
| A6-6 | Low | With a custom theme active, "vanilla" is shown as chosen | 8 | ✓ `204a58f` |
| A6-7 | Low | Changing texture colors or solid caves around a visit to the color picker can miss the needed refresh | 8 | ✓ `83587c0` |
| A6-8 | Low | Items whose icon failed are remembered by numeric ID, so other items' icons may be missing in the next world | 6 | ✓ `75210e5` |
| A6-9 | Low | Disconnecting on the death screen and rejoining may add a second marker | 2 | ✓ `a0d7c10` |
| A6-10 | Low | Sharing more than about 2,000 waypoints makes the join message too large | 7 | ✓ `80652f4` |
| A6-11 | Low | A large manual interface scale can make the settings almost unusable | 8 | ✓ `edeb539` |
| A7-5 | Low | Drawing mobs for the map can trigger the boss bar | 2 | ✓ `a722416` |
| A7-6 | Low | One diorama failure hides unrelated players until restart | 8 | ✓ `9faed36` |
| A7-7 | Low | The diorama rebuilds its whole mesh for every block walked | 10 | Deferred `d6cbd79` |
| A7-8 | Low | Developer dump commands are open to everyone and freeze the client | 10 | ✓ `28aac75` |

## Remaining work on findings

- **A1-10** — The optional trace still needs a flight through the boundary of a running job to confirm the cause.
- **A2-11** — The importer declines ambiguous world names and retries failed imports on a later join. It has no interactive world chooser or per-file retry screen.
- **A3-4** — Builders reserve decoded cache space atomically. Temporary decoded values and pinned compressed regions still need peak heap measurements in game.
- **A3-5** — The loader protects urgent columns and batches tiles. Progress under extreme pressure still needs a dense-world test.
- **A4-5** — Both scenes have a share of the budget and full detail adapts to visible mesh cost. A strict peak VRAM limit has not been demonstrated.
- **A4-6** — The exporter reports coordinates and fails on a stall. Retrying just the missing fragments is still open.
- **A8-4** — The drawing and tooltip registry and guards cover common operations. Some search, menu and integration paths remain separate.
- **A7-7** — The diorama now records rebuild time in the performance log. Compare stationary and walking measurements in game before changing its mesh update strategy.

## Smaller items and design goals by stage

The notes record the work covered and outstanding examples. A stage can include several independent changes and tests.

| Stage | Review IDs | Progress |
|---|---|---|
| 1 | A1-m7, A2-m11, A2-m15, A1-q1, A8-q9 | Implemented shared safe replacements, pending Anvil saves, the missing-area picker guard and palette validation. |
| 2 | A1-m5, A2-m2, A5-m6, A5-m11, A6-m1, A7-m4 | Implemented teleport feedback, End height, view validation, export deletion safeguards, color pasting and the roof check. |
| 3 | A1-m2, m3, A1-m4, A1-m6, A1-m8, m9, A1-m11, A1-m13, A1-q2, A1-q3, q17 | Partial. Added job checkpoints, permission checks, fairness, buffered records and region bitmaps. Test actual load and contention on a server. |
| 4 | A3-m11–m13, A1-q16, A2-q11, A3-q8, A7-q1, area 4 design, A2-q16, A3-q3, q4, A1-q10, A4-q2, q4, A7-q2, A1-q4, q5, A2-q10, A3-q9, A2-q2, A8-q1, q2, A1-q6, A1-q11–q13, q15, A2-q12, q13, q20 | Partial. Added shared logging, coordinate keys, typed queues, dispatch and render guards. Further dependency and queue consolidation remains. |
| 5 | A8-m1, A8-m2, A8-m3–m5, A8-m6, m12, m13, A8-m7, m8, A8-m9–m11, A8-m14, m15, A5-q1, A8 design, A8-q7, q8, A6-q1, A8-q3–q6, q10 | Partial. Shared machine persistence, request paging, overlay order, tooltip routing and settings debounce are in place. Complete the remaining integration-specific paths. |
| 6 | A2-m3–m5, A2-m6, A2-m16, m17, A3-m14, A2-q7, q8 | Partial. WorldSession tracks connections and dimensions. Dedicated stores still own several queues and caches. |
| 7 | A2-m7, m8, A2-m12–m14, A1-q7, q8, A1-q14 | Partial. Added optional data fields, safer backfill and targeted machine responses. Exercise mixed versions and interrupted transfers. |
| 8 | A2-m18, m19, A5-m1–m5, A5-m7, m8, A5-m9, m18, m19, A5-m10, m16, A5-m12–m14, A5-m15, m17, A5-m20–m22, A6-m2, A6-m3–m5, A6-m6, m12, m13, A6-m7, m8, m20, A6-m9, m10, A6-m11, m14, A7-m1, A7-m2, m3, A5-q9, q11, A6-q9, q10, A2-q3, q4, A5-q4, q7, A5-q2, q3, A6-q4, q6, A2-q9, q19, A5-q5, q6, A5-q8, A6-q8, q11, A7-q4, A5-q10 | Partial. Extracted the map camera, selection tool and picture library. GuiWorldMap still has 4,751 lines against the 1,000-line goal. Popup, search and event logic still need separation. |
| 9 | A2-m1, A3-m15–m20, A4-m1–m4, A4-m5–m8, A4-m9–m14, A3-q1, q2, A3-q6, q7, q10–q14, q16, A3-q5, A4-q1, q3, q6–q8, A4-q5, A3-q15 | Partial. Added scene isolation, memory accounting, palette migration and capture invalidation. Further work needs frame and memory profiles. |
| 10 | A1-m12, A1-m10, m14–m18, A1-m19–m21, A1-m22, m23, A2-m9, m10, A2-m20, m21, A2-m22–m24, A3-m1–m10, A3-m21–m23, A6-m15–m17, m19, A6-m18, A7-m5, m6, A7-m7–m10, A1-q9, A7-q8, A2-q5, q6, A2-q14, q17, q18, A6-q7, q12, q13, A7-q3, A7-q5–q7, q9, A2-q1, A2-q15, A6-q2, q3, A6-q5 | Partial. Added typed options, a batched item picker, theme validation, border sampling, separate sources for stress and dump commands and current documentation. Defer A2-q1 until stage 1 ships as specified. |
