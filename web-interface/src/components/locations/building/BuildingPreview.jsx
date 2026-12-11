import React, {useEffect, useMemo, useState} from "react";
import {Link} from "react-router-dom";
import LocationsService from "../../../services/LocationsService";
import ApiRoutes from "../../../util/ApiRoutes";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import BuildingView from "./BuildingView";
import {buildingFromApi, deviceById, linkById, tapById} from "./BuildingModel";

const locationsService = new LocationsService();

function floorOfTap(model, tap) {
  if (tap.pos) {
    return tap.pos.floor;
  }

  const link = tap.att && tap.att.link ? linkById(model, tap.att.link) : null;
  const device = tap.att ? deviceById(model, tap.att.device || (link ? link.a : null)) : null;

  return device ? device.floor : null;
}

export default function BuildingPreview({locationId, organizationId, tenantId, tapId, height = 440}) {

  const [selectedOrganizationId, selectedTenantId] = useSelectedTenant();

  const [building, setBuilding] = useState(null);
  const [engine, setEngine] = useState(null);

  useEffect(() => {
    let current = true;
    setBuilding(null);
    locationsService.findBuilding(locationId, organizationId, tenantId, found => current && setBuilding(found), () => {});

    return () => {
      current = false;
    };
  }, [locationId, organizationId, tenantId]);

  const drawn = building && building.floors.some(floor => floor.shapes && floor.shapes.length > 0);
  const model = useMemo(() => building && (drawn || tapId) ? buildingFromApi(building) : null, [building, drawn, tapId]);

  const tap = model && tapId ? tapById(model, tapId) : null;
  const tapFloor = tap ? floorOfTap(model, tap) : null;

  useEffect(() => {
    if (engine && tapFloor) {
      engine.select({type: "tap", id: tapId});
      engine.focusFloor(tapFloor);
    }
  }, [engine, tapId, tapFloor]);

  if (!model) {
    return null;
  }

  if (tapId && (!drawn || !tapFloor)) {
    // The building page works on the selected tenant.
    const linked = organizationId === selectedOrganizationId && tenantId === selectedTenantId;
    return (
      <div className="alert alert-info mt-2 mb-2">
        {drawn ? "This tap is not placed in the building of its location." : "The location of this tap has no building."}
        {linked ? <>{" "}<Link to={ApiRoutes.LOCATIONS.BUILDING(locationId)}>Open Building</Link></> : null}
      </div>
    );
  }

  return (
    <div className="mb-3">
      <BuildingView model={model} canEdit={false} fixedLayout={true} height={height} onEngine={setEngine}
                    labels={tapId ? "off" : undefined} />
    </div>
  );

}
