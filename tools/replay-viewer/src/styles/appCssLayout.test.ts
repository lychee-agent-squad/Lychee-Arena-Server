// @ts-ignore Vitest runs this in Node; the app intentionally does not ship Node types to the browser build.
import { readFileSync } from "node:fs";
// @ts-ignore See note above.
import { resolve } from "node:path";
import { describe, expect, it } from "vitest";

declare const __dirname: string;

const css = readFileSync(resolve(__dirname, "app.css"), "utf8");

function blockFor(selector: string): string {
  const matches: RegExpMatchArray[] = Array.from(css.matchAll(new RegExp(`${selector.replaceAll(".", "\\.")}\\s*\\{([\\s\\S]*?)\\}`, "g")));
  return matches.at(-1)?.[1] ?? "";
}

describe("replay viewer responsive layout css", () => {
  it("does not force the 2D map svg taller than its viewport cell", () => {
    const mapSvg = blockFor(".map-svg");

    expect(mapSvg).toContain("height: 100%");
    expect(mapSvg).toContain("min-height: 0");
    expect(mapSvg).not.toContain("min-height: 480px");
  });

  it("keeps map layer toggles on a single scrollable row", () => {
    const layerPills = blockFor(".layer-pills");

    expect(layerPills).toContain("flex-wrap: nowrap");
    expect(layerPills).toContain("overflow-x: auto");
  });

  it("keeps long map titles from consuming vertical map space", () => {
    const mapTitleHeading = blockFor(".map-title h2");

    expect(mapTitleHeading).toContain("white-space: nowrap");
    expect(mapTitleHeading).toContain("text-overflow: ellipsis");
  });
});
