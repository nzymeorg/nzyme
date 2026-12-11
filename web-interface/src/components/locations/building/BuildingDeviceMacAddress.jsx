import React, {useEffect, useState} from "react";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import SearchService from "../../../services/SearchService";
import AssetsService from "../../../services/ethernet/AssetsService";
import EthernetMacAddress from "../../shared/context/macs/EthernetMacAddress";
import {isValidMACAddress} from "../../../util/Tools";

const searchService = new SearchService();
const assetsService = new AssetsService();

export const normalizedMacAddress = text => text.trim().replace(/-/g, ":").toUpperCase();

export default function BuildingDeviceMacAddress({device, canEdit, onChange}) {

  const [organizationId, tenantId] = useSelectedTenant();

  const [text, setText] = useState(device.mac || "");
  const [invalid, setInvalid] = useState(false);
  const [selecting, setSelecting] = useState(false);
  const [query, setQuery] = useState("");
  const [hits, setHits] = useState(null);

  useEffect(() => {
    setText(device.mac || "");
    setInvalid(false);
  }, [device.id, device.mac]);

  useEffect(() => {
    setSelecting(false);
    setQuery("");
  }, [device.id]);

  useEffect(() => {
    setHits(null);
    if (!selecting || query.trim().length < 2) {
      return;
    }

    let current = true;
    const abort = new AbortController();
    const timer = setTimeout(() => {
      searchService.searchSource("assets", query.trim(), organizationId, tenantId, 8, 0, null, abort.signal,
        group => current && setHits(group.hits), () => current && setHits([]));
    }, 300);

    return () => {
      current = false;
      clearTimeout(timer);
      abort.abort();
    };
  }, [selecting, query, organizationId, tenantId]);

  const commit = () => {
    const mac = normalizedMacAddress(text);
    if (mac && !isValidMACAddress(mac)) {
      setInvalid(true);
      return;
    }

    setInvalid(false);
    setText(mac);
    if (mac !== (device.mac || "")) {
      onChange(mac ? mac : null);
    }
  };

  const select = hit => {
    assetsService.findAsset(hit.link.params.uuid, organizationId, tenantId, asset => {
      setSelecting(false);
      setQuery("");
      onChange(asset.mac.address);
    });
  };

  const known = device.macContext && device.macContext.address === device.mac ? device.macContext : null;

  if (!canEdit) {
    return (
      <dl className="mb-0">
        <dt>MAC Address</dt>
        <dd>
          {device.mac
            ? <EthernetMacAddress address={device.mac} addressWithContext={known} withAssetLink={true} withAssetName={true} />
            : "None"}
        </dd>
      </dl>
    );
  }

  return (
    <div className="mb-3">
      <label htmlFor="building-device-mac" className="form-label">MAC Address</label>
      <input type="text" id="building-device-mac" className={"form-control form-control-sm" + (invalid ? " is-invalid" : "")}
             value={text} maxLength={17} placeholder="00:1B:44:11:3A:B7" autoComplete="off"
             onChange={(e) => setText(e.target.value)}
             onBlur={commit}
             onKeyDown={(e) => { if (e.key === "Enter") { e.preventDefault(); e.target.blur(); } }} />
      {invalid ? <div className="invalid-feedback">A MAC address has six pairs of hexadecimal digits.</div> : null}

      {known && known.asset_id ?
        <div className="form-text">
          Asset: <EthernetMacAddress addressWithContext={known} withAssetLink={true} withAssetName={true} />
        </div> : null}

      {selecting ?
        <div className="mt-2">
          <input type="text" id="building-device-asset-search" className="form-control form-control-sm" value={query}
                 autoFocus={true} autoComplete="off" placeholder="Name, hostname, MAC or IP address"
                 aria-label="Search assets" onChange={(e) => setQuery(e.target.value)}
                 onKeyDown={(e) => { if (e.key === "Escape") { setSelecting(false); } }} />

          {hits && hits.length === 0 ? <div className="form-text">No assets found.</div> : null}
          {hits && hits.length > 0 ?
            <div className="list-group mt-1">
              {hits.map((hit, i) => (
                <button key={i} type="button" className="list-group-item list-group-item-action p-2" onClick={() => select(hit)}>
                  <div className="machine-data">{hit.title}</div>
                  <small className="text-muted">{(hit.facts || []).map(f => f.value).join(", ")}</small>
                </button>
              ))}
            </div> : null}

          <button type="button" className="btn btn-sm btn-outline-secondary mt-2" onClick={() => setSelecting(false)}>
            Cancel
          </button>
        </div>
        : device.mac ? null :
        <button type="button" className="btn btn-sm btn-outline-secondary mt-2" onClick={() => setSelecting(true)}>
          Search Assets
        </button>}
    </div>
  );

}
