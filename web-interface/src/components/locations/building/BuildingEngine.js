import Store from "../../../util/Store";
import svgContext from "./SvgContext";
import {
  boundsOf,
  cableRun,
  centroidOfPoints,
  DEFAULT_DOOR_WIDTH,
  DEVICE_TYPES,
  deviceById,
  doorOnWall,
  isEntrance,
  LANDMARK_TYPES,
  roomColor,
  shapeKind,
  findShape,
  floorById,
  floorIndex,
  floorTitle,
  formatLength,
  formatLengthInput,
  layoutRoot,
  linkById,
  linkPath,
  OUTDOOR_TYPES,
  parseLength,
  pointInPolygon,
  polygonArea,
  renumberShapes,
  segmentCount,
  segmentLength,
  setSegmentLength,
  shapeId,
  shapesOf,
  snapStep,
  stackOf,
  wallOf,
  nearestWall,
  tapById
} from "./BuildingModel";

const PALETTES = {
  light: {
    bg: "#ffffff", grid: "#f0f1f5", gridMajor: "#e1e3ec",
    slab: "rgba(244,245,252,.86)", slabCur: "rgba(222,227,252,.92)", slabLine: "#8f98c8",
    wall: "#1f2438", wallFill: "rgba(31,36,56,.13)", room: "rgba(29,48,215,.05)", roomHot: "rgba(29,48,215,.14)",
    text: "#111111", muted: "#6c757d", tap: "#1d30d7", tapRing: "rgba(29,48,215,.16)", off: "#dc3545",
    dev: "#3a3f52", devTop: "#666c85", link: "#0e94b3", linkCore: "rgba(255,255,255,.6)",
    accent: "#1d30d7", halo: "rgba(29,48,215,.28)", handle: "#ffffff",
    outYard: "rgba(118,158,130,.30)", outLot: "rgba(126,130,142,.26)", outDeck: "rgba(146,158,192,.28)",
    outLine: "#7b8496", heat: "220,53,69", signal: {good: "#198754", ok: "#fd7e14", bad: "#dc3545"},
    street: "rgba(120,124,136,.20)", streetLine: "#ffffff", property: "#b7791f", neighbor: "rgba(120,124,136,.16)",
    tree: "rgba(63,140,84,.5)", treeLine: "#3f8c54"
  },
  dark: {
    bg: "#121216", grid: "#1a1a20", gridMajor: "#25252d",
    slab: "rgba(27,28,37,.86)", slabCur: "rgba(40,45,80,.92)", slabLine: "#4d567a",
    wall: "#a4a9c2", wallFill: "rgba(164,169,194,.12)", room: "rgba(123,147,219,.06)", roomHot: "rgba(123,147,219,.18)",
    text: "#e8e8ed", muted: "#8b8fa3", tap: "#8ea4ff", tapRing: "rgba(142,164,255,.17)", off: "#f1616f",
    dev: "#7d8198", devTop: "#c4c7d8", link: "#2cc7e0", linkCore: "rgba(255,255,255,.55)",
    accent: "#8ea4ff", halo: "rgba(142,164,255,.3)", handle: "#121216",
    outYard: "rgba(104,158,122,.22)", outLot: "rgba(150,155,172,.17)", outDeck: "rgba(128,144,196,.20)",
    outLine: "#737b92", heat: "241,97,111", signal: {good: "#34d399", ok: "#fbbf24", bad: "#ef4444"},
    street: "rgba(150,155,172,.16)", streetLine: "rgba(232,232,237,.55)", property: "#d6a04a", neighbor: "rgba(150,155,172,.13)",
    tree: "rgba(92,170,112,.45)", treeLine: "#5caa70"
  }
};

const WALL_HEIGHT = 1.1;
const CABLE_ELEVATION = 0.11;
const THROUGH = 0.5;
const FEET = 0.3048;
const FONT = "Geist, system-ui, sans-serif";
const MONO = '"Geist Mono", ui-monospace, monospace';
const NEIGHBOR_HEIGHT = 3;
const POLYGON_TOOLS = {
  outline: {kind: "OUTLINE", closed: true},
  wall: {kind: "WALL"},
  outdoor: {kind: "OUTDOOR", closed: true},
  property: {kind: "PROPERTY_LINE", single: true},
  neighbor: {kind: "NEIGHBOR", closed: true}
};
const RECTANGLE_TOOLS = {room: "ROOM", stairs: "STAIRCASE", elevator: "ELEVATOR", riser: "RISER", street: "STREET"};
const DRAW_TOOLS = Object.keys(POLYGON_TOOLS).concat(Object.keys(RECTANGLE_TOOLS), ["device", "door", "landmark"]);
const COMPASS = {x: 36, y: 38, r: 17};
const ALIGN_PIXELS = 7;

const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
const ARROW_LENGTH = 160;
const ease = t => t * t * (3 - 2 * t);

