import { useEffect, useMemo, useRef, useState } from "react";
import * as THREE from "three";
import type { ReplayMapConfig } from "../replay/ReplayNormalizer";
import type {
  Point,
  ReplayFrame,
  ReplayNode,
  ReplayPlayer,
  ReplayRoutePath,
  ReplayStartFrame,
  ReplayWeatherEvent,
} from "../replay/replayTypes";
import {
  broadcastEventSummaries,
  buildNodePointMap,
  buildRoutePathMap,
  campLabel,
  getBroadcastBounds,
  playerBroadcastPoint,
  playersForBroadcast,
  scoreForCamp,
  winnerLabel,
} from "./broadcast3dData";

type Broadcast3DViewProps = {
  frame?: ReplayFrame;
  previousFrame?: ReplayFrame;
  mapConfig?: ReplayMapConfig;
  start?: ReplayStartFrame;
};

type SceneHandles = {
  renderer: THREE.WebGLRenderer;
  scene: THREE.Scene;
  camera: THREE.PerspectiveCamera;
  content: THREE.Group;
  animationFrame: number;
};

const ICON_PATHS = {
  convoy: "/assets/icons/convoy-general.svg",
  squad: "/assets/icons/squad-soldiers.svg",
};

const textureLoader = new THREE.TextureLoader();
const textureCache = new Map<string, THREE.Texture>();

function frameNodes(frame: ReplayFrame | undefined, mapConfig: ReplayMapConfig | undefined): ReplayNode[] {
  if (frame?.type === "round" && frame.nodes && frame.nodes.length > 0) {
    const staticNodes = new Map((mapConfig?.nodes ?? []).map((node) => [node.nodeId ?? node.code ?? "", node]));
    return frame.nodes.map((node) => ({ ...(staticNodes.get(node.nodeId ?? node.code ?? "") ?? {}), ...node }));
  }
  return mapConfig?.nodes ?? (frame?.type === "start" ? frame.nodes ?? [] : []);
}

function routeKey(route: ReplayRoutePath): string {
  return route.pathId ?? route.edgeId ?? "";
}

function disposeObject(object: THREE.Object3D) {
  object.traverse((child) => {
    const mesh = child as THREE.Mesh;
    if (mesh.geometry) {
      mesh.geometry.dispose();
    }
    const material = mesh.material;
    if (Array.isArray(material)) {
      material.forEach((entry) => entry.dispose());
    } else if (material) {
      material.dispose();
    }
  });
}

function scoreValue(player: ReplayPlayer, frame?: ReplayFrame): string {
  const score = scoreForCamp(player.camp, frame, player);
  return typeof score === "number" ? String(score) : "-";
}

function mapToStage(point: Point, bounds: ReturnType<typeof getBroadcastBounds>): THREE.Vector3 {
  const scale = 14 / Math.max(bounds.width, bounds.height, 1);
  return new THREE.Vector3((point.x - bounds.center.x) * scale, 0, (point.y - bounds.center.y) * scale);
}

function addNeonLine(group: THREE.Group, points: THREE.Vector3[], color: number, opacity: number, yOffset: number) {
  if (points.length < 2) {
    return;
  }
  const geometry = new THREE.BufferGeometry().setFromPoints(points.map((point) => point.clone().setY(yOffset)));
  const material = new THREE.LineBasicMaterial({
    color,
    transparent: true,
    opacity,
  });
  group.add(new THREE.Line(geometry, material));
}

