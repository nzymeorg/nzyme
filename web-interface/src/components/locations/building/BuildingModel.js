import numeral from "numeral";

export const DEVICE_TYPES = {
  SWITCH: {label: "Switch", w: 0.6, d: 0.5, h: 0.22},
  ROUTER: {label: "Router", w: 0.6, d: 0.5, h: 0.22},
  FIREWALL: {label: "Firewall", w: 0.6, d: 0.5, h: 0.22},
  ISP_HANDOFF: {label: "ISP Handoff", w: 0.5, d: 0.4, h: 0.4},
  ACCESS_POINT: {label: "Access Point", w: 0.3, d: 0.3, h: 0.08},
  OTHER: {label: "Other Device", w: 0.4, d: 0.4, h: 0.3}
};

export const deviceTypeLabel = device => (device.type === "OTHER" && device.label)
  || (DEVICE_TYPES[device.type] || DEVICE_TYPES.SWITCH).label;

const deviceSize = device => DEVICE_TYPES[device.type] || DEVICE_TYPES.SWITCH;

export function stackOf(model, device) {
  if (device.type === "ACCESS_POINT") {
    return [device];
  }

  return model.devices.filter(d => d.type !== "ACCESS_POINT" && d.floor === device.floor && d.x === device.x && d.y === device.y)
    .sort((p, q) => p.name.localeCompare(q.name) || (p.id < q.id ? -1 : 1));
}

export const OUTDOOR_TYPES = {
  YARD: {label: "Yard", tone: "outYard", ground: true},
  PARKING_LOT: {label: "Parking Lot", tone: "outLot", ground: true},
  ROOF: {label: "Roof", tone: "outDeck"},
  BALCONY: {label: "Balcony", tone: "outDeck"},
  TERRACE: {label: "Terrace", tone: "outDeck"},
  OTHER: {label: "Other", tone: "outDeck"}
};

export const SHAPE_KINDS = {
  OUTLINE: {label: "Outer Walls", closed: true, solid: true},
  ROOM: {label: "Room", closed: true, solid: true, named: true, area: true},
  STAIRCASE: {label: "Staircase", closed: true, solid: true, named: true, area: true},
  ELEVATOR: {label: "Elevator", closed: true, solid: true, named: true, area: true},
  RISER: {label: "Riser", closed: true, solid: true, named: true, area: true},
  WALL: {label: "Wall", solid: true},
  DOOR: {label: "Door", named: true},
  OUTDOOR: {label: "Outdoor Area", closed: true, named: true, area: true},
  STREET: {label: "Street", closed: true, named: true, area: true, surroundings: true},
  PROPERTY_LINE: {label: "Property Line", surroundings: true},
  NEIGHBOR: {label: "Neighboring Building", closed: true, named: true, area: true, surroundings: true},
  LANDMARK: {label: "Landmark", named: true, surroundings: true}
};

export const shapeKind = shape => SHAPE_KINDS[shape.kind] || SHAPE_KINDS.WALL;

export const ROOM_USES = {
  PUBLIC_AREA: {label: "Public Area", color: "#2f9e6e"},
  OFFICE: {label: "Office", color: "#3f6fd8"},
  MEETING_ROOM: {label: "Meeting Room", color: "#7a5cd6"},
  GUEST_ROOM: {label: "Guest Room", color: "#d68a2f"},
  LIVING_SPACE: {label: "Living Space", color: "#c9a227"},
  SERVER_ROOM: {label: "Server Room", color: "#d64545"},
  UTILITY_ROOM: {label: "Utility Room", color: "#8a6d4b"},
  CORRIDOR: {label: "Corridor", color: "#7d8697"},
  STORAGE: {label: "Storage", color: "#5f9ea0"},
  OTHER: {label: "Other", color: "#9aa0ad"}
};

export const roomColor = shape => shape.color || (ROOM_USES[shape.roomUse] ? ROOM_USES[shape.roomUse].color : null);

