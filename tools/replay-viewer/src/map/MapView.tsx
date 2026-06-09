import { useMemo, useState } from "react";
import type { ReplayMapConfig } from "../replay/ReplayNormalizer";
import type { Point, ReplayContest, ReplayEdge, ReplayFrame, ReplayNode, ReplayPlayer, ReplayRoutePath } from "../replay/replayTypes";
import { buildLayerTiles, codeClass, mapCodeLabel, type LayerTile } from "./mapLayers";
import { interpolateRoutePoint, pointForPlayer } from "./pathGeometry";

type MapViewProps = {
  frame?: ReplayFrame;
  mapConfig?: ReplayMapConfig;
  selectedObject?: { type: string; id: string };
  onSelectObject: (selection: { type: string; id: string }) => void;
};

function nodeId(node: ReplayNode): string {
  return node.nodeId ?? node.code ?? "";
}

function nodePoint(node: ReplayNode): Point {
  return { x: Number(node.x ?? 0), y: Number(node.y ?? 0) };
}

function framePlayers(frame?: ReplayFrame): ReplayPlayer[] {
  return frame?.type === "round" || frame?.type === "start" ? frame.players ?? [] : [];
}

function frameNodes(frame?: ReplayFrame, mapConfig?: ReplayMapConfig): ReplayNode[] {
  if (frame?.type === "round" && frame.nodes && frame.nodes.length > 0) {
    const staticNodes = new Map((mapConfig?.nodes ?? []).map((node) => [nodeId(node), node]));
    return frame.nodes.map((node) => ({ ...(staticNodes.get(nodeId(node)) ?? {}), ...node }));
  }
  return mapConfig?.nodes ?? (frame?.type === "start" ? frame.nodes ?? [] : []);
}

function routeKey(route: ReplayRoutePath): string {
  return route.pathId ?? route.edgeId ?? "";
}

function edgeKey(edge: ReplayEdge): string {
  return edge.pathId ?? edge.edgeId ?? "";
}

function routeTitle(route: ReplayRoutePath, edge?: ReplayEdge): string {
  const parts = [
    route.pathId ?? route.edgeId ?? edge?.edgeId,
    edge?.routeType ? `类型 ${String(edge.routeType)}` : undefined,
    typeof edge?.distance === "number" ? `距离 ${edge.distance}` : undefined,
  ].filter(Boolean);
  return parts.join(" · ");
}

function campLabel(camp: unknown, fallback: string): string {
  if (camp === 0 || camp === "0" || camp === "RED") {
    return "RED";
  }
  if (camp === 1 || camp === "1" || camp === "BLUE") {
    return "BLUE";
  }
  return String(camp ?? fallback);
}

function layerData(mapConfig: ReplayMapConfig | undefined, name: "terrainData" | "objectData" | "weatherRegionData") {
  return mapConfig?.layers?.[name] as { encoding?: string; data?: string | number[]; width?: number; height?: number } | undefined;
}

function weatherCodeLabel(mapConfig: ReplayMapConfig | undefined, code: string): string {
  const rules = mapConfig?.weatherRegionRule;
  if (!rules || typeof rules !== "object") {
    return code;
  }
  const entry = Object.entries(rules as Record<string, Record<string, unknown>>).find(
    ([, value]) => String(value?.weatherRegionCode) === code,
  );
  return entry?.[0] ?? code;
}

function resourceCount(node: ReplayNode): number {
  const stock = node.resourceStock;
  if (!node.resourceVisible || !stock || typeof stock !== "object") {
    return 0;
  }
  return Object.values(stock).reduce((sum, value) => sum + (typeof value === "number" && value > 0 ? value : 0), 0);
}

function guardLabel(guard: unknown): string {
  if (!guard || typeof guard !== "object") {
    return "G";
  }
  const record = guard as Record<string, unknown>;
  return String(record.camp ?? record.ownerCamp ?? record.team ?? "G");
}

function activeWeatherLabels(frame?: ReplayFrame): string[] {
  if (frame?.type !== "round" || !Array.isArray(frame.weather?.active)) {
    return [];
  }
  return frame.weather.active.map((value) => {
    if (!value || typeof value !== "object") {
      return String(value);
    }
    const record = value as Record<string, unknown>;
    return `${String(record.type ?? "WEATHER")}${record.region ? `:${String(record.region)}` : ""}`;
  });
}

function frameContests(frame?: ReplayFrame): ReplayContest[] {
  return frame?.type === "round" ? frame.contests ?? [] : [];
}