// Changes the model it was given. Saving is up to the caller.
export default function createBuildingEngine({canvas, stage, lengthInput, canEdit, fixedLayout, actions, onViewChange}) {

  let ctx = canvas.getContext("2d");
  const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  let S = {north: null, floors: [], devices: [], links: [], taps: []};
  let K = PALETTES.light;
  let W = 800, H = 600, dpr = 1, cam = null, alphas = [], shells = [], networkAlphas = [], labelHits = [], labelQueue = [], labelObstacles = [], callouts = [];
  let drag = null, keyboardActive = false, frame = 0, lastFrameAt = 0, panAnimation = 0, lengthContext = null;
  let destroyed = false, fitted = false, sized = false, stacks = null, lit = null, motion = false, motionTimer = 0, inSight = true;

  const V = {
    mode: "building", ed: 0, edFloor: null, cx: 0, cy: 0,
    yaw: -0.62, pitch: 0.6, zoom: 8, panX: 0, panY: 0, ez: 14, epx: 0, epy: 0, touched: false,
    labels: "infra", layers: {taps: true, infra: true, links: true}, peel: true, dims: false, ghost: true,
    tool: "select", nav: "rotate", devType: "SWITCH", outUse: "YARD", landmark: "TREE", placing: null, linkFrom: null,
    sel: null, cur: null, hover: null, draft: null, mouse: null, units: "m", overlay: null
  };

  const root = floor => layoutRoot(S, floor);
  const shapes = floor => shapesOf(S, floor);
  const isSel = (type, id) => V.sel && V.sel.type === type && V.sel.id === id;
  const isHov = (type, id) => V.hover && V.hover.type === type && V.hover.id === id;
  const snap = v => { const s = snapStep(V.units); return Math.round(v / s) * s; };
  const editing = () => canEdit && V.mode === "floor";

  function changed() {
    draw();
    if (onViewChange) {
      onViewChange();
    }
  }

  function outdoors(floor) {
    return shapes(floor).filter(s => s.kind === "OUTDOOR" && s.closed);
  }

  const surroundings = floor => shapes(floor).filter(s => shapeKind(s).surroundings);
  const structure = list => list.filter(s => !shapeKind(s).surroundings);
  const north = () => typeof S.north === "number" ? S.north : 0;
  const tint = (color, alpha) => "rgba(" + parseInt(color.slice(1, 3), 16) + "," + parseInt(color.slice(3, 5), 16) + ","
    + parseInt(color.slice(5, 7), 16) + "," + alpha + ")";

  function buildingBox() {
    const all = S.floors.flatMap(f => f.shapes);
    return boundsOf(structure(all)) || boundsOf(all) || boundsOf([{pts: placedPoints()}]) || {x1: 0, y1: 0, x2: 30, y2: 20};
  }

  function placedPoints() {
    return S.devices.map(d => ({x: d.x, y: d.y})).concat(S.taps.filter(t => t.pos).map(t => ({x: t.pos.x, y: t.pos.y})));
  }

  function slabs(floor) {
    const outlines = shapes(floor).filter(s => s.kind === "OUTLINE" && s.closed).map(s => s.pts);
    if (outlines.length || outdoors(floor).length) {
      return {polys: outlines, placeholder: false};
    }

    const b = boundsOf(structure(shapes(floor))) || buildingBox();
    return {
      polys: [[{x: b.x1, y: b.y1}, {x: b.x2, y: b.y1}, {x: b.x2, y: b.y2}, {x: b.x1, y: b.y2}]],
      placeholder: true
    };
  }

  const plates = floor => slabs(floor).polys.concat(outdoors(floor).map(s => s.pts));

  function elevations() {
    let z = 0;
    return S.floors.map(f => { const r = z; z += f.height; return r; });
  }

  function camera() {
    const t = ease(V.ed), Zs = elevations(), last = S.floors[S.floors.length - 1];
    const zcBuilding = last ? (Zs[Zs.length - 1] + last.height) / 2 : 0;
    const ei = floorIndex(S, V.edFloor), zcFloor = ei >= 0 ? Zs[ei] : 0;
    const yaw = V.yaw * (1 - t), pitch = V.pitch + (Math.PI / 2 - V.pitch) * t;

    return {
      cos: Math.cos(yaw), sin: Math.sin(yaw), sinP: Math.sin(pitch), cosP: Math.cos(pitch),
      zoom: Math.exp(Math.log(V.zoom) * (1 - t) + Math.log(V.ez) * t),
      ox: W / 2 + V.panX * (1 - t) + V.epx * t, oy: H / 2 + V.panY * (1 - t) + V.epy * t,
      zc: zcBuilding * (1 - t) + zcFloor * t, t: t, Zs: Zs, ei: ei
    };
  }

  function P(x, y, z) {
    const dx = x - V.cx, dy = y - V.cy, xr = dx * cam.cos - dy * cam.sin, yr = dx * cam.sin + dy * cam.cos;
    return [cam.ox + cam.zoom * xr, cam.oy + cam.zoom * (yr * cam.sinP - (z - cam.zc) * cam.cosP)];
  }

  function unP(sx, sy, z) {
    const xr = (sx - cam.ox) / cam.zoom, yr = ((sy - cam.oy) / cam.zoom + (z - cam.zc) * cam.cosP) / cam.sinP;
    return {x: V.cx + xr * cam.cos + yr * cam.sin, y: V.cy - xr * cam.sin + yr * cam.cos};
  }

  const depth = (x, y) => (x - V.cx) * cam.sin + (y - V.cy) * cam.cos;

  function arrowOnPlan(zoom) {
    const p = V.overlay ? V.overlay.position : null;
    if (!p || !p.directionOnly || typeof p.direction !== "number") {
      return null;
    }

    const angle = p.direction * Math.PI / 180, ux = Math.sin(angle), uy = -Math.cos(angle);
    const reach = Math.max(8, 2 * p.accuracy, ARROW_LENGTH / zoom);
    return {floor: p.floor, angle: angle, reach: reach, tip: {x: p.x + ux * p.accuracy, y: p.y + uy * p.accuracy},
      tail: {x: p.x + ux * (p.accuracy + reach), y: p.y + uy * (p.accuracy + reach)}};
  }

  function fitBuilding() {
    const Zs = elevations(), last = S.floors[S.floors.length - 1];
    const zc = last ? (Zs[Zs.length - 1] + last.height) / 2 : 0;
    const c = Math.cos(V.yaw), s = Math.sin(V.yaw), sp = Math.sin(V.pitch), cp = Math.cos(V.pitch);
    let x1 = Infinity, y1 = Infinity, x2 = -Infinity, y2 = -Infinity;
    const arrow = arrowOnPlan(Infinity);
    S.floors.forEach((f, i) => {
      for (const poly of plates(f).concat(surroundings(f).map(shape => shape.pts), arrow && arrow.floor === f.id ? [[arrow.tip, arrow.tail]] : [])) {
        for (const p of poly) {
          for (const z of [Zs[i], Zs[i] + WALL_HEIGHT]) {
            const dx = p.x - V.cx, dy = p.y - V.cy, xr = dx * c - dy * s, yv = (dx * s + dy * c) * sp - (z - zc) * cp;
            x1 = Math.min(x1, xr);
            x2 = Math.max(x2, xr);
            y1 = Math.min(y1, yv);
            y2 = Math.max(y2, yv);
          }
        }
      }
    });
    if (x1 === Infinity) {
      return;
    }

    const padL = W < 600 ? 86 : 132, padR = 34, padY = 40;
    V.zoom = clamp(Math.min((W - padL - padR) / Math.max(1, x2 - x1), (H - 2 * padY) / Math.max(1, y2 - y1)), 1.2, 60);
    V.panX = (padL - padR) / 2 - V.zoom * (x1 + x2) / 2;
    V.panY = -V.zoom * (y1 + y2) / 2;
  }

  function fitFloor() {
    const floor = floorById(S, V.edFloor);
    const plan = (floor && boundsOf(shapes(floor))) || buildingBox(), pad = W < 600 ? 34 : 60;
    // The length of the arrow on the plan depends on the zoom it is fitted with, so it is fitted twice.
    for (const zoom of [Infinity, 0]) {
      const arrow = arrowOnPlan(zoom || V.ez);
      let b = plan;
      if (floor) {
        const pts = S.devices.filter(d => d.floor === floor.id).map(d => ({x: d.x, y: d.y}))
          .concat(S.taps.filter(t => t.pos && t.pos.floor === floor.id).map(t => ({x: t.pos.x, y: t.pos.y})))
          .concat(arrow && arrow.floor === floor.id ? [arrow.tip, arrow.tail] : []);
        b = boundsOf([{pts: pts.concat([{x: b.x1, y: b.y1}, {x: b.x2, y: b.y2}])}]);
      }

      V.ez = clamp(Math.min((W - 2 * pad) / Math.max(1, b.x2 - b.x1), (H - 2 * pad) / Math.max(1, b.y2 - b.y1)), 2, 90);
      V.epx = -V.ez * ((b.x1 + b.x2) / 2 - V.cx);
      V.epy = -V.ez * ((b.y1 + b.y2) / 2 - V.cy);
    }
  }

  function zoomAt(m, factor) {
    const floorView = V.mode === "floor", z0 = floorView ? V.ez : V.zoom, z1 = clamp(z0 * factor, 1.2, 140), k = z1 / z0;
    const mx = m.x - W / 2, my = m.y - H / 2;
    if (floorView) {
      V.epx = mx - k * (mx - V.epx);
      V.epy = my - k * (my - V.epy);
      V.ez = z1;
    } else {
      V.panX = mx - k * (mx - V.panX);
      V.panY = my - k * (my - V.panY);
      V.zoom = z1;
    }
    V.touched = true;
    draw();
  }

  function devSize(device) {
    const type = DEVICE_TYPES[device.type] || DEVICE_TYPES.SWITCH;
    const k = Math.max(1, 9 / (cam.zoom * Math.min(type.w, type.d)));
    return {hw: type.w * k / 2, hd: type.d * k / 2, h: type.h * Math.min(k, 2.2)};
  }

  function stack(device) {
    if (!stacks) {
      stacks = new Map();
    }
    if (!stacks.has(device.id)) {
      const devices = stackOf(S, device);
      devices.forEach(d => stacks.set(d.id, devices));
    }

    return stacks.get(device.id);
  }

  function devAt(device) {
    const devices = stack(device), index = devices.indexOf(device), size = devSize(device), stacked = devices.length > 1;
    if (device.type === "ACCESS_POINT") {
      const floor = floorById(S, device.floor), wall = kept(wallCache, device.id, () => wallOf(S, device));
      const base = wall ? WALL_HEIGHT / 2 : Math.max(WALL_HEIGHT, (floor ? floor.height : 3) - 0.3);
      return {...size, x: device.x, y: device.y, base: base, top: base + size.h, index: 0, count: 1, stacked: false,
        lift: base, wall: wall, side: size.hw + 9 / cam.zoom, lane: 5 / cam.zoom};
    }

    let base = 0, top = 0;
    devices.forEach((d, i) => {
      base += i > index ? devSize(d).h : 0;
      top += devSize(d).h;
    });

    const row = Math.max(15 / cam.zoom, 0.25);
    return {...size, x: device.x, y: device.y + (index - (devices.length - 1) / 2) * row * cam.t,
      hd: stacked ? size.hd + (row / 2 - size.hd) * cam.t : size.hd, base: base, top: top, index: index,
      count: devices.length, stacked: stacked, lift: stacked ? base + size.h / 2 : undefined,
      side: size.hw + 9 / cam.zoom, lane: 5 / cam.zoom};
  }

  // Kept until modelSignature changes. What stacks, access point walls or connection routes depend on has to be part of it.
  let modelState = null, pathState = null;
  const wallCache = new Map(), pathCache = new Map(), runCache = new Map();

  function modelSignature() {
    let h = 0;
    const number = v => { h = (h * 31 + Math.round(v * 1000)) | 0; };
    const text = v => {
      for (let i = Math.max(0, v.length - 8); i < v.length; i++) {
        h = (h * 31 + v.charCodeAt(i)) | 0;
      }
    };

    for (const floor of S.floors) {
      text(floor.id);
      text(floor.layoutOf || "");
      number(floor.height);
      for (const shape of floor.shapes) {
        text(shape.kind);
        number(shape.closed ? 1 : 0);
        for (const point of shape.pts) {
          number(point.x);
          number(point.y);
        }
      }
    }

    for (const device of S.devices) {
      text(device.id);
      text(device.floor);
      text(device.type);
      number(device.x);
      number(device.y);
    }

    for (const link of S.links) {
      text(link.id);
      text(link.a);
      text(link.b);
    }

    return h + "/" + S.floors.length + "/" + S.devices.length + "/" + S.links.length;
  }

  function keepUp() {
    const state = modelSignature();
    if (state !== modelState) {
      modelState = state;
      stacks = null;
      wallCache.clear();
      pathCache.clear();
      runCache.clear();
    }

    const view = cam ? cam.zoom + "/" + cam.t : "";
    if (view !== pathState) {
      pathState = view;
      pathCache.clear();
    }
  }

  const kept = (cache, id, find) => {
    if (!cache.has(id)) {
      cache.set(id, find());
    }

    return cache.get(id);
  };

  const shownPath = link => kept(pathCache, link.id, () => linkPath(S, link, devAt));

  function spotlight() {
    const pick = o => o && (o.type === "device" || o.type === "link") ? o : null;
    const origin = pick(V.hover) || pick(V.sel);
    if (!origin || !V.layers.links) {
      return null;
    }

    const links = S.links.filter(l => origin.type === "link" ? l.id === origin.id : l.a === origin.id || l.b === origin.id);
    if (links.length === 0) {
      return null;
    }

    const devices = new Set(origin.type === "device" ? [origin.id] : []);
    links.forEach(l => devices.add(l.a).add(l.b));
    return {origin: origin, links: new Set(links.map(l => l.id)), devices: devices};
  }

  const emphasis = (on, alpha, rest = 0.25) => on ? Math.max(alpha, 1 - cam.t) : lit ? alpha * rest : alpha;

  const tapStandsOut = tap => Boolean(lit && tap.att
    && (tap.att.kind === "INLINE" ? lit.links.has(tap.att.link) : lit.devices.has(tap.att.device)));
  const cableZ = p => p.z === undefined ? CABLE_ELEVATION : p.z;

  function mountPoint(w, floor) {
    const wall = floor ? nearestWall(S, floor, w) : null;
    return wall && wall.distance * cam.zoom < 12
      ? {x: Math.round(wall.x * 1000) / 1000, y: Math.round(wall.y * 1000) / 1000}
      : {x: snap(w.x), y: snap(w.y)};
  }

  function inlinePoint(link) {
    const pts = shownPath(link);
    if (!pts) {
      return null;
    }

    let best = null, longest = -1;
    for (let i = 1; i < pts.length; i++) {
      const p = pts[i - 1], q = pts[i];
      if (p.fi !== q.fi) {
        continue;
      }

      const length = Math.hypot(q.x - p.x, q.y - p.y);
      if (length > longest) {
        longest = length;
        best = {x: (p.x + q.x) / 2, y: (p.y + q.y) / 2, fi: p.fi, elev: Math.max(cableZ(p), cableZ(q))};
      }
    }

    return best || {x: pts[0].x, y: pts[0].y, fi: pts[0].fi, elev: CABLE_ELEVATION + 1.2};
  }

  function tapSpots(tap) {
    const spots = [];
    if (tap.pos) {
      const fi = floorIndex(S, tap.pos.floor);
      if (fi >= 0) {
        spots.push({x: tap.pos.x, y: tap.pos.y, fi: fi, elev: 1.8, kind: "position"});
      }
    }

    if (tap.att && tap.att.kind === "MIRROR_PORT") {
      const device = deviceById(S, tap.att.device);
      if (device && floorIndex(S, device.floor) >= 0) {
        const off = Math.max(0.9, 20 / cam.zoom), at = devAt(device), listed = at.stacked && cam.t > 0.5;
        ctx.font = "500 11px " + MONO;
        const name = V.labels === "off" ? 0 : ctx.measureText(device.name).width + 7;
        spots.push({x: at.x + (listed ? at.hw + (name + 16) / cam.zoom : off), y: at.y - (listed ? 0 : off * 0.35),
          fi: floorIndex(S, device.floor), elev: at.base + at.h + (listed ? 0 : 0.4), kind: "mirror", device: device});
      }
    }

    if (tap.att && tap.att.kind === "INLINE") {
      const link = linkById(S, tap.att.link), p = link && inlinePoint(link);
      if (p) {
        spots.push({...p, kind: "inline"});
      }
    }

    return spots;
  }

  function path(pts, close) {
    ctx.beginPath();
    pts.forEach((p, i) => i ? ctx.lineTo(p[0], p[1]) : ctx.moveTo(p[0], p[1]));
    if (close) {
      ctx.closePath();
    }
  }

  function text(str, x, y, o = {}) {
    ctx.font = o.font || "500 11px " + FONT;
    ctx.textAlign = o.align || "left";
    ctx.textBaseline = "middle";
    if (o.halo !== false) {
      ctx.lineWidth = 3.5;
      ctx.lineJoin = "round";
      ctx.strokeStyle = K.bg;
      ctx.strokeText(str, x, y);
    }
    ctx.fillStyle = o.color || K.text;
    ctx.fillText(str, x, y);
  }

  function queueLabel(str, x, y, o) {
    if (ctx.globalAlpha > 0.3 || o.force) {
      labelQueue.push({str: str, x: x, y: y, o: o, a: o.force ? 1 : ctx.globalAlpha});
    }
  }

  function flushLabels() {
    const placed = labelObstacles;
    labelObstacles = [];
    callouts.forEach(callout => placed.push(drawCallout(callout, placed)));
    callouts = [];
    labelQueue.sort((p, q) => (q.o.force ? 1 : 0) - (p.o.force ? 1 : 0) || (q.o.prio || 0) - (p.o.prio || 0)
      || (p.o.force ? p.y - q.y : 0));
    for (const L of labelQueue) {
      ctx.font = L.o.font || "500 11px " + FONT;
      const w = ctx.measureText(L.str).width;
      const r = {x: (L.o.align === "center" ? L.x - w / 2 : L.o.align === "right" ? L.x - w : L.x) - 3, y: L.y - 7,
        w: w + 6, h: 14, forced: Boolean(L.o.force)};
      const covered = forced => placed.some(p => (!forced || p.forced)
        && r.x < p.x + p.w && r.x + r.w > p.x && r.y < p.y + p.h && r.y + r.h > p.y);
      if (!L.o.force && covered(false)) {
        continue;
      }

      for (let i = 0; L.o.force && i < 40 && covered(true); i++) {
        r.y += 14;
        L.y += 14;
      }

      placed.push(r);
      if (L.o.plate) {
        ctx.globalAlpha = 0.86;
        ctx.beginPath();
        ctx.roundRect(r.x, r.y - 0.5, r.w, r.h, 3);
        ctx.fillStyle = K.bg;
        ctx.fill();
      }
      ctx.globalAlpha = L.a;
      const lead = L.o.tail ? L.str.slice(0, L.str.length - L.o.tail.length) : L.str;
      text(lead, L.x, L.y, L.o);
      if (L.o.tail) {
        text(L.str.slice(lead.length), L.x + ctx.measureText(lead).width, L.y, {font: L.o.font, color: L.o.tail.color});
      }
    }
    ctx.globalAlpha = 1;
    labelQueue = [];
  }

  function drawCallout(C, placed) {
    const titleFont = "600 10px " + FONT, captionFont = "500 9px " + FONT, valueFont = "600 13px " + MONO;
    const padX = 10, padY = 8, gap = 16, blip = 9, title = C.title.toUpperCase();
    const measure = (str, font, spacing) => {
      ctx.font = font;
      ctx.letterSpacing = spacing;
      return ctx.measureText(str).width;
    };
    const columns = C.values.map(v => ({caption: v.caption.toUpperCase(), value: v.value,
      w: Math.max(measure(v.caption.toUpperCase(), captionFont, "0.8px"), measure(v.value, valueFont, "0px"))}));
    const w = Math.max(blip + measure(title, titleFont, "0.8px"), columns.reduce((sum, c) => sum + c.w, 0) + gap * (columns.length - 1))
      + 2 * padX, h = 2 * padY + 44;
    const reach = (ex, ey) => Math.abs(ex) * w / 2 + Math.abs(ey) * h / 2;
    const centers = [[C.x - C.dx * (8 + reach(C.dx, C.dy)), C.y - C.dy * (8 + reach(C.dx, C.dy))]];
    for (const share of [0.62, 0.38, 0.85]) {
      for (const side of C.dx * C.dy > 0 ? [-1, 1] : [1, -1]) {
        const off = side * (20 + reach(C.dy, C.dx));
        centers.push([C.x + C.dx * C.length * (1 - share) - C.dy * off, C.y + C.dy * C.length * (1 - share) + C.dx * off]);
      }
    }

    const corners = [{x: W - 160, y: 0, w: 160, h: 56}, {x: 0, y: 0, w: 84, h: 88}, {x: 0, y: H - 44, w: 380, h: 44}, {x: W - 180, y: H - 44, w: 180, h: 44}];
    const free = c => c[0] - w / 2 >= 6 && c[1] - h / 2 >= 6 && c[0] + w / 2 <= W - 6 && c[1] + h / 2 <= H - 6
      && !corners.concat(placed).some(r => c[0] - w / 2 < r.x + r.w && c[0] + w / 2 > r.x && c[1] - h / 2 < r.y + r.h && c[1] + h / 2 > r.y);
    const center = centers.find(free) || centers[0];
    const x = Math.round(clamp(center[0] - w / 2, 6, Math.max(6, W - w - 6))) + 0.5;
    const y = Math.round(clamp(center[1] - h / 2, 6, Math.max(6, H - h - 6))) + 0.5;

    ctx.globalAlpha = 0.92 * C.alpha;
    ctx.fillStyle = K.bg;
    ctx.fillRect(x, y, w, h);
    ctx.globalAlpha = 0.3 * C.alpha;
    ctx.strokeStyle = C.color;
    ctx.lineWidth = 1;
    ctx.strokeRect(x, y, w, h);
    path([[x + padX, y + padY + 14], [x + w - padX, y + padY + 14]]);
    ctx.stroke();

    ctx.globalAlpha = C.alpha;
    ctx.lineWidth = 1.5;
    for (const [cx, cy, sx, sy] of [[x, y, 1, 1], [x + w, y, -1, 1], [x + w, y + h, -1, -1], [x, y + h, 1, -1]]) {
      path([[cx + sx * 7, cy], [cx, cy], [cx, cy + sy * 7]]);
      ctx.stroke();
    }

    ctx.globalAlpha = C.alpha * C.pulse;
    ctx.fillStyle = C.color;
    ctx.fillRect(x + padX, y + padY + 2, 5, 5);
    ctx.globalAlpha = C.alpha;
    ctx.letterSpacing = "0.8px";
    text(title, x + padX + blip, y + padY + 5, {font: titleFont, color: C.color, halo: false});
    let cx = x + padX;
    for (const column of columns) {
      ctx.letterSpacing = "0.8px";
      text(column.caption, cx, y + padY + 24, {font: captionFont, color: K.muted, halo: false});
      ctx.letterSpacing = "0px";
      text(column.value, cx, y + padY + 38, {font: valueFont, color: K.text, halo: false});
      cx += column.w + gap;
    }

    ctx.letterSpacing = "0px";
    ctx.globalAlpha = 1;
    return {x: x - 3, y: y - 3, w: w + 6, h: h + 6, forced: true};
  }

  function handoffExit(from, floor) {
    const device = devAt(from);
    const polys = slabs(floor).polys.filter(pts => pts.length > 2), reach = Math.max(3, 45 / cam.zoom);
    const outside = p => !polys.some(pts => pointInPolygon(p, pts));
    let near = null;
    for (const pts of polys) {
      for (let i = 0; i < pts.length; i++) {
        const a = pts[i], b = pts[(i + 1) % pts.length], dx = b.x - a.x, dy = b.y - a.y, l2 = dx * dx + dy * dy;
        const t = l2 ? clamp(((device.x - a.x) * dx + (device.y - a.y) * dy) / l2, 0, 1) : 0;
        const x = a.x + t * dx, y = a.y + t * dy, d = Math.hypot(device.x - x, device.y - y);
        if (!near || d < near.d) {
          near = {x: x, y: y, d: d, nx: dy / (Math.sqrt(l2) || 1), ny: -dx / (Math.sqrt(l2) || 1)};
        }
      }
    }

    if (!near) {
      return [device, {x: device.x, y: device.y - reach}];
    }

    if (near.d < 0.05) {
      const k = outside({x: near.x + near.nx * 0.1, y: near.y + near.ny * 0.1}) ? reach : -reach;
      return [device, {x: device.x + near.nx * k, y: device.y + near.ny * k}];
    }

    const k = (outside(device) ? -reach : reach) / near.d, ux = (near.x - device.x) * k, uy = (near.y - device.y) * k;
    return outside(device) ? [device, {x: device.x + ux, y: device.y + uy}] : [device, near, {x: near.x + ux, y: near.y + uy}];
  }

  function drawHandoffExit(device, floor, z) {
    const pts = handoffExit(device, floor).map(p => P(p.x, p.y, z + CABLE_ELEVATION));
    const a = pts[pts.length - 2], b = pts[pts.length - 1];
    const strokes = [[K.link, K.link + "00", 2.5], ["rgba(255,255,255,.55)", "rgba(255,255,255,0)", 1]];
    ctx.lineCap = "round";
    for (const [color, faded, width] of strokes) {
      ctx.lineWidth = width;
      if (pts.length > 2) {
        path(pts.slice(0, -1));
        ctx.strokeStyle = color;
        ctx.stroke();
      }

      const fade = ctx.createLinearGradient(a[0], a[1], b[0], b[1]);
      fade.addColorStop(0, color);
      fade.addColorStop(1, faded);
      path([a, b]);
      ctx.strokeStyle = fade;
      ctx.stroke();
    }
    ctx.lineCap = "butt";
  }

  function linkWidth(link) {
    return link.speed ? clamp(1.6 + Math.log10(link.speed / 100) * 1.3, 2, 6) : 2.5;
  }

  function strokeLink(pts, link) {
    if (pts.length < 2) {
      return;
    }

    const w = linkWidth(link);
    ctx.lineJoin = "round";
    ctx.lineCap = "round";
    path(pts);
    if (isSel("link", link.id) || isHov("link", link.id)) {
      ctx.strokeStyle = K.halo;
      ctx.lineWidth = w + 8;
      ctx.stroke();
    }
    ctx.strokeStyle = K.link;
    ctx.lineWidth = w;
    ctx.stroke();
    ctx.strokeStyle = K.linkCore;
    ctx.lineWidth = Math.max(1, w / 3.4);
    ctx.stroke();
    ctx.lineCap = "butt";
  }

  function drawAccessPoint(device, z, linked) {
    const {x, y, hw, base, wall} = devAt(device), foot = P(x, y, z), p = P(x, y, z + base), r = Math.max(6, hw * cam.zoom);
    const hot = isSel("device", device.id) || isHov("device", device.id) || V.linkFrom === device.id;

    const upright = Math.min(r / cam.zoom, WALL_HEIGHT / 2 - 0.05);
    const disc = k => {
      ctx.beginPath();
      if (!wall) {
        ctx.ellipse(p[0], p[1], r * k, Math.max(1.5, r * k * cam.sinP), 0, 0, Math.PI * 2);
        return;
      }

      for (let i = 0; i < 24; i++) {
        const a = i / 24 * Math.PI * 2, along = Math.cos(a) * upright * k;
        const q = P(x + wall.ux * along, y + wall.uy * along, z + base + Math.sin(a) * upright * k);
        ctx[i ? "lineTo" : "moveTo"](q[0], q[1]);
      }
      ctx.closePath();
    };

    if (!wall && Math.hypot(foot[0] - p[0], foot[1] - p[1]) > 2) {
      ctx.setLineDash([2, 3]);
      path([foot, p]);
      ctx.strokeStyle = K.dev;
      ctx.lineWidth = 1;
      ctx.stroke();
      ctx.setLineDash([]);
    }

    if (hot) {
      disc(1);
      ctx.strokeStyle = K.halo;
      ctx.lineWidth = 7;
      ctx.stroke();
    }
    disc(1);
    ctx.lineJoin = "round";
    ctx.fillStyle = K.devTop;
    ctx.fill();
    ctx.strokeStyle = hot ? K.accent : linked ? K.link : K.dev;
    ctx.lineWidth = wall ? 2 + 3 * cam.t : hot || linked ? 2 : 1.5;
    ctx.stroke();
    disc(0.4);
    ctx.fillStyle = K.dev;
    ctx.fill();
  }

  function drawDevice(device, z, linked) {
    if (device.type === "ACCESS_POINT") {
      return drawAccessPoint(device, z, linked);
    }

    const {x, y, hw, hd, h, base} = devAt(device);
    const corners = [[x - hw, y - hd], [x + hw, y - hd], [x + hw, y + hd], [x - hw, y + hd]];
    const bottom = corners.map(p => P(p[0], p[1], z + base)), top = corners.map(p => P(p[0], p[1], z + base + h));
    const hot = isSel("device", device.id) || isHov("device", device.id) || V.linkFrom === device.id;

    ctx.fillStyle = K.dev;
    for (let i = 0; i < 4; i++) {
      const j = (i + 1) % 4;
      path([bottom[i], bottom[j], top[j], top[i]], true);
      ctx.fill();
    }

    if (hot) {
      path(top, true);
      ctx.strokeStyle = K.halo;
      ctx.lineWidth = 7;
      ctx.stroke();
    }
    path(top, true);
    ctx.fillStyle = K.devTop;
    ctx.fill();
    ctx.strokeStyle = hot ? K.accent : linked ? K.link : K.dev;
    ctx.lineWidth = hot || linked ? 2 : 1;
    ctx.stroke();
  }

  function drawTap(tap, spot, z) {
    const hot = isSel("tap", tap.id) || isHov("tap", tap.id), color = tap.online ? K.tap : K.off;
    const head = P(spot.x, spot.y, z + spot.elev);
    if (spot.kind === "position") {
      const base = P(spot.x, spot.y, z), rx = hot ? Math.max(7, 1.2 * cam.zoom) : 2.5;
      const alpha = ctx.globalAlpha;
      ctx.beginPath();
      ctx.ellipse(base[0], base[1], rx, Math.max(1.5, rx * cam.sinP), 0, 0, Math.PI * 2);
      ctx.fillStyle = hot ? K.tapRing : color;
      ctx.fill();
      if (hot) {
        ctx.strokeStyle = color;
        ctx.globalAlpha = alpha * 0.5;
        ctx.lineWidth = 1;
        ctx.stroke();
        ctx.globalAlpha = alpha;
      }
      path([base, head]);
      ctx.strokeStyle = color;
      ctx.lineWidth = 1.5;
      ctx.stroke();
      if (hot) {
        ctx.beginPath();
        ctx.arc(head[0], head[1], 10, 0, Math.PI * 2);
        ctx.fillStyle = K.halo;
        ctx.fill();
      }
      ctx.beginPath();
      ctx.arc(head[0], head[1], 5.5, 0, Math.PI * 2);
      ctx.fillStyle = color;
      ctx.fill();
      ctx.strokeStyle = K.bg;
      ctx.lineWidth = 1.5;
      ctx.stroke();
      ctx.beginPath();
      ctx.arc(head[0], head[1], 1.7, 0, Math.PI * 2);
      ctx.fillStyle = K.bg;
      ctx.fill();
    } else {
      if (spot.kind === "mirror") {
        const at = devAt(spot.device), dp = P(at.x, at.y, z + at.base + at.h);
        ctx.setLineDash([3, 3]);
        path([dp, head]);
        ctx.strokeStyle = color;
        ctx.lineWidth = 1.5;
        ctx.stroke();
        ctx.setLineDash([]);
      }

      const r = 7;
      if (hot) {
        ctx.beginPath();
        ctx.arc(head[0], head[1], 11, 0, Math.PI * 2);
        ctx.fillStyle = K.halo;
        ctx.fill();
      }
      path([[head[0], head[1] - r], [head[0] + r, head[1]], [head[0], head[1] + r], [head[0] - r, head[1]]], true);
      ctx.fillStyle = color;
      ctx.fill();
      ctx.strokeStyle = K.bg;
      ctx.lineWidth = 1.5;
      ctx.stroke();
      ctx.fillStyle = K.bg;
      ctx.fillRect(head[0] - 1.5, head[1] - 1.5, 3, 3);
    }

    return head;
  }

  function dimensionLabel(a, b, z, centroid, sid, i, hot) {
    const p1 = P(a.x, a.y, z), p2 = P(b.x, b.y, z), mx = (p1[0] + p2[0]) / 2, my = (p1[1] + p2[1]) / 2;
    const L = Math.hypot(p2[0] - p1[0], p2[1] - p1[1]);
    if (L < 26) {
      return;
    }

    let nx = -(p2[1] - p1[1]) / L, ny = (p2[0] - p1[0]) / L;
    if (centroid && nx * (mx - centroid[0]) + ny * (my - centroid[1]) < 0) {
      nx = -nx;
      ny = -ny;
    }

    const str = formatLength(Math.hypot(b.x - a.x, b.y - a.y), V.units);
    ctx.font = "500 10.5px " + MONO;
    const w = ctx.measureText(str).width + 10, h = 17, x = mx + nx * 14, y = my + ny * 14;
    ctx.beginPath();
    ctx.roundRect(x - w / 2, y - h / 2, w, h, 3);
    ctx.fillStyle = K.bg;
    ctx.fill();
    ctx.strokeStyle = hot ? K.accent : K.slabLine;
    ctx.lineWidth = hot ? 1.5 : 1;
    ctx.stroke();
    text(str, x, y + 0.5, {font: "500 10.5px " + MONO, align: "center", halo: false, color: hot ? K.accent : K.text});
    if (sid) {
      labelHits.push({x: x - w / 2, y: y - h / 2, w: w, h: h, sid: sid, i: i, cx: x, cy: y});
    }
  }

  function drawGrid(z, alpha) {
    const b = boundsOf(S.floors.flatMap(f => f.shapes).concat([{pts: placedPoints()}])) || buildingBox(), margin = 16;
    const major = V.units === "m" ? 5 : 25 * FEET, minor = V.units === "m" ? 1 : 5 * FEET;
    const x1 = Math.floor((b.x1 - margin) / major) * major, x2 = Math.ceil((b.x2 + margin) / major) * major;
    const y1 = Math.floor((b.y1 - margin) / major) * major, y2 = Math.ceil((b.y2 + margin) / major) * major;
    ctx.globalAlpha = alpha;
    ctx.lineWidth = 1;
    for (const [step, color] of [[minor, K.grid], [major, K.gridMajor]]) {
      if (step * cam.zoom < 6) {
        continue;
      }

      ctx.strokeStyle = color;
      ctx.beginPath();
      for (let x = x1; x <= x2 + 1e-6; x += step) {
        const p = P(x, y1, z), q = P(x, y2, z);
        ctx.moveTo(p[0], p[1]);
        ctx.lineTo(q[0], q[1]);
      }
      for (let y = y1; y <= y2 + 1e-6; y += step) {
        const p = P(x1, y, z), q = P(x2, y, z);
        ctx.moveTo(p[0], p[1]);
        ctx.lineTo(q[0], q[1]);
      }
      ctx.stroke();
    }
    ctx.globalAlpha = 1;
  }

  function drawStalls(shape, pts, z) {
    const b = boundsOf([shape]);
    ctx.save();
    path(pts, true);
    ctx.clip();
    ctx.strokeStyle = K.outLine;
    ctx.globalAlpha *= 0.55;
    ctx.lineWidth = 1;
    ctx.beginPath();
    for (let y = b.y1; y < b.y2; y += 16) {
      for (const [y0, y1] of [[y, y + 5], [y + 11, y + 16]]) {
        const edge = y0 === y ? y1 : y0, a = P(b.x1, edge, z), c = P(b.x2, edge, z);
        ctx.moveTo(a[0], a[1]);
        ctx.lineTo(c[0], c[1]);
        if (cam.zoom * 2.7 >= 5) {
          for (let x = b.x1 + 2.7; x < b.x2; x += 2.7) {
            const p = P(x, y0, z), q = P(x, y1, z);
            ctx.moveTo(p[0], p[1]);
            ctx.lineTo(q[0], q[1]);
          }
        }
      }
    }
    ctx.stroke();
    ctx.restore();
  }

  function drawStripes(shape, z, color) {
    const b = boundsOf([shape]);
    let gap = 0.25;
    while (gap * cam.zoom < 6) {
      gap *= 2;
    }

    ctx.save();
    ctx.clip();
    ctx.globalAlpha *= K === PALETTES.dark ? 0.6 : 0.5;
    ctx.strokeStyle = color;
    ctx.lineWidth = 1.5;
    ctx.beginPath();
    for (let c = Math.ceil((b.x1 + b.y1) / gap) * gap; c < b.x2 + b.y2; c += gap) {
      const from = P(c - b.y1, b.y1, z), to = P(c - b.y2, b.y2, z);
      ctx.moveTo(from[0], from[1]);
      ctx.lineTo(to[0], to[1]);
    }
    ctx.stroke();
    ctx.restore();
  }

  function drawTreads(shape, z) {
    const b = boundsOf([shape]), pts = shape.pts, alongX = b.x2 - b.x1 >= b.y2 - b.y1;
    const from = alongX ? b.x1 : b.y1, length = alongX ? b.x2 - b.x1 : b.y2 - b.y1;
    const count = Math.max(2, Math.min(Math.round(length / 0.3), Math.floor(length * cam.zoom / 3)));
    const alpha = ctx.globalAlpha;
    ctx.globalAlpha = alpha * 0.7;
    ctx.strokeStyle = K.outLine;
    ctx.lineWidth = 1;
    ctx.beginPath();
    for (let k = 1; k < count; k++) {
      const c = from + length * k / count, crossings = [];
      for (let i = 0; i < pts.length; i++) {
        const p = pts[i], q = pts[(i + 1) % pts.length], pc = alongX ? p.x : p.y, qc = alongX ? q.x : q.y;
        if ((pc <= c) !== (qc <= c)) {
          const f = (c - pc) / (qc - pc);
          crossings.push(alongX ? p.y + (q.y - p.y) * f : p.x + (q.x - p.x) * f);
        }
      }

      crossings.sort((m, n) => m - n);
      for (let i = 0; i + 1 < crossings.length; i += 2) {
        const a = alongX ? P(c, crossings[i], z) : P(crossings[i], c, z);
        const e = alongX ? P(c, crossings[i + 1], z) : P(crossings[i + 1], c, z);
        ctx.moveTo(a[0], a[1]);
        ctx.lineTo(e[0], e[1]);
      }
    }
    ctx.stroke();
    ctx.globalAlpha = alpha;
  }

  const centroidOf = (shape, z) => P(
    shape.pts.reduce((v, p) => v + p.x, 0) / shape.pts.length,
    shape.pts.reduce((v, p) => v + p.y, 0) / shape.pts.length,
    z
  );

  function hotSegment(shape, k, selected) {
    return (selected && V.sel.seg === k)
      || (V.hover && V.hover.type === "seg" && V.hover.id === shape.id && V.hover.seg === k);
  }

  const hotShape = (shape, active) => active && (isSel("shape", shape.id)
    || (V.hover && (V.hover.type === "seg" || V.hover.type === "shape") && V.hover.id === shape.id));

  function centerLine(pts) {
    if (pts.length < 4 || pts.length > 16) {
      return null;
    }

    const lists = pts.length % 2 === 0 ? [pts] : pts.map((skipped, j) => pts.filter((p, i) => i !== j));
    let best = null, longest = 0;
    for (const list of lists) {
      const n = list.length;
      for (let k = 0; k < n / 2; k++) {
        const line = [];
        let length = 0;
        for (let i = 0; i < n / 2; i++) {
          const a = list[(k + i) % n], b = list[(k - 1 - i + 2 * n) % n];
          line.push({x: (a.x + b.x) / 2, y: (a.y + b.y) / 2});
          length += i ? Math.hypot(line[i].x - line[i - 1].x, line[i].y - line[i - 1].y) : 0;
        }

        if (length > longest) {
          longest = length;
          best = line;
        }
      }
    }

    return best;
  }

  function drawStreet(shape, z, hot) {
    path(shape.pts.map(p => P(p.x, p.y, z)), true);
    ctx.fillStyle = K.street;
    ctx.fill();
    if (hot) {
      ctx.strokeStyle = K.accent;
      ctx.lineWidth = 1.6;
      ctx.stroke();
    }

    const middle = centerLine(shape.pts);
    if (middle) {
      const dash = Math.max(6, 3 * cam.zoom);
      path(middle.map(p => P(p.x, p.y, z)));
      ctx.setLineDash([dash, dash]);
      ctx.strokeStyle = K.streetLine;
      ctx.lineWidth = 1.5;
      ctx.stroke();
      ctx.setLineDash([]);
    }

    if (shape.name && V.labels !== "off" && cam.zoom > 2) {
      const c = centroidOf(shape, z);
      queueLabel(shape.name, c[0], c[1], {align: "center", color: K.muted, font: "500 11px " + FONT, prio: 2});
    }
  }

  function drawPropertyLine(shape, z, hot) {
    path(shape.pts.map(p => P(p.x, p.y, z)), shape.closed);
    ctx.setLineDash([10, 4, 2, 4]);
    ctx.strokeStyle = hot ? K.accent : K.property;
    ctx.lineWidth = hot ? 2.2 : 1.4;
    ctx.stroke();
    ctx.setLineDash([]);
  }

  function drawNeighbor(shape, z, hot) {
    const pts = shape.pts, top = pts.map(p => P(p.x, p.y, z + NEIGHBOR_HEIGHT));
    ctx.fillStyle = K.neighbor;
    if (cam.cosP > 0.04) {
      const sides = pts.map((p, i) => ({p: p, q: pts[(i + 1) % pts.length]}))
        .sort((m, n) => depth((m.p.x + m.q.x) / 2, (m.p.y + m.q.y) / 2) - depth((n.p.x + n.q.x) / 2, (n.p.y + n.q.y) / 2));
      for (const {p, q} of sides) {
        path([P(p.x, p.y, z), P(q.x, q.y, z), P(q.x, q.y, z + NEIGHBOR_HEIGHT), P(p.x, p.y, z + NEIGHBOR_HEIGHT)], true);
        ctx.fill();
      }
    }

    path(top, true);
    ctx.fill();
    ctx.strokeStyle = hot ? K.accent : K.outLine;
    ctx.lineWidth = hot ? 2 : 1;
    ctx.stroke();

    if (shape.name && V.labels !== "off" && cam.zoom > 3) {
      const c = centroidOfPoints(shape.pts), q = P(c.x, c.y, z + NEIGHBOR_HEIGHT);
      queueLabel(shape.name, q[0], q[1], {align: "center", color: K.muted, font: "400 11px " + FONT, prio: 1});
    }
  }

  function drawLandmark(shape, z, hot) {
    const p = shape.pts[0], foot = P(p.x, p.y, z);
    let label = foot;
    if (shape.landmark === "TREE") {
      const r = Math.max(5, 1.4 * cam.zoom), crown = P(p.x, p.y, z + 3.2);
      path([foot, crown]);
      ctx.strokeStyle = K.treeLine;
      ctx.lineWidth = 1.5;
      ctx.stroke();
      ctx.beginPath();
      ctx.arc(crown[0], crown[1], r, 0, Math.PI * 2);
      ctx.fillStyle = K.tree;
      ctx.fill();
      ctx.strokeStyle = hot ? K.accent : K.treeLine;
      ctx.lineWidth = hot ? 2 : 1;
      ctx.stroke();
      label = [crown[0] + r - 5, crown[1]];
    } else {
      const head = P(p.x, p.y, z + 1.6), x = head[0], y = head[1];
      path([foot, head]);
      ctx.strokeStyle = K.outLine;
      ctx.lineWidth = 1.5;
      ctx.stroke();
      ctx.beginPath();
      if (shape.landmark === "GATE") {
        ctx.moveTo(x - 6, y + 5);
        ctx.lineTo(x - 6, y - 2);
        ctx.arc(x, y - 2, 6, Math.PI, 0);
        ctx.lineTo(x + 6, y + 5);
      } else if (shape.landmark === "SIGN") {
        ctx.rect(x - 7, y - 5, 14, 9);
      } else {
        ctx.moveTo(x, y - 6);
        ctx.lineTo(x + 6, y);
        ctx.lineTo(x, y + 6);
        ctx.lineTo(x - 6, y);
        ctx.closePath();
      }
      ctx.fillStyle = K.bg;
      ctx.fill();
      ctx.strokeStyle = hot ? K.accent : K.outLine;
      ctx.lineWidth = hot ? 2.2 : 1.6;
      ctx.stroke();
      label = [x + 4, y];
    }

    if (shape.name && V.labels !== "off" && cam.zoom > 3) {
      queueLabel(shape.name, label[0] + 7, label[1], {color: K.muted, font: "400 11px " + FONT, prio: 1});
    }
  }

  function drawSurroundings(floor, z, side) {
    const active = V.mode === "floor" && floor.id === V.edFloor;
    for (const shape of surroundings(floor)) {
      const flat = shape.kind === "STREET" || shape.kind === "PROPERTY_LINE";
      if (flat !== (side === "ground")) {
        continue;
      }

      const c = centroidOfPoints(shape.pts);
      if (!flat && (depth(c.x, c.y) > 0) !== (side === "front")) {
        continue;
      }

      const hot = hotShape(shape, active);
      if (shape.kind === "STREET") {
        drawStreet(shape, z, hot);
      } else if (shape.kind === "PROPERTY_LINE") {
        drawPropertyLine(shape, z, hot);
      } else if (shape.kind === "NEIGHBOR") {
        drawNeighbor(shape, z, hot);
      } else if (shape.pts.length > 0) {
        drawLandmark(shape, z, hot);
      }
    }
  }

  function drawDoor(floor, shape, z, hot) {
    const [a, b] = shape.pts, width = Math.hypot(b.x - a.x, b.y - a.y);
    if (!(width > 0)) {
      return;
    }

    const ux = (b.x - a.x) / width, uy = (b.y - a.y) / width, mx = (a.x + b.x) / 2, my = (a.y + b.y) / 2;
    const entrance = isEntrance(S, floor, shape), polys = slabs(floor).polys;
    const inside = k => polys.some(poly => pointInPolygon({x: mx - uy * k, y: my + ux * k}, poly));
    const turn = entrance && !inside(0.3) && inside(-0.3) ? -1 : 1, nx = -uy * turn, ny = ux * turn;

    if (cam.cosP > 0.04) {
      path([P(a.x, a.y, z), P(b.x, b.y, z), P(b.x, b.y, z + WALL_HEIGHT), P(a.x, a.y, z + WALL_HEIGHT)], true);
      ctx.fillStyle = K.bg;
      ctx.fill();
    }
    path([P(a.x, a.y, z + WALL_HEIGHT), P(b.x, b.y, z + WALL_HEIGHT)]);
    ctx.strokeStyle = K.bg;
    ctx.lineWidth = 5;
    ctx.stroke();

    const color = hot ? K.accent : K.wall, arc = [];
    for (let i = 0; i <= 10; i++) {
      const angle = i / 10 * Math.PI / 2, along = Math.cos(angle) * width, out = Math.sin(angle) * width;
      arc.push(P(a.x + ux * along + nx * out, a.y + uy * along + ny * out, z));
    }
    ctx.strokeStyle = color;
    ctx.lineWidth = hot ? 2 : 1.2;
    path([P(a.x, a.y, z), arc[10]]);
    ctx.stroke();
    for (const end of [a, b]) {
      path([P(end.x, end.y, z), P(end.x, end.y, z + WALL_HEIGHT)]);
      ctx.stroke();
      path([P(end.x - nx * 0.12, end.y - ny * 0.12, z + WALL_HEIGHT), P(end.x + nx * 0.12, end.y + ny * 0.12, z + WALL_HEIGHT)]);
      ctx.stroke();
    }
    ctx.lineWidth = 1;
    ctx.setLineDash([2, 3]);
    path(arc);
    ctx.stroke();
    ctx.setLineDash([]);

    const size = Math.max(0.45, 8 / cam.zoom);
    if (entrance) {
      const tip = {x: mx - nx * 0.3, y: my - ny * 0.3}, back = {x: tip.x - nx * size, y: tip.y - ny * size};
      path([P(tip.x, tip.y, z), P(back.x + ux * size * 0.6, back.y + uy * size * 0.6, z),
        P(back.x - ux * size * 0.6, back.y - uy * size * 0.6, z)], true);
      ctx.fillStyle = K.accent;
      ctx.fill();
    }

    if (shape.name && V.labels !== "off" && cam.zoom > 5) {
      const away = 0.3 + (entrance ? size : 0) + 11 / cam.zoom, q = P(mx - nx * away, my - ny * away, z);
      queueLabel(shape.name, q[0], q[1], {align: "center", color: K.muted, font: "400 11px " + FONT, prio: 1});
    }
  }

  function drawShaft(shape, z) {
    const pts = shape.pts, b = boundsOf([shape]);
    const corners = pts.length === 4 ? pts : [{x: b.x1, y: b.y1}, {x: b.x2, y: b.y1}, {x: b.x2, y: b.y2}, {x: b.x1, y: b.y2}];
    const alpha = ctx.globalAlpha;
    ctx.globalAlpha = alpha * 0.7;
    ctx.strokeStyle = shape.kind === "RISER" ? K.link : K.outLine;
    ctx.lineWidth = 1;
    path([P(corners[0].x, corners[0].y, z), P(corners[2].x, corners[2].y, z)]);
    ctx.stroke();
    if (shape.kind === "ELEVATOR") {
      path([P(corners[1].x, corners[1].y, z), P(corners[3].x, corners[3].y, z)]);
      ctx.stroke();
    }
    ctx.globalAlpha = alpha;
  }

  function drawStructure(floor, z, shell) {
    const active = V.mode === "floor" && floor.id === V.edFloor, alpha = ctx.globalAlpha;
    const sl = slabs(floor), selFloor = isSel("floor", floor.id), floorShapes = shapes(floor);
    const hotFloor = selFloor || isHov("floor", floor.id);
    if (alpha < 0.01) {
      ctx.globalAlpha = hotFloor ? Math.max(shell, 1 - cam.t) : shell;
      ctx.strokeStyle = hotFloor ? K.accent : K.slabLine;
      ctx.lineWidth = 1;
      ctx.setLineDash(sl.placeholder ? [5, 4] : []);
      for (const poly of sl.polys) {
        path(poly.map(p => P(p.x, p.y, z)), true);
        ctx.stroke();
      }
      ctx.setLineDash([]);

      ctx.globalAlpha = shell * 0.7;
      ["ground", "back", "front"].forEach(side => drawSurroundings(floor, z, side));
      ctx.globalAlpha = alpha;
      return;
    }

    drawSurroundings(floor, z, "ground");

    for (const s of floorShapes) {
      if (s.kind !== "OUTDOOR" || !s.closed) {
        continue;
      }

      const use = OUTDOOR_TYPES[s.use] || OUTDOOR_TYPES.OTHER, pts = s.pts.map(p => P(p.x, p.y, z));
      const selected = active && isSel("shape", s.id);
      path(pts, true);
      ctx.globalAlpha = alpha * (0.45 + 0.55 * cam.t);
      ctx.fillStyle = K[use.tone];
      ctx.fill();
      ctx.globalAlpha = alpha;
      if (active && (selected || isHov("shape", s.id))) {
        ctx.fillStyle = K.roomHot;
        ctx.fill();
      }
      if (s.use === "PARKING_LOT") {
        drawStalls(s, pts, z);
      }
      for (let k = 0; k < pts.length; k++) {
        const hot = active && hotSegment(s, k, selected);
        if (use.ground && !hot) {
          ctx.setLineDash([6, 4]);
        }
        path([pts[k], pts[(k + 1) % pts.length]]);
        ctx.strokeStyle = selected || hot || hotFloor ? K.accent : K.outLine;
        ctx.lineWidth = hot ? 2.8 : selected ? 1.8 : 1.2;
        ctx.stroke();
        ctx.setLineDash([]);
      }
    }

    drawSurroundings(floor, z, "back");

    const plateAlpha = sl.placeholder ? alpha * (1 - cam.t) : alpha;
    for (const poly of (plateAlpha > 0.01 ? sl.polys : [])) {
      path(poly.map(p => P(p.x, p.y, z)), true);
      ctx.globalAlpha = plateAlpha * (1 - 0.8 * cam.t);
      ctx.fillStyle = (floor.id === V.cur && V.mode === "building") ? K.slabCur : K.slab;
      ctx.fill();
      ctx.globalAlpha = plateAlpha;
      if (sl.placeholder) {
        ctx.setLineDash([5, 4]);
      }
      ctx.strokeStyle = hotFloor ? K.accent : K.slabLine;
      ctx.lineWidth = selFloor ? 2 : 1;
      ctx.stroke();
      ctx.setLineDash([]);
    }
    ctx.globalAlpha = alpha;

    for (const s of floorShapes) {
      if (shapeKind(s).solid && shapeKind(s).area && s.closed) {
        const color = s.kind === "ROOM" ? roomColor(s) : s.kind === "RISER" ? K.link : null;
        const striped = Boolean(color && s.kind === "ROOM" && V.overlay);
        path(s.pts.map(p => P(p.x, p.y, z)), true);
        ctx.fillStyle = color && !striped ? tint(color, K === PALETTES.dark ? 0.24 : 0.17) : K.room;
        ctx.fill();
        if (striped) {
          drawStripes(s, z, color);
        }
        if ((isSel("shape", s.id) || isHov("shape", s.id)) && active) {
          ctx.fillStyle = K.roomHot;
          ctx.fill();
        }
        if (s.kind === "STAIRCASE") {
          drawTreads(s, z);
        } else if (s.kind === "ELEVATOR" || s.kind === "RISER") {
          drawShaft(s, z);
        }
      }
    }

    const walls = [];
    for (const s of floorShapes) {
      if (!shapeKind(s).solid) {
        continue;
      }

      const selected = active && isSel("shape", s.id);
      for (let k = 0; k < segmentCount(s); k++) {
        const p = s.pts[k], q = s.pts[(k + 1) % s.pts.length];
        walls.push({d: depth((p.x + q.x) / 2, (p.y + q.y) / 2), s: s, k: k, p: p, q: q, selected: selected});
      }
    }
    walls.sort((p, q) => p.d - q.d);
    for (const {s, k, p, q, selected} of walls) {
      const p1 = P(p.x, p.y, z), p2 = P(q.x, q.y, z), p3 = P(q.x, q.y, z + WALL_HEIGHT), p4 = P(p.x, p.y, z + WALL_HEIGHT);
      if (cam.cosP > 0.04) {
        path([p1, p2, p3, p4], true);
        ctx.fillStyle = K.wallFill;
        ctx.fill();
      }

      const hot = active && hotSegment(s, k, selected);
      path([p4, p3]);
      ctx.lineCap = "round";
      ctx.strokeStyle = selected || hot ? K.accent : K.wall;
      ctx.lineWidth = (s.kind === "OUTLINE" ? 2 : 1.2) + (hot ? 1.6 : selected ? 0.6 : 0);
      ctx.stroke();
      ctx.lineCap = "butt";
    }

    floorShapes.filter(s => s.kind === "DOOR" && s.pts.length === 2).forEach(s => drawDoor(floor, s, z, hotShape(s, active)));
    drawSurroundings(floor, z, "front");

    if (V.labels === "off") {
      return;
    }

    const all = V.labels === "all" && V.mode === "building";
    const roomNames = cam.zoom > 5 && (active || (all && floor.id === V.cur));
    for (const s of floorShapes) {
      if (!s.closed || !s.name || shapeKind(s).surroundings) {
        continue;
      }

      const shown = shapeKind(s).solid
        ? roomNames
        : s.kind === "OUTDOOR" && cam.zoom > 3 && (active || (all && (s.use !== "BALCONY" || floor.id === V.cur)));
      if (shown) {
        const c = centroidOf(s, z);
        queueLabel(s.name, c[0], c[1], {align: "center", color: K.muted, font: "400 11px " + FONT, prio: 1});
      }
    }
  }

  function drawNetwork(floor, i, z, linkPaths, through) {
    const active = V.mode === "floor" && floor.id === V.edFloor, allLabels = active || V.labels === "all";
    const alpha = ctx.globalAlpha, drawn = new Set(), k = through ? THROUGH * (1 - cam.t) : 1;
    if (V.layers.links) {
      for (const {link, pts} of linkPaths) {
        const on = Boolean(lit && lit.links.has(link.id));
        if (through && !on) {
          continue;
        }
        ctx.globalAlpha = emphasis(on, alpha) * k;

        const stroke = run => {
          const key = run.join();
          if (ctx.globalAlpha > 0.99 || !drawn.has(key)) {
            drawn.add(key);
            strokeLink(run, link);
          }
        };

        let run = [];
        for (const pt of pts) {
          if (pt.fi === i) {
            run.push(P(pt.x, pt.y, z + cableZ(pt)));
          } else {
            stroke(run);
            run = [];
          }
        }
        stroke(run);
      }

      ctx.globalAlpha = alpha;
      if (V.layers.infra && !through) {
        S.devices.filter(d => d.type === "ISP_HANDOFF" && d.floor === floor.id).forEach(d => drawHandoffExit(d, floor, z));
      }
    }

    const items = [];
    if (V.layers.infra) {
      for (const device of S.devices) {
        if (device.floor !== floor.id) {
          continue;
        }

        const at = devAt(device), listed = cam.t > 0.5, linked = Boolean(lit && lit.devices.has(device.id));
        const origin = isSel("device", device.id) || isHov("device", device.id);
        if (through && !linked && !origin) {
          continue;
        }

        items.push({d: depth(device.x, device.y) - at.index * 1e-6, fn: () => {
          ctx.globalAlpha = emphasis(linked || origin, alpha, 0.4) * k;
          const hot = origin || (linked && ctx.globalAlpha > 0.3);
          drawDevice(device, z, linked);
          if (through) {
            return;
          }

          const p = P(at.x, at.y, z + (listed || hot ? at.base + at.h : at.top));
          const half = at.hw * cam.zoom + 2;
          if (ctx.globalAlpha > 0.3) {
            labelObstacles.push({x: p[0] - half, y: p[1] - half, w: 2 * half, h: 2 * half});
          }

          if (hot || (V.labels !== "off" && (listed || at.index === 0))) {
            const more = !listed && !hot && at.count > 1 ? " +" + (at.count - 1) : "", low = at.stacked ? 0 : cam.t;
            queueLabel(device.name + more, p[0] + at.hw * cam.zoom + 7, p[1] - 1 + 12 * low, {
              font: "500 11px " + MONO, prio: 3, force: hot, plate: hot, color: lit && !linked ? K.muted : K.text
            });
          }
          ctx.globalAlpha = alpha;
        }});
      }
    }

    if (V.layers.taps) {
      for (const tap of S.taps) {
        for (const spot of tapSpots(tap)) {
          if (spot.fi !== i) {
            continue;
          }

          if (spot.kind !== "position" && (!V.layers.infra || (spot.kind === "inline" && !V.layers.links))) {
            continue;
          }

          const hot = isSel("tap", tap.id) || isHov("tap", tap.id);
          if (through && !hot && !tapStandsOut(tap)) {
            continue;
          }

          const readings = V.overlay && V.overlay.taps ? V.overlay.taps : null, reading = readings ? readings[tap.id] : null;
          items.push({d: depth(spot.x, spot.y) + 0.04, fn: () => {
            ctx.globalAlpha = emphasis(hot || tapStandsOut(tap), alpha, 0.4) * k * (readings && !reading && !hot ? 0.35 : 1);
            const head = drawTap(tap, spot, z);
            if (through) {
              return;
            }

            if (reading && reading.strongest) {
              ctx.beginPath();
              ctx.arc(head[0], head[1], 9.5, 0, Math.PI * 2);
              ctx.strokeStyle = tap.online ? K.tap : K.off;
              ctx.lineWidth = 2;
              ctx.stroke();
            }

            if (ctx.globalAlpha > 0.3) {
              labelObstacles.push({x: head[0] - 8, y: head[1] - 8, w: 16, h: 16});
            }
            const named = V.labels !== "off" && (allLabels || reading);
            if (named || hot || reading) {
              queueLabel([named || hot ? tap.name : null, reading ? reading.note : null].filter(Boolean).join("  "),
                head[0] + (reading && reading.strongest ? 15 : 11), head[1] - 1, {
                  font: (reading && reading.strongest ? "600" : "400") + " 10.5px " + MONO, color: tap.online ? K.text : K.off,
                  prio: 2, force: hot || Boolean(reading), plate: Boolean(reading),
                  tail: reading && K.signal[reading.level] ? {length: reading.note.length, color: K.signal[reading.level]} : null
                });
            }
            ctx.globalAlpha = alpha;
          }});
        }
      }
    }

    items.sort((p, q) => p.d - q.d);
    for (const item of items) {
      item.fn();
    }

    ctx.globalAlpha = alpha;
    if (active && lit && cam.t > 0.5) {
      linkPaths.filter(o => lit.links.has(o.link.id)).forEach(o => labelOtherFloor(o, i, z));
    }
  }

  function labelOtherFloor({link, pts}, i, z) {
    const ends = [deviceById(S, link.a), deviceById(S, link.b)], floors = ends.map(d => floorIndex(S, d.floor));
    if (floors[0] === floors[1] || !floors.includes(i)) {
      return;
    }

    const here = ends[floors[0] === i ? 0 : 1], there = ends[floors[0] === i ? 1 : 0], up = floorIndex(S, there.floor) > i;
    const run = pts.filter(p => p.fi === i), leaves = up ? run[run.length - 1] : run[0], at = devAt(here);
    const from = up && run.length > 1 ? run[run.length - 2] : null;
    const atDevice = Math.abs(leaves.x - at.x) < 0.01 && Math.abs(leaves.y - at.y) < 0.01;
    const left = atDevice || Boolean(from && from.x > leaves.x + 0.01), gap = atDevice ? at.hw * cam.zoom + 7 : 9;
    const p = P(leaves.x, leaves.y, z + CABLE_ELEVATION);
    queueLabel((up ? "\u2191 " : "\u2193 ") + there.name + " (" + floorTitle(S.floors[floorIndex(S, there.floor)]) + ")",
      p[0] + (left ? -gap : gap), p[1] - 1 + (atDevice ? 12 : 0), {font: "500 11px " + MONO, prio: 3, force: true, plate: true, align: left ? "right" : "left"});
  }

  function drawFloorOverlay(floor, z) {
    for (const s of shapes(floor)) {
      const selected = isSel("shape", s.id);
      const centroid = s.closed ? centroidOf(s, z) : null;
      for (let k = 0; k < segmentCount(s); k++) {
        const hov = V.hover && V.hover.type === "seg" && V.hover.id === s.id && V.hover.seg === k;
        if (V.dims || selected || hov || (s.kind === "OUTLINE" && !fixedLayout)) {
          dimensionLabel(s.pts[k], s.pts[(k + 1) % s.pts.length], z, centroid, s.id, k, hov || (selected && V.sel.seg === k));
        }
      }

      if (selected && V.tool === "select" && canEdit && s.kind !== "DOOR") {
        for (const [i, p] of s.pts.entries()) {
          const q = P(p.x, p.y, z), size = V.sel.corner === i ? 5 : 3.5;
          ctx.fillStyle = V.sel.corner === i ? K.accent : K.handle;
          ctx.strokeStyle = K.accent;
          ctx.lineWidth = 1.5;
          ctx.beginPath();
          ctx.rect(q[0] - size, q[1] - size, size * 2, size * 2);
          ctx.fill();
          ctx.stroke();
        }
      }
    }
  }

  const likelihoodImages = new WeakMap();
  function likelihoodImage(likelihood) {
    const cached = likelihoodImages.get(likelihood);
    if (cached && cached.heat === K.heat) {
      return cached;
    }

    const size = likelihood.cellSize, pad = 2;
    let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
    for (const cell of likelihood.cells) {
      minX = Math.min(minX, cell[0]);
      minY = Math.min(minY, cell[1]);
      maxX = Math.max(maxX, cell[0]);
      maxY = Math.max(maxY, cell[1]);
    }

    const columns = Math.round((maxX - minX) / size) + 1 + pad * 2, rows = Math.round((maxY - minY) / size) + 1 + pad * 2;
    let values = new Float32Array(columns * rows);
    for (const cell of likelihood.cells) {
      values[(Math.round((cell[1] - minY) / size) + pad) * columns + Math.round((cell[0] - minX) / size) + pad] = cell[2];
    }

    const fade = Math.max(2, Math.round(Math.min(columns, rows) * 0.15));
    for (let row = 0; row < rows; row++) {
      for (let column = 0; column < columns; column++) {
        const edge = Math.min(column, row, columns - 1 - column, rows - 1 - row) - pad + 1;
        const k = clamp(edge / fade, 0, 1);
        values[row * columns + column] *= k * k * (3 - 2 * k);
      }
    }

    for (let pass = 0; pass < 1; pass++) {
      const smooth = new Float32Array(columns * rows);
      for (let row = 0; row < rows; row++) {
        for (let column = 0; column < columns; column++) {
          let sum = 0, weights = 0;
          for (let dr = -1; dr <= 1; dr++) {
            for (let dc = -1; dc <= 1; dc++) {
              const r = row + dr, c = column + dc, weight = (2 - Math.abs(dr)) * (2 - Math.abs(dc));
              if (r >= 0 && r < rows && c >= 0 && c < columns) {
                sum += values[r * columns + c] * weight;
              }
              weights += weight;
            }
          }
          smooth[row * columns + column] = sum / weights;
        }
      }
      values = smooth;
    }

    const canvasOfCells = document.createElement("canvas");
    canvasOfCells.width = columns;
    canvasOfCells.height = rows;
    const context = canvasOfCells.getContext("2d"), pixels = context.createImageData(columns, rows);
    const rgb = K.heat.split(",").map(Number);
    for (let i = 0; i < values.length; i++) {
      pixels.data[i * 4] = rgb[0];
      pixels.data[i * 4 + 1] = rgb[1];
      pixels.data[i * 4 + 2] = rgb[2];
      pixels.data[i * 4 + 3] = Math.round(255 * (0.75 * Math.pow(values[i], 1.8) + 0.1 * Math.pow(values[i], 0.4)));
    }
    context.putImageData(pixels, 0, 0);

    // The center of the first cell is the center of the pixel behind the padding.
    const made = {canvas: canvasOfCells, heat: K.heat, x: minX - (pad + 0.5) * size, y: minY - (pad + 0.5) * size};
    likelihoodImages.set(likelihood, made);
    return made;
  }

  function drawOverlay(floor, z, alpha) {
    const o = V.overlay;
    if (!o || alpha < 0.02) {
      return;
    }

    const likelihood = o.likelihood ? o.likelihood[floor.id] : null;
    const image = likelihood && likelihood.cells.length > 0 ? likelihoodImage(likelihood) : null;
    if (image) {
      const origin = P(image.x, image.y, z), right = P(image.x + likelihood.cellSize, image.y, z);
      const down = P(image.x, image.y + likelihood.cellSize, z);
      ctx.save();
      ctx.transform(right[0] - origin[0], right[1] - origin[1], down[0] - origin[0], down[1] - origin[1], origin[0], origin[1]);
      ctx.globalAlpha = alpha;
      ctx.imageSmoothingEnabled = true;
      ctx.imageSmoothingQuality = "high";
      ctx.drawImage(image.canvas, 0, 0);
      ctx.restore();
    }

    const track = (o.track || []).filter(stay => typeof o.trackUntil !== "number" || stay.from <= o.trackUntil);
    if (track.length > 1) {
      const heat = "rgb(" + K.heat + ")", strength = i => alpha * (0.7 + 0.3 * i / (track.length - 1));
      track.forEach((stay, i) => {
        const next = track[i + 1];
        if (!next || stay.floor !== floor.id || next.floor !== floor.id) {
          return;
        }

        const a = P(stay.x, stay.y, z), b = P(next.x, next.y, z), length = Math.hypot(b[0] - a[0], b[1] - a[1]);
        if (length < 20) {
          return;
        }

        const dx = (b[0] - a[0]) / length, dy = (b[1] - a[1]) / length;
        const line = [[a[0] + dx * 8, a[1] + dy * 8], [b[0] - dx * 8, b[1] - dy * 8]];
        ctx.globalAlpha = strength(i + 1);
        ctx.lineCap = "round";
        path(line);
        ctx.strokeStyle = K.bg;
        ctx.lineWidth = 5.5;
        ctx.stroke();
        ctx.strokeStyle = heat;
        ctx.lineWidth = 2.5;
        ctx.stroke();
        ctx.lineCap = "butt";

        const heads = Math.max(1, Math.floor((length - 16) / 90));
        for (let k = 1; k <= heads; k++) {
          const s = 8 + (length - 16) * k / (heads + 1), mx = a[0] + dx * s, my = a[1] + dy * s;
          path([[mx + dx * 7, my + dy * 7], [mx - dx * 5 - dy * 6, my - dy * 5 + dx * 6], [mx - dx * 2, my - dy * 2],
            [mx - dx * 5 + dy * 6, my - dy * 5 - dx * 6]], true);
          ctx.strokeStyle = K.bg;
          ctx.lineWidth = 2;
          ctx.stroke();
          ctx.fillStyle = heat;
          ctx.fill();
        }
      });

      track.forEach((stay, i) => {
        if (stay.floor !== floor.id) {
          return;
        }

        const at = P(stay.x, stay.y, z), last = i === track.length - 1;
        ctx.globalAlpha = strength(i);
        ctx.beginPath();
        ctx.arc(at[0], at[1], 5, 0, Math.PI * 2);
        ctx.strokeStyle = K.bg;
        ctx.lineWidth = 5;
        ctx.stroke();
        ctx.fillStyle = K.bg;
        ctx.fill();
        ctx.strokeStyle = heat;
        ctx.lineWidth = 2.5;
        ctx.stroke();
        if (stay.label && alpha > 0.5) {
          queueLabel(stay.label, at[0] + 11, at[1] + 13, {font: (last ? "600" : "500") + " 10.5px " + MONO,
            color: K.text, prio: 2, force: last || track.length <= 6, plate: true});
        }
      });
    }

    const p = o.position && o.position.floor === floor.id ? o.position : null;
    if (!p) {
      return;
    }

    ctx.globalAlpha = alpha;
    ctx.strokeStyle = "rgb(" + K.heat + ")";
    ctx.fillStyle = "rgb(" + K.heat + ")";

    const marked = !p.directionOnly;
    if (marked) {
      const ring = [];
      for (let k = 0; k < 64; k++) {
        const angle = k / 64 * Math.PI * 2;
        ring.push(P(p.x + Math.cos(angle) * p.accuracy, p.y + Math.sin(angle) * p.accuracy, z));
      }

      path(ring, true);
      ctx.setLineDash([5, 4]);
      ctx.lineWidth = 1.5;
      ctx.stroke();
      ctx.setLineDash([]);
    }

    if (!marked && typeof p.direction === "number") {
      const angle = p.direction * Math.PI / 180, ux = Math.sin(angle), uy = -Math.cos(angle), meters = 1 / cam.zoom;
      const length = Math.max(8, 2 * p.accuracy, ARROW_LENGTH * meters) / meters;
      const at = (s, side = 0) => P(p.x + ux * (p.accuracy + s * meters) - uy * side * meters,
        p.y + uy * (p.accuracy + s * meters) + ux * side * meters, z);
      const tip = at(0), tail = at(length), time = reducedMotion ? 0 : performance.now();
      const line = ctx.createLinearGradient(tail[0], tail[1], tip[0], tip[1]);
      line.addColorStop(0, "rgba(" + K.heat + ",0.1)");
      line.addColorStop(1, "rgba(" + K.heat + ",0.5)");
      path([tail, at(13)]);
      ctx.strokeStyle = line;
      ctx.lineWidth = 1;
      ctx.stroke();

      const first = 28, step = 15, last = length - 6;
      ctx.strokeStyle = "rgb(" + K.heat + ")";
      ctx.lineWidth = 2;
      for (let s = last - (time / 55) % step; s > first - step; s -= step) {
        const ends = Math.min(1, (s - first + step) / step, (last - s) / step);
        if (ends > 0) {
          ctx.globalAlpha = alpha * ends * (0.25 + 0.75 * Math.pow(1 - (s - first) / (last - first), 1.4));
          path([at(s + 7, 7), at(s), at(s + 7, -7)]);
          ctx.stroke();
        }
      }

      ctx.globalAlpha = alpha;
      path([tip, at(19, 8), at(13), at(19, -8)], true);
      ctx.strokeStyle = K.bg;
      ctx.lineWidth = 2.5;
      ctx.stroke();
      ctx.fillStyle = "rgb(" + K.heat + ")";
      ctx.fill();
      if (p.callout && alpha > 0.5) {
        const along = Math.hypot(tip[0] - tail[0], tip[1] - tail[1]) || 1;
        callouts.push({...p.callout, x: tail[0], y: tail[1], dx: (tip[0] - tail[0]) / along, dy: (tip[1] - tail[1]) / along,
          length: along, alpha: alpha, color: "rgb(" + K.heat + ")", pulse: reducedMotion ? 1 : 0.6 + 0.4 * Math.cos(time / 380)});
      }
      motion = !reducedMotion;
    }

    if (marked) {
      const center = P(p.x, p.y, z);
      ctx.beginPath();
      ctx.arc(center[0], center[1], 6, 0, Math.PI * 2);
      ctx.fill();
      ctx.strokeStyle = K.bg;
      ctx.lineWidth = 2;
      ctx.stroke();
      if (p.label && alpha > 0.5) {
        queueLabel(p.label, center[0] + 11, center[1] - 1, {font: "600 11px " + FONT, color: K.text, prio: 3, force: true, plate: true});
      }
    }
  }

  function drawDraft(z) {
    const d = V.draft, m = V.mouse;
    if (d && d.kind === "rect") {
      const r = [{x: d.a.x, y: d.a.y}, {x: d.b.x, y: d.a.y}, {x: d.b.x, y: d.b.y}, {x: d.a.x, y: d.b.y}];
      const c = P((d.a.x + d.b.x) / 2, (d.a.y + d.b.y) / 2, z);
      path(r.map(p => P(p.x, p.y, z)), true);
      ctx.fillStyle = K.roomHot;
      ctx.fill();
      ctx.strokeStyle = K.accent;
      ctx.lineWidth = 1.6;
      ctx.stroke();
      dimensionLabel(r[0], r[1], z, c, null, 0, true);
      dimensionLabel(r[1], r[2], z, c, null, 0, true);
    } else if (d) {
      const pts = d.pts.map(p => P(p.x, p.y, z)), last = d.pts[d.pts.length - 1];
      const cursor = m ? draftPoint(m) : null;
      if (cursor) {
        pts.push(P(cursor.x, cursor.y, z));
      }
      path(pts);
      ctx.strokeStyle = K.accent;
      ctx.lineWidth = 1.8;
      ctx.stroke();
      for (let i = 1; i < d.pts.length; i++) {
        dimensionLabel(d.pts[i - 1], d.pts[i], z, null, null, 0, false);
      }
      if (cursor && Math.hypot(cursor.x - last.x, cursor.y - last.y) > 0.01) {
        dimensionLabel(last, cursor, z, null, null, 0, true);
      }
      d.pts.forEach((p, i) => {
        const q = P(p.x, p.y, z);
        ctx.beginPath();
        ctx.arc(q[0], q[1], i === 0 ? 5 : 3, 0, Math.PI * 2);
        ctx.fillStyle = i === 0 ? K.bg : K.accent;
        ctx.fill();
        ctx.strokeStyle = K.accent;
        ctx.lineWidth = 1.5;
        ctx.stroke();
      });
    }

    if (V.linkFrom && m) {
      const a = deviceById(S, V.linkFrom), fi = a ? floorIndex(S, a.floor) : -1;
      if (fi >= 0) {
        const p = P(a.x, a.y, cam.Zs[fi] + CABLE_ELEVATION);
        ctx.setLineDash([5, 4]);
        path([p, [m.x, m.y]]);
        ctx.strokeStyle = K.link;
        ctx.lineWidth = 2;
        ctx.stroke();
        ctx.setLineDash([]);
      }
    }
  }

  function drawFloorLabels(alpha) {
    if (alpha <= 0.01 || S.floors.length === 0) {
      return;
    }

    const rows = S.floors.map((floor, i) => {
      let best = null;
      const own = slabs(floor).polys;
      for (const poly of (own.length ? own : plates(floor))) {
        for (const p of poly) {
          const q = P(p.x, p.y, cam.Zs[i]);
          if (!best || q[0] < best[0]) {
            best = q;
          }
        }
      }
      return {floor: floor, i: i, p: best};
    }).filter(r => r.p);

    const gap = rows.length > 1 ? Math.abs(rows[1].p[1] - rows[0].p[1]) : 99;
    const every = gap < 13 ? Math.ceil(13 / Math.max(1, gap)) : 1;
    for (const r of rows) {
      const current = r.floor.id === V.cur;
      if (every > 1 && !current && r.i % every !== 0 && r.i !== S.floors.length - 1) {
        continue;
      }

      ctx.globalAlpha = alpha * Math.max(0.35, alphas[r.i] || 0);
      const x = r.p[0] - 12, twoLines = gap >= 27 && r.floor.name;
      text(floorTitle(r.floor), x, r.p[1] - (twoLines ? 6 : 0), {
        align: "right", font: "600 12px " + FONT, color: current ? K.accent : K.text
      });
      if (twoLines) {
        text(r.floor.name, x, r.p[1] + 8, {align: "right", font: "400 11px " + FONT, color: K.muted});
      }
    }
    ctx.globalAlpha = 1;
  }

  function drawScale() {
    const options = V.units === "m" ? [1, 2, 5, 10, 20, 50, 100] : [5, 10, 25, 50, 100, 250];
    const unit = V.units === "m" ? 1 : FEET;
    let n = options[0];
    for (const o of options) {
      if (o * unit * cam.zoom <= 120) {
        n = o;
      }
    }

    const w = n * unit * cam.zoom, x = W - 16 - w, y = H - 16;
    ctx.strokeStyle = K.muted;
    ctx.lineWidth = 1.2;
    path([[x, y - 5], [x, y], [x + w, y], [x + w, y - 5]]);
    ctx.stroke();
    text(n + (V.units === "m" ? " m" : " ft"), x + w / 2, y - 9, {align: "center", font: "400 10.5px " + MONO, color: K.muted});
  }

  function render() {
    const renderStarted = performance.now();
    if (destroyed) {
      return;
    }

    lit = spotlight();
    K = Store.get("dark_mode") ? PALETTES.dark : PALETTES.light;
    cam = camera();
    keepUp();
    labelHits = [];
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    ctx.globalAlpha = 1;
    ctx.fillStyle = K.bg;
    ctx.fillRect(0, 0, W, H);

    const t = cam.t, ci = V.cur ? floorIndex(S, V.cur) : -1, ei = cam.ei, Zs = cam.Zs;
    const reduced = i => V.peel && ci >= 0 && i !== ci;
    const blend = (building, floorView) => building + (floorView - building) * t;
    const inFloorView = i => i === ei ? 1 : (V.ghost && i === ei - 1 ? 0.17 : 0);
    alphas = S.floors.map((f, i) => blend(reduced(i) ? 0 : 1, inFloorView(i)));
    shells = S.floors.map((f, i) => blend(reduced(i) ? 0.55 : 1, inFloorView(i)));
    networkAlphas = S.floors.map((f, i) => blend(reduced(i) ? 0.25 : 1, i === ei ? 1 : 0));

    if (t > 0.5 && ei >= 0) {
      drawGrid(Zs[ei], (t - 0.5) * 2);
    }

    const linkPaths = S.links.map(link => ({link: link, pts: shownPath(link)})).filter(o => o.pts);
    if (lit) {
      linkPaths.sort((p, q) => (lit.links.has(p.link.id) ? 1 : 0) - (lit.links.has(q.link.id) ? 1 : 0));
    }

    const structure = i => {
      if (Math.max(alphas[i], shells[i]) >= 0.01) {
        ctx.globalAlpha = alphas[i];
        drawStructure(S.floors[i], Zs[i], shells[i]);
        drawOverlay(S.floors[i], Zs[i], Math.max(alphas[i], shells[i] * 0.6));
      }
    };

    const risers = (i, through) => {
      const alpha = i > 0 ? Math.min(networkAlphas[i - 1], networkAlphas[i]) : 0;
      if (!V.layers.links || alpha <= 0.01) {
        return;
      }

      const drawn = new Set();
      for (const {link, pts} of linkPaths) {
        const on = Boolean(lit && lit.links.has(link.id));
        ctx.globalAlpha = emphasis(on, alpha) * (through ? THROUGH * (1 - t) : 1);
        for (let k = 1; k < pts.length && (on || !through); k++) {
          const p = pts[k - 1], q = pts[k];
          if (p.fi !== q.fi && p.fi < i && q.fi >= i && (ctx.globalAlpha > 0.99 || !drawn.has(p.x + "," + p.y))) {
            drawn.add(p.x + "," + p.y);
            strokeLink([P(p.x, p.y, Zs[i - 1] + CABLE_ELEVATION), P(p.x, p.y, Zs[i] + CABLE_ELEVATION)], link);
          }
        }
      }
    };

    const network = (i, through) => {
      if (networkAlphas[i] >= 0.01) {
        ctx.globalAlpha = networkAlphas[i];
        drawNetwork(S.floors[i], i, Zs[i], linkPaths, through);
      }
    };

    const focus = S.floors.some((f, i) => reduced(i)) ? ci : -1, indexes = S.floors.map((f, i) => i);
    const below = indexes.filter(i => i < focus), others = indexes.filter(i => i >= focus);
    const under = through => below.forEach(i => {
      risers(i, through);
      network(i, through);
      if (i === focus - 1) {
        risers(focus, through);
      }
    });

    below.forEach(structure);
    under(false);
    others.forEach(structure);

    ctx.globalAlpha = 1;
    if (t < 0.99) {
      under(true);
    }
    others.forEach(i => {
      if (i !== focus) {
        risers(i, false);
      }
      network(i, false);
    });

    ctx.globalAlpha = 1;
    if (V.mode === "floor" && ei >= 0 && t > 0.9) {
      drawFloorOverlay(S.floors[ei], Zs[ei]);
    }
    flushLabels();
    if (motion) {
      motion = false;
      clearTimeout(motionTimer);
      if (inSight) {
        motionTimer = setTimeout(draw, Math.max(33, Math.min(1000, (performance.now() - renderStarted) * 8)));
      }
    }
    drawDraft(V.mode === "floor" && ei >= 0 ? Zs[ei] : 0);
    drawFloorLabels(1 - Math.min(1, t * 2));
    drawScale();
    drawCompass();
    drawNotice();
  }

  function drawNotice() {
    const notice = V.overlay ? V.overlay.notice : null;
    if (!notice) {
      return;
    }

    const titleFont = "600 20px " + FONT, detailFont = "400 13px " + FONT;
    ctx.font = titleFont;
    let w = ctx.measureText(notice.title).width;
    ctx.font = detailFont;
    w = Math.min(W - 32, Math.max(w, ctx.measureText(notice.detail).width) + 56);
    const h = 78, x = Math.round((W - w) / 2), y = Math.round(H * 0.4 - h / 2);

    ctx.globalAlpha = 0.94;
    ctx.beginPath();
    ctx.roundRect(x, y, w, h, 6);
    ctx.fillStyle = K.bg;
    ctx.fill();
    ctx.globalAlpha = 1;
    ctx.strokeStyle = K.signal.ok;
    ctx.lineWidth = 2;
    ctx.stroke();
    text(notice.title, W / 2, y + 30, {align: "center", font: titleFont, color: K.text, halo: false});
    text(notice.detail, W / 2, y + 55, {align: "center", font: detailFont, color: K.muted, halo: false});
  }

  function drawCompass() {
    const angle = north() * Math.PI / 180, z = cam.Zs[Math.max(0, cam.ei)] || 0;
    const from = P(V.cx, V.cy, z), to = P(V.cx + Math.sin(angle), V.cy - Math.cos(angle), z);
    const length = Math.hypot(to[0] - from[0], to[1] - from[1]) || 1, dx = (to[0] - from[0]) / length, dy = (to[1] - from[1]) / length;
    const {x, y, r} = COMPASS, hot = isSel("compass", "north") || isHov("compass", "north");
    ctx.globalAlpha = 1;
    ctx.beginPath();
    ctx.arc(x, y, r, 0, Math.PI * 2);
    ctx.fillStyle = K.bg;
    ctx.fill();
    ctx.strokeStyle = hot ? K.accent : K.slabLine;
    ctx.lineWidth = hot ? 2 : 1;
    ctx.stroke();

    const tip = [x + dx * (r - 4), y + dy * (r - 4)], tail = [x - dx * (r - 6), y - dy * (r - 6)];
    path([tip, [x - dy * 4.5, y + dx * 4.5], [x + dy * 4.5, y - dx * 4.5]], true);
    ctx.fillStyle = K.accent;
    ctx.fill();
    path([[x - dy * 4.5, y + dx * 4.5], tail, [x + dy * 4.5, y - dx * 4.5]], true);
    ctx.fillStyle = K.muted;
    ctx.fill();
    text("N", x + dx * (r + 9), y + dy * (r + 9), {align: "center", font: "600 11px " + FONT, color: hot ? K.accent : K.text});
  }

  function drawOn(target, scale) {
    const own = ctx, ownScale = dpr;
    ctx = target;
    dpr = scale;
    try {
      render();
    } finally {
      ctx = own;
      dpr = ownScale;
    }
  }

  function draw() {
    if (!frame && !destroyed) {
      frame = requestAnimationFrame(() => { frame = 0; render(); });
    }
  }

  function animate() {
    if (destroyed) {
      return;
    }

    const target = V.mode === "floor" ? 1 : 0;
    if (reducedMotion || Math.abs(V.ed - target) < 0.002) {
      V.ed = target;
      render();
      return;
    }

    const now = performance.now(), dt = Math.min(50, now - lastFrameAt || 16);
    lastFrameAt = now;
    V.ed = clamp(V.ed + Math.sign(target - V.ed) * dt / 450, 0, 1);
    render();
    requestAnimationFrame(animate);
  }

  function distanceToSegment(m, a, b) {
    const dx = b[0] - a[0], dy = b[1] - a[1], l2 = dx * dx + dy * dy;
    const t = l2 ? clamp(((m.x - a[0]) * dx + (m.y - a[1]) * dy) / l2, 0, 1) : 0;
    return Math.hypot(m.x - a[0] - t * dx, m.y - a[1] - t * dy);
  }

  function hit(m) {
    keepUp();
    const Zs = cam.Zs, floorView = V.mode === "floor", visible = i => networkAlphas[i] > 0.1;
    let best = null, closest = 1e9;

    if (!fixedLayout && Math.hypot(m.x - COMPASS.x, m.y - COMPASS.y) < COMPASS.r + 5) {
      return {type: "compass", id: "north"};
    }

    if (V.layers.taps) {
      for (const tap of S.taps) {
        for (const spot of tapSpots(tap)) {
          if (!visible(spot.fi)) {
            continue;
          }

          const p = P(spot.x, spot.y, Zs[spot.fi] + spot.elev), d = Math.hypot(p[0] - m.x, p[1] - m.y);
          if (d < 11 && d < closest) {
            closest = d;
            best = {type: "tap", id: tap.id, spot: spot.kind};
          }
        }
      }
    }

    if (V.layers.infra) {
      for (const device of S.devices) {
        const fi = floorIndex(S, device.floor);
        if (!visible(fi)) {
          continue;
        }

        const size = devAt(device), p = P(size.x, size.y, Zs[fi] + size.base + size.h / 2);
        const d = Math.hypot(p[0] - m.x, p[1] - m.y);
        if (d < Math.max(11, size.hw * cam.zoom + 3) && d < closest) {
          closest = d;
          best = {type: "device", id: device.id};
        }
      }
    }

    if (best) {
      return best;
    }

    if (V.layers.links) {
      let shortest = 1e9;
      for (const link of S.links) {
        const pts = shownPath(link);
        if (!pts || !(visible(pts[0].fi) || visible(pts[pts.length - 1].fi))) {
          continue;
        }

        const screen = pts.map(p => P(p.x, p.y, Zs[p.fi] + cableZ(p)));
        let d = 1e9;
        for (let k = 1; k < screen.length; k++) {
          d = Math.min(d, distanceToSegment(m, screen[k - 1], screen[k]));
        }

        const length = kept(runCache, link.id, () => cableRun(S, link));
        if (d < 7 && length < shortest) {
          shortest = length;
          best = {type: "link", id: link.id};
        }
      }

      if (best) {
        return best;
      }
    }

    if (floorView) {
      const floor = floorById(S, V.edFloor);
      if (!floor || fixedLayout) {
        return null;
      }

      const under = shapeHits(m);
      return under.length > 0 ? under[0] : null;
    }

    const order = S.floors.map((f, i) => i).reverse(), focus = V.peel && V.cur ? floorIndex(S, V.cur) : -1;
    for (const i of (focus >= 0 ? [focus, ...order.filter(k => k !== focus)] : order)) {
      if (!visible(i)) {
        continue;
      }

      const w = unP(m.x, m.y, Zs[i]);
      if (plates(S.floors[i]).some(poly => pointInPolygon(w, poly))) {
        return {type: "floor", id: S.floors[i].id, w: w};
      }
    }

    return null;
  }

  function shapeHits(m) {
    const floor = floorById(S, V.edFloor);
    if (!floor) {
      return [];
    }

    const z = cam.Zs[cam.ei], w = unP(m.x, m.y, z), found = [];
    for (const s of shapes(floor)) {
      let best = null;
      const take = (rank, d, hit) => {
        if (!best || rank < best.rank || (rank === best.rank && d < best.d)) {
          best = {rank: rank, d: d, hit: hit};
        }
      };

      if (s.kind === "DOOR") {
        const d = s.pts.length === 2 ? distanceToSegment(m, P(s.pts[0].x, s.pts[0].y, z), P(s.pts[1].x, s.pts[1].y, z)) : 99;
        if (d < 7) {
          take(0, d, {type: "shape", id: s.id});
        }
      } else {
        s.pts.forEach((p, i) => {
          const q = P(p.x, p.y, z), d = Math.hypot(q[0] - m.x, q[1] - m.y);
          if (d < 9) {
            take(1, d, s.kind === "LANDMARK" ? {type: "shape", id: s.id} : {type: "vertex", id: s.id, i: i});
          }
        });
        for (let i = 0; i < segmentCount(s); i++) {
          const a = s.pts[i], b = s.pts[(i + 1) % s.pts.length], d = distanceToSegment(m, P(a.x, a.y, z), P(b.x, b.y, z));
          if (d < 7) {
            take(2, d, {type: "seg", id: s.id, seg: i});
          }
        }
        if (shapeKind(s).area && s.closed && pointInPolygon(w, s.pts)) {
          take(3, polygonArea(s.pts), {type: "shape", id: s.id});
        }
      }

      if (best) {
        found.push(best);
      }
    }

    return found.sort((p, q) => p.rank - q.rank || p.d - q.d).map(o => o.hit);
  }

  function nearCorner(m, skip) {
    const floor = floorById(S, V.edFloor), z = cam.Zs[cam.ei] || 0;
    let best = null, closest = 10;
    if (floor) {
      for (const s of shapes(floor)) {
        for (const p of s.pts) {
          if (p === skip) {
            continue;
          }

          const q = P(p.x, p.y, z), d = Math.hypot(q[0] - m.x, q[1] - m.y);
          if (d < closest) {
            closest = d;
            best = p;
          }
        }
      }
    }

    if (V.draft && V.draft.pts && V.draft.pts.length > 2) {
      const p = V.draft.pts[0], q = P(p.x, p.y, z);
      if (Math.hypot(q[0] - m.x, q[1] - m.y) < 10) {
        best = p;
      }
    }

    return best;
  }

  function snapPoint(m, skip) {
    const corner = nearCorner(m, skip);
    if (corner) {
      return {x: corner.x, y: corner.y};
    }

    const w = unP(m.x, m.y, cam.Zs[cam.ei] || 0);
    return {x: snap(w.x), y: snap(w.y)};
  }

  function alignedPoint(m, references, skip) {
    const corner = nearCorner(m, skip);
    if (corner) {
      return {x: corner.x, y: corner.y};
    }

    const z = cam.Zs[cam.ei] || 0, w = unP(m.x, m.y, z), p = {x: snap(w.x), y: snap(w.y)};
    const origin = P(0, 0, z), unit = P(1, 0, z);
    const tolerance = ALIGN_PIXELS / Math.max(0.001, Math.hypot(unit[0] - origin[0], unit[1] - origin[1]));
    let alignedX = false, alignedY = false;
    for (const r of references) {
      if (!alignedX && Math.abs(w.x - r.x) < tolerance) {
        p.x = r.x;
        alignedX = true;
      }
      if (!alignedY && Math.abs(w.y - r.y) < tolerance) {
        p.y = r.y;
        alignedY = true;
      }
    }

    return p;
  }

  const draftPoint = m => alignedPoint(m, V.draft && V.draft.pts ? V.draft.pts.slice().reverse() : []);

  function finishDraft(close) {
    const d = V.draft;
    V.draft = null;
    closeLength();
    const floor = floorById(S, V.edFloor);
    if (!d || !d.pts || !floor) {
      return changed();
    }

    const tool = POLYGON_TOOLS[d.kind], closed = Boolean(tool.closed || (close && d.kind === "wall"));
    if (d.pts.length < (closed ? 3 : 2)) {
      return changed();
    }

    const target = root(floor), kind = closed && d.kind === "wall" ? "ROOM" : tool.kind;
    const count = target.shapes.filter(s => s.kind === kind).length + 1;
    const name = kind === "OUTDOOR" ? OUTDOOR_TYPES[V.outUse].label : kind === "ROOM" ? "Room " + count
      : kind === "NEIGHBOR" ? "Neighboring Building" : "";
    addShape(target, {kind: kind, use: kind === "OUTDOOR" ? V.outUse : null, ple: kind === "OUTDOOR" ? 2.0 : null,
      name: name, pts: d.pts, closed: closed});
    V.sel = {type: "shape", id: shapeId(target.id, target.shapes.length - 1)};
    V.tool = "select";
    actions.saveLayout(target.id);
    changed();
  }

  function addShape(target, shape) {
    target.shapes.push({use: null, ple: null, name: "", roomUse: null, color: null, landmark: null, ...shape,
      id: shapeId(target.id, target.shapes.length)});
  }

  const minimumCorners = shape => shape.closed ? 3 : 2;

  function addCorner(id, segment, at) {
    const found = findShape(S, id);
    if (!canEdit || !found || found.shape.kind === "DOOR" || segment < 0 || segment >= segmentCount(found.shape)) {
      return;
    }

    const pts = found.shape.pts, a = pts[segment], b = pts[(segment + 1) % pts.length];
    const length = Math.hypot(b.x - a.x, b.y - a.y), step = snapStep(V.units);
    if (length < 2 * step) {
      return;
    }

    const along = ((at.x - a.x) * (b.x - a.x) + (at.y - a.y) * (b.y - a.y)) / length;
    const distance = clamp(Math.round(along / step) * step, step, length - step);
    pts.splice(segment + 1, 0, {
      x: Math.round((a.x + (b.x - a.x) * distance / length) * 1000) / 1000,
      y: Math.round((a.y + (b.y - a.y) * distance / length) * 1000) / 1000
    });
    V.sel = {type: "shape", id: id, corner: segment + 1};
    actions.saveLayout(found.floor.id);
    changed();
  }

  function removeCorner(id, corner) {
    const found = findShape(S, id);
    if (!canEdit || !found || corner < 0 || corner >= found.shape.pts.length
      || found.shape.pts.length <= minimumCorners(found.shape)) {
      return;
    }

    found.shape.pts.splice(corner, 1);
    V.sel = {type: "shape", id: id};
    actions.saveLayout(found.floor.id);
    changed();
  }

  function setMode(mode, floorId) {
    closeLength();
    V.draft = null;
    V.linkFrom = null;
    if (mode === "floor") {
      const floor = floorById(S, floorId || V.cur) || S.floors.find(f => f.number === 1) || S.floors[0];
      if (!floor) {
        return;
      }

      V.edFloor = floor.id;
      V.cur = floor.id;
      V.mode = "floor";
      if (V.sel && V.sel.type !== "floor" && V.sel.type !== "tap") {
        V.sel = null;
      }
      if (V.sel && V.sel.type === "floor") {
        V.sel = {type: "floor", id: floor.id};
      }
      fitFloor();
    } else {
      V.mode = "building";
      if (DRAW_TOOLS.includes(V.tool)) {
        V.tool = "select";
      }
    }

    lastFrameAt = 0;
    animate();
    changed();
  }

  function setTool(tool) {
    if (!canEdit && tool !== "select") {
      return;
    }

    V.tool = tool;
    V.draft = null;
    V.linkFrom = null;
    if (tool !== "tap") {
      V.placing = null;
    }
    closeLength();
    if (V.mode === "building" && DRAW_TOOLS.includes(tool)) {
      return setMode("floor");
    }

    changed();
  }

  function startPlacing(tapId) {
    if (!canEdit || !tapById(S, tapId)) {
      return;
    }

    V.tool = "tap";
    V.placing = tapId;
    V.sel = {type: "tap", id: tapId};
    V.draft = null;
    V.linkFrom = null;
    changed();
  }

  function startLink(deviceId) {
    if (!canEdit) {
      return;
    }

    V.tool = "link";
    V.linkFrom = deviceId;
    V.draft = null;
    changed();
  }

  function select(h) {
    if (!h) {
      V.sel = null;
      if (V.mode === "building") {
        V.cur = null;
      }
      return changed();
    }

    if (h.type === "floor") {
      V.sel = {type: "floor", id: h.id};
      V.cur = h.id;
    } else if (h.type === "vertex" || h.type === "seg" || h.type === "shape") {
      V.sel = {type: "shape", id: h.id, seg: h.seg, corner: h.type === "vertex" ? h.i : undefined};
    } else {
      V.sel = {type: h.type, id: h.id};
      if (V.mode === "building") {
        if (h.type === "device") {
          const device = deviceById(S, h.id);
          V.cur = device ? device.floor : V.cur;
        }
        if (h.type === "tap") {
          const tap = tapById(S, h.id);
          V.cur = tap && tap.floor && floorById(S, tap.floor) ? tap.floor : V.cur;
        }
      }
    }

    changed();
  }

  function panBy(dx, dy) {
    const id = ++panAnimation, x0 = V.panX, y0 = V.panY, t0 = performance.now();
    if (reducedMotion) {
      V.panX += dx;
      V.panY += dy;
      return draw();
    }

    (function step() {
      if (id !== panAnimation || destroyed) {
        return;
      }

      const k = Math.min(1, (performance.now() - t0) / 300), e = ease(k);
      V.panX = x0 + dx * e;
      V.panY = y0 + dy * e;
      render();
      if (k < 1) {
        requestAnimationFrame(step);
      }
    })();
  }

  function focusFloor(id) {
    const i = floorIndex(S, id);
    if (V.mode !== "building" || i < 0) {
      return;
    }

    cam = camera();
    const p = P(V.cx, V.cy, cam.Zs[i]), mx = Math.min(120, W / 4), my = Math.min(110, H / 4);
    if (p[0] > mx && p[0] < W - mx && p[1] > my && p[1] < H - my) {
      return;
    }

    V.touched = true;
    panBy(W / 2 - p[0], H / 2 - p[1]);
  }

  function openLength(context, x, y, value) {
    lengthContext = context;
    lengthInput.hidden = false;
    lengthInput.style.left = clamp(x, 52, W - 52) + "px";
    lengthInput.style.top = clamp(y, 16, H - 16) + "px";
    lengthInput.value = value;
    lengthInput.focus();
    if (context.type === "seg") {
      lengthInput.select();
    }
  }

  function closeLength() {
    if (lengthContext) {
      lengthContext = null;
      lengthInput.hidden = true;
    }
  }

  function onLengthKey(e) {
    e.stopPropagation();
    if (e.key === "Escape") {
      closeLength();
      canvas.focus();
      return;
    }

    if (e.key !== "Enter") {
      return;
    }

    const length = parseLength(lengthInput.value, V.units), context = lengthContext;
    closeLength();
    canvas.focus();
    if (!context || isNaN(length)) {
      return draw();
    }

    if (context.type === "seg") {
      const found = findShape(S, context.sid);
      if (found && setSegmentLength(found.shape, context.i, length)) {
        actions.saveLayout(found.floor.id);
      }
      changed();
    } else if (V.draft && V.draft.pts) {
      const last = V.draft.pts[V.draft.pts.length - 1];
      const cursor = V.mouse ? draftPoint(V.mouse) : {x: last.x + 1, y: last.y};
      let dx = cursor.x - last.x, dy = cursor.y - last.y;
      const l = Math.hypot(dx, dy);
      if (l < 0.01) {
        dx = 1;
        dy = 0;
      } else {
        dx /= l;
        dy /= l;
      }
      V.draft.pts.push({x: Math.round((last.x + dx * length) * 1000) / 1000, y: Math.round((last.y + dy * length) * 1000) / 1000});
      if (POLYGON_TOOLS[V.draft.kind].single) {
        return finishDraft(false);
      }
      draw();
    }
  }

  const position = e => {
    const r = canvas.getBoundingClientRect();
    return {x: e.clientX - r.left, y: e.clientY - r.top};
  };

  function onDocumentPointerDown(e) {
    keyboardActive = e.target === canvas;
  }

  function onPointerDown(e) {
    const m = position(e), floorView = V.mode === "floor";
    V.mouse = m;
    panAnimation++;
    try {
      canvas.setPointerCapture(e.pointerId);
    } catch {
      // Not every pointer can be captured.
    }

    if (e.button !== 0 || e.ctrlKey || e.metaKey || (e.shiftKey && V.tool === "select")) {
      canvas.style.cursor = "move";
      drag = {kind: "pan", last: m, moved: true};
      return;
    }

    if (editing() && POLYGON_TOOLS[V.tool]) {
      const w = draftPoint(m);
      if (!V.draft) {
        V.draft = {kind: V.tool, pts: [w]};
      } else {
        const first = V.draft.pts[0], last = V.draft.pts[V.draft.pts.length - 1];
        if (V.draft.pts.length > 2 && Math.hypot(w.x - first.x, w.y - first.y) < 0.01) {
          return finishDraft(true);
        }
        if (Math.hypot(w.x - last.x, w.y - last.y) > 0.01) {
          V.draft.pts.push(w);
        }
      }

      if (POLYGON_TOOLS[V.tool].single) {
        if (V.draft.pts.length > 1) {
          return finishDraft(false);
        }
        drag = {kind: "line", from: m};
      }
      return draw();
    }

    if (editing() && RECTANGLE_TOOLS[V.tool]) {
      const w = snapPoint(m);
      V.draft = {kind: "rect", a: w, b: w};
      drag = {kind: "room"};
      return draw();
    }

    if (editing() && V.tool === "door") {
      const floor = floorById(S, V.edFloor), wall = floor ? nearestWall(S, floor, unP(m.x, m.y, cam.Zs[cam.ei])) : null;
      if (wall && wall.distance * cam.zoom < 14) {
        const target = root(floor);
        addShape(target, {kind: "DOOR", closed: false, pts: doorOnWall(wall, DEFAULT_DOOR_WIDTH)});
        V.sel = {type: "shape", id: shapeId(target.id, target.shapes.length - 1)};
        V.tool = "select";
        actions.saveLayout(target.id);
        changed();
      }
      return;
    }

    if (editing() && V.tool === "landmark") {
      const target = root(floorById(S, V.edFloor)), w = snapPoint(m);
      addShape(target, {kind: "LANDMARK", closed: false, landmark: V.landmark, pts: [w]});
      V.sel = {type: "shape", id: shapeId(target.id, target.shapes.length - 1)};
      V.tool = "select";
      actions.saveLayout(target.id);
      return changed();
    }

    if (editing() && V.tool === "device") {
      const under = hit(m), onto = under && under.type === "device" ? deviceById(S, under.id) : null;
      const mounted = V.devType === "ACCESS_POINT" ? mountPoint(unP(m.x, m.y, cam.Zs[cam.ei]), floorById(S, V.edFloor)) : null;
      const w = mounted || (onto && onto.type !== "ACCESS_POINT" ? {x: onto.x, y: onto.y} : snapPoint(m));
      V.tool = "select";
      actions.createDevice({floor: V.edFloor, type: V.devType, x: w.x, y: w.y});
      return changed();
    }

    let h = hit(m);

    if (h && h.type === "compass" && V.tool === "select") {
      select(h);
      drag = canEdit ? {kind: "compass"} : null;
      return;
    }

    if (canEdit && V.tool === "link") {
      if (h && h.type === "device") {
        if (!V.linkFrom) {
          V.linkFrom = h.id;
        } else if (h.id !== V.linkFrom) {
          const from = V.linkFrom;
          V.linkFrom = null;
          V.tool = "select";
          const existing = S.links.find(l => (l.a === from && l.b === h.id) || (l.b === from && l.a === h.id));
          if (existing) {
            V.sel = {type: "link", id: existing.id};
          } else {
            actions.createLink(from, h.id);
          }
        }
        return changed();
      }

      if (floorView) {
        V.linkFrom = null;
        drag = {kind: "pan", last: m, moved: false};
        return draw();
      }
    }

    if (canEdit && V.tool === "tap" && V.placing) {
      const tapId = V.placing;
      let done = true;
      if (h && h.type === "device") {
        actions.attachTap(tapId, "MIRROR_PORT", h.id);
      } else if (h && h.type === "link") {
        actions.attachTap(tapId, "INLINE", h.id);
      } else if (floorView) {
        const w = snapPoint(m);
        actions.placeTap(tapId, V.edFloor, w.x, w.y);
      } else if (h && h.type === "floor") {
        actions.placeTap(tapId, h.id, snap(h.w.x), snap(h.w.y));
      } else {
        done = false;
      }

      if (done) {
        V.tool = "select";
        V.placing = null;
        V.sel = {type: "tap", id: tapId};
        return changed();
      }
    }

    if (!floorView) {
      drag = {kind: "orbit", start: m, last: m, moved: false, h: h, pan: V.nav === "move"};
      return;
    }

    if (V.tool !== "select") {
      drag = {kind: "pan", last: m, moved: false};
      return;
    }

    if (canEdit) {
      const label = labelHits.find(r => m.x >= r.x && m.x <= r.x + r.w && m.y >= r.y && m.y <= r.y + r.h);
      if (label) {
        V.sel = {type: "shape", id: label.sid, seg: label.i};
        changed();
        // Opened on release: the press itself would take the focus away from the input again.
        drag = {kind: "label", label: label};
        return;
      }
    }

    if (!h) {
      drag = {kind: "pan", last: m, moved: false, clear: true};
      return;
    }

    const under = h.type === "vertex" || h.type === "seg" || h.type === "shape" ? shapeHits(m) : [];
    const current = V.sel && V.sel.type === "shape" ? under.findIndex(o => o.id === V.sel.id) : -1;
    const next = current >= 0 && under.length > 1 ? under[(current + 1) % under.length] : null;
    if (current >= 0) {
      h = under[current];
    }

    select(!canEdit && next ? next : h);
    if (!canEdit) {
      return;
    }

    const z = cam.Zs[cam.ei], w0 = unP(m.x, m.y, z);
    if (h.type === "vertex") {
      drag = {kind: "vertex", found: findShape(S, h.id), i: h.i};
    } else if (h.type === "seg" || h.type === "shape") {
      const found = findShape(S, h.id);
      drag = {kind: "shape", found: found, w0: w0, orig: found.shape.pts.map(p => ({...p}))};
    } else if (h.type === "device") {
      const device = deviceById(S, h.id);
      drag = {kind: "device", device: device, ox: device.x - w0.x, oy: devAt(device).y - w0.y, from: m};
    } else if (h.type === "tap" && h.spot === "position") {
      const tap = tapById(S, h.id);
      drag = {kind: "tap", tap: tap, ox: tap.pos.x - w0.x, oy: tap.pos.y - w0.y};
    }

    if (drag && next) {
      drag.next = next;
      drag.from = m;
    }
  }

  function onPointerMove(e) {
    const m = position(e), floorView = V.mode === "floor";
    V.mouse = m;
    if (!drag) {
      if (V.tool === "select" || V.tool === "link" || V.tool === "tap" || !floorView) {
        const h = hit(m);
        const key = o => o ? o.type + o.id + (o.seg === undefined ? "" : o.seg) : "";
        const next = h && h.type === "vertex" ? {type: "seg", id: h.id, seg: -1} : h;
        const differs = key(next) !== key(V.hover);
        V.hover = next;
        if (V.tool === "tap" && V.placing) {
          canvas.style.cursor = h && (h.type === "device" || h.type === "link") ? "pointer"
            : floorView || (h && h.type === "floor") ? "crosshair" : "grab";
        } else {
          canvas.style.cursor = h ? (h.type === "vertex" && canEdit ? "move" : "pointer") : (floorView ? "default" : "grab");
        }
        if (differs || V.linkFrom) {
          draw();
        }
      } else {
        V.hover = null;
        canvas.style.cursor = "crosshair";
        draw();
      }
      return;
    }

    if (drag.kind === "label") {
      return;
    }

    const dx = m.x - (drag.last ? drag.last.x : m.x), dy = m.y - (drag.last ? drag.last.y : m.y);
    if (drag.kind === "orbit") {
      if (!drag.moved && Math.hypot(m.x - drag.start.x, m.y - drag.start.y) < 4) {
        return;
      }

      drag.moved = true;
      V.touched = true;
      canvas.style.cursor = "grabbing";
      if (drag.pan) {
        V.panX += dx;
        V.panY += dy;
      } else {
        V.yaw -= dx * 0.008;
        if (V.yaw > Math.PI) {
          V.yaw -= 2 * Math.PI;
        }
        if (V.yaw < -Math.PI) {
          V.yaw += 2 * Math.PI;
        }
        V.pitch = clamp(V.pitch + dy * 0.006, 0.24, 1.35);
      }
      drag.last = m;
    } else if (drag.kind === "pan") {
      if (Math.abs(dx) + Math.abs(dy) > 0) {
        drag.moved = true;
      }
      V.touched = true;
      if (floorView) {
        V.epx += dx;
        V.epy += dy;
      } else {
        V.panX += dx;
        V.panY += dy;
      }
      drag.last = m;
    } else if (drag.kind === "room") {
      V.draft.b = snapPoint(m);
    } else if (drag.kind === "line") {
      drag.moved = drag.moved || Math.hypot(m.x - drag.from.x, m.y - drag.from.y) > 6;
    } else if (drag.kind === "compass") {
      const z = cam.Zs[Math.max(0, cam.ei)] || 0, a = unP(COMPASS.x, COMPASS.y, z), b = unP(m.x, m.y, z);
      if (Math.hypot(m.x - COMPASS.x, m.y - COMPASS.y) > 6) {
        S.north = (Math.round(Math.atan2(b.x - a.x, -(b.y - a.y)) * 180 / Math.PI) + 360) % 360;
        drag.changed = true;
      }
    } else if (drag.kind === "vertex") {
      const pts = drag.found.shape.pts, n = pts.length, p = pts[drag.i];
      const w = alignedPoint(m, [pts[(drag.i + n - 1) % n], pts[(drag.i + 1) % n]].filter(q => q !== p), p);
      p.x = w.x;
      p.y = w.y;
      drag.changed = true;
    } else {
      if (drag.kind === "device" && !drag.changed && Math.hypot(m.x - drag.from.x, m.y - drag.from.y) < 4) {
        return;
      }

      const w = unP(m.x, m.y, cam.Zs[cam.ei]);
      drag.changed = true;
      if (drag.kind === "shape" && drag.found.shape.kind === "DOOR") {
        const o = drag.orig, width = Math.hypot(o[1].x - o[0].x, o[1].y - o[0].y);
        const dx = w.x - drag.w0.x, dy = w.y - drag.w0.y, center = {x: (o[0].x + o[1].x) / 2 + dx, y: (o[0].y + o[1].y) / 2 + dy};
        const wall = nearestWall(S, drag.found.floor, center);
        const ends = wall && wall.distance * cam.zoom < 18 ? doorOnWall(wall, width)
          : o.map(p => ({x: Math.round((p.x + dx) * 1000) / 1000, y: Math.round((p.y + dy) * 1000) / 1000}));
        drag.found.shape.pts.forEach((p, i) => {
          p.x = ends[i].x;
          p.y = ends[i].y;
        });
      } else if (drag.kind === "shape") {
        const ddx = snap(w.x - drag.w0.x), ddy = snap(w.y - drag.w0.y);
        drag.found.shape.pts.forEach((p, i) => {
          p.x = drag.orig[i].x + ddx;
          p.y = drag.orig[i].y + ddy;
        });
      } else if (drag.kind === "device") {
        let x = snap(w.x + drag.ox), y = snap(w.y + drag.oy);
        const z = cam.Zs[cam.ei], here = P(w.x + drag.ox, w.y + drag.oy, z);
        const mounted = drag.device.type === "ACCESS_POINT"
          ? mountPoint({x: w.x + drag.ox, y: w.y + drag.oy}, floorById(S, drag.device.floor)) : null;
        for (const other of mounted ? [] : S.devices) {
          const at = other.floor === drag.device.floor && other !== drag.device && other.type !== "ACCESS_POINT" ? devAt(other) : null;
          const q = at ? P(at.x, at.y, z) : null;
          if (q && Math.hypot(q[0] - here[0], q[1] - here[1]) < Math.max(10, at.hd * cam.zoom)) {
            x = other.x;
            y = other.y;
            break;
          }
        }
        drag.device.x = mounted ? mounted.x : x;
        drag.device.y = mounted ? mounted.y : y;
        stacks = null;
      } else if (drag.kind === "tap") {
        drag.tap.pos.x = snap(w.x + drag.ox);
        drag.tap.pos.y = snap(w.y + drag.oy);
      }
    }
    draw();
  }

  function onPointerUp() {
    const d = drag;
    drag = null;
    if (!d) {
      return;
    }

    if (d.kind === "line") {
      if (d.moved && V.draft && V.draft.pts && V.mouse) {
        const w = draftPoint(V.mouse), first = V.draft.pts[0];
        if (Math.hypot(w.x - first.x, w.y - first.y) > 0.01) {
          V.draft.pts.push(w);
          finishDraft(false);
        }
      }
      return;
    }

    if (d.kind === "label") {
      const found = findShape(S, d.label.sid);
      if (found) {
        openLength({type: "seg", sid: d.label.sid, i: d.label.i}, d.label.cx, d.label.cy,
          formatLengthInput(segmentLength(found.shape, d.label.i), V.units));
      }
      return;
    }

    if (d.kind === "orbit" && !d.moved) {
      if (V.tool === "select") {
        select(d.h);
      } else if (V.tool === "link") {
        V.linkFrom = null;
        draw();
      }
    } else if (d.kind === "pan" && !d.moved && d.clear) {
      select(null);
    } else if (d.kind === "room") {
      const r = V.draft, floor = floorById(S, V.edFloor);
      V.draft = null;
      if (r && floor && Math.abs(r.b.x - r.a.x) >= snapStep(V.units) && Math.abs(r.b.y - r.a.y) >= snapStep(V.units)) {
        const target = root(floor);
        const x1 = Math.min(r.a.x, r.b.x), y1 = Math.min(r.a.y, r.b.y), x2 = Math.max(r.a.x, r.b.x), y2 = Math.max(r.a.y, r.b.y);
        const kind = RECTANGLE_TOOLS[V.tool] || "ROOM";
        addShape(target, {
          kind: kind,
          name: kind === "STREET" ? "Street"
            : shapeKind({kind: kind}).label + " " + (target.shapes.filter(s => s.kind === kind).length + 1),
          closed: true,
          pts: [{x: x1, y: y1}, {x: x2, y: y1}, {x: x2, y: y2}, {x: x1, y: y2}]
        });
        V.sel = {type: "shape", id: shapeId(target.id, target.shapes.length - 1)};
        V.tool = "select";
        actions.saveLayout(target.id);
      }
      changed();
    } else if (d.changed) {
      if (d.kind === "vertex" || d.kind === "shape") {
        actions.saveLayout(d.found.floor.id);
      } else if (d.kind === "compass") {
        actions.saveLayout();
      } else if (d.kind === "device") {
        actions.moveDevice(d.device);
      } else if (d.kind === "tap") {
        actions.placeTap(d.tap.id, d.tap.pos.floor, d.tap.pos.x, d.tap.pos.y);
      }
      changed();
    }

    if (d.next && V.mouse && Math.hypot(V.mouse.x - d.from.x, V.mouse.y - d.from.y) < 4) {
      select(d.next);
    }

    canvas.style.cursor = V.mode === "floor" ? "default" : "grab";
  }

  function onPointerLeave() {
    if (!drag) {
      V.hover = null;
      V.mouse = null;
      draw();
    }
  }

  function removeDraftPoint() {
    if (!V.draft || !V.draft.pts) {
      return false;
    }

    closeLength();
    V.draft.pts.pop();
    if (!V.draft.pts.length) {
      V.draft = null;
    }
    draw();
    return true;
  }

  function onDoubleClick(e) {
    if (V.draft && V.draft.pts) {
      finishDraft(false);
    } else if (V.mode === "building" && V.sel && V.sel.type === "floor") {
      setMode("floor", V.sel.id);
    } else if (editing() && V.tool === "select") {
      const m = position(e), top = hit(m);
      const h = (V.sel && V.sel.type === "shape" && shapeHits(m).find(o => o.id === V.sel.id)) || top;
      if (h && h.type === "seg") {
        addCorner(h.id, h.seg, unP(m.x, m.y, cam.Zs[cam.ei] || 0));
      } else if (h && h.type === "vertex") {
        removeCorner(h.id, h.i);
      }
    }
  }

  function onWheel(e) {
    if (!e.ctrlKey && !e.metaKey && !document.fullscreenElement) {
      return;
    }

    // A touchpad pinch arrives as a wheel event with ctrlKey and small deltas.
    e.preventDefault();
    zoomAt(position(e), Math.exp(-e.deltaY * (e.deltaMode === 0 && Math.abs(e.deltaY) < 40 ? 0.01 : 0.0015)));
  }

  function onKeyDown(e) {
    if (/^(INPUT|SELECT|TEXTAREA)$/.test(e.target.tagName)) {
      return;
    }

    if (e.key === "Escape") {
      if (V.draft) {
        V.draft = null;
        draw();
      } else if (V.linkFrom) {
        V.linkFrom = null;
        draw();
      } else if (V.tool !== "select") {
        setTool("select");
      }
      return;
    }

    if (!keyboardActive) {
      return;
    }

    const arrow = {ArrowLeft: [1, 0], ArrowRight: [-1, 0], ArrowUp: [0, 1], ArrowDown: [0, -1]}[e.key];
    if (arrow) {
      e.preventDefault();
      V.touched = true;
      panAnimation++;
      if (V.mode === "floor") {
        V.epx += arrow[0] * 60;
        V.epy += arrow[1] * 60;
      } else {
        V.panX += arrow[0] * 60;
        V.panY += arrow[1] * 60;
      }
      return draw();
    }

    if (V.mode === "building" && (e.key === "PageUp" || e.key === "PageDown") && S.floors.length) {
      e.preventDefault();
      const up = e.key === "PageUp", i = V.cur ? floorIndex(S, V.cur) : (up ? -1 : S.floors.length);
      const floor = S.floors[clamp(i + (up ? 1 : -1), 0, S.floors.length - 1)];
      select({type: "floor", id: floor.id});
      return focusFloor(floor.id);
    }

    if (!canEdit) {
      return;
    }

    if (e.key === "Enter" && V.draft && V.draft.pts) {
      e.preventDefault();
      return finishDraft(false);
    }

    if (e.key === "Backspace" || e.key === "Delete") {
      e.preventDefault();
      if (removeDraftPoint()) {
        return;
      }

      if (V.sel && V.sel.type === "shape" && V.sel.corner !== undefined) {
        removeCorner(V.sel.id, V.sel.corner);
      } else if (V.sel && V.sel.type !== "floor" && V.sel.type !== "tap" && V.sel.type !== "compass") {
        actions.deleteSelection(V.sel);
      }
      return;
    }

    if (/^[0-9]$/.test(e.key) && V.draft && V.draft.pts) {
      e.preventDefault();
      const m = V.mouse || {x: W / 2, y: H / 2};
      openLength({type: "draft"}, m.x + 60, m.y - 24, e.key);
    }
  }

  function resize() {
    const r = canvas.getBoundingClientRect(), ratio = window.devicePixelRatio || 1;
    if (r.width < 10 || destroyed) {
      return;
    }

    if (sized && r.width === W && r.height === H && ratio === dpr) {
      return;
    }

    sized = true;

    W = r.width;
    H = r.height;
    dpr = ratio;
    canvas.width = Math.round(W * dpr);
    canvas.height = Math.round(H * dpr);
    if (!V.touched) {
      fitBuilding();
      if (V.edFloor) {
        fitFloor();
      }
    }
    render();
  }

  function setModel(model) {
    S = model;
    if (V.edFloor && !floorById(S, V.edFloor)) {
      V.edFloor = null;
      V.mode = "building";
      V.ed = 0;
    }
    if (V.cur && !floorById(S, V.cur)) {
      V.cur = null;
    }
    if (V.sel) {
      const s = V.sel;
      const exists = s.type === "compass" ? true : s.type === "floor" ? floorById(S, s.id)
        : s.type === "shape" ? findShape(S, s.id) : s.type === "device" ? deviceById(S, s.id) : s.type === "link" ? linkById(S, s.id) : tapById(S, s.id);
      if (!exists) {
        V.sel = null;
      }
    }
    if (V.placing && !tapById(S, V.placing)) {
      V.placing = null;
      V.tool = "select";
    }
    V.hover = null;
    V.linkFrom = V.linkFrom && deviceById(S, V.linkFrom) ? V.linkFrom : null;

    if (!fitted && (S.floors.length > 0 || placedPoints().length > 0)) {
      const b = boundsOf(S.floors.flatMap(f => f.shapes.filter(s => s.kind === "OUTLINE"))) || buildingBox();
      V.cx = (b.x1 + b.x2) / 2;
      V.cy = (b.y1 + b.y2) / 2;
      fitted = true;
      fitBuilding();
      if (V.edFloor) {
        fitFloor();
      }
    } else if (!V.touched) {
      fitBuilding();
    }

    changed();
  }

  function hint() {
    const floorView = V.mode === "floor";
    if (V.tool === "tap" && V.placing) {
      const tap = tapById(S, V.placing);
      return "Click a floor, a device or a connection to place " + (tap ? tap.name : "the tap") + ".";
    }

    if (V.tool === "link") {
      return "Click the first device and then the second device.";
    }

    if (!floorView) {
      return V.nav === "move"
        ? "Drag to move. Hold Ctrl and scroll to zoom. Page Up and Page Down step through the floors."
        : "Drag to rotate. Hold Ctrl and drag to move. Hold Ctrl and scroll to zoom.";
    }

    const floor = floorById(S, V.edFloor);
    if (floor && shapes(floor).length === 0 && (!canEdit || V.tool === "select")) {
      return "Nothing is drawn on this floor.";
    }

    if (!canEdit) {
      return "Drag to move. Hold Ctrl and scroll to zoom.";
    }

    return {
      select: V.sel && V.sel.type === "compass" ? "Drag the arrow to where north is."
        : V.sel && V.sel.type === "shape" && V.sel.corner !== undefined
        ? "Drag the selected corner to move it. Press Delete or double-click it to remove it."
        : "Click a wall length to change it. Double-click a wall to add a corner.",
      outline: "Click every corner of the outer walls, one after the other. Click the first corner to close the shape.",
      wall: "Click to set points. Type a length and press Enter for an exact wall. Double-click to finish.",
      room: "Drag from one corner of the room to the opposite corner.",
      stairs: "Drag from one corner of the staircase to the opposite corner.",
      elevator: "Drag from one corner of the elevator to the opposite corner.",
      riser: "Drag from one corner of the riser to the opposite corner.",
      door: "Click a wall for the new door.",
      street: "Drag from one corner of the street to the opposite corner.",
      property: "Click the start and the end of the property line, or drag from one to the other.",
      neighbor: "Click every corner of the neighboring building, one after the other. Click the first corner to close it.",
      landmark: "Click the position of the new " + LANDMARK_TYPES[V.landmark].label.toLowerCase() + ".",
      outdoor: "Click to set the corners of the outdoor area. Click the first corner to close it.",
      device: V.devType === "ACCESS_POINT"
        ? "Click a wall or a spot on the ceiling for the new access point."
        : "Click the position of the new " + DEVICE_TYPES[V.devType].label.toLowerCase() + "."
    }[V.tool] || "";
  }

  // Applied in the next frame: a resize inside the observer callback is reported as a ResizeObserver loop.
  let resizeFrame = 0;
  const observer = new ResizeObserver(() => {
    if (!resizeFrame) {
      resizeFrame = requestAnimationFrame(() => {
        resizeFrame = 0;
        resize();
      });
    }
  });
  observer.observe(stage);
  canvas.addEventListener("contextmenu", preventDefault);
  canvas.addEventListener("pointerdown", onPointerDown);
  canvas.addEventListener("pointermove", onPointerMove);
  canvas.addEventListener("pointerup", onPointerUp);
  canvas.addEventListener("pointercancel", onPointerUp);
  canvas.addEventListener("pointerleave", onPointerLeave);
  canvas.addEventListener("dblclick", onDoubleClick);
  canvas.addEventListener("wheel", onWheel, {passive: false});
  document.addEventListener("pointerdown", onDocumentPointerDown);
  window.addEventListener("keydown", onKeyDown);
  lengthInput.addEventListener("keydown", onLengthKey);
  lengthInput.addEventListener("blur", closeLength);
  if (document.fonts && document.fonts.ready) {
    document.fonts.ready.then(draw);
  }

  function preventDefault(e) {
    e.preventDefault();
  }

  function destroy() {
    destroyed = true;
    observer.disconnect();
    sight.disconnect();
    canvas.removeEventListener("contextmenu", preventDefault);
    canvas.removeEventListener("pointerdown", onPointerDown);
    canvas.removeEventListener("pointermove", onPointerMove);
    canvas.removeEventListener("pointerup", onPointerUp);
    canvas.removeEventListener("pointercancel", onPointerUp);
    canvas.removeEventListener("pointerleave", onPointerLeave);
    canvas.removeEventListener("dblclick", onDoubleClick);
    canvas.removeEventListener("wheel", onWheel);
    document.removeEventListener("pointerdown", onDocumentPointerDown);
    window.removeEventListener("keydown", onKeyDown);
    lengthInput.removeEventListener("keydown", onLengthKey);
    lengthInput.removeEventListener("blur", closeLength);
    clearTimeout(motionTimer);
    if (frame) {
      cancelAnimationFrame(frame);
    }
    if (resizeFrame) {
      cancelAnimationFrame(resizeFrame);
    }
  }

  const sight = new window.IntersectionObserver(entries => {
    inSight = entries[entries.length - 1].isIntersecting;
    if (inSight) {
      draw();
    }
  });
  sight.observe(canvas);

  resize();

  return {
    view: () => V,
    model: () => S,
    isDragging: () => drag !== null,
    hint: hint,
    setModel: setModel,
    setMode: setMode,
    setTool: setTool,
    select: select,
    startPlacing: startPlacing,
    startLink: startLink,
    focusFloor: focusFloor,
    draw: draw,
    picture: scale => {
      const picture = document.createElement("canvas");
      picture.width = Math.round(W * scale);
      picture.height = Math.round(H * scale);
      drawOn(picture.getContext("2d"), scale);
      return {canvas: picture, scale: scale};
    },
    drawing: () => {
      const target = svgContext(W, H);
      drawOn(target, 1);
      return target.svg;
    },
    destroy: destroy,
    zoomBy: factor => zoomAt({x: W / 2, y: H / 2}, factor),
    fit: () => {
      V.touched = false;
      if (V.mode === "floor") {
        fitFloor();
      } else {
        fitBuilding();
      }
      draw();
    },
    set: (key, value) => {
      V[key] = value;
      if (key === "overlay" && fitted && !V.touched) {
        fitBuilding();
        if (V.edFloor) {
          fitFloor();
        }
      }
      changed();
    },
    removeDraftPoint: removeDraftPoint,
    modelChanged: () => setModel(S),
    setLayer: (key, value) => {
      V.layers[key] = value;
      changed();
    },
    shapesChanged: floorId => {
      const floor = floorById(S, floorId);
      if (floor) {
        renumberShapes(floor);
      }
      changed();
    }
  };

}

