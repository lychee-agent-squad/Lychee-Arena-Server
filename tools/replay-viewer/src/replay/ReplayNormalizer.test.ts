import { describe, expect, it } from "vitest";
import { normalizeReplay } from "./ReplayNormalizer";
import type { ParsedReplay } from "./replayTypes";

describe("normalizeReplay", () => {
  it("uses the reply start frame as the primary map source without an external map file", () => {
    const parsed: ParsedReplay = {
      start: {
        type: "start",
        matchId: "match-1",
        mapId: "map-from-reply",
        map: {
          mapName: "Reply Map",
          grid: { width: 80, height: 60 },
          layers: { terrainData: { encoding: "csv", data: "0,1,2,3" } },
          legend: { "1": "ROAD" },
        },
        nodes: [{ nodeId: "S01", x: 1, y: 2 }],
        edges: [{ edgeId: "E01", fromNodeId: "S01", toNodeId: "S02" }],
        routePaths: [{ pathId: "P01", points: [{ x: 1, y: 2 }, { x: 3, y: 4 }] }],
      },
      frames: [],
      roundFrames: [],
      warnings: [],
    };

    const normalized = normalizeReplay(parsed);

    expect(normalized.mapConfig.mapId).toBe("map-from-reply");
    expect(normalized.mapConfig.mapName).toBe("Reply Map");
    expect(normalized.mapConfig.grid?.width).toBe(80);
    expect(normalized.mapConfig.layers?.terrainData).toEqual({ encoding: "csv", data: "0,1,2,3" });
    expect(normalized.mapConfig.legend?.["1"]).toBe("ROAD");
    expect(normalized.mapConfig.nodes).toEqual(parsed.start.nodes);
    expect(normalized.mapConfig.edges).toEqual(parsed.start.edges);
    expect(normalized.mapConfig.routePaths).toEqual(parsed.start.routePaths);
  });

  it("normalizes reply start map aliases used by replay files", () => {
    const parsed: ParsedReplay = {
      start: {
        type: "start",
        map: {
          maxX: 80,
          maxY: 60,
          layers: {
            weatherData: { encoding: "csv", data: "0,1,0,0" },
          },
        },
        nodes: [],
        edges: [],
        routePaths: [],
      },
      frames: [],
      roundFrames: [],
      warnings: [],
    };

    const normalized = normalizeReplay(parsed);

    expect(normalized.mapConfig.grid).toEqual({ width: 80, height: 60 });
    expect(normalized.mapConfig.layers?.weatherRegionData).toEqual({ encoding: "csv", data: "0,1,0,0" });
  });

  it("wraps reply layer CSV strings into encoded layer objects", () => {
    const parsed: ParsedReplay = {
      start: {
        type: "start",
        map: {
          maxX: 2,
          maxY: 2,
          layers: {
            terrainData: "0,1,2,0",
            objectData: "0,101,0,0",
          },
        },
        nodes: [],
        edges: [],
        routePaths: [],
      },
      frames: [],
      roundFrames: [],
      warnings: [],
    };

    const normalized = normalizeReplay(parsed);

    expect(normalized.mapConfig.layers?.terrainData).toEqual({ encoding: "csv", data: "0,1,2,0" });
    expect(normalized.mapConfig.layers?.objectData).toEqual({ encoding: "csv", data: "0,101,0,0" });
  });
});