function fallbackViewBox(nodes: ReplayNode[], mapConfig?: ReplayMapConfig) {
  const routePoints = (mapConfig?.routePaths ?? []).flatMap((route) => route.points ?? []);
  const gridPoints =
    mapConfig?.grid?.width && mapConfig.grid.height
      ? [
          { x: 0, y: 0 },
          { x: mapConfig.grid.width, y: mapConfig.grid.height },
        ]
      : [];
  const points = [...gridPoints, ...nodes.map(nodePoint), ...routePoints].filter((point) => Number.isFinite(point.x) && Number.isFinite(point.y));
  if (points.length > 0) {
    const minX = Math.min(...points.map((point) => point.x));
    const maxX = Math.max(...points.map((point) => point.x));
    const minY = Math.min(...points.map((point) => point.y));
    const maxY = Math.max(...points.map((point) => point.y));
    const width = Math.max(1, maxX - minX);
    const height = Math.max(1, maxY - minY);
    const padding = Math.max(4, Math.min(width, height) * 0.12);
    return {
      minX: minX - padding,
      minY: minY - padding,
      width: width + padding * 2,
      height: height + padding * 2,
    };
  }

  const configuredWidth = mapConfig?.grid?.width ?? 80;
  const configuredHeight = mapConfig?.grid?.height ?? 60;
  return { minX: 0, minY: 0, width: configuredWidth, height: configuredHeight };
}

type VisibleLayers = {
  terrain: boolean;
  object: boolean;
  weatherRegion: boolean;
  resources: boolean;
  guards: boolean;
  contests: boolean;
};

const DEFAULT_LAYERS: VisibleLayers = {
  terrain: true,
  object: false,
  weatherRegion: true,
  resources: true,
  guards: true,
  contests: true,
};

const LAYER_LABELS: Array<[keyof VisibleLayers, string]> = [
  ["terrain", "地形"],
  ["object", "对象"],
  ["weatherRegion", "天气区"],
  ["resources", "资源"],
  ["guards", "设卡"],
  ["contests", "窗口"],
];