export const LANDMARK_TYPES = {
  TREE: {label: "Tree"},
  GATE: {label: "Gate"},
  SIGN: {label: "Sign"},
  OTHER: {label: "Landmark"}
};

export const DEFAULT_DOOR_WIDTH = 0.9;

export const BSSID_LIMIT = 64;

const HEX_PAIRS = /^[0-9A-F]{2}([:-]?[0-9A-F]{2}){5}$/, HEX_GROUPS = /^[0-9A-F]{4}(\.[0-9A-F]{4}){2}$/;

export function parseMacAddresses(text) {
  const addresses = [];
  for (const word of text.toUpperCase().split(/[^0-9A-F:.-]+/)) {
    const token = word.replace(/^[.:-]+|[.:-]+$/g, "");
    if (HEX_PAIRS.test(token) || HEX_GROUPS.test(token)) {
      const address = token.replace(/[^0-9A-F]/g, "").match(/../g).join(":");
      if (!addresses.includes(address)) {
        addresses.push(address);
      }
    }
  }

  return addresses;
}

export const accessPointOfBssid = (model, bssid) => model.devices
  .find(d => d.type === "ACCESS_POINT" && (d.bssids || []).includes(bssid));

export const SPEEDS_MBPS = [100, 1000, 2500, 10000, 25000, 40000, 100000];

export const DEFAULT_OUTDOOR_PATH_LOSS_EXPONENT = 2.0;

const FEET = 0.3048;

export function buildingFromApi(api) {
  const floors = api.floors.map(f => ({
    id: f.id,
    number: f.number,
    name: f.name || "",
    height: f.ceiling_height,
    ple: f.path_loss_exponent,
    layoutOf: f.layout_floor_id,
    shapes: f.shapes.map((s, i) => ({
      id: shapeId(f.id, i),
      kind: s.kind,
      use: s.outdoor_type,
      ple: s.path_loss_exponent,
      name: s.name || "",
      closed: s.closed,
      roomUse: s.room_use || null,
      color: s.color || null,
      landmark: s.landmark_type || null,
      pts: s.points.map(p => ({x: p[0], y: p[1]}))
    }))
  }));
  floors.sort((a, b) => a.number - b.number);

  return {
    north: api.north === undefined ? null : api.north,
    floors: floors,
    devices: api.infrastructure.map(d => ({id: d.id, floor: d.floor_id, type: d.type, label: d.type_label || "",
      name: d.name, mac: d.mac ? d.mac.address : null, macContext: d.mac ? d.mac : null, bssids: (d.bssids || []).slice(),
      x: d.x, y: d.y})),
    links: api.connections.map(c => ({id: c.id, a: c.infrastructure_a_id, b: c.infrastructure_b_id, speed: c.speed_mbps})),
    taps: api.taps.map(t => ({
      id: t.uuid,
      name: t.name,
      online: t.is_online,
      locationId: t.location_id,
      locationName: t.location_name,
      floor: t.floor_id,
      pos: t.floor_id && t.x !== null && t.y !== null ? {floor: t.floor_id, x: t.x, y: t.y} : null,
      att: t.attachment
        ? {kind: t.attachment.type, device: t.attachment.infrastructure_id, link: t.attachment.connection_id}
        : null
    }))
  };
}

export function layoutToApi(floor) {
  return {
    shapes: floor.shapes.map(s => ({
      kind: s.kind,
      outdoor_type: s.kind === "OUTDOOR" ? s.use : null,
      name: s.name ? s.name : null,
      path_loss_exponent: s.kind === "OUTDOOR" ? s.ple : null,
      room_use: s.kind === "ROOM" && s.roomUse ? s.roomUse : null,
      color: s.kind === "ROOM" && s.color ? s.color : null,
      landmark_type: s.kind === "LANDMARK" ? (s.landmark || "OTHER") : null,
      points: s.pts.map(p => [p.x, p.y])
    }))
  };
}

