import React, {useEffect, useId, useState} from "react";
import PivotLink from "./PivotLink";

const HIDE_DURATION_MS = 300;

export default function PivotsDrawer({groups, title}) {

  const id = useId();

  const [open, setOpen] = useState(false);
  // Bootstrap hides the offcanvas as soon as "show" is gone. "hiding" keeps it visible for the slide-out.
  const [hiding, setHiding] = useState(false);

  const close = () => {
    if (!open || hiding) return;
    setHiding(true);
  }

  useEffect(() => {
    if (!hiding) return undefined;
    const timer = window.setTimeout(() => {
      setHiding(false);
      setOpen(false);
    }, HIDE_DURATION_MS);
    return () => window.clearTimeout(timer);
  }, [hiding]);

  useEffect(() => {
    if (!open) return undefined;
    const onKey = (e) => {
      if (e.key === "Escape") close();
    };
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open, hiding]);

  return (
    <React.Fragment>
      <button type="button"
              className="pivots-tab"
              title={title}
              aria-controls={id}
              aria-expanded={open}
              onClick={() => setOpen(true)}>
        Pivot
      </button>

      {open && <div className={"offcanvas-backdrop fade" + (hiding ? "" : " show")} onClick={close} />}

      <div id={id}
           className={"offcanvas offcanvas-end pivots-drawer" + (open ? " show" : "") + (hiding ? " hiding" : "")}
           tabIndex={-1}
           role="dialog"
           aria-modal={open}
           aria-labelledby={id + "-title"}>
        <div className="offcanvas-header">
          <h3 className="offcanvas-title" id={id + "-title"}>
            Pivot
          </h3>
          <button type="button" className="btn-close" aria-label="Close" onClick={close} />
        </div>
        <div className="offcanvas-body">
          {groups.map((group) => (
            <div className="pivots-group" key={group.title}>
              <h6>{group.title}</h6>
              <ul className="list-unstyled">
                {group.links.map((link) => (
                  <li key={link.key || link.title}><PivotLink to={link.to}>{link.title}</PivotLink></li>
                ))}
              </ul>
              {group.note ? <p className="text-muted">{group.note}</p> : null}
            </div>
          ))}
        </div>
      </div>
    </React.Fragment>
  )

}