function addNodeMarker(group: THREE.Group, position: THREE.Vector3, labelTone: "resource" | "guard" | "normal") {
  const color = labelTone === "resource" ? 0xfacc15 : labelTone === "guard" ? 0xf43f5e : 0x67e8f9;
  const pillar = new THREE.Mesh(
    new THREE.CylinderGeometry(0.12, 0.18, labelTone === "normal" ? 0.36 : 0.58, 18),
    new THREE.MeshStandardMaterial({
      color,
      emissive: color,
      emissiveIntensity: 0.7,
      metalness: 0.4,
      roughness: 0.35,
    }),
  );
  pillar.position.copy(position).setY(0.18);
  group.add(pillar);

  const halo = new THREE.Mesh(
    new THREE.TorusGeometry(0.34, 0.018, 8, 32),
    new THREE.MeshBasicMaterial({ color, transparent: true, opacity: 0.58 }),
  );
  halo.rotation.x = Math.PI / 2;
  halo.position.copy(position).setY(0.03);
  group.add(halo);
}

function playerColor(camp: string): number {
  return camp === "BLUE" ? 0x22d3ee : 0xf43f5e;
}

function iconTexture(path: string): THREE.Texture {
  const cached = textureCache.get(path);
  if (cached) {
    return cached;
  }
  const texture = textureLoader.load(path);
  texture.colorSpace = THREE.SRGBColorSpace;
  texture.anisotropy = 4;
  textureCache.set(path, texture);
  return texture;
}

function markerDirection(position: THREE.Vector3, previousPosition: THREE.Vector3 | undefined, camp: string): THREE.Vector3 {
  if (previousPosition) {
    const delta = position.clone().sub(previousPosition).setY(0);
    if (delta.lengthSq() > 0.0001) {
      return delta.normalize();
    }
  }
  return new THREE.Vector3(camp === "BLUE" ? -1 : 1, 0, 0.18).normalize();
}

function addPlayerMarker(
  group: THREE.Group,
  player: ReplayPlayer,
  position: THREE.Vector3,
  previousPosition: THREE.Vector3 | undefined,
  index: number,
) {
  const camp = campLabel(player.camp, `P${index + 1}`);
  const color = playerColor(camp);
  const direction = markerDirection(position, previousPosition, camp);
  const backward = direction.clone().multiplyScalar(-1);

  const groundRing = new THREE.Mesh(
    new THREE.TorusGeometry(0.48, 0.018, 10, 48),
    new THREE.MeshBasicMaterial({ color, transparent: true, opacity: 0.82 }),
  );
  groundRing.rotation.x = Math.PI / 2;
  groundRing.position.copy(position).setY(0.05);
  group.add(groundRing);

  const pulseRing = new THREE.Mesh(
    new THREE.TorusGeometry(0.72, 0.014, 10, 64),
    new THREE.MeshBasicMaterial({ color: 0xfacc15, transparent: true, opacity: 0.34 }),
  );
  pulseRing.rotation.x = Math.PI / 2;
  pulseRing.position.copy(position).setY(0.06 + index * 0.02);
  group.add(pulseRing);

  const body = new THREE.Mesh(
    new THREE.CapsuleGeometry(0.18, 0.42, 4, 12),
    new THREE.MeshStandardMaterial({
      color,
      emissive: color,
      emissiveIntensity: 1.35,
      metalness: 0.65,
      roughness: 0.22,
    }),
  );
  body.rotation.z = Math.PI / 2;
  body.position.copy(position).setY(0.58 + index * 0.05);
  group.add(body);

  const icon = new THREE.Sprite(
    new THREE.SpriteMaterial({
      color: camp === "BLUE" ? 0xaedcff : 0xffffff,
      map: iconTexture(ICON_PATHS.convoy),
      transparent: true,
      opacity: 0.98,
      depthWrite: false,
    }),
  );
  icon.position.copy(position).setY(1.34 + index * 0.08);
  icon.scale.set(1.42, 1.42, 1);
  group.add(icon);

  const trail = new THREE.Mesh(
    new THREE.ConeGeometry(0.2, 0.92, 24, 1, true),
    new THREE.MeshBasicMaterial({ color, transparent: true, opacity: 0.38, side: THREE.DoubleSide }),
  );
  trail.quaternion.setFromUnitVectors(new THREE.Vector3(0, 1, 0), backward);
  trail.position.copy(position).add(backward.clone().multiplyScalar(0.54)).setY(0.42);
  group.add(trail);

  [0.22, 0.42, 0.62].forEach((distance, sparkIndex) => {
    const spark = new THREE.Mesh(
      new THREE.SphereGeometry(0.045 - sparkIndex * 0.006, 10, 10),
      new THREE.MeshBasicMaterial({ color: sparkIndex === 0 ? 0xfacc15 : color, transparent: true, opacity: 0.76 - sparkIndex * 0.18 }),
    );
    spark.position
      .copy(position)
      .add(backward.clone().multiplyScalar(distance + 0.52))
      .add(new THREE.Vector3(0, 0.26 - sparkIndex * 0.04, (sparkIndex - 1) * 0.12));
    group.add(spark);
  });
}