// Shapes have no identity of their own on the node: a layout is replaced as a whole.
export function shapeId(floorId, index) {
  return floorId + ":" + index;
}

export function findShape(model, id) {
  if (!id) {
    return null;
  }

  const split = id.lastIndexOf(":");
  const floor = floorById(model, id.substring(0, split));
  const shape = floor ? floor.shapes[Number(id.substring(split + 1))] : null;

  return shape ? {shape: shape, floor: floor} : null;
}

export function renumberShapes(floor) {
  floor.shapes.forEach((s, i) => { s.id = shapeId(floor.id, i); });
}

export const floorById = (model, id) => model.floors.find(f => f.id === id);
export const floorIndex = (model, id) => model.floors.findIndex(f => f.id === id);
export const deviceById = (model, id) => model.devices.find(d => d.id === id);
export const linkById = (model, id) => model.links.find(l => l.id === id);
export const tapById = (model, id) => model.taps.find(t => t.id === id);
export const layoutRoot = (model, floor) => (floor.layoutOf && floorById(model, floor.layoutOf)) || floor;
export const shapesOf = (model, floor) => layoutRoot(model, floor).shapes;
export function nearestWall(model, floor, p, outerOnly) {
  let best = null;
  for (const shape of shapesOf(model, floor)) {
    if (!shapeKind(shape).solid || (outerOnly && shape.kind !== "OUTLINE")) {
      continue;
    }

    for (let i = 0; i < segmentCount(shape); i++) {
      const a = shape.pts[i], b = shape.pts[(i + 1) % shape.pts.length], dx = b.x - a.x, dy = b.y - a.y, l2 = dx * dx + dy * dy;
      const t = l2 ? Math.max(0, Math.min(1, ((p.x - a.x) * dx + (p.y - a.y) * dy) / l2)) : 0;
      const x = a.x + t * dx, y = a.y + t * dy, distance = Math.hypot(p.x - x, p.y - y);
      if (!best || distance < best.distance) {
        const length = Math.sqrt(l2) || 1;
        best = {x: x, y: y, distance: distance, ux: dx / length, uy: dy / length, along: t * length, length: length, a: a};
      }
    }
  }

  return best;
}

export function wallOf(model, device) {
  const floor = floorById(model, device.floor), wall = floor ? nearestWall(model, floor, device) : null;
  return wall && wall.distance < 0.05 ? wall : null;
}

export const mountOf = (model, device) => wallOf(model, device) ? "WALL" : "CEILING";

const round = v => Math.round(v * 1000) / 1000;

export function doorOnWall(wall, width) {
  const w = Math.min(width, wall.length), center = Math.max(w / 2, Math.min(wall.length - w / 2, wall.along));
  return [center - w / 2, center + w / 2].map(d => ({x: round(wall.a.x + wall.ux * d), y: round(wall.a.y + wall.uy * d)}));
}

export function isEntrance(model, floor, door) {
  const middle = {x: (door.pts[0].x + door.pts[1].x) / 2, y: (door.pts[0].y + door.pts[1].y) / 2};
  const wall = nearestWall(model, floor, middle, true);
  return Boolean(wall && wall.distance < 0.05);
}

export function centroidOfPoints(pts) {
  return {x: pts.reduce((sum, p) => sum + p.x, 0) / pts.length, y: pts.reduce((sum, p) => sum + p.y, 0) / pts.length};
}

export const floorsWithLayoutOf = (model, floor) => model.floors.filter(g => layoutRoot(model, g) === layoutRoot(model, floor));

export const floorLabel = floor => floor.number < 0 ? "B" + (-floor.number) : String(floor.number);
export const floorTitle = floor => "Floor " + floorLabel(floor);
export const floorName = floor => floor.name || floorTitle(floor);

export const segmentCount = shape => shape.closed ? shape.pts.length : shape.pts.length - 1;

export function segmentLength(shape, i) {
  const a = shape.pts[i], b = shape.pts[(i + 1) % shape.pts.length];
  return Math.hypot(b.x - a.x, b.y - a.y);
}

