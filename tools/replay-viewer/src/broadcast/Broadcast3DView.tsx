import { useEffect, useMemo, useRef, useState } from "react";
import * as THREE from "three";
import type { ReplayMapConfig } from "../replay/ReplayNormalizer";
import type { Point, ReplayFrame, ReplayNode, ReplayPlayer, ReplayRoutePath, ReplayStartFrame } from "../replay/replayTypes";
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

function addPlayerMarker(group: THREE.Group, player: ReplayPlayer, position: THREE.Vector3, index: number) {
  const camp = campLabel(player.camp, `P${index + 1}`);
  const color = playerColor(camp);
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

  const trail = new THREE.Mesh(
    new THREE.ConeGeometry(0.15, 0.52, 16),
    new THREE.MeshBasicMaterial({ color, transparent: true, opacity: 0.42 }),
  );
  trail.rotation.x = Math.PI / 2;
  trail.position.copy(position).add(new THREE.Vector3(camp === "BLUE" ? 0.42 : -0.42, 0.38, 0.1));
  group.add(trail);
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
  const events = useMemo(() => broadcastEventSummaries(frame), [frame]);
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

    players.forEach((player, index) => {
      const point = playerBroadcastPoint(player, nodePoints, routePaths);
      if (point) {
        addPlayerMarker(handles.content, player, mapToStage(point, bounds), index);
      }
    });
  }, [bounds, nodePoints, nodes, players, routePaths, routes]);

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
              <img alt="" src={camp === "BLUE" ? "/assets/icons/squad-soldiers.png" : "/assets/icons/convoy-general.png"} />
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

      <div className="broadcast-stage" ref={mountRef}>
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
