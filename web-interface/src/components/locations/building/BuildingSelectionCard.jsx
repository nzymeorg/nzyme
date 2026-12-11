import React, {createContext, useContext, useEffect, useRef, useState} from "react";
import {
  boundsOf,
  DEFAULT_OUTDOOR_PATH_LOSS_EXPONENT,
  DEVICE_TYPES,
  deviceById,
  deviceTypeLabel,
  findShape,
  floorById,
  floorsWithLayoutOf,
  floorTitle,
  formatArea,
  formatLength,
  formatLengthInput,
  formatSpeed,
  LANDMARK_TYPES,
  layoutRoot,
  linkById,
  mountOf,
  OUTDOOR_TYPES,
  parseLength,
  polygonArea,
  ROOM_USES,
  roomColor,
  SHAPE_KINDS,
  shapeKind,
  shapesOf,
  SPEEDS_MBPS,
  tapById,
  tapPlacement
} from "./BuildingModel";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import BuildingDeviceMacAddress from "./BuildingDeviceMacAddress";
import TapLink from "../../shared/taps/TapLink";
import numeral from "numeral";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import LocationsService from "../../../services/LocationsService";

const locationsService = new LocationsService();
import BuildingAccessPointBssids, {Networks, networksOfAccessPoint, useAccessPointBssids} from "./BuildingAccessPointBssids";

const Revision = createContext(0);

function CommitInput({id, value, onCommit, disabled, className, placeholder, maxLength}) {
  const revision = useContext(Revision);
  const [text, setText] = useState(value);

  useEffect(() => {
    setText(value);
  }, [value, revision]);

  const commit = () => {
    if (text !== value) {
      onCommit(text, () => setText(value));
    }
  };

  return (
    <input type="text" id={id} className={"form-control form-control-sm " + (className ? className : "")}
           value={text} disabled={disabled} placeholder={placeholder} maxLength={maxLength}
           onChange={(e) => setText(e.target.value)}
           onBlur={commit}
           onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); e.target.blur(); } }} />
  );
}

const CLOSED_KINDS = ["OUTLINE", "ROOM", "STAIRCASE", "ELEVATOR", "RISER", "OUTDOOR", "STREET", "NEIGHBOR"];
const PLAIN_ROOM_COLOR = "#1d30d7";

// React reports every move in the color picker as a change. The native event comes once, when a color is chosen.
function ColorInput({id, value, disabled, onCommit}) {
  const revision = useContext(Revision);
  const input = useRef(null);
  const commit = useRef(onCommit);

  useEffect(() => {
    commit.current = onCommit;
  });

  useEffect(() => {
    const element = input.current, listener = () => commit.current(element.value);
    element.addEventListener("change", listener);
    return () => element.removeEventListener("change", listener);
  }, []);

  useEffect(() => {
    input.current.value = value;
  }, [value, revision]);

  return (
    <input ref={input} type="color" id={id} className="form-control form-control-sm form-control-color"
           defaultValue={value} disabled={disabled} />
  );
}

function usePathLossExponentEstimate(locationId, floorId) {
  const [organizationId, tenantId] = useSelectedTenant();
  const [estimate, setEstimate] = useState(null);

  useEffect(() => {
    setEstimate(null);
    if (!floorId) {
      return undefined;
    }

    let current = true;
    locationsService.findPathLossExponentEstimate(locationId, floorId, organizationId, tenantId,
      found => current && setEstimate({...found, floorId: floorId}), () => {});

    return () => {
      current = false;
    };
  }, [locationId, floorId, organizationId, tenantId]);

  return estimate && estimate.floorId === floorId ? estimate : null;
}

const counted = (count, one) => count + " " + one + (count === 1 ? "" : "s");

const NO_ESTIMATE = {
  NO_ACCESS_POINTS: () => "An estimate needs access points with BSSIDs on this floor.",
  TOO_FEW_RECORDINGS: estimate => "An estimate needs " + estimate.pairs_required + " pairs of an access point and a "
    + "tap that recorded it in the last hour. This floor has " + estimate.pairs + ".",
  NOT_CLEAR: () => "The recordings of the access points of this floor do not agree well enough for an estimate."
};