export function setSegmentLength(shape, i, length) {
  const n = shape.pts.length, a = shape.pts[i], b = shape.pts[(i + 1) % n];
  const current = Math.hypot(b.x - a.x, b.y - a.y);
  if (!current || !(length > 0)) {
    return false;
  }

  const dx = (b.x - a.x) / current * (length - current), dy = (b.y - a.y) / current * (length - current);
  const moved = shape.closed
    ? (n > 3 ? [(i + 1) % n, (i + 2) % n] : [(i + 1) % n])
    : Array.from({length: n - i - 1}, (_, k) => i + 1 + k);
  for (const k of moved) {
    shape.pts[k].x = round(shape.pts[k].x + dx);
    shape.pts[k].y = round(shape.pts[k].y + dy);
  }

  return true;
}

export function polygonArea(pts) {
  let a = 0;
  for (let i = 0; i < pts.length; i++) {
    const p = pts[i], q = pts[(i + 1) % pts.length];
    a += p.x * q.y - q.x * p.y;
  }
  return Math.abs(a) / 2;
}

export function pointInPolygon(pt, pts) {
  let inside = false;
  for (let i = 0, j = pts.length - 1; i < pts.length; j = i++) {
    const a = pts[i], b = pts[j];
    if ((a.y > pt.y) !== (b.y > pt.y) && pt.x < (b.x - a.x) * (pt.y - a.y) / (b.y - a.y) + a.x) {
      inside = !inside;
    }
  }
  return inside;
}

export function boundsOf(shapes) {
  let x1 = Infinity, y1 = Infinity, x2 = -Infinity, y2 = -Infinity;
  for (const s of shapes) {
    for (const p of s.pts) {
      x1 = Math.min(x1, p.x);
      y1 = Math.min(y1, p.y);
      x2 = Math.max(x2, p.x);
      y2 = Math.max(y2, p.y);
    }
  }
  return x1 === Infinity ? null : {x1, y1, x2, y2};
}

export function formatLength(meters, units) {
  if (units !== "ft") {
    return String(Math.round(meters * 100) / 100) + " m";
  }

  const inches = Math.round(meters / 0.0254), feet = Math.floor(inches / 12), rest = inches % 12;
  return feet + "′" + (rest ? " " + rest + "″" : "");
}

export function formatLengthInput(meters, units) {
  if (units !== "ft") {
    return String(Math.round(meters * 100) / 100);
  }

  const inches = Math.round(meters / 0.0254), feet = Math.floor(inches / 12), rest = inches % 12;
  return feet + "'" + (rest ? " " + rest + '"' : "");
}

