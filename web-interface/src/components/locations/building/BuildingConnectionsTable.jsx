import React, {useState} from "react";
import {deviceById, formatSpeed} from "./BuildingModel";
import Paginator from "../../misc/Paginator";
import useRowSelection from "../../ethernet/assets/identity/useRowSelection";

const PER_PAGE = 15;

export default function BuildingConnectionsTable({model, view, onSelect, canEdit, onDelete}) {

  const [page, setPage] = useState(1);

  const shown = Math.max(1, Math.min(page, Math.ceil(model.links.length / PER_PAGE)));
  const rows = model.links.slice((shown - 1) * PER_PAGE, shown * PER_PAGE);
  const selection = useRowSelection(rows, "id");

  if (model.links.length === 0) {
    return <div className="alert alert-info mb-0">No connections found.</div>;
  }

  const selected = view.sel && view.sel.type === "link" ? view.sel.id : null;
  const name = id => { const device = deviceById(model, id); return device ? device.name : "n/a"; };

  return (
    <>
      {canEdit ?
        <button type="button" className="btn btn-sm btn-danger mb-2" disabled={selection.selected.length === 0}
                onClick={() => { onDelete(selection.selected); selection.clear(); }}>
          Delete Selected
        </button> : null}

      <table className="table table-sm table-hover table-striped">
        <thead>
        <tr>
          {canEdit ?
            <th>
              <input className="form-check-input" type="checkbox" title="Check all rows of this page"
                     checked={selection.allSelected} onChange={selection.toggleAll} />
            </th> : null}
          <th>From</th>
          <th>To</th>
          <th>Speed</th>
        </tr>
        </thead>
        <tbody>
        {rows.map(link => (
          <tr key={link.id} className={"building-row" + (link.id === selected ? " table-active" : "")}
              onClick={() => onSelect(link)}>
            {canEdit ?
              <td onClick={(e) => e.stopPropagation()}>
                <input className="form-check-input" type="checkbox" checked={selection.selected.includes(link.id)}
                       aria-label={"Select " + name(link.a) + " to " + name(link.b)} onChange={() => selection.toggle(link.id)} />
              </td> : null}
            <td className="machine-data">{name(link.a)}</td>
            <td className="machine-data">{name(link.b)}</td>
            <td>{formatSpeed(link.speed)}</td>
          </tr>
        ))}
        </tbody>
      </table>

      {model.links.length > PER_PAGE ?
        <Paginator itemCount={model.links.length} perPage={PER_PAGE} setPage={setPage} page={shown} /> : null}
    </>
  );

}
