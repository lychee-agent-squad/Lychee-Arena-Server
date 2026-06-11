# Replay Viewer 3D Broadcast Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a browser 3D esports broadcast view inside the existing Lychee replay viewer.

**Architecture:** Keep parsing, timeline, event panels, and the 2D SVG map intact. Add a view-mode switch and a Three.js-powered central broadcast view that consumes normalized replay frames as read-only input.

**Tech Stack:** React, TypeScript, Vite, Vitest, Three.js, existing replay-viewer data helpers.

---

## File Structure

- Create `tools/replay-viewer/src/broadcast/Broadcast3DView.tsx`: React canvas component, Three.js scene lifecycle, broadcast overlays.
- Create `tools/replay-viewer/src/broadcast/broadcast3dData.ts`: pure data helpers for 3D rendering.
- Create `tools/replay-viewer/src/broadcast/broadcast3dData.test.ts`: helper tests.
- Modify `tools/replay-viewer/src/app/ReplayViewerApp.tsx`: add 2D/3D view state and render switch.
- Modify `tools/replay-viewer/src/styles/app.css`: add broadcast layout, segmented toggle, responsive sizing, neon styling.
- Modify `tools/replay-viewer/package.json`: add `three`.
- Use `tools/replay-viewer/public/assets/icons/convoy-general.png` and `tools/replay-viewer/public/assets/icons/squad-soldiers.png` as UI assets.

### Task 1: Data Helpers

**Files:**
- Create: `tools/replay-viewer/src/broadcast/broadcast3dData.ts`
- Create: `tools/replay-viewer/src/broadcast/broadcast3dData.test.ts`

- [ ] **Step 1: Write tests for bounds, scores, events, and player projections**

Run: `npm test -- broadcast3dData`
Expected: FAIL because the helper module does not exist.

- [ ] **Step 2: Implement helpers**

Create functions `getBroadcastBounds`, `buildNodePointMap`, `buildRoutePathMap`, `playerBroadcastPoint`, `scoreForCamp`, `playersForBroadcast`, `broadcastEventSummaries`, and `winnerLabel`.

- [ ] **Step 3: Verify tests pass**

Run: `npm test -- broadcast3dData`
Expected: PASS.

### Task 2: Three.js Broadcast View

**Files:**
- Create: `tools/replay-viewer/src/broadcast/Broadcast3DView.tsx`
- Modify: `tools/replay-viewer/src/styles/app.css`

- [ ] **Step 1: Add a component shell test through TypeScript build**

Run: `npm run build`
Expected before implementation: FAIL if the app imports the missing component in Task 3.

- [ ] **Step 2: Implement Three.js scene**

Render a full-panel canvas with camera, grid floor, neon route lines, glowing node cylinders, red/blue player markers, frame-driven interpolation, and lower-third event text. Use `requestAnimationFrame` for subtle motion and dispose geometries/materials on unmount.

- [ ] **Step 3: Add broadcast overlay CSS**

Add scoreboard, camera chips, event lower-third, icon badges, canvas sizing, and error/empty states.

### Task 3: App Integration

**Files:**
- Modify: `tools/replay-viewer/src/app/ReplayViewerApp.tsx`
- Modify: `tools/replay-viewer/src/styles/app.css`
- Modify: `tools/replay-viewer/package.json`

- [ ] **Step 1: Add `three` dependency**

Run: `npm install three`.

- [ ] **Step 2: Add view toggle**

Add `const [viewMode, setViewMode] = useState<"2d" | "3d">("3d")` and render segmented buttons with labels `3D 转播` and `2D 战术`.

- [ ] **Step 3: Render selected view**

Render `Broadcast3DView` for `viewMode === "3d"` and existing `MapView` for `viewMode === "2d"`.

- [ ] **Step 4: Verify full suite and build**

Run: `npm test`
Expected: PASS.

Run: `npm run build`
Expected: PASS.

### Task 4: Runtime Verification

**Files:**
- No additional source files expected.

- [ ] **Step 1: Start dev server**

Run: `npm run dev -- --port 5173`.
Expected: local Vite URL is available.

- [ ] **Step 2: Browser verify**

Open the URL in the in-app browser, load the built-in sample, confirm the 3D canvas is nonblank, scoreboard appears, icons load, playback advances, and switching back to 2D still works.
