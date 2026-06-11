from __future__ import annotations

import json
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill


ROOT = Path(__file__).resolve().parents[1]
TEMPLATE_JSON = ROOT / "server" / "src" / "main" / "resources" / "maps" / "map_00_unity_full_coverage.json"
OUTPUT_DIR = ROOT / "server" / "src" / "main" / "resources" / "maps"

WIDTH = 80
HEIGHT = 60

EMPTY = 0
ROAD = 1
WATER = 2
MOUNTAIN = 3
BRANCH = 4

NODE_HEADERS = [
    "node_id",
    "node_code",
    "name",
    "x",
    "y",
    "node_type",
    "is_safe_zone",
    "is_gate",
    "mandatory_process_type",
    "mandatory_process_time",
    "can_set_guard",
    "can_resource",
    "can_task",
    "can_window",
]

EDGE_HEADERS = [
    "edge_id",
    "from_node",
    "to_node",
    "route_type",
    "distance",
    "bidirectional",
    "weather_region",
    "requires_process_node",
]

RESOURCE_HEADERS = ["node_id", "resource_type", "count", "refresh_type", "claim_time"]
TASK_HEADERS = ["task_template_id", "candidate_node_ids", "time_limit", "process_time", "score"]
WEATHER_HEADERS = ["event_index", "start_min", "start_max", "duration", "weather_pool", "warning_time"]

NODE_META = [
    ("S01", 101, "岭南果园", "START", "node_start"),
    ("S02", 102, "南岭驿", "CHECKPOINT", "node_station"),
    ("S03", 103, "梅关驿", "PASS", "node_pass"),
    ("S04", 104, "江南码头", "DOCK", "node_dock"),
    ("S05", 105, "洞庭水驿", "WATER_STATION", "node_water_station"),
    ("S06", 106, "五岭山道", "MOUNTAIN_NODE", "node_mountain"),
    ("S07", 107, "荆襄大驿", "STATION", "node_station"),
    ("S08", 108, "秦岭栈道", "MOUNTAIN_PASS", "node_mountain_pass"),
    ("S09", 109, "洛阳驿", "STATION", "node_station"),
    ("S10", 110, "武关", "KEY_PASS", "node_key_pass"),
    ("S11", 111, "潼关驿", "PASS", "node_pass"),
    ("S12", 112, "关中平原", "JUNCTION", "node_junction"),
    ("S13", 113, "灞桥驿", "PALACE_STATION", "node_station"),
    ("S14", 114, "朱雀门", "GATE", "node_gate"),
    ("S15", 115, "兴庆宫", "FINISH", "node_finish"),
]

NODE_BY_ID = {item[0]: item for item in NODE_META}

PROCESS_NODES = {
    "S02": ("TRANSFER", 4),
    "S04": ("BOARD", 6),
    "S05": ("WATER_TRANSFER", 5),
    "S11": ("PASS_TRANSFER", 5),
    "S13": ("PALACE_TRANSFER", 5),
    "S14": ("VERIFY", 6),
}

RESOURCE_NODES = {"S03", "S04", "S07", "S09", "S13"}
TASK_DISABLED_NODES = {"S01", "S12"}
WINDOW_NODES = {"S02", "S04", "S05", "S11", "S13", "S14"}

EDGE_BASE = [
    ("E01", "S01", "S02", "OFFICIAL_ROAD"),
    ("E02", "S02", "S03", "OFFICIAL_ROAD"),
    ("E03", "S03", "S07", "OFFICIAL_ROAD"),
    ("E04", "S07", "S09", "OFFICIAL_ROAD"),
    ("E05", "S09", "S10", "OFFICIAL_ROAD"),
    ("E06", "S10", "S11", "OFFICIAL_ROAD"),
    ("E07", "S11", "S12", "OFFICIAL_ROAD"),
    ("E08", "S12", "S13", "OFFICIAL_ROAD"),
    ("E09", "S13", "S14", "OFFICIAL_ROAD"),
    ("E10", "S14", "S15", "OFFICIAL_ROAD"),
    ("E11", "S02", "S04", "OFFICIAL_ROAD"),
    ("E12", "S04", "S05", "WATER"),
    ("E13", "S05", "S07", "WATER"),
    ("E14", "S09", "S11", "BRANCH"),
    ("E15", "S01", "S06", "MOUNTAIN"),
    ("E16", "S06", "S08", "MOUNTAIN"),
    ("E17", "S08", "S10", "BRANCH"),
    ("E18", "S03", "S06", "BRANCH"),
    ("E19", "S05", "S09", "WATER"),
    ("E20", "S07", "S08", "MOUNTAIN"),
    ("E21", "S04", "S07", "BRANCH"),
]

