import React, {useMemo, useState} from "react";
import {tapPlacement} from "./BuildingModel";
import Paginator from "../../misc/Paginator";
import TapLink from "../../shared/taps/TapLink";

const PER_PAGE = 15;

export default function BuildingTapsTable({model, view, locationId, canEdit, onSelect, onPlace}) {

  const [page, setPage] = useState(1);
  const [filter, setFilter] = useState("");

  const taps = useMemo(() => {
    const text = filter.trim().toLowerCase();
    return model.taps
      .filter(tap => !text || tap.name.toLowerCase().includes(text))
      .sort((a, b) => (a.locationId === locationId ? 0 : 1) - (b.locationId === locationId ? 0 : 1)
        || a.name.localeCompare(b.name));
  }, [model.taps, filter, locationId]);

  if (model.taps.length === 0) {
    return <div className="alert alert-info mb-0">No taps found.</div>;
  }

  const selected = view.sel && view.sel.type === "tap" ? view.sel.id : null;
  const shown = Math.max(1, Math.min(page, Math.ceil(taps.length / PER_PAGE)));

  return (
    <>
      {model.taps.length > PER_PAGE ?
        <input type="text" className="form-control form-control-sm mb-2" value={filter} placeholder="Filter by name"
               aria-label="Filter taps by name" autoComplete="off"
               onChange={(e) => { setFilter(e.target.value); setPage(1); }} /> : null}

      {taps.length === 0 ? <div className="alert alert-info mb-0">No taps found.</div> :
        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th>Name</th>
            <th>Status</th>
            <th>Placement</th>
            {canEdit ? <th>&nbsp;</th> : null}
          </tr>
          </thead>
          <tbody>
          {taps.slice((shown - 1) * PER_PAGE, shown * PER_PAGE).map(tap => (
            <tr key={tap.id} className={"building-row" + (tap.id === selected ? " table-active" : "")} onClick={() => onSelect(tap)}>
              <td className="machine-data"><TapLink uuid={tap.id} name={tap.name} icon={true} /></td>
              <td>
                {tap.online ? <span className="text-success"><i className="fa fa-circle"></i> Online</span>
                  : <span className="text-danger"><i className="fa fa-circle"></i> Offline</span>}
              </td>
              <td>{tapPlacement(model, tap, locationId)}</td>
              {canEdit ?
                <td className="text-end">
                  <a href="#" onClick={(e) => { e.preventDefault(); e.stopPropagation(); onPlace(tap); }}>
                    {tap.pos || tap.att ? "Move" : "Place"}
                  </a>
                </td> : null}
            </tr>
          ))}
          </tbody>
        </table>}

      {taps.length > PER_PAGE ?
        <Paginator itemCount={taps.length} perPage={PER_PAGE} setPage={setPage} page={shown} /> : null}
    </>
  );

}
