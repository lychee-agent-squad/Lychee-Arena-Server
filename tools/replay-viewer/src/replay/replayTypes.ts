export type Camp = "RED" | "BLUE" | string;

export type Point = {
  x: number;
  y: number;
};

export type ReplayMessage = {
  eventId?: string;
  id?: string;
  type?: string;
  round?: number;
  payload?: Record<string, unknown>;
  [key: string]: unknown;
};

export type ReplayPlayer = {
  playerId?: string;
  teamId?: string;
  camp?: Camp;
  name?: string;
  state?: string;
  currentNodeId?: string;
  nextNodeId?: string;
  routePathId?: string;
  routeEdgeId?: string;
  position?: Point;
  moveProgress?: number;
  freshness?: number;
  goodFruit?: number;
  frozenGoodFruit?: number;
  badFruit?: number;
  verified?: boolean;
  delivered?: boolean;
  online?: boolean;
  retired?: boolean;
  score?: number;
  resources?: Record<string, number>;
  buffs?: unknown[];
  [key: string]: unknown;
};

export type ReplayNode = {
  nodeId?: string;
  code?: string;
  name?: string;
  type?: string;
  nodeType?: string;
  x?: number;
  y?: number;
  guard?: unknown;
  resourceVisible?: boolean;
  resourceStock?: Record<string, number> | null;
  hasObstacle?: boolean;
  canWindow?: boolean;
  [key: string]: unknown;
};

export type ReplayEdge = {
  edgeId?: string;
  fromNodeId?: string;
  toNodeId?: string;
  fromNode?: string;
  toNode?: string;
  pathId?: string;
  [key: string]: unknown;
};

export type ReplayRoutePath = {
  pathId?: string;
  edgeId?: string;
  points?: Point[];
  [key: string]: unknown;
};

export type ReplayContest = {
  contestId?: string;
  contestType?: string;
  targetNodeId?: string;
  roundIndex?: number;
  totalRounds?: number;
  redPoint?: number;
  bluePoint?: number;
  deadlineRound?: number;
  [key: string]: unknown;
};

export type ReplayStartFrame = {
  type: "start";
  matchId?: string;
  mapId?: string;
  map?: Record<string, unknown>;
  players?: ReplayPlayer[];
  nodes?: ReplayNode[];
  edges?: ReplayEdge[];
  routePaths?: ReplayRoutePath[];
  weatherSchedule?: unknown[];
  [key: string]: unknown;
};

export type ReplayRoundFrame = {
  type: "round";
  round?: number;
  tick?: number;
  phase?: string;
  players?: ReplayPlayer[];
  nodes?: ReplayNode[];
  messages?: ReplayMessage[];
  events?: ReplayMessage[];
  weather?: Record<string, unknown>;
  tasks?: unknown[];
  bounties?: unknown[];
  contests?: ReplayContest[];
  scores?: Record<string, number>;
  [key: string]: unknown;
};

export type ReplayOverFrame = {
  type: "over";
  winner?: Camp;
  [key: string]: unknown;
};

export type ReplayFrame = ReplayStartFrame | ReplayRoundFrame | ReplayOverFrame;

export type ParsedReplay = {
  start: ReplayStartFrame;
  frames: ReplayFrame[];
  roundFrames: ReplayRoundFrame[];
  over?: ReplayOverFrame;
  warnings: string[];
};
