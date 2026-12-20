import React, {useCallback, useContext, useEffect, useRef, useState} from "react";
import {Link, useParams, useSearchParams} from "react-router-dom";
import {toast} from "react-toastify";
import usePageTitle from "../../../util/UsePageTitle";
import ApiRoutes from "../../../util/ApiRoutes";
import LoadingSpinner from "../../misc/LoadingSpinner";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import LocationsService from "../../../services/LocationsService";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import PageActions from "../../shared/PageActions";
import {UserContext} from "../../../App";
import {userHasPermission} from "../../../util/Tools";
import {askBeforeLeaving} from "../../../util/UnsavedChanges";
import BuildingView from "./BuildingView";
import BuildingFloorsCard from "./BuildingFloorsCard";
import BuildingSelectionCard from "./BuildingSelectionCard";
import BuildingTapsTable from "./BuildingTapsTable";
import BuildingInfrastructureTable from "./BuildingInfrastructureTable";
import BuildingConnectionsTable from "./BuildingConnectionsTable";
import {loadFailure} from "../LocationLoadFailure";
import {
  addDevice,
  addFloor,
  addLink,
  attachTap,
  buildingFromApi,
  buildingToApi,
  changeFloor,
  detachLayout,
  detachTap,
  deviceById,
  findShape,
  FLOOR_LIMIT,
  floorById,
  floorsWithLayoutOf,
  layoutRoot,
  linkById,
  placeTap,
  removeDevice,
  removeFloor,
  removeLink,
  removeTapPosition,
  repeatFloor,
  tapById
} from "./BuildingModel";

const locationsService = new LocationsService();

const HISTORY_LIMIT = 100;
const DISCARD_QUESTION = "Really discard unsaved changes?";