function playerKey(player: ReplayPlayer, index: number): string {
  return String(player.playerId ?? player.id ?? campLabel(player.camp, `P${index + 1}`));
}

function squadTargetNodeIds(frame?: ReplayFrame): string[] {
  if (frame?.type !== "round") {
    return [];
  }
  const targets = new Set<string>();
  (frame.messages ?? frame.events ?? []).forEach((message) => {
    if (!String(message.type ?? "").toUpperCase().startsWith("SQUAD")) {
      return;
    }
    const targetNodeId = message.payload?.targetNodeId;
    if (targetNodeId != null) {
      targets.add(String(targetNodeId));
    }
  });
  return [...targets];
}

function addSquadMarker(group: THREE.Group, position: THREE.Vector3) {
  const ring = new THREE.Mesh(
    new THREE.TorusGeometry(0.42, 0.016, 8, 44),
    new THREE.MeshBasicMaterial({ color: 0x67e8f9, transparent: true, opacity: 0.72 }),
  );
  ring.rotation.x = Math.PI / 2;
  ring.position.copy(position).setY(0.14);
  group.add(ring);

  const icon = new THREE.Sprite(
    new THREE.SpriteMaterial({
      map: iconTexture(ICON_PATHS.squad),
      transparent: true,
      opacity: 0.95,
      depthWrite: false,
    }),
  );
  icon.position.copy(position).add(new THREE.Vector3(0.42, 1.05, -0.32));
  icon.scale.set(0.9, 0.9, 1);
  group.add(icon);
}

function weatherType(weather: ReplayWeatherEvent): string {
  return String(weather.type ?? "WEATHER").toUpperCase();
}

function weatherSeed(weather: ReplayWeatherEvent): number {
  return String(weather.weatherId ?? weather.type ?? weather.startRound ?? "weather")
    .split("")
    .reduce((sum, char) => sum + char.charCodeAt(0), 0);
}

function seededUnit(index: number, seed: number): number {
  const value = Math.sin(index * 12.9898 + seed * 78.233) * 43758.5453;
  return value - Math.floor(value);
}

function addHeavyRain(group: THREE.Group, weather: ReplayWeatherEvent) {
  const seed = weatherSeed(weather);
  const points: THREE.Vector3[] = [];
  for (let index = 0; index < 90; index += 1) {
    const x = seededUnit(index, seed) * 17 - 8.5;
    const z = seededUnit(index + 91, seed) * 17 - 8.5;
    const y = 0.8 + seededUnit(index + 181, seed) * 5.2;
    points.push(new THREE.Vector3(x, y, z));
    points.push(new THREE.Vector3(x - 0.32, y - 0.92, z + 0.18));
  }
  const geometry = new THREE.BufferGeometry().setFromPoints(points);
  const material = new THREE.LineBasicMaterial({ color: 0x60a5fa, transparent: true, opacity: 0.36 });
  group.add(new THREE.LineSegments(geometry, material));
}