BASE_RESOURCES = [
    ("S03", "ICE_BOX", 1, "STATIC", 3),
    ("S03", "PASS_TOKEN", 1, "STATIC", 3),
    ("S03", "INTEL", 1, "STATIC", 3),
    ("S04", "SHORT_HORSE", 1, "STATIC", 3),
    ("S04", "BOAT_RIGHT", 1, "STATIC", 3),
    ("S04", "INTEL", 1, "STATIC", 3),
    ("S07", "ICE_BOX", 1, "STATIC", 3),
    ("S07", "FAST_HORSE", 1, "STATIC", 3),
    ("S07", "INTEL", 1, "STATIC", 3),
    ("S09", "FAST_HORSE", 1, "STATIC", 3),
    ("S09", "OFFICIAL_PERMIT", 1, "STATIC", 3),
    ("S09", "INTEL", 1, "STATIC", 3),
    ("S13", "PASS_TOKEN", 1, "STATIC", 3),
    ("S13", "OFFICIAL_PERMIT", 1, "STATIC", 3),
    ("S13", "INTEL", 1, "STATIC", 3),
]

BASE_TASKS = [
    ("T01", "S03,S10,S11", None, 3, 15),
    ("T02", "S02,S07,S09,S13", None, 4, 15),
    ("T03", "S07,S09,S14", None, 4, 15),
    ("T04", "S06,S08,S11", None, 8, 15),
    ("T05", "S03,S07", None, 4, 15),
    ("T06", "S04,S07,S09", None, 4, 15),
    ("T07", "S03,S10,S14", None, 4, 15),
    ("T08", "S04,S05", None, 6, 15),
    ("T09", "S14", None, 6, 20),
    ("T10", "S15", None, 0, 20),
]

BASE_WEATHER_EVENTS = [
    (1, 80, 120, 60, "HOT,HOT,HEAVY_RAIN,MOUNTAIN_FOG", 30),
    (2, 200, 240, 60, "HOT,HOT,HEAVY_RAIN,MOUNTAIN_FOG", 30),
    (3, 320, 360, 60, "HOT,HOT,HEAVY_RAIN,MOUNTAIN_FOG", 30),
    (4, 440, 480, 60, "HOT,HOT,HEAVY_RAIN,MOUNTAIN_FOG", 30),
]


@dataclass(frozen=True)
class MapVariant:
    slug: str
    map_id: str
    map_name: str
    design_version: str
    summary: str
    coords: dict[str, tuple[int, int]]
    distances: dict[str, int]
    controls: dict[str, list[tuple[int, int]]]
    hot_ellipses: list[tuple[int, int, int, int]]


def guandao_variant() -> MapVariant:
    return MapVariant(
        slug="map_01_guandao_jingsu",
        map_id="litchi_map_01_guandao_jingsu",
        map_name="一骑红尘：荔枝争运战 - 官道竞速图",
        design_version="V5.0-MAP01-OFFICIAL-ROAD",
        summary="官道主线更顺，支路主要用于抢中后段交锋时机。",
        coords={
            "S01": (4, 48),
            "S02": (14, 44),
            "S03": (24, 40),
            "S04": (20, 53),
            "S05": (36, 50),
            "S06": (12, 31),
            "S07": (39, 37),
            "S08": (43, 25),
            "S09": (53, 34),
            "S10": (61, 28),
            "S11": (66, 24),
            "S12": (70, 22),
            "S13": (73, 20),
            "S14": (76, 19),
            "S15": (78, 19),
        },
        distances={
            "E01": 26,
            "E02": 22,
            "E03": 48,
            "E04": 42,
            "E05": 36,
            "E06": 32,
            "E07": 18,
            "E08": 22,
            "E09": 16,
            "E10": 8,
            "E11": 24,
            "E12": 50,
            "E13": 52,
            "E14": 78,
            "E15": 52,
            "E16": 62,
            "E17": 54,
            "E18": 44,
            "E19": 54,
            "E20": 50,
            "E21": 58,
        },
        controls={
            "E01": [(9, 47)],
            "E02": [(19, 42)],
            "E03": [(30, 39), (35, 38)],
            "E04": [(45, 36), (49, 35)],
            "E05": [(57, 32)],
            "E06": [(64, 26)],
            "E11": [(16, 49), (18, 52)],
            "E12": [(26, 55), (31, 54)],
            "E13": [(39, 47), (40, 42)],
            "E14": [(59, 31), (63, 27)],
            "E15": [(7, 40), (9, 35)],
            "E16": [(23, 30), (34, 27)],
            "E17": [(50, 25), (56, 26)],
            "E18": [(19, 35)],
            "E19": [(44, 46), (50, 39)],
            "E20": [(41, 31)],
            "E21": [(26, 47), (33, 41)],
        },
        hot_ellipses=[(40, 38, 22, 8), (65, 24, 13, 6)],
    )