export default function BuildingSelectionCard({model, view, locationId, canEdit, revision, handlers}) {

  const [repeatOpen, setRepeatOpen] = useState(false);
  const [repeatCount, setRepeatCount] = useState("5");
  const [repeatInfrastructure, setRepeatInfrastructure] = useState(true);

  const sel = view.sel;
  const units = view.units;

  const bssidLookup = useAccessPointBssids(locationId, sel && sel.type === "device" ? deviceById(model, sel.id) : null);
  const exponentEstimate = usePathLossExponentEstimate(locationId, canEdit && sel && sel.type === "floor" ? sel.id : null);

  const selectionKey = sel ? sel.type + sel.id : null;
  useEffect(() => {
    setRepeatOpen(false);
  }, [selectionKey]);

  const card = (title, body) => (
    <Revision.Provider value={revision}>
      <div className="card">
        <div className="card-body">
          <CardTitleWithControls title={title} slim={true} />
          {body}
        </div>
      </div>
    </Revision.Provider>
  );

  const nothing = card("Selection",
    <p className="text-muted mb-0 mt-2">Nothing is selected.</p>);

  if (!sel) {
    return nothing;
  }

  if (sel.type === "compass") {
    return card("North Arrow", (
      <>
        <div className="mb-0 mt-2">
          <label htmlFor="building-north" className="form-label">North (Degrees)</label>
          <CommitInput id="building-north" value={String(typeof model.north === "number" ? model.north : 0)} disabled={!canEdit}
                       onCommit={(v, revert) => /^-?\d+(\.\d+)?$/.test(v.trim()) ? handlers.setNorth(parseFloat(v)) : revert()} />
          <div className="form-text">North is measured clockwise from the top of the floor plan.</div>
        </div>
      </>
    ));
  }

  if (sel.type === "floor") {
    const floor = floorById(model, sel.id);
    if (!floor) {
      return nothing;
    }

    const root = layoutRoot(model, floor), shared = floorsWithLayoutOf(model, floor).length;
    const floorShapes = shapesOf(model, floor);
    const bounds = boundsOf(floorShapes);
    const indoor = floorShapes.filter(s => s.kind === "OUTLINE").reduce((sum, s) => sum + polygonArea(s.pts), 0);
    const outdoor = floorShapes.filter(s => s.kind === "OUTDOOR").reduce((sum, s) => sum + polygonArea(s.pts), 0);
    const layout = root !== floor ? "This floor uses the layout of " + floorTitle(root) + "."
      : shared > 1 ? "The layout of this floor is used by " + shared + " floors."
        : floorShapes.length === 0 ? "This floor has no layout yet." : "This floor has its own layout.";

    const update = (changes) => handlers.updateFloor(floor, changes);

    return card(floorTitle(floor), (
      <>
        <div className="mb-2 mt-2">
          <label htmlFor="building-floor-number" className="form-label">Number</label>
          <CommitInput id="building-floor-number" value={String(floor.number)} disabled={!canEdit}
                       onCommit={(v, revert) => /^-?\d+$/.test(v.trim()) ? update({number: parseInt(v, 10)}) : revert()} />
        </div>
        <div className="mb-2">
          <label htmlFor="building-floor-name" className="form-label">Name</label>
          <CommitInput id="building-floor-name" value={floor.name} disabled={!canEdit} maxLength={128}
                       placeholder={floorTitle(floor)} onCommit={(v) => update({name: v})} />
        </div>
        <div className="mb-2">
          <label htmlFor="building-floor-height" className="form-label">Floor Height ({units === "ft" ? "Feet" : "Meters"})</label>
          <CommitInput id="building-floor-height" value={formatLengthInput(floor.height, units)} disabled={!canEdit}
                       onCommit={(v, revert) => {
                         const meters = parseLength(v, units);
                         return isNaN(meters) ? revert() : update({height: meters});
                       }} />
        </div>
        <div className="mb-3">
          <label htmlFor="building-floor-ple" className="form-label">Path Loss Exponent</label>
          <CommitInput id="building-floor-ple" value={String(floor.ple)} disabled={!canEdit}
                       onCommit={(v, revert) => isNaN(parseFloat(v)) ? revert() : update({ple: parseFloat(v)})} />
          {exponentEstimate && exponentEstimate.estimate !== null ?
            <div className="form-text" id="building-floor-ple-estimate">
              The estimate from {counted(exponentEstimate.access_points, "access point")} and{" "}
              {counted(exponentEstimate.taps, "tap")} is {numeral(exponentEstimate.estimate).format("0.0")} ±{" "}
              {numeral(exponentEstimate.uncertainty).format("0.0")}.
              {exponentEstimate.estimate !== floor.ple ?
                <>{" "}<a href="#" onClick={(e) => { e.preventDefault(); update({ple: exponentEstimate.estimate}); }}>Apply</a></>
                : null}
            </div> : null}
          {exponentEstimate && NO_ESTIMATE[exponentEstimate.reason] ?
            <div className="form-text" id="building-floor-ple-estimate">
              {NO_ESTIMATE[exponentEstimate.reason](exponentEstimate)}{" "}
              <a href="https://go.nzyme.org/locations-buildings-path-loss" target="_blank" rel="noreferrer">Help</a>
            </div> : null}
        </div>

        <dl>
          <dt>Dimensions</dt>
          <dd>{bounds ? formatLength(bounds.x2 - bounds.x1, units) + " by " + formatLength(bounds.y2 - bounds.y1, units) : "n/a"}</dd>
          <dt>Indoor Area</dt>
          <dd>{indoor > 0 ? formatArea(indoor, units) : "n/a"}</dd>
          <dt>Outdoor Area</dt>
          <dd>{outdoor > 0 ? formatArea(outdoor, units) : "n/a"}</dd>
          <dt>Layout</dt>
          <dd>{layout}</dd>
        </dl>

        {repeatOpen ?
          <div className="mb-0">
            <p className="text-muted">
              The new floors are added directly above {floorTitle(floor)} and use the same layout. Floors above
              are renumbered.
            </p>
            <div className="mb-2">
              <label htmlFor="building-repeat-count" className="form-label">Number of Floors</label>
              <input type="number" id="building-repeat-count" className="form-control form-control-sm" min={1} max={249}
                     value={repeatCount} onChange={(e) => setRepeatCount(e.target.value)} />
            </div>
            <div className="form-check mb-3">
              <input className="form-check-input" type="checkbox" id="building-repeat-infrastructure"
                     checked={repeatInfrastructure} onChange={(e) => setRepeatInfrastructure(e.target.checked)} />
              <label className="form-check-label" htmlFor="building-repeat-infrastructure">
                Repeat infrastructure and connections
              </label>
            </div>
            <button type="button" className="btn btn-sm btn-primary me-1"
                    disabled={!(parseInt(repeatCount, 10) >= 1)}
                    onClick={() => {
                      handlers.repeatFloor(floor, parseInt(repeatCount, 10), repeatInfrastructure);
                      setRepeatOpen(false);
                    }}>
              Repeat Floor
            </button>
            <button type="button" className="btn btn-sm btn-outline-secondary" onClick={() => setRepeatOpen(false)}>
              Cancel
            </button>
          </div>
          :
          <div>
            <button type="button" className="btn btn-sm btn-primary me-1 mb-1" onClick={() => handlers.openFloor(floor)}>
              {canEdit ? "Edit Floor Plan" : "Show Floor Plan"}
            </button>
            {canEdit ?
              <>
                <button type="button" className="btn btn-sm btn-secondary me-1 mb-1" onClick={() => setRepeatOpen(true)}>
                  Repeat Floor
                </button>
                {root !== floor ?
                  <button type="button" className="btn btn-sm btn-outline-secondary me-1 mb-1"
                          onClick={() => handlers.detachLayout(floor)}>
                    Detach Layout
                  </button> : null}
                <button type="button" className="btn btn-sm btn-danger mb-1" onClick={() => handlers.deleteFloor(floor)}>
                  Delete Floor
                </button>
              </> : null}
          </div>}
      </>
    ));
  }

  if (sel.type === "shape") {
    const found = findShape(model, sel.id);
    if (!found) {
      return nothing;
    }

    const shape = found.shape, kind = shapeKind(shape), outdoor = shape.kind === "OUTDOOR";
    const kinds = shape.closed ? CLOSED_KINDS : [shape.kind];
    const kindName = shape.kind === "LANDMARK" ? (LANDMARK_TYPES[shape.landmark] || LANDMARK_TYPES.OTHER).label : kind.label;
    const change = (changes) => handlers.changeShape(found, changes);

    return card(kind.named ? (shape.name || kindName) : kindName, (
      <>
        <div className="mb-2 mt-2">
          <label htmlFor="building-shape-kind" className="form-label">Type</label>
          <select id="building-shape-kind" className="form-select form-select-sm" value={shape.kind}
                  disabled={!canEdit || !shape.closed}
                  onChange={(e) => change({
                    kind: e.target.value,
                    use: e.target.value === "OUTDOOR" ? (shape.use || "YARD") : null,
                    ple: e.target.value === "OUTDOOR" ? (shape.ple || DEFAULT_OUTDOOR_PATH_LOSS_EXPONENT) : null
                  })}>
            {kinds.map(key => <option key={key} value={key}>{SHAPE_KINDS[key].label}</option>)}
          </select>
        </div>

        {outdoor ?
          <div className="mb-2">
            <label htmlFor="building-shape-use" className="form-label">Use</label>
            <select id="building-shape-use" className="form-select form-select-sm" value={shape.use} disabled={!canEdit}
                    onChange={(e) => change({use: e.target.value})}>
              {Object.entries(OUTDOOR_TYPES).map(([key, type]) => <option key={key} value={key}>{type.label}</option>)}
            </select>
          </div> : null}

        {shape.kind === "LANDMARK" ?
          <div className="mb-2">
            <label htmlFor="building-shape-landmark" className="form-label">Kind</label>
            <select id="building-shape-landmark" className="form-select form-select-sm" value={shape.landmark || "OTHER"}
                    disabled={!canEdit} onChange={(e) => change({landmark: e.target.value})}>
              {Object.entries(LANDMARK_TYPES).map(([key, type]) => <option key={key} value={key}>{type.label}</option>)}
            </select>
          </div> : null}

        {kind.named ?
          <div className="mb-2">
            <label htmlFor="building-shape-name" className="form-label">Name</label>
            <CommitInput id="building-shape-name" value={shape.name} disabled={!canEdit} maxLength={128}
                         onCommit={(v) => change({name: v.trim()})} />
          </div> : null}

        {shape.kind === "ROOM" ?
          <>
            <div className="mb-2">
              <label htmlFor="building-shape-room-use" className="form-label">Use</label>
              <select id="building-shape-room-use" className="form-select form-select-sm" value={shape.roomUse || ""}
                      disabled={!canEdit} onChange={(e) => change({roomUse: e.target.value || null})}>
                <option value="">Not set</option>
                {Object.entries(ROOM_USES).map(([key, use]) => <option key={key} value={key}>{use.label}</option>)}
              </select>
            </div>
            <div className="mb-2">
              <label htmlFor="building-shape-color" className="form-label">Color</label>
              <div className="d-flex align-items-center">
                <ColorInput id="building-shape-color" value={roomColor(shape) || PLAIN_ROOM_COLOR} disabled={!canEdit}
                            onCommit={(v) => change({color: v})} />
                {canEdit && shape.color ?
                  <button type="button" className="btn btn-sm btn-outline-secondary ms-2" onClick={() => change({color: null})}>
                    Reset Color
                  </button> : null}
              </div>
            </div>
          </> : null}

        {outdoor ?
          <div className="mb-2">
            <label htmlFor="building-shape-ple" className="form-label">Path Loss Exponent</label>
            <CommitInput id="building-shape-ple" value={String(shape.ple)} disabled={!canEdit}
                         onCommit={(v, revert) => isNaN(parseFloat(v)) ? revert() : change({ple: parseFloat(v)})} />
          </div> : null}

        {kind.area || shape.kind === "DOOR" ?
          <dl className="mt-3">
            {kind.area ?
              <>
                <dt>Area</dt>
                <dd>{formatArea(polygonArea(shape.pts), units)}</dd>
              </> :
              <>
                <dt>Width</dt>
                <dd>{formatLength(Math.hypot(shape.pts[1].x - shape.pts[0].x, shape.pts[1].y - shape.pts[0].y), units)}</dd>
              </>}
          </dl> : null}

        {canEdit ?
          <button type="button" className="btn btn-sm btn-danger" onClick={() => handlers.deleteSelection(sel)}>
            Delete {kindName}
          </button> : null}
      </>
    ));
  }

  if (sel.type === "device") {
    const device = deviceById(model, sel.id);
    if (!device) {
      return nothing;
    }

    const floor = floorById(model, device.floor);
    const accessPoint = device.type === "ACCESS_POINT";
    const networks = accessPoint ? networksOfAccessPoint(device, bssidLookup) : [];
    const links = model.links.filter(l => l.a === device.id || l.b === device.id);
    const taps = model.taps.filter(t => t.att && t.att.device === device.id);

    const connected = links.map(l => l.a === device.id ? l.b : l.a);
    const targets = model.floors.slice().reverse()
      .map(f => [f, model.devices.filter(d => d.floor === f.id && d !== device && !connected.includes(d.id))
        .sort((p, q) => p.name.localeCompare(q.name))])
      .filter(([, devices]) => devices.length > 0);

    return card(deviceTypeLabel(device), (
      <>
        <div className="mb-2 mt-2">
          <label htmlFor="building-device-name" className="form-label">Name</label>
          <CommitInput id="building-device-name" value={device.name} disabled={!canEdit} maxLength={128}
                       onCommit={(v, revert) => v.trim() ? handlers.updateDevice(device, {name: v.trim()}) : revert()} />
        </div>
        <div className={device.type === "OTHER" ? "mb-2" : "mb-3"}>
          <label htmlFor="building-device-type-select" className="form-label">Type</label>
          <select id="building-device-type-select" className="form-select form-select-sm" value={device.type}
                  disabled={!canEdit} onChange={(e) => handlers.updateDevice(device, {type: e.target.value})}>
            {Object.entries(DEVICE_TYPES).map(([key, type]) => <option key={key} value={key}>{type.label}</option>)}
          </select>
        </div>
        {device.type === "OTHER" ?
          <div className="mb-3">
            <label htmlFor="building-device-label" className="form-label">Kind</label>
            <CommitInput id="building-device-label" value={device.label || ""} disabled={!canEdit} maxLength={64}
                         placeholder="Camera" onCommit={(v) => handlers.updateDevice(device, {label: v.trim()})} />
          </div> : null}

        <BuildingDeviceMacAddress device={device} canEdit={canEdit} onChange={(mac) => handlers.updateDevice(device, {mac: mac})} />

        {accessPoint ?
          <BuildingAccessPointBssids model={model} device={device} lookup={bssidLookup} locationId={locationId} canEdit={canEdit}
                                     onChange={(bssids) => handlers.updateDevice(device, {bssids: bssids})} /> : null}

        <dl>
          <dt>Floor</dt>
          <dd>{floor ? floorTitle(floor) + (floor.name ? " " + floor.name : "") : "n/a"}</dd>
          {accessPoint ?
            <>
              <dt>Networks</dt>
              <dd>{networks.length === 0 ? "None" : <Networks networks={networks} />}</dd>
              <dt>Mounted To</dt>
              <dd>{mountOf(model, device) === "WALL" ? "Wall" : "Ceiling"}</dd>
            </> : null}
          <dt>Connections</dt>
          <dd>
            {links.length === 0 ? "None" : links.map(l => {
              const peer = deviceById(model, l.a === device.id ? l.b : l.a);
              return <div key={l.id}><span className="machine-data">{peer ? peer.name : "n/a"}</span> ({formatSpeed(l.speed)})</div>;
            })}
          </dd>
          <dt>Taps on Mirror Ports</dt>
          <dd>{taps.length === 0 ? "None" : taps.map(t => <div key={t.id} className="machine-data"><TapLink uuid={t.id} name={t.name} /></div>)}</dd>
        </dl>

        {canEdit && targets.length > 0 ?
          <div className="mb-3">
            <label htmlFor="building-device-connect" className="form-label">Connect To</label>
            <select id="building-device-connect" className="form-select form-select-sm" value=""
                    onChange={(e) => { if (e.target.value) { handlers.connect(device, e.target.value); } }}>
              <option value="">Select a device</option>
              {targets.map(([f, devices]) => (
                <optgroup key={f.id} label={floorTitle(f) + (f.name ? " " + f.name : "")}>
                  {devices.map(d => <option key={d.id} value={d.id}>{d.name}</option>)}
                </optgroup>
              ))}
            </select>
          </div> : null}

        {canEdit ?
          <>
            <button type="button" className="btn btn-sm btn-secondary me-1 mb-1" onClick={() => handlers.startLink(device)}>
              Create Connection
            </button>
            <button type="button" className="btn btn-sm btn-danger mb-1" onClick={() => handlers.deleteSelection(sel)}>
              Delete Device
            </button>
          </> : null}
      </>
    ));
  }

  if (sel.type === "link") {
    const link = linkById(model, sel.id);
    const a = link ? deviceById(model, link.a) : null, b = link ? deviceById(model, link.b) : null;
    if (!link || !a || !b) {
      return nothing;
    }

    const taps = model.taps.filter(t => t.att && t.att.link === link.id);
    const end = device => {
      const floor = floorById(model, device.floor);
      return <><span className="machine-data">{device.name}</span>{floor ? ", " + floorTitle(floor) : ""}</>;
    };

    return card("Connection", (
      <>
        <dl className="mt-2">
          <dt>From</dt>
          <dd>{end(a)}</dd>
          <dt>To</dt>
          <dd>{end(b)}</dd>
        </dl>

        <div className="mb-3">
          <label htmlFor="building-link-speed" className="form-label">Speed</label>
          <select id="building-link-speed" className="form-select form-select-sm"
                  value={link.speed === null || link.speed === undefined ? "" : String(link.speed)} disabled={!canEdit}
                  onChange={(e) => handlers.updateLink(link, e.target.value === "" ? null : parseInt(e.target.value, 10))}>
            <option value="">Not set</option>
            {SPEEDS_MBPS.concat(link.speed && !SPEEDS_MBPS.includes(link.speed) ? [link.speed] : [])
              .map(speed => <option key={speed} value={String(speed)}>{formatSpeed(speed)}</option>)}
          </select>
        </div>

        <dl>
          <dt>Inline Taps</dt>
          <dd>{taps.length === 0 ? "None" : taps.map(t => <div key={t.id} className="machine-data"><TapLink uuid={t.id} name={t.name} /></div>)}</dd>
        </dl>

        {canEdit ?
          <button type="button" className="btn btn-sm btn-danger" onClick={() => handlers.deleteSelection(sel)}>
            Delete Connection
          </button> : null}
      </>
    ));
  }

  const tap = tapById(model, sel.id);
  if (!tap) {
    return nothing;
  }

  const placed = tap.pos || tap.att;

  return card("Tap", (
    <>
      <dl className="mt-2">
        <dt>Name</dt>
        <dd className="machine-data"><TapLink uuid={tap.id} name={tap.name} /></dd>
        <dt>Status</dt>
        <dd>
          {tap.online ? <span className="text-success"><i className="fa fa-circle"></i> Online</span>
            : <span className="text-danger"><i className="fa fa-circle"></i> Offline</span>}
        </dd>
        <dt>Placement</dt>
        <dd>{tapPlacement(model, tap, locationId)}</dd>
        {tap.pos ?
          <>
            <dt>Position</dt>
            <dd>{formatLength(tap.pos.x, units)}, {formatLength(tap.pos.y, units)}</dd>
          </> : null}
      </dl>

      {canEdit ?
        <>
          <button type="button" className="btn btn-sm btn-primary me-1 mb-1" onClick={() => handlers.startPlacing(tap)}>
            {placed ? "Move Tap" : "Place Tap"}
          </button>
          {tap.pos ?
            <button type="button" className="btn btn-sm btn-outline-secondary me-1 mb-1"
                    onClick={() => handlers.removeTapPosition(tap)}>
              Remove Position
            </button> : null}
          {tap.att ?
            <button type="button" className="btn btn-sm btn-outline-secondary mb-1"
                    onClick={() => handlers.detachTap(tap)}>
              Remove Attachment
            </button> : null}
        </> : null}
    </>
  ));

}
