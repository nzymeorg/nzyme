import React, {useContext, useEffect, useRef, useState} from "react";
import {Link} from "react-router-dom";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import LocationsService from "../../../services/LocationsService";
import Dot11Service from "../../../services/Dot11Service";
import ApiRoutes from "../../../util/ApiRoutes";
import {UserContext} from "../../../App";
import {userHasPermission} from "../../../util/Tools";
import LocationLink from "../../shared/locations/LocationLink";
import Dot11MacAddress from "../../shared/context/macs/Dot11MacAddress";
import {accessPointOfBssid, BSSID_LIMIT, parseMacAddresses} from "./BuildingModel";

const locationsService = new LocationsService();
const dot11Service = new Dot11Service();

const SIMILAR = "similar";

export function useAccessPointBssids(locationId, device) {
  const [organizationId, tenantId] = useSelectedTenant();
  const [lookup, setLookup] = useState(null);

  const key = device && device.type === "ACCESS_POINT" ? (device.bssids || []).join(",") : "";

  useEffect(() => {
    if (!key) {
      setLookup(null);
      return undefined;
    }

    let current = true;
    locationsService.findAccessPointBssids(locationId, organizationId, tenantId, key.split(","),
      data => current && setLookup({...data, key: key}), () => current && setLookup(null));

    return () => {
      current = false;
    };
  }, [locationId, organizationId, tenantId, key]);

  return lookup;
}

const lookedUp = (lookup, bssid) => lookup ? lookup.bssids.find(b => b.mac.address === bssid) : null;

function networksOf(entry) {
  const monitored = entry && entry.monitored_networks ? entry.monitored_networks : [];
  const networks = monitored.map(n => ({ssid: n.ssid, uuid: n.uuid}));
  (entry ? entry.ssids : []).filter(ssid => !networks.some(n => n.ssid === ssid))
    .forEach(ssid => networks.push({ssid: ssid, uuid: null}));

  return networks;
}

export function networksOfAccessPoint(device, lookup) {
  const networks = [];
  (device.bssids || []).forEach(bssid => networksOf(lookedUp(lookup, bssid)).forEach(network => {
    const known = networks.find(n => n.ssid === network.ssid);
    if (!known) {
      networks.push(network);
    } else if (!known.uuid) {
      known.uuid = network.uuid;
    }
  }));

  return networks.sort((a, b) => a.ssid.localeCompare(b.ssid));
}

export function Networks({networks}) {
  return networks.map((network, i) => (
    <React.Fragment key={network.ssid}>
      {i > 0 ? ", " : null}
      {network.uuid ? <Link to={ApiRoutes.DOT11.MONITORING.SSID_DETAILS(network.uuid)}>{network.ssid}</Link> : network.ssid}
    </React.Fragment>
  ));
}

const elsewhere = (entry, locationId) => entry && entry.access_point && entry.access_point.location_id !== locationId
  ? entry.access_point : null;

function Details({entry}) {
  if (!entry) {
    return null;
  }

  const networks = networksOf(entry);
  if (networks.length > 0) {
    return <Networks networks={networks} />;
  }

  return <span className="text-muted">{entry.last_seen ? "Hidden" : "Not recorded"}</span>;
}