def dongting_variant() -> MapVariant:
    return MapVariant(
        slug="map_02_dongting_fengyu",
        map_id="litchi_map_02_dongting_fengyu",
        map_name="一骑红尘：荔枝争运战 - 洞庭风雨图",
        design_version="V5.0-MAP02-WATER-RISK",
        summary="水路更快且保鲜更好，但码头窗口和暴雨区域会决定节奏。",
        coords={
            "S01": (5, 51),
            "S02": (13, 47),
            "S03": (23, 42),
            "S04": (18, 55),
            "S05": (37, 52),
            "S06": (12, 34),
            "S07": (43, 41),
            "S08": (45, 28),
            "S09": (57, 38),
            "S10": (63, 31),
            "S11": (67, 26),
            "S12": (70, 23),
            "S13": (73, 21),
            "S14": (76, 19),
            "S15": (78, 19),
        },
        distances={
            "E01": 28,
            "E02": 27,
            "E03": 62,
            "E04": 54,
            "E05": 44,
            "E06": 38,
            "E07": 20,
            "E08": 24,
            "E09": 18,
            "E10": 10,
            "E11": 18,
            "E12": 34,
            "E13": 36,
            "E14": 70,
            "E15": 50,
            "E16": 58,
            "E17": 50,
            "E18": 40,
            "E19": 36,
            "E20": 46,
            "E21": 44,
        },
        controls={
            "E01": [(9, 50)],
            "E02": [(18, 44)],
            "E03": [(31, 43), (37, 42)],
            "E04": [(48, 40), (52, 39)],
            "E05": [(60, 35)],
            "E06": [(65, 28)],
            "E11": [(14, 51), (16, 54)],
            "E12": [(24, 57), (31, 56)],
            "E13": [(40, 49), (43, 45)],
            "E14": [(61, 34), (65, 29)],
            "E15": [(8, 44), (9, 38)],
            "E16": [(23, 33), (35, 30)],
            "E17": [(51, 28), (58, 29)],
            "E18": [(18, 38)],
            "E19": [(45, 50), (52, 44)],
            "E20": [(44, 35)],
            "E21": [(26, 50), (35, 44)],
        },
        hot_ellipses=[(30, 43, 15, 6), (63, 31, 15, 8)],
    )