export function MapView({ frame, mapConfig, selectedObject, onSelectObject }: MapViewProps) {
  const [visibleLayers, setVisibleLayers] = useState<VisibleLayers>(DEFAULT_LAYERS);
  const nodes = useMemo(() => frameNodes(frame, mapConfig), [frame, mapConfig]);
  const nodePoints = useMemo(() => new Map(nodes.map((node) => [nodeId(node), nodePoint(node)])), [nodes]);
  const edgeByKey = useMemo(() => {
    const pairs: [string, ReplayEdge][] = [];
    (mapConfig?.edges ?? []).forEach((edge) => {
      if (typeof edge !== "object" || edge === null) {
        return;
      }
      const replayEdge = edge as ReplayEdge;
      if (replayEdge.edgeId) {
        pairs.push([replayEdge.edgeId, replayEdge]);
      }
      if (replayEdge.pathId) {
        pairs.push([replayEdge.pathId, replayEdge]);
      }
    });
    return new Map(pairs);
  }, [mapConfig]);
  const routePaths = useMemo(() => {
    const pairs: [string, ReplayRoutePath][] = [];
    (mapConfig?.routePaths ?? []).forEach((route) => {
      if (route.pathId) {
        pairs.push([route.pathId, route]);
      }
      if (route.edgeId) {
        pairs.push([route.edgeId, route]);
      }
    });
    return new Map(pairs);
  }, [mapConfig]);
  const players = framePlayers(frame);
  const terrainTiles = useMemo(() => buildLayerTiles(layerData(mapConfig, "terrainData"), mapConfig?.grid), [mapConfig]);
  const objectTiles = useMemo(() => buildLayerTiles(layerData(mapConfig, "objectData"), mapConfig?.grid), [mapConfig]);
  const weatherTiles = useMemo(() => buildLayerTiles(layerData(mapConfig, "weatherRegionData"), mapConfig?.grid), [mapConfig]);
  const activeWeather = activeWeatherLabels(frame);
  const contests = frameContests(frame);
  const contestTargets = new Set(contests.map((contest) => contest.targetNodeId).filter(Boolean));
  const viewBox = fallbackViewBox(nodes, mapConfig);
  const baseSize = Math.min(viewBox.width, viewBox.height);
  const nodeRadius = Math.max(1.8, baseSize * 0.035);
  const playerRadius = nodeRadius * 0.78;
  const textSize = nodeRadius * 0.72;
  const routeWidth = Math.max(0.8, nodeRadius * 0.42);
  const gridSize = Math.max(4, baseSize / 8);

  if (!mapConfig && !frame) {
    return (
      <section className="map-panel empty-state">
        <h2>地图</h2>
        <p>等待文件加载</p>
      </section>
    );
  }

  return (
    <section className="map-panel">
      <div className="map-title">
        <div>
          <h2>{mapConfig?.mapName ?? mapConfig?.mapId ?? "比赛地图"}</h2>
          <p>{frame?.type === "round" ? `Round ${frame.round ?? "-"}` : frame?.type ?? "start"}</p>
        </div>
        <div className="layer-pills">
          {LAYER_LABELS.map(([key, label]) => (
            <button
              className={visibleLayers[key] ? "layer-toggle active" : "layer-toggle"}
              key={key}
              onClick={() => setVisibleLayers((value) => ({ ...value, [key]: !value[key] }))}
              type="button"
            >
              {label}
            </button>
          ))}
        </div>
      </div>

      <svg className="map-svg" viewBox={`${viewBox.minX} ${viewBox.minY} ${viewBox.width} ${viewBox.height}`} role="img">
        <defs>
          <pattern id="grid" width={gridSize} height={gridSize} patternUnits="userSpaceOnUse">
            <path d={`M ${gridSize} 0 L 0 0 0 ${gridSize}`} fill="none" stroke="#d8e3d5" strokeWidth={routeWidth * 0.12} />
          </pattern>
          <filter id="shadow" x="-20%" y="-20%" width="140%" height="140%">
            <feDropShadow dx="0" dy="4" stdDeviation="5" floodColor="#17212f" floodOpacity="0.18" />
          </filter>
        </defs>
        <rect x={viewBox.minX} y={viewBox.minY} width={viewBox.width} height={viewBox.height} fill="#edf5ea" />
        <rect x={viewBox.minX} y={viewBox.minY} width={viewBox.width} height={viewBox.height} fill="url(#grid)" />
        {activeWeather.length > 0 && (
          <g className="active-weather-banner">
            <rect x={viewBox.minX} y={viewBox.minY} width={viewBox.width} height={viewBox.height} />
            <text fontSize={textSize * 1.25} x={viewBox.minX + viewBox.width * 0.5} y={viewBox.minY + textSize * 2.2}>
              {activeWeather.join(" / ")}
            </text>
          </g>
        )}

        {visibleLayers.terrain && (
          <g className="terrain-layer">
            {terrainTiles.map((tile) => {
              const label = mapCodeLabel(tile.code, mapConfig?.legend);
              return <LayerRect className={`terrain-tile ${codeClass(label)}`} key={`terrain-${tile.x}-${tile.y}`} tile={tile} title={label} />;
            })}
          </g>
        )}

        {visibleLayers.weatherRegion && (
          <g className="weather-region-layer">
            {weatherTiles.map((tile) => {
              const label = weatherCodeLabel(mapConfig, tile.code);
              return (
                <LayerRect
                  className={`weather-region-tile ${codeClass(label)}`}
                  key={`weather-${tile.x}-${tile.y}`}
                  tile={tile}
                  title={`天气区 ${label}`}
                />
              );
            })}
          </g>
        )}

        {visibleLayers.object && (
          <g className="object-layer">
            {objectTiles.map((tile) => {
              const label = mapCodeLabel(tile.code, mapConfig?.legend);
              return <LayerRect className="object-tile" key={`object-${tile.x}-${tile.y}`} tile={tile} title={label} />;
            })}
          </g>
        )}

        {(mapConfig?.routePaths ?? []).map((route) => {
          const points = route.points ?? [];
          if (points.length < 2) {
            return null;
          }
          return (
            <polyline
              className="route-line"
              fill="none"
              key={routeKey(route)}
              onClick={() => onSelectObject({ type: "route", id: routeKey(route) })}
              points={points.map((point) => `${point.x},${point.y}`).join(" ")}
              strokeWidth={routeWidth}
            >
              <title>{routeTitle(route, edgeByKey.get(routeKey(route)))}</title>
            </polyline>
          );
        })}

        {nodes.map((node) => {
          const id = nodeId(node);
          const point = nodePoint(node);
          const selected = selectedObject?.type === "node" && selectedObject.id === id;
          const guarded = Boolean(node.guard);
          const obstacle = Boolean(node.hasObstacle || node.nodeType === "OBSTACLE" || node.type === "OBSTACLE");
          const resources = resourceCount(node);
          const contestActive = contestTargets.has(id);
          return (
            <g className="map-node" key={id} onClick={() => onSelectObject({ type: "node", id })}>
              <circle
                className={[
                  "node-circle",
                  selected ? "selected" : "",
                  guarded ? "guarded" : "",
                  obstacle ? "obstacle" : "",
                ].join(" ")}
                cx={point.x}
                cy={point.y}
                r={selected ? nodeRadius * 1.2 : nodeRadius}
                strokeWidth={selected ? routeWidth * 1.5 : routeWidth}
              />
              <text className="node-label" fontSize={textSize} x={point.x} y={point.y + textSize * 0.35}>
                {id}
              </text>
              <text className="node-type-label" fontSize={textSize * 0.48} x={point.x} y={point.y + nodeRadius * 1.65}>
                {String(node.nodeType ?? node.type ?? "")}
              </text>
              <title>
                {[
                  `${id} ${node.name ?? ""}`,
                  `类型 ${String(node.nodeType ?? node.type ?? "-")}`,
                  resources > 0 ? `资源 ${resources}` : undefined,
                  guarded ? `设卡 ${guardLabel(node.guard)}` : undefined,
                  node.hasObstacle ? "障碍" : undefined,
                  node.canWindow ? "可窗口" : undefined,
                ]
                  .filter(Boolean)
                  .join(" · ")}
              </title>
              {visibleLayers.guards && guarded && (
                <rect
                  className="guard-badge"
                  height={nodeRadius * 0.58}
                  rx={nodeRadius * 0.16}
                  width={nodeRadius * 1.5}
                  x={point.x - nodeRadius * 0.75}
                  y={point.y - nodeRadius * 1.95}
                />
              )}
              {visibleLayers.guards && guarded && (
                <text className="guard-badge-text" fontSize={textSize * 0.42} x={point.x} y={point.y - nodeRadius * 1.52}>
                  {guardLabel(node.guard).slice(0, 1)}
                </text>
              )}
              {visibleLayers.resources && resources > 0 && (
                <g className="resource-badge" transform={`translate(${point.x + nodeRadius * 0.95}, ${point.y - nodeRadius * 0.95})`}>
                  <circle r={nodeRadius * 0.42} />
                  <text fontSize={textSize * 0.44} y={textSize * 0.16}>
                    {resources}
                  </text>
                </g>
              )}
              {visibleLayers.contests && (contestActive || node.canWindow) && (
                <path
                  className={contestActive ? "window-marker active" : "window-marker"}
                  d={`M ${point.x} ${point.y - nodeRadius * 1.42} l ${nodeRadius * 0.34} ${nodeRadius * 0.34} l -${nodeRadius * 0.34} ${nodeRadius * 0.34} l -${nodeRadius * 0.34} -${nodeRadius * 0.34} Z`}
                />
              )}
            </g>
          );
        })}

        {players.map((player, index) => {
          const point = pointForPlayer(player, nodePoints, routePaths);
          if (!point) {
            return null;
          }
          const camp = campLabel(player.camp, player.playerId ?? `P${index + 1}`);
          const offset = index === 0 ? -playerRadius * 0.58 : playerRadius * 0.58;
          const selected = selectedObject?.type === "player" && selectedObject.id === camp;
          return (
            <g
              className={`player-marker ${camp === "BLUE" ? "blue" : "red"} ${selected ? "selected" : ""}`}
              key={camp}
              onClick={() => onSelectObject({ type: "player", id: camp })}
              transform={`translate(${point.x + offset}, ${point.y + offset})`}
            >
              <circle filter="url(#shadow)" r={selected ? playerRadius * 1.2 : playerRadius} strokeWidth={routeWidth * 0.6} />
              <text fontSize={textSize * 0.88} y={textSize * 0.3}>
                {camp === "BLUE" ? "B" : "R"}
              </text>
              {typeof player.moveProgress === "number" && player.routeEdgeId && (
                <circle
                  className="progress-ring"
                  r={playerRadius * 1.55}
                  strokeDasharray={`${Math.round(player.moveProgress * playerRadius * 9.7)} ${playerRadius * 9.7}`}
                  strokeWidth={routeWidth * 0.45}
                />
              )}
            </g>
          );
        })}
      </svg>
      <div className="map-legend">
        <span><i className="legend-chip terrain" />地形</span>
        <span><i className="legend-chip weather" />天气区域</span>
        <span><i className="legend-chip resource" />资源数量</span>
        <span><i className="legend-chip guard" />设卡</span>
        <span><i className="legend-chip window" />窗口</span>
      </div>
    </section>
  );
}

function LayerRect({ tile, className, title }: { tile: LayerTile; className: string; title: string }) {
  return (
    <rect className={className} height="1" width="1" x={tile.x} y={tile.y}>
      <title>{title}</title>
    </rect>
  );
}
