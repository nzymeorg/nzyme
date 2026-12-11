import React, {useState} from "react";
import numeral from "numeral";
import {deviceTypeLabel, floorById, floorLabel} from "./BuildingModel";
import Paginator from "../../misc/Paginator";
import useRowSelection from "../../ethernet/assets/identity/useRowSelection";
import EthernetMacAddress from "../../shared/context/macs/EthernetMacAddress";

const PER_PAGE = 15;

export default function BuildingInfrastructureTable({model, view, onSelect, canEdit, onDelete}) {

  const [page, setPage] = useState(1);

  const shown = Math.max(1, Math.min(page, Math.ceil(model.devices.length / PER_PAGE)));
  const rows = model.devices.slice((shown - 1) * PER_PAGE, shown * PER_PAGE);
  const selection = useRowSelection(rows, "id");

  if (model.devices.length === 0) {
    return <div className="alert alert-info mb-0">No infrastructure found.</div>;
  }

  const selected = view.sel && view.sel.type === "device" ? view.sel.id : null;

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
          <th>Name</th>
          <th>Type</th>
          <th className="d-none d-md-table-cell">MAC Address</th>
          <th>Floor</th>
          <th>Connections</th>
        </tr>
        </thead>
        <tbody>
        {rows.map(device => {
          const floor = floorById(model, device.floor);
          return (
            <tr key={device.id} className={"building-row" + (device.id === selected ? " table-active" : "")}
                onClick={() => onSelect(device)}>
              {canEdit ?
                <td onClick={(e) => e.stopPropagation()}>
                  <input className="form-check-input" type="checkbox" checked={selection.selected.includes(device.id)}
                         aria-label={"Select " + device.name} onChange={() => selection.toggle(device.id)} />
                </td> : null}
              <td className="machine-data">{device.name}</td>
              <td>{deviceTypeLabel(device)}</td>
              <td className="d-none d-md-table-cell">
                {device.mac ?
                  <span onClick={(e) => e.stopPropagation()}>
                    <EthernetMacAddress address={device.mac} withAssetLink={true}
                                        addressWithContext={device.macContext && device.macContext.address === device.mac
                                          ? device.macContext : null} />
                  </span> : <span className="text-muted">None</span>}
              </td>
              <td>{floor ? floorLabel(floor) : "n/a"}</td>
              <td>{numeral(model.links.filter(l => l.a === device.id || l.b === device.id).length).format("0,0")}</td>
            </tr>
          );
        })}
        </tbody>
      </table>

      {model.devices.length > PER_PAGE ?
        <Paginator itemCount={model.devices.length} perPage={PER_PAGE} setPage={setPage} page={shown} /> : null}
    </>
  );

}
