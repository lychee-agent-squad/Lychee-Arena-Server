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
  layers?: Record<string, unknown>;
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

export function normalizeReplay(parsed: ParsedReplay, externalMap?: ReplayMapConfig): NormalizedReplay {
  const start = parsed.start as ReplayStartFrame;
  const startMap = (start.map && typeof start.map === "object" ? start.map : {}) as ReplayMapConfig;
  const mapConfig: ReplayMapConfig = {
    ...startMap,
    ...(externalMap ?? {}),
    mapId: externalMap?.mapId ?? start.mapId ?? startMap.mapId,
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
