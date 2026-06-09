import type { ParsedReplay, ReplayFrame, ReplayNode, ReplayRoutePath, ReplayStartFrame } from "./replayTypes";

export type ReplayMapConfig = {
  mapId?: string;
  mapName?: string;
  grid?: {
    width?: number;
    height?: number;
    tileSize?: number;
  };
  map?: Record<string, unknown>;
  layers?: {
    terrainData?: Record<string, unknown>;
    objectData?: Record<string, unknown>;
    weatherRegionData?: Record<string, unknown>;
    [key: string]: unknown;
  };
  legend?: Record<string, unknown>;
  nodes?: ReplayNode[];
  edges?: unknown[];
  routePaths?: ReplayRoutePath[];
  [key: string]: unknown;
};

export type NormalizedReplay = ParsedReplay & {
  mapConfig: ReplayMapConfig;
};

function parseJsonObject(text: string, label: string): Record<string, unknown> {
  const parsed = JSON.parse(text) as unknown;
  if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
    throw new Error(`${label} 不是 JSON 对象。`);
  }
  return parsed as Record<string, unknown>;
}

export function parseMapText(text: string): ReplayMapConfig {
  return parseJsonObject(text, "地图文件") as ReplayMapConfig;
}

function gridFromMap(map: ReplayMapConfig): ReplayMapConfig["grid"] {
  if (map.grid) {
    return map.grid;
  }
  const width = Number(map.maxX);
  const height = Number(map.maxY);
  if (Number.isFinite(width) && width > 0 && Number.isFinite(height) && height > 0) {
    return { width, height };
  }
  return undefined;
}

function asRecord(value: unknown): Record<string, unknown> | undefined {
  return value && typeof value === "object" && !Array.isArray(value) ? (value as Record<string, unknown>) : undefined;
}

function normalizeLayer(value: unknown): Record<string, unknown> | undefined {
  if (typeof value === "string") {
    return { encoding: "csv", data: value };
  }
  return asRecord(value);
}

function normalizeLayers(map: ReplayMapConfig): ReplayMapConfig["layers"] {
  const layers = map.layers;
  if (!layers) {
    return undefined;
  }
  return {
    ...layers,
    terrainData: normalizeLayer(layers.terrainData),
    objectData: normalizeLayer(layers.objectData),
    weatherRegionData: normalizeLayer(layers.weatherRegionData ?? layers.weatherData),
  };
}

export function normalizeReplay(parsed: ParsedReplay, externalMap?: ReplayMapConfig): NormalizedReplay {
  const start = parsed.start as ReplayStartFrame;
  const startMap = (start.map && typeof start.map === "object" ? start.map : {}) as ReplayMapConfig;
  const mergedMap = {
    ...startMap,
    ...(externalMap ?? {}),
  } as ReplayMapConfig;
  const mapConfig: ReplayMapConfig = {
    ...mergedMap,
    mapId: externalMap?.mapId ?? start.mapId ?? startMap.mapId,
    grid: gridFromMap(mergedMap),
    layers: normalizeLayers(mergedMap),
    nodes: externalMap?.nodes ?? start.nodes ?? startMap.nodes ?? [],
    edges: externalMap?.edges ?? start.edges ?? startMap.edges ?? [],
    routePaths: externalMap?.routePaths ?? start.routePaths ?? startMap.routePaths ?? [],
  };

  const frames: ReplayFrame[] = parsed.frames.map((frame) => {
    if (frame.type !== "round") {
      return frame;
    }
    return {
      ...frame,
      players: frame.players ?? [],
      nodes: frame.nodes ?? [],
      messages: frame.messages ?? frame.events ?? [],
      contests: frame.contests ?? [],
      scores: frame.scores ?? {},
    };
  });

  return {
    ...parsed,
    frames,
    roundFrames: frames.filter((frame) => frame.type === "round"),
    mapConfig,
  };
}