function addMountainFog(group: THREE.Group, weather: ReplayWeatherEvent) {
  const seed = weatherSeed(weather);
  for (let index = 0; index < 9; index += 1) {
    const color = index % 2 === 0 ? 0xcbd5e1 : 0x93c5fd;
    const fog = new THREE.Mesh(
      new THREE.CircleGeometry(1.5 + seededUnit(index, seed) * 1.7, 48),
      new THREE.MeshBasicMaterial({ color, transparent: true, opacity: 0.1, depthWrite: false }),
    );
    fog.rotation.x = -Math.PI / 2;
    fog.position.set(seededUnit(index + 17, seed) * 15 - 7.5, 0.28 + index * 0.025, seededUnit(index + 33, seed) * 12 - 6);
    group.add(fog);
  }
}

function addHotWave(group: THREE.Group) {
  [2.6, 4.8, 7.2].forEach((radius, index) => {
    const ring = new THREE.Mesh(
      new THREE.TorusGeometry(radius, 0.018, 8, 96),
      new THREE.MeshBasicMaterial({ color: index === 0 ? 0xfacc15 : 0xfb7185, transparent: true, opacity: 0.18 - index * 0.035 }),
    );
    ring.rotation.x = Math.PI / 2;
    ring.position.y = 0.08 + index * 0.025;
    group.add(ring);
  });
}

function addWeatherEffect(group: THREE.Group, activeWeather: ReplayWeatherEvent[]) {
  activeWeather.forEach((weather) => {
    const type = weatherType(weather);
    if (type.includes("RAIN")) {
      addHeavyRain(group, weather);
    }
    if (type.includes("FOG")) {
      addMountainFog(group, weather);
    }
    if (type.includes("HOT") || type.includes("HEAT")) {
      addHotWave(group);
    }
  });
}

function activeWeather(frame?: ReplayFrame): ReplayWeatherEvent[] {
  return frame?.type === "round" && Array.isArray(frame.weather?.active) ? frame.weather.active : [];
}

function forecastWeather(frame?: ReplayFrame): ReplayWeatherEvent[] {
  return frame?.type === "round" && Array.isArray(frame.weather?.forecast) ? frame.weather.forecast : [];
}

function weatherClassName(active: ReplayWeatherEvent[]): string {
  const types = active.map(weatherType).join(" ");
  if (types.includes("RAIN")) {
    return "rain";
  }
  if (types.includes("FOG")) {
    return "fog";
  }
  if (types.includes("HOT") || types.includes("HEAT")) {
    return "hot";
  }
  return "clear";
}

function weatherSummary(active: ReplayWeatherEvent[], forecast: ReplayWeatherEvent[]): string {
  const source = active.length > 0 ? active : forecast;
  if (source.length === 0) {
    return "";
  }
  return source
    .map((weather) => {
      const label = weatherType(weather).replaceAll("_", " ");
      const start = typeof weather.startRound === "number" ? weather.startRound : "-";
      const end = typeof weather.endRound === "number" ? weather.endRound : "-";
      return `${label} ${start}-${end}`;
    })
    .join(" / ");
}

