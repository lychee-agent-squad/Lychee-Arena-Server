import { describe, expect, it } from "vitest";
import { buildLayerTiles, mapCodeLabel } from "./mapLayers";

describe("mapLayers", () => {
  it("converts encoded CSV layer data into non-empty render tiles", () => {
    const tiles = buildLayerTiles(
      { encoding: "csv", data: "0,1,0,2,3,0", width: 3, height: 2 },
      { width: 3, height: 2 },
    );

    expect(tiles).toEqual([
      { x: 1, y: 0, code: "1" },
      { x: 0, y: 1, code: "2" },
      { x: 1, y: 1, code: "3" },
    ]);
  });

  it("maps layer codes through the legend when available", () => {
    expect(mapCodeLabel("3", { "3": "MOUNTAIN" })).toBe("MOUNTAIN");
    expect(mapCodeLabel("99", { "3": "MOUNTAIN" })).toBe("99");
  });
});