export default function BuildingPage() {

  const {uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canEdit = userHasPermission(user, "locations_manage");
  const [searchParams, setSearchParams] = useSearchParams();

  const [location, setLocation] = useState(null);
  const [model, setModel] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [engine, setEngine] = useState(null);
  const [revision, setRevision] = useState(0);
  const [status, setStatus] = useState({undo: false, redo: false, dirty: false});
  const [saving, setSaving] = useState(false);
  const [, setTick] = useState(0);

  const history = useRef({past: [], present: null, future: [], saved: null, revision: 0});
  const generation = useRef(0);
  const openedFromUrl = useRef(false);
  const firstFloor = useRef(null);

  usePageTitle(location ? `Building: ${location.name}` : "Building");

  const sync = useCallback(() => {
    const h = history.current;
    setStatus({undo: h.past.length > 0, redo: h.future.length > 0, dirty: h.present !== h.saved});
  }, []);

  const show = useCallback((snapshot) => {
    setModel(JSON.parse(snapshot));
    setRevision(r => r + 1);
  }, []);

  const load = useCallback(() => {
    const requested = ++generation.current;
    locationsService.findBuilding(uuid, organizationId, tenantId, (building) => {
      if (requested === generation.current) {
        const snapshot = JSON.stringify(buildingFromApi(building));
        history.current = {past: [], present: snapshot, future: [], saved: snapshot, revision: building.revision};
        sync();
        setSaving(false);
        show(snapshot);
      }
    }, (error) => {
      if (requested === generation.current) {
        setNotFound(loadFailure(error));
      }
    });
  }, [uuid, organizationId, tenantId, sync, show]);

  useEffect(() => {
    let current = true;
    setLocation(null);
    setModel(null);
    setNotFound(false);
    openedFromUrl.current = false;
    locationsService.findOne(uuid, organizationId, tenantId, (l) => {
      if (current) {
        setLocation(l);
      }
    }, (error) => {
      if (current) {
        setNotFound(loadFailure(error));
      }
    });
    load();

    return () => {
      current = false;
      // eslint-disable-next-line react-hooks/exhaustive-deps
      generation.current++;
    };
  }, [uuid, organizationId, tenantId, load]);

  useEffect(() => {
    if (engine && model && !openedFromUrl.current) {
      openedFromUrl.current = true;
      const floor = searchParams.get("floor");
      if (floor && floorById(model, floor)) {
        engine.setMode("floor", floor);
      } else if (model.floors.every(f => f.shapes.length === 0)) {
        engine.setMode("floor");
      }
    }
  }, [engine, model]);

  useEffect(() => {
    if (engine && model && firstFloor.current && floorById(model, firstFloor.current)) {
      const floor = firstFloor.current;
      firstFloor.current = null;
      engine.setMode("floor", floor);
      engine.setTool("outline");
    }
  }, [engine, model]);

  useEffect(() => {
    if (!status.dirty) {
      return undefined;
    }

    const warn = (e) => {
      e.preventDefault();
      e.returnValue = "";
    };

    const guard = (e) => {
      const link = e.target.closest ? e.target.closest("a[href]") : null;
      if (link && e.button === 0 && !e.ctrlKey && !e.metaKey && !e.shiftKey && link.target !== "_blank"
        && link.origin === window.location.origin && link.pathname !== window.location.pathname
        && !confirm(DISCARD_QUESTION)) {
        e.preventDefault();
        e.stopPropagation();
      }
    };

    const release = askBeforeLeaving(DISCARD_QUESTION);
    window.addEventListener("beforeunload", warn);
    document.addEventListener("click", guard, true);
    return () => {
      release();
      window.removeEventListener("beforeunload", warn);
      document.removeEventListener("click", guard, true);
    };
  }, [status.dirty]);

  const onViewChange = () => {
    setTick(t => t + 1);
    if (!engine) {
      return;
    }

    const view = engine.view(), shown = view.mode === "floor" ? view.edFloor : null;
    if ((searchParams.get("floor") || null) !== shown) {
      const next = new URLSearchParams(searchParams);
      if (shown) {
        next.set("floor", shown);
      } else {
        next.delete("floor");
      }
      setSearchParams(next, {replace: true});
    }
  };

  const record = () => {
    const h = history.current, snapshot = JSON.stringify(model);
    if (snapshot === h.present) {
      return;
    }

    h.past.push(h.present);
    if (h.past.length > HISTORY_LIMIT) {
      h.past.shift();
    }
    h.present = snapshot;
    h.future = [];
    sync();
    setRevision(r => r + 1);
  };

  const change = (mutate) => {
    const result = mutate(model);
    if (engine) {
      engine.modelChanged();
    }
    record();
    return result;
  };

  const reject = (message) => {
    toast.error(message);
    setRevision(r => r + 1);
  };

  const step = (from, to) => {
    const h = history.current;
    if (from.length === 0 || saving || (engine && engine.isDragging())) {
      return;
    }

    to.push(h.present);
    h.present = from.pop();
    sync();
    show(h.present);
  };

  const undo = () => {
    if (engine && engine.removeDraftPoint()) {
      return;
    }

    step(history.current.past, history.current.future);
  };

  const redo = () => step(history.current.future, history.current.past);

  const save = () => {
    const h = history.current, sent = h.present, requested = generation.current;
    if (saving || sent === h.saved) {
      return;
    }

    setSaving(true);
    locationsService.saveBuilding(uuid, organizationId, tenantId, buildingToApi(JSON.parse(sent), h.revision), (building) => {
      if (requested !== generation.current) {
        return;
      }

      h.revision = building.revision;
      if (h.present === sent) {
        h.present = JSON.stringify(buildingFromApi(building));
        h.saved = h.present;
        show(h.present);
      } else {
        h.saved = sent;
      }
      sync();
      setSaving(false);
      toast.success("Building saved.");
    }, (code, message) => {
      if (requested !== generation.current) {
        return;
      }

      setSaving(false);
      if (code === 409) {
        toast.error("The building was changed by another user. Discard your changes to load it.");
      } else {
        toast.error(message ? message : "The building was not saved." + (code ? " (HTTP " + code + ")" : ""));
      }
    });
  };

  const discard = () => {
    if (confirm(DISCARD_QUESTION)) {
      load();
    }
  };

  useEffect(() => {
    if (!canEdit) {
      return undefined;
    }

    const onKeyDown = (e) => {
      const target = e.target, tag = target && target.tagName;
      if (!(e.ctrlKey || e.metaKey) || e.altKey || tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT"
        || (target && target.isContentEditable)) {
        return;
      }

      const key = e.key.toLowerCase();
      if (key === "z" && !e.shiftKey) {
        e.preventDefault();
        undo();
      } else if ((key === "z" && e.shiftKey) || key === "y") {
        e.preventDefault();
        redo();
      }
    };

    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  });

  const deleteSelection = (sel) => {
    if (sel.type === "shape") {
      const found = findShape(model, sel.id);
      if (found) {
        found.floor.shapes.splice(found.floor.shapes.indexOf(found.shape), 1);
        engine.select(null);
        engine.shapesChanged(found.floor.id);
        record();
      }
    } else if (sel.type === "device" && deviceById(model, sel.id)) {
      change(m => removeDevice(m, deviceById(m, sel.id)));
    } else if (sel.type === "link" && linkById(model, sel.id)) {
      change(m => removeLink(m, linkById(m, sel.id)));
    }
  };

  const actions = {
    saveLayout: record,
    createDevice: ({floor, type, x, y}) => {
      const device = change(m => addDevice(m, floor, type, x, y));
      engine.select({type: "device", id: device.id});
    },
    moveDevice: record,
    createLink: (a, b) => {
      const link = change(m => addLink(m, a, b));
      engine.select({type: "link", id: link.id});
    },
    placeTap: (tapId, floorId, x, y) => change(m => placeTap(m, tapById(m, tapId), location, floorId, x, y)),
    attachTap: (tapId, kind, targetId) => change(m => attachTap(m, tapById(m, tapId), location, kind, targetId)),
    deleteSelection: deleteSelection
  };

  const handlers = {
    deleteSelection: deleteSelection,
    openFloor: (floor) => engine.setMode("floor", floor.id),
    updateFloor: (floor, changes) => {
      const error = change(m => changeFloor(m, floor, changes, engine ? engine.view().units : null));
      if (error) {
        reject(error);
      }
    },
    repeatFloor: (floor, count, includeInfrastructure) => {
      const error = change(m => repeatFloor(m, floor, count, includeInfrastructure));
      if (error) {
        reject(error);
      }
    },
    detachLayout: (floor) => change(m => detachLayout(m, floor)),
    deleteFloor: (floor) => change(m => removeFloor(m, floor)),
    changeShape: (found, changes) => {
      Object.assign(found.shape, changes);
      engine.shapesChanged(found.floor.id);
      record();
    },
    updateDevice: (device, changes) => {
      const next = {...device, ...changes, name: String(changes.name === undefined ? device.name : changes.name).trim()};
      if (!next.name) {
        return reject("A device needs a name.");
      }

      change(() => Object.assign(device, next));
    },
    updateLink: (link, speed) => change(() => { link.speed = speed; }),
    setNorth: (degrees) => change(m => { m.north = ((Math.round(degrees) % 360) + 360) % 360; }),
    deleteDevices: (ids) => change(m => ids.map(id => deviceById(m, id)).filter(Boolean).forEach(device => removeDevice(m, device))),
    deleteLinks: (ids) => change(m => ids.map(id => linkById(m, id)).filter(Boolean).forEach(link => removeLink(m, link))),
    startLink: (device) => engine.startLink(device.id),
    connect: (device, targetId) => change(m => addLink(m, device.id, targetId)),
    startPlacing: (tap) => engine.startPlacing(tap.id),
    removeTapPosition: (tap) => change(m => removeTapPosition(m, tap)),
    detachTap: (tap) => change(m => detachTap(m, tap))
  };

  const createFloor = () => {
    const top = model.floors[model.floors.length - 1];
    if (model.floors.length >= FLOOR_LIMIT) {
      return reject("A location can have up to " + FLOOR_LIMIT + " floors.");
    }

    if (top && top.number >= 1000) {
      return reject("The floor number must be between -100 and 1000.");
    }

    const floor = change(m => addFloor(m));
    if (engine) {
      engine.select({type: "floor", id: floor.id});
    } else {
      firstFloor.current = floor.id;
    }
  };

  const selectAndFocus = (hit, floorId) => {
    engine.select(hit);
    if (!floorId) {
      return;
    }

    if (engine.view().mode === "floor") {
      if (engine.view().edFloor !== floorId) {
        engine.setMode("floor", floorId);
      }
    } else {
      engine.focusFloor(floorId);
    }
  };

  if (notFound) {
    return (
      <div className="alert alert-warning">
        {notFound} <Link to={ApiRoutes.LOCATIONS.INDEX}>Back to Locations</Link>
      </div>
    );
  }

  if (!location || !model) {
    return <LoadingSpinner />;
  }

  const noFloors = model.floors.length === 0;
  const view = engine && !noFloors ? engine.view() : null;
  const shownModel = model;

  const controls = canEdit ? (
    <>
      {status.dirty ? <span className="small text-danger me-2 text-nowrap">Unsaved Changes</span> : null}
      <button type="button" className="btn btn-sm btn-outline-secondary me-1" title="Undo (Ctrl+Z)"
              disabled={!status.undo || saving} onClick={undo}>
        <i className="fa-solid fa-rotate-left" />
      </button>
      <button type="button" className="btn btn-sm btn-outline-secondary me-1" title="Redo (Ctrl+Shift+Z)"
              disabled={!status.redo || saving} onClick={redo}>
        <i className="fa-solid fa-rotate-right" />
      </button>
      <button type="button" className="btn btn-sm btn-outline-secondary me-1" disabled={!status.dirty || saving}
              onClick={discard}>
        Discard
      </button>
      <button type="button" className={"btn btn-sm me-3 " + (status.dirty ? "btn-warning" : "btn-outline-secondary")}
              disabled={!status.dirty || saving} onClick={save}>
        {saving ? "Saving ..." : "Save"}
      </button>
    </>
  ) : null;
  const floorShown = view && view.mode === "floor" ? floorById(shownModel, view.edFloor) : null;
  const sharedBy = floorShown ? floorsWithLayoutOf(shownModel, floorShown).length : 0;

  return (
    <>
      <div className="row">
        <div className="col-md-9">
          <nav aria-label="breadcrumb">
            <ol className="breadcrumb">
              <li className="breadcrumb-item"><Link to={ApiRoutes.LOCATIONS.INDEX}>Locations</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.LOCATIONS.DETAILS(location.id)}>{location.name}</Link></li>
              <li className="breadcrumb-item active" aria-current="page">Building</li>
            </ol>
          </nav>
        </div>
        <div className="col-md-3">
          <span className="float-end">
            <PageActions back={ApiRoutes.LOCATIONS.DETAILS(location.id)} />
          </span>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-md-12">
          <h1>Building of Location &quot;{location.name}&quot;</h1>
        </div>
      </div>

      <div className="row mt-3">
        <div className={noFloors ? "col-md-12" : "col-xl-12 col-xxl-9"}>
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Building" helpLink="https://go.nzyme.org/locations-buildings" />

              {floorShown && sharedBy > 1 && canEdit ?
                <div className="alert alert-info">
                  The layout of this floor is used by {sharedBy} floors.
                  {layoutRoot(shownModel, floorShown) !== floorShown ?
                    <>{' '}<a href="#" onClick={(e) => { e.preventDefault(); handlers.detachLayout(floorShown); }}>Detach Layout</a></>
                    : null}
                </div> : null}

              {noFloors ?
                <div className="alert alert-info mb-0">
                  No floors configured for this location.
                  {canEdit ?
                    <>
                      <hr />
                      <div className="d-flex align-items-center">
                        <button type="button" className="btn btn-sm btn-secondary me-auto" onClick={createFloor}>
                          Create Floor
                        </button>
                        {status.undo || status.redo || status.dirty ? controls : null}
                      </div>
                    </> : null}
                </div>
                : <BuildingView model={model}
                                canEdit={canEdit}
                                actions={actions}
                                controls={controls}
                                onEngine={setEngine}
                                onViewChange={onViewChange} />}
            </div>
          </div>
        </div>

        {view ?
          <div className="col-xl-12 col-xxl-3 building-side">
            <div className="building-side-cards">
            <div className="mt-3 mt-xxl-0">
              <BuildingFloorsCard model={shownModel}
                                  view={view}
                                  canEdit={canEdit}
                                  onSelect={(floor) => selectAndFocus({type: "floor", id: floor.id}, floor.id)}
                                  onCreate={createFloor} />
            </div>
            <div className="mt-3 building-side-selection">
              <BuildingSelectionCard model={shownModel}
                                     view={view}
                                     locationId={location.id}
                                     canEdit={canEdit}
                                     revision={revision}
                                     handlers={handlers} />
            </div>
            </div>
          </div> : null}
      </div>

      {view ?
        <>
          <div className="row mt-3">
            <div className="col-xl-12 col-xxl-6">
              <div className="card">
                <div className="card-body">
                  <CardTitleWithControls title="Taps" helpLink="https://go.nzyme.org/locations-buildings-taps" />

                  <BuildingTapsTable model={shownModel}
                                     view={view}
                                     locationId={location.id}
                                     canEdit={canEdit}
                                     onSelect={(tap) => selectAndFocus({type: "tap", id: tap.id}, tap.floor)}
                                     onPlace={handlers.startPlacing} />
                </div>
              </div>
            </div>

            <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
              <div className="card">
                <div className="card-body">
                  <CardTitleWithControls title="Infrastructure" />

                  <BuildingInfrastructureTable model={shownModel}
                                               view={view}
                                               canEdit={canEdit}
                                               onDelete={handlers.deleteDevices}
                                               onSelect={(device) => selectAndFocus({type: "device", id: device.id}, device.floor)} />
                </div>
              </div>
            </div>
          </div>

          <div className="row mt-3">
            <div className="col-md-12">
              <div className="card">
                <div className="card-body">
                  <CardTitleWithControls title="Connections" />

                  <BuildingConnectionsTable model={shownModel}
                                            view={view}
                                            canEdit={canEdit}
                                            onDelete={handlers.deleteLinks}
                                            onSelect={(link) => selectAndFocus({type: "link", id: link.id}, null)} />
                </div>
              </div>
            </div>
          </div>
        </> : null}
    </>
  );

}
