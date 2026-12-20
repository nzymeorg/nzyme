import React, {useContext, useRef} from "react";
import {Link} from "react-router-dom";

const CloseMenu = React.createContext(() => {});

const flatten = (children) => {
  return React.Children.toArray(children).flatMap((child) => {
    if (!React.isValidElement(child)) {
      return [];
    }

    return child.type === React.Fragment ? flatten(child.props.children) : [child];
  });
}

/*
 * The menu is left out if it has no entries, so an entry that depends on a permission has to be left out by the page
 * and not by a component that renders nothing.
 */
export default function PageActions({back = null, help = null, children = null}) {

  const toggle = useRef(null);
  const actions = flatten(children);

  if (actions.length === 0 && !back && !help) {
    return null;
  }

  // A page that goes away with its menu open would leave the menu's listeners behind, so the menu is closed first.
  const close = () => {
    if (!toggle.current) {
      return;
    }

    if (toggle.current.getAttribute("aria-expanded") === "true") {
      toggle.current.click();
    }

    // Not within the key event that ran the entry: the same key would open the menu again.
    setTimeout(() => toggle.current && toggle.current.focus(), 0);
  }

  return (
      <div className="d-inline-flex flex-wrap justify-content-end gap-1 align-items-start text-start">
        {help ? <a className="btn btn-secondary" href={help} target="_blank" rel="noreferrer">Help</a> : null}

        {actions.length > 0 ?
            <div className="dropdown">
              <button type="button" className="btn btn-secondary dropdown-toggle" data-bs-toggle="dropdown"
                      aria-expanded="false" ref={toggle}>
                Actions
              </button>

              <ul className="dropdown-menu dropdown-menu-end">
                <CloseMenu.Provider value={close}>{actions}</CloseMenu.Provider>
              </ul>
            </div> : null}

        {back ? <Link className="btn btn-primary" to={back}>Back</Link> : null}
      </div>
  )

}

export function PageAction({to = null, href = null, onClick = null, danger = false, disabled = false, children,
                             ...rest}) {

  const close = useContext(CloseMenu);

  const className = "dropdown-item" + (danger && !disabled ? " text-danger" : "");

  const run = (e) => {
    close();

    if (onClick) {
      onClick(e);
    }
  }

  if (to && !disabled) {
    return <li><Link className={className} to={to} onClick={run} {...rest}>{children}</Link></li>
  }

  if (href && !disabled) {
    return (
        <li>
          <a className={className} href={href} target="_blank" rel="noreferrer" onClick={run} {...rest}>{children}</a>
        </li>
    )
  }

  return (
      <li>
        <button type="button" className={className} disabled={disabled} onClick={run} {...rest}>{children}</button>
      </li>
  )

}