export default function BuildingAccessPointBssids({model, device, lookup, locationId, canEdit, onChange}) {

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canPickNetwork = userHasPermission(user, "dot11_monitoring_manage");

  const [adding, setAdding] = useState(false);
  const [text, setText] = useState("");
  const [errors, setErrors] = useState([]);
  const [networks, setNetworks] = useState(null);
  const [source, setSource] = useState("");
  const offered = useRef(false);
  const [network, setNetwork] = useState(null);

  const bssids = device.bssids || [];

  useEffect(() => {
    setAdding(false);
    setText("");
    setErrors([]);
    setSource("");
    offered.current = false;
  }, [device.id]);

  useEffect(() => {
    if (adding && canPickNetwork && networks === null) {
      dot11Service.findAllMonitoredSSIDs(organizationId, tenantId, setNetworks);
    }
  }, [adding, canPickNetwork, networks, organizationId, tenantId]);

  const networkId = source === SIMILAR ? "" : source;

  useEffect(() => {
    setNetwork(null);
    if (!networkId) {
      return undefined;
    }

    let current = true;
    dot11Service.findMonitoredSSID(networkId, found => current && setNetwork(found), () => {});

    return () => {
      current = false;
    };
  }, [networkId]);

  const similar = lookup && lookup.key === bssids.join(",")
    ? lookup.similar.filter(s => !accessPointOfBssid(model, s.mac.address) && !elsewhere(s, locationId)) : [];
  const hasSimilar = similar.length > 0;

  // Once per device: who goes back to a network after that stays there.
  useEffect(() => {
    if (hasSimilar && !offered.current) {
      offered.current = true;
      setSource(SIMILAR);
    }
  }, [hasSimilar, device.id]);

  const add = (addresses) => {
    const added = [], refused = [];
    for (const address of addresses) {
      const owner = accessPointOfBssid(model, address);
      if (owner && owner.id !== device.id) {
        refused.push(address + " is assigned to " + owner.name + ".");
      } else if (!owner && !added.includes(address)) {
        added.push(address);
      }
    }

    if (bssids.length + added.length > BSSID_LIMIT) {
      setErrors(["An access point can have up to " + BSSID_LIMIT + " BSSIDs."]);
      return false;
    }

    setErrors(refused);
    if (added.length > 0) {
      onChange(bssids.concat(added).sort());
    }

    return refused.length === 0;
  };

  const addTyped = () => {
    const addresses = parseMacAddresses(text);
    if (addresses.length === 0) {
      setErrors(text.trim() ? ["No MAC address found."] : []);
    } else if (add(addresses)) {
      setText("");
    }
  };

  const rows = bssids.map(bssid => {
    const entry = lookedUp(lookup, bssid), other = elsewhere(entry, locationId);
    return (
      <tr key={bssid}>
        <td className="text-nowrap">
          <Dot11MacAddress address={bssid} addressWithContext={entry ? entry.mac : null}
                           href={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(bssid)} />
        </td>
        <td>
          <span className="building-bssid-network"><Details entry={entry} /></span>
          {other ?
            <div className="text-danger small">
              This BSSID is assigned to {other.name} at <LocationLink id={other.location_id} name={other.location_name} />.
            </div> : null}
        </td>
        {canEdit ?
          <td className="text-end">
            <button type="button" className="btn btn-link btn-sm p-0" title="Remove" aria-label={"Remove " + bssid}
                    onClick={() => onChange(bssids.filter(b => b !== bssid))}>
              <i className="fa-solid fa-xmark" />
            </button>
          </td> : null}
      </tr>
    );
  });

  const table = (
    <table className="table table-sm table-hover table-striped mb-2" id="building-device-bssid-list">
      <thead>
      <tr>
        <th>BSSID</th>
        <th>Network</th>
        {canEdit ? <th>&nbsp;</th> : null}
      </tr>
      </thead>
      <tbody>{rows}</tbody>
    </table>
  );

  if (!canEdit) {
    return (
      <dl className="mb-0">
        <dt>BSSIDs</dt>
        <dd>{bssids.length === 0 ? "None" : table}</dd>
      </dl>
    );
  }


  const choice = (address, details, disabled) => (
    <button key={address} type="button" disabled={disabled} onClick={() => add([address])}
            className={"list-group-item list-group-item-action p-2 d-flex align-items-baseline" + (disabled ? " opacity-50" : "")}>
      <span className="machine-data">{address}</span>
      <small className="ms-2 text-muted text-truncate">{details}</small>
    </button>
  );

  const ofNetwork = network ? network.bssids.filter(b => !bssids.includes(b.mac.address)).map(b => {
    const owner = accessPointOfBssid(model, b.mac.address), other = elsewhere(b, locationId);
    return choice(b.mac.address, owner ? owner.name : other ? other.name + ", " + other.location_name : null, !!owner || !!other);
  }) : null;

  return (
    <div className="mb-3">
      <label className="form-label" htmlFor="building-device-bssids">BSSIDs</label>
      {bssids.length > 0 ? table : null}

      {adding ?
        <div>
          {hasSimilar || (networks && networks.length > 0) ?
            <div className="mb-2">
              <select id="building-device-network" className="form-select form-select-sm" value={source}
                      aria-label="Source of BSSIDs" onChange={(e) => setSource(e.target.value)}>
                <option value="">Select BSSIDs From</option>
                {hasSimilar ? <option value={SIMILAR}>BSSIDs With Similar Addresses ({similar.length})</option> : null}
                {networks && networks.length > 0 ?
                  <optgroup label="Monitored Networks">
                    {networks.map(n => <option key={n.uuid} value={n.uuid}>{n.ssid}</option>)}
                  </optgroup> : null}
              </select>

              {source === SIMILAR && hasSimilar ?
                <div className="mt-1" id="building-device-similar-bssids">
                  <div className="list-group building-bssid-choices">
                    {similar.map(s => choice(s.mac.address, s.ssids.length > 0 ? s.ssids.join(", ") : "Hidden", false))}
                  </div>
                  {similar.length > 1 ?
                    <button type="button" className="btn btn-sm btn-secondary mt-1"
                            onClick={() => add(similar.map(s => s.mac.address))}>
                      Add All {similar.length}
                    </button> : null}
                </div> : null}

              {networkId && ofNetwork && ofNetwork.length > 0 ?
                <div className="list-group mt-1 building-bssid-choices" id="building-device-network-bssids">{ofNetwork}</div> : null}
              {networkId && ofNetwork && ofNetwork.length === 0 ?
                <div className="form-text">This network has no other BSSIDs.</div> : null}
            </div> : null}

          <textarea id="building-device-bssids" className={"form-control form-control-sm" + (errors.length > 0 ? " is-invalid" : "")}
                    rows={2} value={text} placeholder="Type or paste BSSIDs" autoComplete="off" spellCheck={false}
                    onChange={(e) => setText(e.target.value)}
                    onKeyDown={(e) => { if (e.key === "Enter" && !e.shiftKey) { e.preventDefault(); addTyped(); } }} />
          {errors.map(error => <div key={error} className="invalid-feedback">{error}</div>)}

          <button type="button" className="btn btn-sm btn-secondary mt-2 me-1" disabled={!text.trim()} onClick={addTyped}>
            Add
          </button>
          <button type="button" className="btn btn-sm btn-outline-secondary mt-2"
                  onClick={() => { setAdding(false); setText(""); setErrors([]); }}>
            Done
          </button>
        </div>
        :
        <div>
          <button type="button" id="building-device-bssids" className="btn btn-sm btn-outline-secondary"
                  onClick={() => setAdding(true)}>
            Add BSSIDs
          </button>
        </div>}
    </div>
  );

}
