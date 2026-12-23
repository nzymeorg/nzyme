import React, {useContext} from 'react';
import {Link} from "react-router-dom";
import {userHasPermission} from "../../util/Tools";
import {UserContext} from "../../App";

export default function SectionMenuBar({items, activeRoute}) {

  const user = useContext(UserContext);

  const visible = (item) => (!item.with_permission || userHasPermission(user, item.with_permission))
      && (!item.administrators_only || user.is_orgadmin || user.is_superadmin);

  return (
      <ul className="nav nav-tabs section-menu-bar">
        {items.map((item, i) => {
          if (!visible(item)) {
            return null;
          }

          if (item.children) {
            const children = item.children.filter(visible);
            const activeChild = children.find((child) => child.href === activeRoute);
            const active = activeChild !== undefined;

            return (
                <li key={i} className="nav-item dropdown">
                  <a className={"nav-link dropdown-toggle " + (active ? "active" : "")} href="#" role="button"
                     data-bs-toggle="dropdown" aria-expanded="false" onClick={(e) => e.preventDefault()}>
                    {active ? item.name + ": " + activeChild.name : item.name}
                  </a>
                  <ul className="dropdown-menu">
                    {children.map((child, j) => (
                        <li key={j}>
                          <Link className={"dropdown-item " + (child.href === activeRoute ? "active" : "")}
                                to={child.href}>
                            {child.name}
                          </Link>
                        </li>
                    ))}
                  </ul>
                </li>
            )
          }

          return (
              <li key={i} className="nav-item">
                <Link className={"nav-link " + (item.href === activeRoute ? "active" : "")} to={item.href}>
                  {item.name}
                </Link>
              </li>
          )
        })}
      </ul>
  )

}