export function parseLength(text, units) {
  const str = String(text).trim().replace(",", ".");
  let meters;
  if (units !== "ft") {
    meters = /^\d+(\.\d+)?$/.test(str) ? parseFloat(str) : NaN;
  } else {
    const r = /^(\d+(?:\.\d+)?)\s*(?:'|′|ft)?\s*(?:(\d+(?:\.\d+)?)\s*(?:"|″|in)?)?$/.exec(str);
    meters = r ? (parseFloat(r[1]) + (r[2] ? parseFloat(r[2]) / 12 : 0)) * FEET : NaN;
  }

  return meters > 0 && isFinite(meters) ? meters : NaN;
}

export function formatArea(squareMeters, units) {
  return units !== "ft"
    ? numeral(squareMeters).format("0,0.[0]") + " m²"
    : numeral(squareMeters / (FEET * FEET)).format("0,0") + " sq ft";
}

export const snapStep = units => units !== "ft" ? 0.25 : FEET / 2;

export function formatSpeed(mbps) {
  if (mbps === null || mbps === undefined) {
    return "Not set";
  }

  return mbps >= 1000 ? (mbps / 1000) + " Gbit/s" : mbps + " Mbit/s";
}

const standing = device => ({x: device.x, y: device.y, index: 0, stacked: false, side: deviceSize(device).w / 2 + 0.3, lane: 0.15});

function riserFor(model, ia, ib, A, B) {
  let best = null, shortest = Infinity;
  for (let i = ia; i <= ib; i++) {
    for (const shape of shapesOf(model, model.floors[i])) {
      if (shape.kind !== "RISER" || shape.pts.length < 3) {
        continue;
      }

      const c = centroidOfPoints(shape.pts);
      const length = Math.abs(A.x - c.x) + Math.abs(A.y - c.y) + Math.abs(B.x - c.x) + Math.abs(B.y - c.y);
      if (length < shortest - 0.001) {
        shortest = length;
        best = {x: round(c.x), y: round(c.y)};
      }
    }
  }

  return best;
}

export function linkPath(model, link, at = standing) {
  let a = deviceById(model, link.a), b = deviceById(model, link.b);
  if (!a || !b) {
    return null;
  }

  let ia = floorIndex(model, a.floor), ib = floorIndex(model, b.floor);
  if (ia < 0 || ib < 0) {
    return null;
  }

  if (ia > ib) {
    [a, b] = [b, a];
    [ia, ib] = [ib, ia];
  }

  const A = at(a), B = at(b);
  if (ia === ib) {
    const pts = floorRun(model, a, A, b, B, ia);
    if (!A.stacked && A.lift !== undefined) {
      pts.unshift({x: A.x, y: A.y, fi: ia, z: A.lift});
    }
    if (!B.stacked && B.lift !== undefined) {
      pts.push({x: B.x, y: B.y, fi: ib, z: B.lift});
    }

    return pts;
  }

  const riser = riserFor(model, ia, ib, A, B);
  const spot = p => ({x: p.x, y: p.y, index: 0, stacked: false, side: 0, lane: 0});
  const pts = floorRun(model, a, A, null, spot(riser || B), ia);
  if (!A.stacked && A.lift !== undefined) {
    pts.unshift({x: A.x, y: A.y, fi: ia, z: A.lift});
  }

  if (!riser) {
    pts.push({x: B.x, y: B.y, fi: ib});
    if (!B.stacked && B.lift !== undefined) {
      pts.push({x: B.x, y: B.y, fi: ib, z: B.lift});
    }

    return pts;
  }

  const upper = floorRun(model, b, B, null, spot(riser), ib);
  if (!B.stacked && B.lift !== undefined) {
    upper.unshift({x: B.x, y: B.y, fi: ib, z: B.lift});
  }

  return pts.concat(upper.reverse());
}

function floorRun(model, a, A, b, B, fi) {
  const covered = (p, q) => model.devices.filter(d => {
    const size = deviceSize(d);
    return d !== a && d !== b && d.floor === a.floor
      && d.x > Math.min(p.x, q.x) - size.w / 2 && d.x < Math.max(p.x, q.x) + size.w / 2
      && d.y > Math.min(p.y, q.y) - size.d / 2 && d.y < Math.max(p.y, q.y) + size.d / 2;
  }).length;

  const fromSide = A.stacked, toSide = B.stacked && b !== null;
  const sameSpot = b !== null && Math.abs(a.x - b.x) < 0.01 && Math.abs(a.y - b.y) < 0.01;
  const dx = Math.abs(A.x - B.x) > 0.01, dy = Math.abs(A.y - B.y) > 0.01;
  const pts = [{x: A.x, y: A.y, fi: fi}], via = (x, y) => pts.push({x: x, y: y, fi: fi});
  if (sameSpot || (!dx && dy && (fromSide || toSide || covered(A, B) > 0))) {
    const between = sameSpot ? Math.abs(A.index - B.index) : 1 + covered(A, B);
    const out = Math.max(A.side, B.side) + Math.max(A.lane, B.lane) * Math.min(between, 6);
    via(Math.min(A.x, B.x) - out, A.y);
    via(Math.min(A.x, B.x) - out, B.y);
    via(B.x, B.y);
  } else if (dx && !dy) {
    const between = covered(A, B);
    if (between > 0) {
      const out = Math.max(A.side, B.side) + Math.max(A.lane, B.lane) * Math.min(between, 6);
      via(A.x, A.y - out);
      via(B.x, B.y - out);
    }
    via(B.x, B.y);
  } else if (dx && dy) {
    const first = {x: B.x, y: A.y}, second = {x: A.x, y: B.y};
    if (fromSide && toSide) {
      via((A.x + B.x) / 2, A.y);
      via((A.x + B.x) / 2, B.y);
    } else if (fromSide || toSide) {
      via(fromSide ? first.x : second.x, fromSide ? first.y : second.y);
    } else {
      const turn = covered(A, first) + covered(first, B) > 0 && covered(A, second) + covered(second, B) === 0 ? second : first;
      via(turn.x, turn.y);
    }
    via(B.x, B.y);
  } else if (dy) {
    via(B.x, B.y);
  }

  if (sameSpot) {
    pts[0].z = pts[1].z = A.lift;
    pts[2].z = pts[3].z = B.lift;
  } else {
    if (toSide && B.lift !== undefined && pts.length > 1) {
      const end = pts.pop();
      pts.push(...approach(pts[pts.length - 1], end, B));
    }
    if (fromSide && A.lift !== undefined && pts.length > 1) {
      const start = pts.shift();
      pts.unshift(...approach(pts[0], start, A).reverse());
    }
  }

  return pts;
}

function approach(from, to, device) {
  const length = Math.hypot(to.x - from.x, to.y - from.y), k = length > 0 ? Math.min(device.side, length) / length : 0;
  const x = to.x - (to.x - from.x) * k, y = to.y - (to.y - from.y) * k;
  return [{x: x, y: y, fi: to.fi}, {x: x, y: y, fi: to.fi, z: device.lift}, {x: to.x, y: to.y, fi: to.fi, z: device.lift}];
}

export function cableRun(model, link) {
  const pts = linkPath(model, link);
  if (!pts) {
    return 0;
  }

  let meters = 0;
  for (let i = 1; i < pts.length; i++) {
    const p = pts[i - 1], q = pts[i];
    if (p.fi !== q.fi) {
      for (let k = p.fi; k < q.fi; k++) {
        meters += model.floors[k].height;
      }
    } else {
      meters += Math.hypot(q.x - p.x, q.y - p.y);
    }
  }

  return meters;
}

export function tapPlacement(model, tap, locationId) {
  const parts = [];
  if (tap.pos) {
    const floor = floorById(model, tap.pos.floor);
    if (floor) {
      parts.push(floorTitle(floor));
    }
  }

  if (tap.att && tap.att.kind === "MIRROR_PORT") {
    const device = deviceById(model, tap.att.device);
    if (device) {
      parts.push("Mirror port of " + device.name);
    }
  }

  if (tap.att && tap.att.kind === "INLINE") {
    const link = linkById(model, tap.att.link);
    const a = link ? deviceById(model, link.a) : null, b = link ? deviceById(model, link.b) : null;
    if (a && b) {
      parts.push("Inline between " + a.name + " and " + b.name);
    }
  }

  if (parts.length > 0) {
    return parts.join(", ");
  }

  if (tap.locationId && tap.locationId !== locationId) {
    return "At location " + tap.locationName;
  }

  return "Not placed";
}

export const FLOOR_LIMIT = 250;

export function newId() {
  if (window.crypto.randomUUID) {
    return window.crypto.randomUUID();
  }

  // Pages that are not served over TLS have no randomUUID.
  const bytes = window.crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, b => b.toString(16).padStart(2, "0")).join("");
  return [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join("-");
}

export function buildingToApi(model, revision) {
  return {
    revision: revision,
    north: model.north === undefined ? null : model.north,
    floors: model.floors.map(f => ({
      id: f.id,
      number: f.number,
      name: f.name ? f.name : null,
      ceiling_height: f.height,
      path_loss_exponent: f.ple,
      layout_floor_id: f.layoutOf ? f.layoutOf : null,
      shapes: f.layoutOf ? [] : layoutToApi(f).shapes
    })),
    infrastructure: model.devices.map(d => ({id: d.id, floor_id: d.floor, type: d.type,
      type_label: d.type === "OTHER" && d.label ? d.label : null, name: d.name, mac_address: d.mac ? d.mac : null,
      bssids: d.type === "ACCESS_POINT" ? (d.bssids || []) : [], x: d.x, y: d.y})),
    connections: model.links.map(l => ({id: l.id, infrastructure_a_id: l.a, infrastructure_b_id: l.b, speed_mbps: l.speed})),
    taps: model.taps.map(t => ({
      uuid: t.id,
      floor_id: t.pos ? t.pos.floor : null,
      x: t.pos ? t.pos.x : null,
      y: t.pos ? t.pos.y : null,
      attachment: t.att ? {
        type: t.att.kind,
        infrastructure_id: t.att.kind === "MIRROR_PORT" ? t.att.device : null,
        connection_id: t.att.kind === "INLINE" ? t.att.link : null
      } : null
    }))
  };
}

const sortFloors = model => model.floors.sort((a, b) => a.number - b.number);

function settleTap(model, tap) {
  if (tap.pos) {
    tap.floor = tap.pos.floor;
  } else if (tap.att) {
    const link = tap.att.kind === "INLINE" ? linkById(model, tap.att.link) : null;
    const device = deviceById(model, link ? link.a : tap.att.device);
    tap.floor = device ? device.floor : null;
  } else {
    tap.floor = null;
  }
}

export function addFloor(model) {
  const top = model.floors[model.floors.length - 1];
  const floor = {id: newId(), number: top ? top.number + 1 : 1, name: "", height: 3.0, ple: 3.0, layoutOf: null, shapes: []};
  model.floors.push(floor);
  return floor;
}

export function changeFloor(model, floor, changes, units) {
  const next = {number: floor.number, name: floor.name, height: floor.height, ple: floor.ple, ...changes};
  if (!Number.isInteger(next.number) || next.number < -100 || next.number > 1000) {
    return "The floor number must be between -100 and 1000.";
  }

  if (model.floors.some(f => f !== floor && f.number === next.number)) {
    return "There is another floor with the number " + next.number + ".";
  }

  if (!(next.height >= 1.5 && next.height <= 30)) {
    return "The floor height must be between " + formatLength(1.5, units) + " and " + formatLength(30, units) + ".";
  }

  if (!(next.ple >= 1 && next.ple <= 10)) {
    return "The path loss exponent must be between 1.0 and 10.0.";
  }

  floor.number = next.number;
  floor.name = String(next.name).trim().slice(0, 128);
  floor.height = Math.round(next.height * 1000) / 1000;
  floor.ple = Math.round(next.ple * 10) / 10;
  sortFloors(model);
  return null;
}

export function removeDevice(model, device) {
  const links = model.links.filter(l => l.a === device.id || l.b === device.id);
  model.devices = model.devices.filter(d => d !== device);
  model.links = model.links.filter(l => !links.includes(l));
  for (const tap of model.taps) {
    if (tap.att && (tap.att.device === device.id || links.some(l => l.id === tap.att.link))) {
      tap.att = null;
      settleTap(model, tap);
    }
  }
}

export function removeLink(model, link) {
  model.links = model.links.filter(l => l !== link);
  for (const tap of model.taps) {
    if (tap.att && tap.att.link === link.id) {
      tap.att = null;
      settleTap(model, tap);
    }
  }
}

export function removeFloor(model, floor) {
  const users = model.floors.filter(f => f.layoutOf === floor.id);
  if (users.length > 0) {
    const heir = users[0];
    heir.layoutOf = null;
    heir.shapes = floor.shapes;
    renumberShapes(heir);
    users.slice(1).forEach(f => { f.layoutOf = heir.id; });
  }

  model.devices.filter(d => d.floor === floor.id).forEach(d => removeDevice(model, d));
  model.floors = model.floors.filter(f => f !== floor);
  for (const tap of model.taps) {
    if (tap.pos && tap.pos.floor === floor.id) {
      tap.pos = null;
    }
    if (tap.floor === floor.id) {
      settleTap(model, tap);
    }
  }
}

function repeatedName(name, sourceNumber, number) {
  const token = "f" + sourceNumber;
  return (name.includes(token) ? name.replace(token, "f" + number) : name + " (" + number + ")").slice(0, 128);
}

export function repeatFloor(model, floor, count, includeInfrastructure) {
  if (!Number.isInteger(count) || count < 1) {
    return "The number of floors must be at least 1.";
  }

  if (model.floors.length + count > FLOOR_LIMIT) {
    return "A location can have up to " + FLOOR_LIMIT + " floors.";
  }

  if (model.floors[model.floors.length - 1].number + count > 1000) {
    return "The floor number must be between -100 and 1000.";
  }

  const devices = includeInfrastructure ? model.devices.filter(d => d.floor === floor.id) : [];
  const links = model.links.filter(l => devices.some(d => d.id === l.a || d.id === l.b));
  const root = layoutRoot(model, floor);
  model.floors.filter(f => f.number > floor.number).forEach(f => { f.number += count; });
  for (let i = 1; i <= count; i++) {
    const copy = {id: newId(), number: floor.number + i, name: floor.name, height: floor.height, ple: floor.ple,
      layoutOf: root.id, shapes: []};
    model.floors.push(copy);

    const copies = {};
    for (const device of devices) {
      copies[device.id] = newId();
      model.devices.push({...device, id: copies[device.id], floor: copy.id, mac: null, macContext: null, bssids: [],
        name: repeatedName(device.name, floor.number, copy.number)});
    }
    for (const link of links) {
      model.links.push({...link, id: newId(), a: copies[link.a] || link.a, b: copies[link.b] || link.b});
    }
  }

  sortFloors(model);
  return null;
}

export function detachLayout(model, floor) {
  const root = layoutRoot(model, floor);
  if (root === floor) {
    return;
  }

  floor.shapes = root.shapes.map(s => ({...s, pts: s.pts.map(p => ({...p}))}));
  floor.layoutOf = null;
  renumberShapes(floor);
}

export function addDevice(model, floorId, type, x, y) {
  const label = type === "OTHER" ? "device" : DEVICE_TYPES[type].label.toLowerCase().replace(/ /g, "-");
  let number = model.devices.filter(d => d.type === type).length + 1;
  while (model.devices.some(d => d.name === label + "-" + number)) {
    number++;
  }

  const device = {id: newId(), floor: floorId, type: type, label: "", name: label + "-" + number, mac: null, macContext: null,
    bssids: [], x: x, y: y};
  model.devices.push(device);
  return device;
}

export function addLink(model, a, b) {
  const existing = model.links.find(l => (l.a === a && l.b === b) || (l.a === b && l.b === a));
  if (existing) {
    return existing;
  }

  const link = {id: newId(), a: a, b: b, speed: null};
  model.links.push(link);
  return link;
}

function moveTapHere(tap, location) {
  tap.locationId = location.id;
  tap.locationName = location.name;
}

export function placeTap(model, tap, location, floorId, x, y) {
  tap.pos = {floor: floorId, x: x, y: y};
  moveTapHere(tap, location);
  settleTap(model, tap);
}

export function attachTap(model, tap, location, kind, targetId) {
  tap.att = kind === "MIRROR_PORT" ? {kind: kind, device: targetId, link: null} : {kind: kind, device: null, link: targetId};
  moveTapHere(tap, location);
  settleTap(model, tap);
}

export function removeTapPosition(model, tap) {
  tap.pos = null;
  settleTap(model, tap);
}

export function detachTap(model, tap) {
  tap.att = null;
  settleTap(model, tap);
}
