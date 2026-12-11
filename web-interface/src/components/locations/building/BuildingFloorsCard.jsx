import React, {useEffect, useState} from "react";
import {floorLabel, floorName, floorsWithLayoutOf, floorTitle, layoutRoot} from "./BuildingModel";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import Paginator from "../../misc/Paginator";

const COLLAPSE_FROM = 3;
const PER_PAGE = 25;

export default function BuildingFloorsCard({model, view, canEdit, onSelect, onCreate}) {

  const [expanded, setExpanded] = useState({});
  const [page, setPage] = useState(1);

  const layoutText = (floor) => {
    const root = layoutRoot(model, floor), shared = floorsWithLayoutOf(model, floor).length;
    if (root !== floor) {
      return "Layout of " + floorTitle(root);
    }

    return shared > 1 ? "Own, used by " + shared + " floors" : "Own";
  };

  // The click goes on to the row, which is the larger target.
  const follow = e => e.preventDefault();

  const floors = model.floors.slice().reverse();
  const rows = [];
  let currentRow = -1;
  for (let i = 0; i < floors.length;) {
    const floor = floors[i];
    let j = i;
    if (floor.layoutOf) {
      while (j + 1 < floors.length && floors[j + 1].layoutOf === floor.layoutOf) {
        j++;
      }
    }

    const run = floors.slice(i, j + 1), key = run[run.length - 1].id;
    const open = expanded[key] || run.some(f => f.id === view.cur);
    if (run.length >= COLLAPSE_FROM && !open) {
      rows.push(
        <tr key={"run-" + key} className="building-floor-run" onClick={() => setExpanded({...expanded, [key]: true})}>
          <td>
            <a href="#" onClick={follow}>
              <i className="fa-solid fa-caret-right" /> {floorLabel(run[run.length - 1])} to {floorLabel(run[0])}
            </a>
          </td>
          <td>{run.length} floors</td>
          <td>{layoutText(floor)}</td>
        </tr>
      );
    } else {
      for (const f of run) {
        if (f.id === view.cur) {
          currentRow = rows.length;
        }
        rows.push(
          <tr key={f.id} className={"building-row" + (f.id === view.cur ? " table-active" : "")} onClick={() => onSelect(f)}>
            <td className={run.length >= COLLAPSE_FROM ? "ps-3" : null}>{floorLabel(f)}</td>
            <td><a href="#" onClick={follow}>{floorName(f)}</a></td>
            <td>{layoutText(f)}</td>
          </tr>
        );
      }
    }
    i = j + 1;
  }

  const currentPage = currentRow < 0 ? null : Math.floor(currentRow / PER_PAGE) + 1;
  useEffect(() => {
    if (currentPage) {
      setPage(currentPage);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [view.cur]);

  const shown = Math.max(1, Math.min(page, Math.ceil(rows.length / PER_PAGE)));

  return (
    <div className="card">
      <div className="card-body">
        <CardTitleWithControls title="Floors" slim={true} />

        <div className="building-floors mt-2">
          <table className="table table-sm table-hover mb-0">
            <thead>
            <tr>
              <th>Floor</th>
              <th>Name</th>
              <th>Layout</th>
            </tr>
            </thead>
            <tbody>{rows.slice((shown - 1) * PER_PAGE, shown * PER_PAGE)}</tbody>
          </table>
        </div>

        {rows.length > PER_PAGE ?
          <div className="mt-2">
            <Paginator itemCount={rows.length} perPage={PER_PAGE} setPage={setPage} page={shown} />
          </div> : null}

        {canEdit ?
          <button type="button" className="btn btn-sm btn-secondary mt-3" onClick={onCreate}>Create Floor</button>
          : null}
      </div>
    </div>
  );

}
