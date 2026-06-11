# Replay Viewer 3D Broadcast Design

## Goal

Add an esports neon 3D broadcast mode to the existing browser replay viewer in `tools/replay-viewer`. The mode uses the same replay JSONL parser, playback state, timeline controls, event panel, and frame inspector already present in the app.

## Approved Direction

The visual direction is "esports neon broadcast": high-contrast red/blue team identity, glowing routes, dramatic camera movement, live scoreboard styling, event lower-thirds, and finish-line emphasis. The user also requested custom ancient-general and infantry-squad icons; the final transparent PNG assets live in `tools/replay-viewer/public/assets/icons/`.

## Architecture

The app will keep the existing 2D SVG map as the default tactical view and add a central view switch for `2D Tactics` and `3D Broadcast`. The 3D view will be a React component backed by Three.js and will consume only `frame`, `previousFrame`, `mapConfig`, and `start`. It will not re-simulate game rules.

Reusable data helpers will live next to the new 3D view. They will derive node positions, route paths, player positions, scoreboard values, and event labels from the normalized replay types. Rendering remains read-only relative to replay data.

## Components

- `Broadcast3DView`: owns the Three.js canvas, scene, camera, lights, neon route meshes, node markers, player markers, event effects, and scoreboard overlay.
- `broadcast3dData`: pure helpers for map bounds, coordinate transforms, player position lookup, score lookup, event summaries, and winning-state labels.
- `ViewModeToggle`: lightweight segmented control inside the app shell to switch between current 2D map and 3D broadcast.
- Static icon assets: `convoy-general.png` for convoy/team commander and `squad-soldiers.png` for squad/infantry presentation.

## Data Flow

1. User loads a replay or sample reply with the existing controls.
2. Existing parser creates `NormalizedReplay`.
3. Playback state selects `currentFrame` and `previousFrame`.
4. `Broadcast3DView` receives those frames and maps them into render primitives.
5. The 3D scene updates when playback advances, while the existing timeline and panels continue to work unchanged.

## Error Handling

If WebGL or Three.js setup fails, the 3D panel shows an in-app fallback message and the user can switch back to the 2D tactical map. Missing routes or player positions are skipped instead of crashing. Empty replay state shows the same "waiting for file" behavior as the current map panel.

## Testing

Unit tests will cover pure helper functions for bounds, score lookup, event summary extraction, and player position derivation. Existing replay loader and map geometry tests continue to cover parsing and route interpolation. A production build verifies the React/Three.js integration.
