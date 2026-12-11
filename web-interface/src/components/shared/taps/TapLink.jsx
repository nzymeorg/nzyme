import React, {useContext} from "react";
import {UserContext} from "../../../App";
import ApiRoutes from "../../../util/ApiRoutes";
import PivotLink from "../PivotLink";

export default function TapLink({uuid, name, icon}) {

  const user = useContext(UserContext);

  if (!uuid || !(user.is_orgadmin || user.is_superadmin)) {
    return <span>{name}</span>;
  }

  if (icon) {
    return (
      <span onClick={(e) => e.stopPropagation()}>
        {name} <PivotLink to={ApiRoutes.SYSTEM.TAPS.DETAILS(uuid)} title={name} icon={true} />
      </span>
    );
  }

  return <PivotLink to={ApiRoutes.SYSTEM.TAPS.DETAILS(uuid)}>{name}</PivotLink>;

}
