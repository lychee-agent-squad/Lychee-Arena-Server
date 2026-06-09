export type EncodedLayer = {
  encoding?: string;
  data?: string | number[];
  width?: number;
  height?: number;
};

export type LayerGrid = {
  width?: number;
  height?: number;
};

export type LayerTile = {
  x: number;
  y: number;
  code: string;
};

export type LayerLegend = Record<string, unknown> | undefined;

function parseLayerValues(layer: EncodedLayer): string[] {
  if (Array.isArray(layer.data)) {
    return layer.data.map((value) => String(value));
  }
  if (typeof layer.data !== "string") {
    return [];
  }
  return layer.data
    .split(",")
    .map((value) => value.trim())
    .filter(Boolean);
}

export function mapCodeLabel(code: string, legend: LayerLegend): string {
  const value = legend?.[code];
  return typeof value === "string" ? value : code;
}

export function buildLayerTiles(layer: EncodedLayer | undefined, grid: LayerGrid | undefined): LayerTile[] {
  if (!layer) {
    return [];
  }

  const width = Number(layer.width ?? grid?.width ?? 0);
  const height = Number(layer.height ?? grid?.height ?? 0);
  if (!Number.isFinite(width) || width <= 0 || !Number.isFinite(height) || height <= 0) {
    return [];
  }

  return parseLayerValues(layer)
    .map((code, index) => ({ x: index % width, y: Math.floor(index / width), code }))
    .filter((tile) => tile.y < height && tile.code !== "0");
}

export function codeClass(label: string): string {
  return label.toLowerCase().replace(/[^a-z0-9_-]+/g, "-");
}
