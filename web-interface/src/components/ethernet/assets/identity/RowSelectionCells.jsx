import React from "react";

export function SelectAllRowsCell({selection}) {
  return (
    <th>
      <input className="form-check-input" type="checkbox" title="Select all rows of this page"
             checked={selection.allSelected} onChange={selection.toggleAll} />
    </th>
  )
}

export function SelectRowCell({selection, uuid}) {
  return (
    <td>
      <input className="form-check-input" type="checkbox"
             checked={selection.selected.includes(uuid)} onChange={() => selection.toggle(uuid)} />
    </td>
  )
}
