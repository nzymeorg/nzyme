import React, {useEffect, useRef, useState} from "react";
import Dot11Service from "../../../../services/Dot11Service";
import {banditSourceToName} from "../BanditSources";

const dot11Service = new Dot11Service();

const RESULTS = 25;

export default function BanditPicker({id, organizationId, tenantId, selected, onSelect}) {

  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [active, setActive] = useState(-1);
  const [results, setResults] = useState(null);
  const [failed, setFailed] = useState(false);
  const [searchable, setSearchable] = useState(false);

  const root = useRef(null);
  const toggle = useRef(null);
  const searchInput = useRef(null);
  const activeItem = useRef(null);

  const search = query.trim();

  useEffect(() => {
    if (!open) {
      return undefined;
    }

    const request = new AbortController();
    const filters = search ? {name: [{field: "name", operator: "contains", value: search}]} : {};

    setFailed(false);

    const timer = setTimeout(() => {
      dot11Service.findBanditDefinitions(organizationId, tenantId, filters, "name", "ASC", RESULTS, 0, (response) => {
        setResults({search: search, total: response.total, bandits: response.definitions});
        if (search === "") {
          setSearchable(response.total > response.definitions.length);
        }
      }, () => setFailed(true), request.signal);
    }, search ? 300 : 0);

    return () => {
      clearTimeout(timer);
      request.abort();
    }
  }, [open, search, organizationId, tenantId]);

  useEffect(() => {
    if (open && searchable && searchInput.current) {
      searchInput.current.focus();
    }
  }, [open, searchable]);

  const isSelected = (bandit) => {
    if (!bandit) {
      return !selected;
    }

    return Boolean(selected) && selected.source === bandit.source && selected.id === bandit.id;
  }

  const options = [];
  if (search === "") {
    options.push(null);
  }
  if (results && !failed) {
    results.bandits.forEach((bandit) => options.push(bandit));
  }

  const highlighted = active >= 0 ? Math.min(active, options.length - 1) : options.findIndex(isSelected);

  useEffect(() => {
    if (open && activeItem.current) {
      activeItem.current.scrollIntoView({block: "nearest"});
    }
  }, [open, highlighted, results]);

  const show = () => {
    setQuery("");
    setActive(-1);
    setOpen(true);
  }

  const close = () => {
    setOpen(false);
    if (root.current && root.current.contains(document.activeElement)) {
      toggle.current.focus();
    }
  }

  const pick = (bandit) => {
    close();
    if (!isSelected(bandit)) {
      onSelect(bandit ? {source: bandit.source, id: bandit.id, name: bandit.name} : null);
    }
  }

  const onKeyDown = (e) => {
    switch (e.key) {
      case "ArrowDown":
        e.preventDefault();
        if (open) {
          setActive(Math.min(highlighted + 1, options.length - 1));
        } else {
          show();
        }
        break;
      case "ArrowUp":
        if (open) {
          e.preventDefault();
          setActive(Math.max(highlighted - 1, 0));
        }
        break;
      case "Enter":
        if (!open) {
          break;
        }

        // Never submits the form this is part of. The list of an earlier search is not picked from.
        e.preventDefault();
        if (highlighted >= 0 && (!results || results.search === search)) {
          pick(options[highlighted]);
        }
        break;
      case "Escape":
        if (open) {
          e.preventDefault();
          close();
        }
        break;
      default:
    }
  }

  const onBlur = (e) => {
    if (!root.current.contains(e.relatedTarget)) {
      setOpen(false);
    }
  }

  return (
      <div className="position-relative" ref={root} onKeyDown={onKeyDown} onBlur={onBlur}>
        <button type="button" className="form-select text-start text-truncate" id={id} ref={toggle}
                role="combobox" aria-haspopup="listbox" aria-expanded={open} aria-controls={id + "-list"}
                onClick={() => { if (open) { close(); } else { show(); } }}>
          {selected ? <span><bdi>{selected.name}</bdi> ({banditSourceToName(selected.source)})</span> : "All Bandits"}
        </button>

        {open ?
            <div className="dropdown-menu show w-100">
              {searchable ?
                  <div className="pb-1">
                    <input type="text" className="form-control form-control-sm" ref={searchInput} autoComplete="off"
                           spellCheck={false} maxLength={128} aria-label="Search bandits by name"
                           aria-controls={id + "-list"} placeholder="Search by name"
                           value={query} onChange={(e) => { setQuery(e.target.value); setActive(0); }} />
                  </div> : null}

              <ul className="list-unstyled mb-0" id={id + "-list"} role="listbox" tabIndex={-1}
                  style={{maxHeight: 280, overflowY: "auto"}}>
                {options.map((bandit, i) => {
                  return (
                      <li key={bandit ? bandit.source + ":" + bandit.id : "all"} role="option"
                          aria-selected={isSelected(bandit)} ref={i === highlighted ? activeItem : null}>
                        {/* The pointer must not take the focus away, or the list closes before the click arrives. */}
                        <button type="button" tabIndex={-1}
                                className={"dropdown-item text-wrap text-break" + (i === highlighted ? " active" : "")}
                                onMouseDown={(e) => e.preventDefault()}
                                onClick={() => pick(bandit)}>
                          {bandit ?
                              <span>
                                <bdi>{bandit.name}</bdi> ({banditSourceToName(bandit.source, bandit.source_title)})
                              </span> : "All Bandits"}
                        </button>
                      </li>
                  )
                })}

                {failed ? <li className="dropdown-item-text text-warning">The bandits could not be loaded.</li> : null}
                {!failed && !results ? <li className="dropdown-item-text text-muted">Loading ...</li> : null}
                {!failed && results && results.total === 0 ?
                    <li className="dropdown-item-text text-muted">No bandits found.</li> : null}
                {!failed && results && results.total > results.bandits.length ?
                    <li className="dropdown-item-text text-muted">
                      The list shows the first {RESULTS} bandits. Search by name to narrow it down.
                    </li> : null}
              </ul>
            </div> : null}
      </div>
  )

}