def qinling_variant() -> MapVariant:
    return MapVariant(
        slug="map_03_qinling_wuzhan",
        map_id="litchi_map_03_qinling_wuzhan",
        map_name="一骑红尘：荔枝争运战 - 秦岭雾栈图",
        design_version="V5.0-MAP03-MOUNTAIN-FOG",
        summary="山路距离被压低，秦岭雾区更宽，适合小分队侦察与清障博弈。",
        coords={
            "S01": (5, 52),
            "S02": (15, 47),
            "S03": (24, 43),
            "S04": (22, 55),
            "S05": (39, 52),
            "S06": (15, 34),
            "S07": (40, 40),
            "S08": (45, 25),
            "S09": (55, 36),
            "S10": (63, 27),
            "S11": (69, 22),
            "S12": (72, 20),
            "S13": (74, 19),
            "S14": (76, 18),
            "S15": (78, 18),
        },
        distances={
            "E01": 30,
            "E02": 28,
            "E03": 58,
            "E04": 50,
            "E05": 42,
            "E06": 36,
            "E07": 20,
            "E08": 22,
            "E09": 16,
            "E10": 10,
            "E11": 24,
            "E12": 48,
            "E13": 48,
            "E14": 74,
            "E15": 34,
            "E16": 38,
            "E17": 36,
            "E18": 30,
            "E19": 50,
            "E20": 28,
            "E21": 58,
        },
        controls={
            "E01": [(10, 50)],
            "E02": [(20, 45)],
            "E03": [(30, 43), (36, 42)],
            "E04": [(47, 39), (51, 37)],
            "E05": [(60, 32)],
            "E06": [(66, 24)],
            "E11": [(17, 51), (20, 54)],
            "E12": [(28, 56), (34, 55)],
            "E13": [(41, 48), (42, 44)],
            "E14": [(61, 32), (66, 26)],
            "E15": [(8, 45), (11, 39)],
            "E16": [(25, 32), (36, 28)],
            "E17": [(52, 24), (58, 25)],
            "E18": [(20, 38)],
            "E19": [(47, 49), (52, 42)],
            "E20": [(43, 34), (44, 30)],
            "E21": [(29, 50), (34, 45)],
        },
        hot_ellipses=[(37, 42, 18, 6), (66, 25, 12, 6)],
    )


def guanzhong_variant() -> MapVariant:
    return MapVariant(
        slug="map_04_guanzhong_zhengmen",
        map_id="litchi_map_04_guanzhong_zhengmen",
        map_name="一骑红尘：荔枝争运战 - 关中争门图",
        design_version="V5.0-MAP04-GATE-CONTEST",
        summary="前中段路线相对均衡，后段汇合更早，宫门前争夺更密。",
        coords={
            "S01": (4, 49),
            "S02": (14, 45),
            "S03": (23, 40),
            "S04": (19, 53),
            "S05": (36, 49),
            "S06": (12, 32),
            "S07": (39, 36),
            "S08": (45, 27),
            "S09": (55, 32),
            "S10": (62, 27),
            "S11": (66, 23),
            "S12": (70, 21),
            "S13": (73, 20),
            "S14": (76, 18),
            "S15": (78, 18),
        },
        distances={
            "E01": 29,
            "E02": 25,
            "E03": 56,
            "E04": 48,
            "E05": 38,
            "E06": 30,
            "E07": 18,
            "E08": 18,
            "E09": 14,
            "E10": 8,
            "E11": 22,
            "E12": 42,
            "E13": 44,
            "E14": 48,
            "E15": 44,
            "E16": 48,
            "E17": 42,
            "E18": 36,
            "E19": 42,
            "E20": 36,
            "E21": 50,
        },
        controls={
            "E01": [(9, 48)],
            "E02": [(18, 43)],
            "E03": [(30, 39), (35, 37)],
            "E04": [(45, 35), (50, 34)],
            "E05": [(59, 30)],
            "E06": [(64, 25)],
            "E11": [(16, 49), (18, 52)],
            "E12": [(25, 54), (31, 53)],
            "E13": [(39, 45), (40, 40)],
            "E14": [(59, 29), (63, 25)],
            "E15": [(7, 42), (9, 36)],
            "E16": [(24, 31), (36, 28)],
            "E17": [(52, 27), (58, 27)],
            "E18": [(18, 36)],
            "E19": [(44, 46), (51, 38)],
            "E20": [(42, 32)],
            "E21": [(27, 47), (34, 41)],
        },
        hot_ellipses=[(42, 37, 19, 7), (69, 22, 10, 5)],
    )


VARIANTS = [
    guandao_variant(),
    dongting_variant(),
    qinling_variant(),
    guanzhong_variant(),
]


def clamp(value: int, lower: int, upper: int) -> int:
    return max(lower, min(upper, value))


def empty_grid(value: int = 0) -> list[list[int]]:
    return [[value for _ in range(WIDTH)] for _ in range(HEIGHT)]


