import React, {useEffect, useRef, useState} from "react";

const RESULTS = 25;

export default function ListPicker({id, selected, onSelect, isSame, itemKey, renderItem, allLabel, itemsName, load,
                                    loadKey}) {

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

    setFailed(false);

    const timer = setTimeout(() => {
      load(search, RESULTS, (response) => {
        setResults({search: search, total: response.total, items: response.items});
        if (search === "") {
          setSearchable(response.total > response.items.length);
        }
      }, () => setFailed(true), request.signal);
    }, search ? 300 : 0);

    return () => {
      clearTimeout(timer);
      request.abort();
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, search, loadKey]);

  useEffect(() => {
    if (open && searchable && searchInput.current) {
      searchInput.current.focus();
    }
  }, [open, searchable]);

  // Bootstrap takes Escape inside any .dropdown-menu before React sees it, and throws when the menu has no toggle
  // of its own. The key is handled here, before it gets there.
  useEffect(() => {
    if (!open) {
      return undefined;
    }

    const onEscape = (e) => {
      if (e.key === "Escape" && root.current && root.current.contains(e.target)) {
        e.preventDefault();
        e.stopPropagation();
        setOpen(false);
        toggle.current.focus();
      }
    }

    window.addEventListener("keydown", onEscape, true);

    return () => window.removeEventListener("keydown", onEscape, true);
  }, [open]);

  const isSelected = (item) => {
    if (!item) {
      return !selected;
    }

    return Boolean(selected) && isSame(selected, item);
  }

  const options = [];
  if (search === "") {
    options.push(null);
  }
  if (results && !failed) {
    results.items.forEach((item) => options.push(item));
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

  const pick = (item) => {
    close();
    if (!isSelected(item)) {
      onSelect(item);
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

        e.preventDefault();
        if (highlighted >= 0 && (!results || results.search === search)) {
          pick(options[highlighted]);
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
        <button type="button" className="form-select text-start" id={id} ref={toggle}
                role="combobox" aria-haspopup="listbox" aria-expanded={open} aria-controls={id + "-list"}
                onClick={() => { if (open) { close(); } else { show(); } }}>
          {/* Without a width of its own, a long name does not widen the form around the picker. */}
          <span className="d-block text-truncate" style={{width: 0, minWidth: "100%"}}>
            {selected ? renderItem(selected) : allLabel}
          </span>
        </button>

        {open ?
            <div className="dropdown-menu show w-100">
              {searchable ?
                  <div className="pb-1">
                    <input type="text" className="form-control form-control-sm" ref={searchInput} autoComplete="off"
                           spellCheck={false} maxLength={128} aria-label={"Search " + itemsName + " by name"}
                           aria-controls={id + "-list"} placeholder="Search by name"
                           value={query} onChange={(e) => { setQuery(e.target.value); setActive(0); }} />
                  </div> : null}

              <ul className="list-unstyled mb-0" id={id + "-list"} role="listbox" tabIndex={-1}
                  style={{maxHeight: 280, overflowY: "auto"}}>
                {options.map((item, i) => {
                  return (
                      <li key={item ? itemKey(item) : "all"} role="option"
                          aria-selected={isSelected(item)} ref={i === highlighted ? activeItem : null}>
                        {/* The pointer must not take the focus away, or the list closes before the click arrives. */}
                        <button type="button" tabIndex={-1}
                                className={"dropdown-item text-wrap text-break" + (i === highlighted ? " active" : "")}
                                onMouseDown={(e) => e.preventDefault()}
                                onClick={() => pick(item)}>
                          {item ? renderItem(item) : allLabel}
                        </button>
                      </li>
                  )
                })}

                {failed ? <li className="dropdown-item-text text-warning">The {itemsName} could not be loaded.</li> : null}
                {!failed && !results ? <li className="dropdown-item-text text-muted">Loading ...</li> : null}
                {!failed && results && results.total === 0 ?
                    <li className="dropdown-item-text text-muted">No {itemsName} found.</li> : null}
                {!failed && results && results.total > results.items.length ?
                    <li className="dropdown-item-text text-muted">
                      The list shows the first {RESULTS} {itemsName}. Search by name to narrow it down.
                    </li> : null}
              </ul>
            </div> : null}
      </div>
  )

}
