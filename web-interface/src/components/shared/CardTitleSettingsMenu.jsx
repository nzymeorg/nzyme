import React from "react";
import {VizMenuItems} from "./viz/VizMenu";

export default function CardTitleSettingsMenu({items, disabled = false}) {

  if (!items || items.length === 0) {
    return null;
  }

  return (
      <span className="dropdown d-inline-block">
        <button type="button" className="btn card-title-option" title="Settings" data-bs-toggle="dropdown"
                aria-expanded="false" disabled={disabled}>
          <i className="fa-solid fa-gear"></i>
        </button>

        <VizMenuItems items={items} />
      </span>
  )

}
