import { useMemo } from "react";
import type { ReplayMapConfig } from "../replay/ReplayNormalizer";
import type { Point, ReplayFrame, ReplayNode, ReplayPlayer, ReplayRoutePath } from "../replay/replayTypes";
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

function campLabel(camp: unknown, fallback: string): string {
  if (camp === 0 || camp === "0" || camp === "RED") {
    return "RED";
  }
  if (camp === 1 || camp === "1" || camp === "BLUE") {
    return "BLUE";
  }
  return String(camp ?? fallback);
}

function fallbackViewBox(nodes: ReplayNode[], mapConfig?: ReplayMapConfig) {
  const routePoints = (mapConfig?.routePaths ?? []).flatMap((route) => route.points ?? []);
  const points = [...nodes.map(nodePoint), ...routePoints].filter((point) => Number.isFinite(point.x) && Number.isFinite(point.y));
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

export function MapView({ frame, mapConfig, selectedObject, onSelectObject }: MapViewProps) {
  const nodes = useMemo(() => frameNodes(frame, mapConfig), [frame, mapConfig]);
  const nodePoints = useMemo(() => new Map(nodes.map((node) => [nodeId(node), nodePoint(node)])), [nodes]);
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
          <span>路线</span>
          <span>节点</span>
          <span>车队</span>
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
              points={points.map((point) => `${point.x},${point.y}`).join(" ")}
              strokeWidth={routeWidth}
            />
          );
        })}

        {nodes.map((node) => {
          const id = nodeId(node);
          const point = nodePoint(node);
          const selected = selectedObject?.type === "node" && selectedObject.id === id;
          const guarded = Boolean(node.guard);
          const obstacle = Boolean(node.hasObstacle || node.nodeType === "OBSTACLE" || node.type === "OBSTACLE");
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
              {guarded && (
                <rect
                  className="guard-badge"
                  height={nodeRadius * 0.58}
                  rx={nodeRadius * 0.16}
                  width={nodeRadius * 1.5}
                  x={point.x - nodeRadius * 0.75}
                  y={point.y - nodeRadius * 1.95}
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
    </section>
  );
}
