import React, {useContext, useEffect, useRef, useState} from "react";
import createBuildingEngine from "./BuildingEngine";
import {DEVICE_TYPES, floorTitle, LANDMARK_TYPES, OUTDOOR_TYPES} from "./BuildingModel";
import VizOptionSelect from "../../shared/viz/VizOptionSelect";
import VizDisplayMenu from "../../shared/viz/VizDisplayMenu";
import {UserContext} from "../../../App";

export default function BuildingView({model, canEdit, actions, controls, onEngine, onViewChange, overlay, height, fixedLayout,
                                      labels}) {

  const user = useContext(UserContext);
  const units = user && user.unit_system === "imperial" ? "ft" : "m";

  const canvasRef = useRef(null);
  const stageRef = useRef(null);
  const inputRef = useRef(null);
  const engineRef = useRef(null);
  const actionsRef = useRef(actions);
  const viewChangeRef = useRef(onViewChange);

  const [engine, setEngine] = useState(null);
  const [, setTick] = useState(0);

  useEffect(() => {
    actionsRef.current = actions;
    viewChangeRef.current = onViewChange;
  });

  useEffect(() => {
    const forward = name => (...args) => (actionsRef.current && actionsRef.current[name]
      ? actionsRef.current[name](...args) : undefined);

    const created = createBuildingEngine({
      canvas: canvasRef.current,
      stage: stageRef.current,
      lengthInput: inputRef.current,
      canEdit: Boolean(canEdit),
      fixedLayout: Boolean(fixedLayout),
      actions: {
        saveLayout: forward("saveLayout"),
        createDevice: forward("createDevice"),
        moveDevice: forward("moveDevice"),
        createLink: forward("createLink"),
        placeTap: forward("placeTap"),
        attachTap: forward("attachTap"),
        deleteSelection: forward("deleteSelection")
      },
      onViewChange: () => {
        setTick(t => t + 1);
        if (viewChangeRef.current) {
          viewChangeRef.current();
        }
      }
    });

    created.view().units = units;
    if (labels) {
      created.view().labels = labels;
    }
    engineRef.current = created;
    setEngine(created);
    if (onEngine) {
      onEngine(created);
    }

    return () => {
      created.destroy();
      engineRef.current = null;
      if (onEngine) {
        onEngine(null);
      }
    };
  }, [canEdit]);

  useEffect(() => {
    if (!engine || !model) {
      return;
    }

    // A model that arrives while something is dragged would take the dragged object away.
    let timer = null;
    const apply = () => {
      if (engine.isDragging()) {
        timer = setTimeout(apply, 100);
        return;
      }

      engine.setModel(model);
    };
    apply();

    return () => {
      if (timer) {
        clearTimeout(timer);
      }
    };
  }, [engine, model]);

  useEffect(() => {
    if (engine) {
      engine.set("overlay", overlay ? overlay : null);
    }
  }, [engine, overlay]);

  useEffect(() => {
    if (engine && engine.view().units !== units) {
      engine.set("units", units);
    }
  }, [engine, units]);

  const toggleFullScreen = () => {
    if (document.fullscreenElement) {
      document.exitFullscreen();
    } else if (stageRef.current.requestFullscreen) {
      stageRef.current.requestFullscreen().catch(() => {});
    }
  };

  const view = engine ? engine.view() : null;
  const floorView = view && view.mode === "floor";

  const toolbar = () => {
    if (!view) {
      return null;
    }

    const options = [
      {id: "building-view", label: "View", value: view.mode, onChange: v => engine.setMode(v),
        options: [["building", "Building"], ["floor", "Floor Plan"]]}
    ];

    if (floorView) {
      options.push({id: "building-floor", label: "Floor", value: view.edFloor || "",
        onChange: v => { engine.select(null); engine.setMode("floor", v); },
        options: model.floors.slice().reverse().map(f => [f.id, floorTitle(f) + (f.name ? " " + f.name : "")])});
    }

    const item = (key, title, start) => (
      <button key={key} type="button" className="dropdown-item" onClick={start}>{title}</button>
    );

    const createMenu = (
      <>
        <div className="dropdown d-inline-block me-1 mb-2">
          {/* The class must not change: Bootstrap keeps the open state of the menu in it. */}
          <button type="button" className="btn btn-sm btn-outline-secondary dropdown-toggle" data-bs-toggle="dropdown"
                  aria-expanded="false">
            Create
          </button>

          <div className="dropdown-menu building-create-menu">
            <div>
              <h6 className="dropdown-header">Floor Plan</h6>
              {item("outline", "Outer Walls", () => engine.setTool("outline"))}
              {item("room", "Room", () => engine.setTool("room"))}
              {item("stairs", "Staircase", () => engine.setTool("stairs"))}
              {item("elevator", "Elevator", () => engine.setTool("elevator"))}
              {item("riser", "Riser", () => engine.setTool("riser"))}
              {item("wall", "Wall", () => engine.setTool("wall"))}
              {item("door", "Door", () => engine.setTool("door"))}
            </div>

            <div>
              <h6 className="dropdown-header">Outdoor Area</h6>
              {Object.entries(OUTDOOR_TYPES).map(([key, type]) => item(key, type.label, () => {
                engine.set("outUse", key);
                engine.setTool("outdoor");
              }))}
            </div>

            <div>
              <h6 className="dropdown-header">Surroundings</h6>
              {item("street", "Street", () => engine.setTool("street"))}
              {item("property", "Property Line", () => engine.setTool("property"))}
              {item("neighbor", "Neighboring Building", () => engine.setTool("neighbor"))}
              {Object.entries(LANDMARK_TYPES).map(([key, type]) => item("landmark-" + key, type.label, () => {
                engine.set("landmark", key);
                engine.setTool("landmark");
              }))}
            </div>

            <div>
              <h6 className="dropdown-header">Infrastructure</h6>
              {Object.entries(DEVICE_TYPES).map(([key, type]) => item(key, type.label, () => {
                engine.set("devType", key);
                engine.setTool("device");
              }))}
              {item("link", "Connection", () => engine.setTool("link"))}
            </div>
          </div>
        </div>

        {view.tool !== "select" ?
          <button type="button" className="btn btn-sm btn-outline-secondary me-1 mb-2" onClick={() => engine.setTool("select")}>
            Cancel
          </button> : null}
      </>
    );

    const shown = [["on", "Shown"], ["off", "Hidden"]];
    const display = [
      {id: "building-labels", label: "Labels", value: view.labels, onChange: v => engine.set("labels", v),
        options: [["infra", "Infrastructure"], ["all", "All"], ["off", "None"]]},
      {id: "building-layer-taps", label: "Taps", value: view.layers.taps ? "on" : "off",
        onChange: v => engine.setLayer("taps", v === "on"), options: shown},
      {id: "building-layer-infra", label: "Infrastructure", value: view.layers.infra ? "on" : "off",
        onChange: v => engine.setLayer("infra", v === "on"), options: shown},
      {id: "building-layer-links", label: "Connections", value: view.layers.links ? "on" : "off",
        onChange: v => engine.setLayer("links", v === "on"), options: shown}
    ];

    if (floorView) {
      display.push({id: "building-dims", label: "Wall Lengths", value: view.dims ? "all" : "selected",
        onChange: v => engine.set("dims", v === "all"), options: [["selected", "Outer Walls and Selection"], ["all", "All"]]});
      display.push({id: "building-ghost", label: "Floor Below", value: view.ghost ? "on" : "off",
        onChange: v => engine.set("ghost", v === "on"), options: shown});
    } else {
      display.push({id: "building-peel", label: "Other Floors", value: view.peel ? "on" : "off",
        onChange: v => engine.set("peel", v === "on"), options: [["on", "Outlines"], ["off", "Shown"]]});
      display.push({id: "building-nav", label: "Drag", value: view.nav, onChange: v => engine.set("nav", v),
        options: [["rotate", "Rotates"], ["move", "Moves"]]});
    }

    return (
      <div className="d-flex flex-wrap align-items-center">
        {options.map(o => <VizOptionSelect key={o.id} option={o} />)}

        {canEdit ? createMenu : null}

        <div className="ms-auto mb-2 d-flex flex-wrap align-items-center justify-content-end">
          {controls}
          <VizDisplayMenu options={display} />
        </div>
      </div>
    );
  };

  return (
    <>
      {toolbar()}

      <div className="building-stage" ref={stageRef} style={height ? {height: height} : null}>
        <canvas ref={canvasRef} tabIndex={0} aria-label="Building and floor plan" />

        <div className="building-stage-controls">
          <button type="button" className="btn btn-sm btn-outline-secondary" title="Zoom in"
                  onClick={() => engine && engine.zoomBy(1.3)}>
            <i className="fa-solid fa-plus" />
          </button>
          <button type="button" className="btn btn-sm btn-outline-secondary" title="Zoom out"
                  onClick={() => engine && engine.zoomBy(1 / 1.3)}>
            <i className="fa-solid fa-minus" />
          </button>
          <button type="button" className="btn btn-sm btn-outline-secondary" title="Fit to view"
                  onClick={() => engine && engine.fit()}>
            <i className="fa-solid fa-expand" />
          </button>
          <button type="button" className="btn btn-sm btn-outline-secondary" title="Full screen"
                  onClick={toggleFullScreen}>
            <i className="fa-solid fa-maximize" />
          </button>
        </div>

        {engine ? <div className="building-stage-hint">{engine.hint()}</div> : null}

        <input ref={inputRef} className="building-length-input" hidden={true} aria-label="Wall length"
               autoComplete="off" />
      </div>
    </>
  );

}