export function Broadcast3DView({ frame, previousFrame, mapConfig, start }: Broadcast3DViewProps) {
  const mountRef = useRef<HTMLDivElement | null>(null);
  const handlesRef = useRef<SceneHandles | undefined>(undefined);
  const [webglError, setWebglError] = useState<string | undefined>();

  const nodes = useMemo(() => frameNodes(frame, mapConfig), [frame, mapConfig]);
  const routes = useMemo(() => mapConfig?.routePaths ?? [], [mapConfig]);
  const bounds = useMemo(() => getBroadcastBounds(nodes, routes), [nodes, routes]);
  const nodePoints = useMemo(() => buildNodePointMap(nodes), [nodes]);
  const routePaths = useMemo(() => buildRoutePathMap(routes), [routes]);
  const players = useMemo(() => playersForBroadcast(frame, start), [frame, start]);
  const previousPlayers = useMemo(() => playersForBroadcast(previousFrame, start), [previousFrame, start]);
  const previousPlayerPoints = useMemo(() => {
    const points = new Map<string, THREE.Vector3>();
    previousPlayers.forEach((player, index) => {
      const point = playerBroadcastPoint(player, nodePoints, routePaths);
      if (point) {
        points.set(playerKey(player, index), mapToStage(point, bounds));
      }
    });
    return points;
  }, [bounds, nodePoints, previousPlayers, routePaths]);
  const events = useMemo(() => broadcastEventSummaries(frame), [frame]);
  const currentWeather = useMemo(() => activeWeather(frame), [frame]);
  const nextWeather = useMemo(() => forecastWeather(frame), [frame]);
  const squadTargets = useMemo(() => squadTargetNodeIds(frame), [frame]);
  const weatherClass = weatherClassName(currentWeather);
  const weatherText = weatherSummary(currentWeather, nextWeather);
  const winner = winnerLabel(frame);
  const previousRound = previousFrame?.type === "round" ? previousFrame.round : undefined;
  const currentRound = frame?.type === "round" ? frame.round : previousRound;
  const stageReady = Boolean(mapConfig || frame);

  useEffect(() => {
    if (!stageReady || handlesRef.current) {
      return;
    }
    const mount = mountRef.current;
    if (!mount) {
      return;
    }

    let renderer: THREE.WebGLRenderer;
    try {
      renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true });
    } catch {
      setWebglError("3D renderer is unavailable in this browser.");
      return;
    }

    const scene = new THREE.Scene();
    scene.fog = new THREE.Fog(0x080b16, 14, 32);
    const camera = new THREE.PerspectiveCamera(46, 1, 0.1, 100);
    camera.position.set(0, 10.5, 13);
    camera.lookAt(0, 0, 0);

    renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
    renderer.setClearColor(0x080b16, 0);
    mount.appendChild(renderer.domElement);

    const ambient = new THREE.AmbientLight(0x6ee7ff, 0.45);
    const keyLight = new THREE.PointLight(0xf43f5e, 34, 26);
    keyLight.position.set(-5, 7, 5);
    const rimLight = new THREE.PointLight(0x22d3ee, 34, 26);
    rimLight.position.set(6, 8, -5);
    const floor = new THREE.GridHelper(18, 28, 0x22d3ee, 0x4c1d95);
    const floorMaterial = floor.material as THREE.Material | THREE.Material[];
    if (Array.isArray(floorMaterial)) {
      floorMaterial.forEach((material) => {
        material.transparent = true;
        material.opacity = 0.24;
      });
    } else {
      floorMaterial.transparent = true;
      floorMaterial.opacity = 0.24;
    }
    scene.add(ambient, keyLight, rimLight, floor);

    const content = new THREE.Group();
    scene.add(content);

    let frameId = 0;
    const resize = () => {
      const width = mount.clientWidth || 640;
      const height = mount.clientHeight || 420;
      renderer.setSize(width, height, false);
      camera.aspect = width / height;
      camera.updateProjectionMatrix();
    };
    const animate = () => {
      const elapsed = performance.now() * 0.001;
      content.rotation.y = Math.sin(elapsed * 0.35) * 0.035;
      renderer.render(scene, camera);
      frameId = window.requestAnimationFrame(animate);
    };

    resize();
    animate();
    window.addEventListener("resize", resize);
    handlesRef.current = { renderer, scene, camera, content, animationFrame: frameId };

    return () => {
      window.removeEventListener("resize", resize);
      window.cancelAnimationFrame(frameId);
      disposeObject(content);
      renderer.dispose();
      mount.removeChild(renderer.domElement);
      handlesRef.current = undefined;
    };
  }, [stageReady]);

  useEffect(() => {
    const handles = handlesRef.current;
    if (!handles) {
      return;
    }
    disposeObject(handles.content);
    handles.content.clear();

    const stage = new THREE.Mesh(
      new THREE.CircleGeometry(8.6, 96),
      new THREE.MeshBasicMaterial({ color: 0x10162a, transparent: true, opacity: 0.72 }),
    );
    stage.rotation.x = -Math.PI / 2;
    stage.position.y = -0.02;
    handles.content.add(stage);

    addWeatherEffect(handles.content, currentWeather);

    routes.forEach((route, index) => {
      const routePoints = (route.points ?? []).map((point) => mapToStage(point, bounds));
      addNeonLine(handles.content, routePoints, index % 2 === 0 ? 0x22d3ee : 0xf43f5e, 0.92, 0.08);
      addNeonLine(handles.content, routePoints, 0xfacc15, 0.22, 0.1);
    });

    nodes.forEach((node) => {
      const point = nodePoints.get(String(node.nodeId ?? node.code ?? ""));
      if (!point) {
        return;
      }
      const resourceTotal = Object.values(node.resourceStock ?? {}).reduce((sum, value) => sum + (typeof value === "number" ? value : 0), 0);
      const tone = node.guard ? "guard" : resourceTotal > 0 ? "resource" : "normal";
      addNodeMarker(handles.content, mapToStage(point, bounds), tone);
    });

    squadTargets.forEach((nodeId) => {
      const point = nodePoints.get(nodeId);
      if (point) {
        addSquadMarker(handles.content, mapToStage(point, bounds));
      }
    });

    players.forEach((player, index) => {
      const point = playerBroadcastPoint(player, nodePoints, routePaths);
      if (point) {
        addPlayerMarker(handles.content, player, mapToStage(point, bounds), previousPlayerPoints.get(playerKey(player, index)), index);
      }
    });
  }, [bounds, currentWeather, nodePoints, nodes, players, previousPlayerPoints, routePaths, routes, squadTargets]);

  if (!mapConfig && !frame) {
    return (
      <section className="broadcast-panel empty-state">
        <h2>3D Broadcast</h2>
        <p>Load a reply file to start the broadcast.</p>
      </section>
    );
  }

  if (webglError) {
    return (
      <section className="broadcast-panel empty-state">
        <h2>3D Broadcast</h2>
        <p>{webglError}</p>
      </section>
    );
  }

  return (
    <section className="broadcast-panel">
      <div className="broadcast-scoreboard">
        {players.slice(0, 2).map((player, index) => {
          const camp = campLabel(player.camp, `P${index + 1}`);
          return (
            <article className={`broadcast-team ${camp === "BLUE" ? "blue" : "red"}`} key={camp}>
              <img alt="" src={ICON_PATHS.convoy} />
              <div>
                <span>{player.name ?? player.playerId ?? camp}</span>
                <strong>{scoreValue(player, frame)}</strong>
              </div>
            </article>
          );
        })}
        <div className="broadcast-live">
          <strong>{winner ?? "LIVE REPLAY"}</strong>
          <span>ROUND {currentRound ?? "-"}</span>
        </div>
      </div>

      <div className={`broadcast-stage weather-${weatherClass}`} ref={mountRef}>
        <div className={`broadcast-weather-layer ${weatherClass}`} />
        {weatherText && (
          <div className={`broadcast-weather-card ${currentWeather.length > 0 ? "active" : "forecast"}`}>
            <span>{currentWeather.length > 0 ? "ACTIVE WEATHER" : "FORECAST"}</span>
            <strong>{weatherText}</strong>
          </div>
        )}
        <div className="broadcast-scanline" />
        <div className="broadcast-camera-pills">
          <span>Auto Director</span>
          <span>Chase Cam</span>
          <span>Finish Cam</span>
        </div>
        <div className="broadcast-lower-third">
          <strong>{events[0]?.label ?? (winner ? "Match Result" : "Awaiting Key Event")}</strong>
          <span>
            {events.length > 0
              ? events.map((event) => event.label).join(" / ")
              : "Neon route tracking and team markers are synced to the current replay frame."}
          </span>
        </div>
      </div>
    </section>
  );
}
