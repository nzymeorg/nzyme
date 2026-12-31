import React, {useContext, useEffect, useRef, useState} from "react";
import {Link, useParams} from "react-router-dom";
import ApiRoutes from "../../../../util/ApiRoutes";
import usePageTitle from "../../../../util/UsePageTitle";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import AssetsService from "../../../../services/ethernet/AssetsService";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import PageActions from "../../../shared/PageActions";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import {Presets} from "../../../shared/timerange/TimeRange";
import {useUrlTimeRange} from "../../../shared/timerange/TimeRangeSelector";
import {downloadBlob} from "../../../shared/viz/VizExport";
import {UserContext} from "../../../../App";
import {userHasPermission} from "../../../../util/Tools";
import {formatBytes} from "../details/AssetProfileHelpers";
import {readExportBundle} from "./AssetExportBundle";

const assetsService = new AssetsService();

const MAX_DESCRIPTION_LENGTH = 500;

const MAX_SHOWN_BYTES = 1024*1024;
const MAX_SHOWN_LINES = 2000;

export default function AssetExportPage() {

  const {uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);

  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24);

  const [asset, setAsset] = useState(null);
  const [description, setDescription] = useState("");
  const [exported, setExported] = useState(null);
  const [creating, setCreating] = useState(false);
  const [progress, setProgress] = useState(null);
  const [errorMessage, setErrorMessage] = useState(null);

  const running = useRef(null);

  usePageTitle("Export Asset Data");

  useEffect(() => {
    let current = true;

    setAsset(null);
    assetsService.findAsset(uuid, organizationId, tenantId, (found) => {
      if (current) {
        setAsset(found);
      }
    });

    return () => { current = false; }
  }, [uuid, organizationId, tenantId]);

  // An export stays until another one is created: it can have taken minutes. It shows what it was created with.
  useEffect(() => {
    setExported(null);
    setErrorMessage(null);

    return () => {
      if (running.current) {
        running.current.abort();
      }
    }
  }, [uuid, organizationId, tenantId]);

  if (!userHasPermission(user, "ethernet_assets_manage")) {
    return (
      <div className="alert alert-warning">
        You do not have permission to export asset data.{' '}
        <Link to={ApiRoutes.ETHERNET.ASSETS.DETAILS(uuid)}>Back to Asset</Link>
      </div>
    )
  }

  if (!asset) {
    return <LoadingSpinner />
  }

  const cancel = () => {
    if (running.current) {
      running.current.abort();
      running.current = null;
    }

    setCreating(false);
    setProgress(null);
  }

  const create = async (e) => {
    e.preventDefault();

    if (running.current) {
      running.current.abort();
    }

    const controller = new AbortController();
    running.current = controller;

    const createdWith = {timeRange: timeRange, description: description.trim()};

    setCreating(true);
    setProgress(null);
    setErrorMessage(null);

    try {
      const response = await assetsService.exportAssetData(
        uuid, organizationId, tenantId, createdWith.timeRange, createdWith.description, controller.signal
      );

      if (response.status === 429) {
        throw new Error("This node is creating other exports, or another one for you. Try again in a moment.");
      }

      if (!response.ok) {
        throw new Error("Could not create the export.");
      }

      const bundle = await readExportBundle(response, (plain, encrypted) => {
        if (!controller.signal.aborted) {
          setProgress({plain: plain, encrypted: encrypted});
        }
      });

      const shown = (await bundle.plain.slice(0, MAX_SHOWN_BYTES).text()).trimEnd().split("\n");
      const cut = bundle.plain.size > MAX_SHOWN_BYTES;
      if (cut && shown.length > 1) {
        // The last line can end in the middle.
        shown.pop();
      }

      if (!controller.signal.aborted) {
        setExported({
          about: bundle.about,
          limited: bundle.limited,
          plain: bundle.plain,
          encrypted: bundle.encrypted,
          createdWith: createdWith,
          text: shown.slice(0, MAX_SHOWN_LINES).join("\n"),
          cut: cut || shown.length > MAX_SHOWN_LINES
        });
      }
    } catch (error) {
      if (!controller.signal.aborted) {
        setErrorMessage(error && error.name === "Error" ? error.message : "Could not create the export.");
      }
    } finally {
      if (running.current === controller) {
        running.current = null;
        setCreating(false);
        setProgress(null);
      }
    }
  }

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-12">
          <nav aria-label="breadcrumb">
            <ol className="breadcrumb">
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.OVERVIEW}>Ethernet</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.ASSETS.INDEX}>Assets</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.ASSETS.DETAILS(uuid)}>{asset.mac.address}</Link></li>
              <li className="breadcrumb-item active" aria-current="page">Export Asset Data</li>
            </ol>
          </nav>
        </div>
      </div>

      <div className="row mt-2">
        <div className="col-8">
          <h1>Export Asset Data</h1>
        </div>

        <div className="col-4 text-end">
          <PageActions back={ApiRoutes.ETHERNET.ASSETS.DETAILS(uuid)} />
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Export Asset Data"
                                     timeRange={timeRange}
                                     setTimeRange={setTimeRange}
                                     helpLink="https://go.nzyme.org/ethernet-assets-export" />

              <p className="text-muted">
                An export holds what Nzyme recorded of this asset in the selected time range that can tell what kind
                of device it is, so that the Nzyme team can write a device definition from it. What the asset was
                recognized as and the MAC addresses it is linked to are included from all time. Nzyme sends an export
                nowhere. You download it and pass it on yourself.
              </p>

              <div className="row">
                <div className="col-md-6">
                  <h5>Included</h5>
                  <ul>
                    <li>The MAC address, hardware vendor, IP addresses and hostnames of the asset.</li>
                    <li>When the asset was first and last seen and whether it forwards traffic.</li>
                    <li>The name, description, notes and tags of the asset.</li>
                    <li>All recorded attributes, including DHCP client identifiers, gateways and the DHCP, DNS and NTP servers it uses.</li>
                    <li>mDNS services with instance names, host names and TXT records.</li>
                    <li>The names it looked up by DNS, mDNS and LLMNR, and the names it answered for.</li>
                    <li>The devices and servers it communicated with, with addresses, networks, countries, ports, session counts and bytes.</li>
                    <li>Its activity per hour and the destinations it contacts at regular intervals.</li>
                    <li>DHCP transactions, TLS handshakes with server names, SSH software, algorithms and host keys, VNC, RDP and other remote access sessions, SNMP, NTP, VPN connections, IPv6 transition tunnels and TCP handshake details.</li>
                    <li>How it uses ARP, NDP and ICMP, and the router advertisements and DHCP answers it sent.</li>
                    <li>What the asset is and was recognized as, with the evidence.</li>
                    <li>Identity findings and the MAC addresses the device used before and after this one.</li>
                    <li>The description you enter below and the version of Nzyme.</li>
                  </ul>
                </div>

                <div className="col-md-6">
                  <h5>Not Included</h5>
                  <ul>
                    <li>The contents of connections.</li>
                    <li>Taps, locations, your organization and users.</li>
                    <li>Other assets, other than as devices this asset communicated with or is linked to.</li>
                    <li>WiFi and Bluetooth data.</li>
                    <li>Alerts.</li>
                  </ul>
                </div>
              </div>

              <p className="text-muted">
                An export shows whose device this is and what it does on the network. Read it before you pass it on.
                An export of a long time range can be large and take a while to create. Sessions and logs are read
                from the taps you have access to, and every part holds up to 1,000,000 records. The export says when
                something was left out.
              </p>

              <form onSubmit={create}>
                <div className="mb-3">
                  <label htmlFor="asset-export-description" className="form-label">Device</label>
                  <textarea className="form-control" id="asset-export-description" rows={3}
                            maxLength={MAX_DESCRIPTION_LENGTH} autoComplete="off"
                            placeholder="GL.iNet Comet (GL-RM1) KVM over IP device, firmware 1.5.0. It was connected to a server and used for a remote session during the time range."
                            value={description} disabled={creating}
                            onChange={(e) => setDescription(e.target.value)} />
                  <div className="form-text">
                    Describe the device as precisely as you can. Name the vendor, the model and what kind of device it
                    is. Add the version of its firmware or operating system if you know it, and what the device was
                    used for in the selected time range. A definition can only be as specific as this description.
                    It is part of the export and can have up to {MAX_DESCRIPTION_LENGTH} characters.
                  </div>
                </div>

                {errorMessage ? <div className="alert alert-danger">{errorMessage}</div> : null}

                <button type="submit" className="btn btn-primary" disabled={creating}>
                  {creating ? "Creating ..." : "Create Export"}
                </button>

                {creating ?
                  <button type="button" className="btn btn-secondary ms-2" onClick={cancel}>Cancel</button>
                  : null}

                {creating && progress ?
                  <span className="text-muted ms-2">{formatBytes(progress.plain)} of plain text received.</span>
                  : null}
              </form>
            </div>
          </div>
        </div>
      </div>

      {exported ?
        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Export"
                                       timeRange={exported.createdWith.timeRange}
                                       helpLink="https://go.nzyme.org/ethernet-assets-export-encryption" />

                <p className="text-muted">
                  Both files hold exactly the same export. The encrypted file is an OpenPGP message: the export is
                  compressed and encrypted with AES-256, and only the private key of the Nzyme team can decrypt it.
                  Nzyme holds the public key only.
                </p>

                {exported.limited.length > 0 ?
                  <div className="alert alert-warning">
                    This export does not hold everything.
                    <ul className="mb-0">
                      {exported.limited.map((line, i) => <li key={i}>{line}</li>)}
                    </ul>
                  </div> : null}

                <dl>
                  <dt>Device</dt>
                  <dd>{exported.createdWith.description ? exported.createdWith.description : "No description"}</dd>
                  <dt>Plain Text File</dt>
                  <dd>{formatBytes(exported.plain.size)}</dd>
                  <dt>Encrypted File</dt>
                  <dd>{formatBytes(exported.encrypted.size)}</dd>
                  <dt>Encrypted For</dt>
                  <dd>{exported.about.key_user}</dd>
                  <dt>Key Fingerprint</dt>
                  <dd className="mb-0"><span className="machine-data">{exported.about.key_fingerprint}</span></dd>
                </dl>

                <button type="button" className="btn btn-primary me-2"
                        onClick={() => downloadBlob(exported.encrypted, exported.about.file_name + ".json.asc")}>
                  Download Encrypted
                </button>
                <button type="button" className="btn btn-secondary"
                        onClick={() => downloadBlob(exported.plain, exported.about.file_name + ".json")}>
                  Download Plain Text
                </button>

                {exported.cut ?
                  <p className="text-muted mt-3 mb-0">
                    The beginning of the export is shown here. The files hold all of it.
                  </p> : null}

                {/* Without a width of its own, a long line would widen the whole page. */}
                <pre className="json mt-3 mb-0" style={{maxHeight: 600, overflow: "auto", width: 0, minWidth: "100%"}}>
                  {exported.text}
                </pre>
              </div>
            </div>
          </div>
        </div> : null}
    </React.Fragment>
  )

}