def bresenham(start: tuple[int, int], end: tuple[int, int]) -> list[tuple[int, int]]:
    x0, y0 = start
    x1, y1 = end
    dx = abs(x1 - x0)
    sx = 1 if x0 < x1 else -1
    dy = -abs(y1 - y0)
    sy = 1 if y0 < y1 else -1
    err = dx + dy
    points: list[tuple[int, int]] = []

    while True:
        points.append((x0, y0))
        if x0 == x1 and y0 == y1:
            break
        e2 = 2 * err
        if e2 >= dy:
            err += dy
            x0 += sx
        if e2 <= dx:
            err += dx
            y0 += sy
    return points


def route_type_to_terrain(route_type: str) -> int:
    if route_type == "OFFICIAL_ROAD":
        return ROAD
    return {"WATER": WATER, "MOUNTAIN": MOUNTAIN, "BRANCH": BRANCH}[route_type]


def route_type_to_json(route_type: str) -> str:
    return "ROAD" if route_type == "OFFICIAL_ROAD" else route_type


def default_controls(variant: MapVariant, from_node: str, to_node: str, route_type: str) -> list[tuple[int, int]]:
    x1, y1 = variant.coords[from_node]
    x2, y2 = variant.coords[to_node]
    mid_x = round((x1 + x2) / 2)
    mid_y = round((y1 + y2) / 2)
    if route_type == "WATER":
        mid_y += 2
    elif route_type == "MOUNTAIN":
        mid_y -= 2
    return [(clamp(mid_x, 0, WIDTH - 1), clamp(mid_y, 0, HEIGHT - 1))]


def route_points(variant: MapVariant, edge_id: str, from_node: str, to_node: str, route_type: str) -> list[tuple[int, int]]:
    return [
        variant.coords[from_node],
        *variant.controls.get(edge_id, default_controls(variant, from_node, to_node, route_type)),
        variant.coords[to_node],
    ]


def line_cells(points: list[tuple[int, int]]) -> list[tuple[int, int]]:
    cells: list[tuple[int, int]] = []
    for start, end in zip(points, points[1:]):
        cells.extend(bresenham(start, end))
    return cells


def paint_cell(grid: list[list[int]], x: int, y: int, value: int, radius: int = 0) -> None:
    for dy in range(-radius, radius + 1):
        for dx in range(-radius, radius + 1):
            nx = x + dx
            ny = y + dy
            if 0 <= nx < WIDTH and 0 <= ny < HEIGHT:
                grid[ny][nx] = value


def paint_route(grid: list[list[int]], points: list[tuple[int, int]], value: int) -> None:
    for x, y in line_cells(points):
        paint_cell(grid, x, y, value)


def paint_ellipse(grid: list[list[int]], cx: int, cy: int, rx: int, ry: int, value: int) -> None:
    for y in range(max(0, cy - ry), min(HEIGHT, cy + ry + 1)):
        for x in range(max(0, cx - rx), min(WIDTH, cx + rx + 1)):
            if ((x - cx) ** 2) / max(1, rx * rx) + ((y - cy) ** 2) / max(1, ry * ry) <= 1:
                grid[y][x] = value


def build_grids(variant: MapVariant) -> tuple[list[list[int]], list[list[int]], list[list[int]], list[dict[str, object]]]:
    terrain = empty_grid(EMPTY)
    object_grid = empty_grid(EMPTY)
    weather = empty_grid(EMPTY)
    route_paths: list[dict[str, object]] = []

    for _, _, _, route_type in EDGE_BASE:
        for edge_id, from_node, to_node, edge_route_type in EDGE_BASE:
            if edge_route_type != route_type:
                continue
            points = route_points(variant, edge_id, from_node, to_node, edge_route_type)
            paint_route(terrain, points, route_type_to_terrain(edge_route_type))

    for edge_id, from_node, to_node, route_type in EDGE_BASE:
        points = route_points(variant, edge_id, from_node, to_node, route_type)
        route_paths.append(
            {
                "pathId": f"P_{edge_id}",
                "edgeId": edge_id,
                "points": [{"x": x, "y": y} for x, y in points],
            }
        )
        if route_type == "WATER":
            for x, y in line_cells(points):
                paint_cell(weather, x, y, 2, radius=3)
        elif route_type == "MOUNTAIN":
            for x, y in line_cells(points):
                paint_cell(weather, x, y, 3, radius=4)

    for cx, cy, rx, ry in variant.hot_ellipses:
        paint_ellipse(weather, cx, cy, rx, ry, 1)

    # Preserve the region-specific hazards over broad hot zones.
    for edge_id, from_node, to_node, route_type in EDGE_BASE:
        if route_type not in {"WATER", "MOUNTAIN"}:
            continue
        region_code = 2 if route_type == "WATER" else 3
        radius = 3 if route_type == "WATER" else 4
        for x, y in line_cells(route_points(variant, edge_id, from_node, to_node, route_type)):
            paint_cell(weather, x, y, region_code, radius=radius)

    for node_id, code, *_ in NODE_META:
        x, y = variant.coords[node_id]
        object_grid[y][x] = code

    # Loader validation requires all three weather regions to exist.
    weather[0][0] = 1
    weather[0][1] = 2
    weather[0][2] = 3

    return terrain, object_grid, weather, route_paths


