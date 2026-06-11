export type Camp = "RED" | "BLUE" | 0 | 1 | string | number;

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
  playerId?: string | number;
  id?: string | number;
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
  progress?: number;
  edgeProgressPermille?: number;
  edgeProgressMs?: number;
  edgeTotalMs?: number;
  freshness?: number;
  goodFruit?: number;
  frozenGoodFruit?: number;
  badFruit?: number;
  verified?: boolean;
  delivered?: boolean;
  online?: boolean;
  retired?: boolean;
  score?: number;
  totalScore?: number;
  taskScore?: number;
  bountyScore?: number;
  penaltyScore?: number;
  deliverRound?: number;
  breakOrderReady?: boolean;
  scoreDetail?: Record<string, number> | Record<string, unknown>;
  squadAvailable?: number;
  squadInFlight?: number;
  resources?: Record<string, number>;
  buffs?: unknown[];
  buff?: string;
  [key: string]: unknown;
};

export type ReplayNode = {
  nodeId?: string;
  code?: string | number;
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
  resourceType?: string;
  taskId?: string;
  roundIndex?: number;
  totalRounds?: number;
  redPoint?: number;
  bluePoint?: number;
  redCostCount?: number;
  blueCostCount?: number;
  deadlineRound?: number;
  resolved?: boolean;
  winnerTeamId?: string;
  cards?: Record<string, string>;
  [key: string]: unknown;
};

export type ReplayTask = {
  taskId?: string;
  taskTemplateId?: string;
  name?: string;
  nodeId?: string;
  processType?: string;
  processRound?: number;
  score?: number;
  refreshRound?: number;
  expireRound?: number;
  rush?: boolean;
  active?: boolean;
  completed?: boolean;
  failed?: boolean;
  ownerPlayerId?: number;
  [key: string]: unknown;
};

export type ReplayBounty = {
  bountyId?: string;
  bountyType?: string;
  nodeId?: string;
  ownerTeamId?: string;
  triggerReason?: string;
  triggerRound?: number;
  cooldownUntilRound?: number;
  rewardScore?: number;
  rewardResourceType?: string;
  active?: boolean;
  completed?: boolean;
  winnerPlayerId?: number;
  [key: string]: unknown;
};

export type ReplayWeatherEvent = {
  weatherId?: string;
  type?: string;
  region?: string;
  startRound?: number;
  endRound?: number;
  forecastRound?: number;
  durationRound?: number;
  remainRound?: number;
  freshnessMultiplier?: number;
  routeCostMultiplier?: Record<string, number>;
  processRoundAdd?: Record<string, number>;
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
  weatherSchedule?: ReplayWeatherEvent[];
  weatherEvents?: ReplayWeatherEvent[];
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
  weather?: {
    active?: ReplayWeatherEvent[];
    forecast?: ReplayWeatherEvent[];
    [key: string]: unknown;
  };
  tasks?: ReplayTask[];
  bounties?: ReplayBounty[];
  contests?: ReplayContest[];
  scores?: Record<string, number>;
  [key: string]: unknown;
};

export type ReplayOverFrame = {
  type: "over";
  winner?: Camp;
  winnerPlayerId?: string | number;
  overRound?: number;
  players?: ReplayPlayer[];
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