def flatten_grid(grid: list[list[int]]) -> list[int]:
    return [value for row in grid for value in row]


def csv_data(grid: list[list[int]]) -> str:
    return ",".join(str(value) for value in flatten_grid(grid))


def combined_map_data(terrain: list[list[int]], object_grid: list[list[int]]) -> list[list[int]]:
    return [
        [object_grid[y][x] if object_grid[y][x] else terrain[y][x] for x in range(WIDTH)]
        for y in range(HEIGHT)
    ]


def node_rows(variant: MapVariant) -> list[list[object]]:
    rows: list[list[object]] = []
    for node_id, code, name, node_type, _ in NODE_META:
        x, y = variant.coords[node_id]
        process_type, process_time = PROCESS_NODES.get(node_id, (None, None))
        rows.append(
            [
                node_id,
                code,
                name,
                x,
                y,
                node_type,
                node_id == "S15",
                node_id == "S14",
                process_type,
                process_time,
                node_id != "S15",
                node_id in RESOURCE_NODES,
                node_id not in TASK_DISABLED_NODES,
                node_id in WINDOW_NODES,
            ]
        )
    return rows


def edge_rows(variant: MapVariant) -> list[list[object]]:
    rows: list[list[object]] = []
    for edge_id, from_node, to_node, route_type in EDGE_BASE:
        rows.append(
            [
                edge_id,
                from_node,
                to_node,
                route_type,
                variant.distances[edge_id],
                True,
                route_type,
                None,
            ]
        )
    return rows


def json_nodes(variant: MapVariant) -> list[dict[str, object]]:
    nodes: list[dict[str, object]] = []
    for node_id, code, name, node_type, icon in NODE_META:
        x, y = variant.coords[node_id]
        nodes.append(
            {
                "nodeId": node_id,
                "code": code,
                "name": name,
                "type": node_type,
                "x": x,
                "y": y,
                "icon": icon,
            }
        )
    return nodes


def json_edges(variant: MapVariant) -> list[dict[str, object]]:
    return [
        {
            "edgeId": edge_id,
            "fromNodeId": from_node,
            "toNodeId": to_node,
            "routeType": route_type_to_json(route_type),
            "distance": variant.distances[edge_id],
            "bidirectional": True,
            "pathId": f"P_{edge_id}",
        }
        for edge_id, from_node, to_node, route_type in EDGE_BASE
    ]


def append_sheet(ws, headers: list[str], rows: Iterable[Iterable[object]]) -> None:
    ws.append(headers)
    for row in rows:
        ws.append(list(row))
    for cell in ws[1]:
        cell.font = Font(bold=True)
        cell.fill = PatternFill("solid", fgColor="D9EAF7")
        cell.alignment = Alignment(horizontal="center")
    ws.freeze_panes = "A2"


def style_grid_sheet(ws, grid: list[list[int]], palette: dict[int, str]) -> None:
    for y, row in enumerate(grid, start=1):
        for x, value in enumerate(row, start=1):
            cell = ws.cell(y, x, value)
            cell.alignment = Alignment(horizontal="center", vertical="center")
            cell.fill = PatternFill("solid", fgColor=palette.get(value, "FFFFFF"))
    for column_index in range(1, WIDTH + 1):
        ws.column_dimensions[ws.cell(1, column_index).column_letter].width = 3.2
    for row_index in range(1, HEIGHT + 1):
        ws.row_dimensions[row_index].height = 17


def write_workbook(variant: MapVariant, terrain: list[list[int]], object_grid: list[list[int]], weather: list[list[int]]) -> Path:
    workbook = Workbook()
    default_sheet = workbook.active
    workbook.remove(default_sheet)

    terrain_sheet = workbook.create_sheet("terrain_grid")
    object_sheet = workbook.create_sheet("object_grid")
    weather_sheet = workbook.create_sheet("weather_grid")

    style_grid_sheet(
        terrain_sheet,
        terrain,
        {
            EMPTY: "FFFFFF",
            ROAD: "EAD9A6",
            WATER: "9FD5F1",
            MOUNTAIN: "B7B7B7",
            BRANCH: "D6B8F0",
        },
    )
    style_grid_sheet(
        object_sheet,
        object_grid,
        {
            EMPTY: "FFFFFF",
            **{code: "F4B183" for _, code, *_ in NODE_META},
        },
    )
    style_grid_sheet(
        weather_sheet,
        weather,
        {
            EMPTY: "FFFFFF",
            1: "F8CBAD",
            2: "9DC3E6",
            3: "D9EAD3",
        },
    )

    append_sheet(workbook.create_sheet("nodes"), NODE_HEADERS, node_rows(variant))
    append_sheet(workbook.create_sheet("edges"), EDGE_HEADERS, edge_rows(variant))
    append_sheet(workbook.create_sheet("resources"), RESOURCE_HEADERS, BASE_RESOURCES)
    append_sheet(workbook.create_sheet("task_candidates"), TASK_HEADERS, BASE_TASKS)
    append_sheet(workbook.create_sheet("weather_events"), WEATHER_HEADERS, BASE_WEATHER_EVENTS)
    append_sheet(
        workbook.create_sheet("validation"),
        ["check", "expected"],
        [
            ("max_x", WIDTH),
            ("max_y", HEIGHT),
            ("node_count", len(NODE_META)),
            ("edge_count", len(EDGE_BASE)),
            ("generated_from", f"{variant.map_id} {variant.design_version}"),
            ("design_note", variant.summary),
        ],
    )

    output_path = OUTPUT_DIR / f"{variant.slug}.xlsx"
    workbook.save(output_path)
    return output_path


def write_json(
    variant: MapVariant,
    terrain: list[list[int]],
    object_grid: list[list[int]],
    weather: list[list[int]],
    route_paths: list[dict[str, object]],
    template: dict[str, object],
) -> Path:
    combined = combined_map_data(terrain, object_grid)
    payload = {
        "schemaVersion": "1.0",
        "mapId": variant.map_id,
        "mapName": variant.map_name,
        "designVersion": variant.design_version,
        "grid": template["grid"],
        "map": {"encoding": "csv", "data": csv_data(combined)},
        "layers": {
            "terrainData": {"encoding": "csv", "data": csv_data(terrain)},
            "objectData": {"encoding": "csv", "data": csv_data(object_grid)},
            "weatherRegionData": {"encoding": "csv", "data": csv_data(weather)},
        },
        "legend": {
            "0": "EMPTY",
            "1": "ROAD",
            "2": "WATER",
            "3": "MOUNTAIN",
            "4": "BRANCH",
            **{str(code): node_id for node_id, code, *_ in NODE_META},
        },
        "nodes": json_nodes(variant),
        "edges": json_edges(variant),
        "routePaths": route_paths,
        "weatherRegionRule": template["weatherRegionRule"],
        "assetMapping": template["assetMapping"],
        "dynamicRenderContract": template["dynamicRenderContract"],
    }
    output_path = OUTPUT_DIR / f"{variant.slug}.json"
    output_path.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return output_path


def main() -> None:
    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    template = json.loads(TEMPLATE_JSON.read_text(encoding="utf-8"))
    for variant in VARIANTS:
        terrain, object_grid, weather, route_paths = build_grids(variant)
        workbook_path = write_workbook(variant, terrain, object_grid, weather)
        json_path = write_json(variant, terrain, object_grid, weather, route_paths, template)
        print(f"generated {workbook_path.relative_to(ROOT)}")
        print(f"generated {json_path.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
