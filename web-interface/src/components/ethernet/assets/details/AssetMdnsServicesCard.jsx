import React, {useEffect, useState} from "react";
import moment from "moment";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import AssetsService from "../../../../services/ethernet/AssetsService";
import SortableTable from "./SortableTable";
import {formatCount} from "./AssetProfileHelpers";
import AssetsFilterLink from "../recognition/AssetsFilterLink";
import {mdnsModel, mdnsServiceTitle, mdnsTxtKeyMeaning, parseTxtString} from "./MdnsServiceHelpers";

const assetsService = new AssetsService();

const TXT_ONE_TABLE_MAX = 8;

const time = (timestamp) => <span title={moment(timestamp).format()}>{moment(timestamp).fromNow()}</span>;

const serviceKey = (service) => service.service_type + "|" + (service.instance || "");

const endpoint = (service) => {
  if (!service.host) {
    return service.port === null ? "" : "Port " + service.port;
  }

  return service.host + (service.port !== null ? ":" + service.port : "");
}

function TxtTable({serviceType, entries}) {
  return (
    <table className="table table-sm table-hover table-striped mb-1 mt-0">
      <thead>
      <tr>
        <th style={{width: "30%"}}>Key</th>
        <th>Value</th>
      </tr>
      </thead>
      <tbody>
      {entries.map((entry, i) => {
        const meaning = mdnsTxtKeyMeaning(serviceType, entry.key);

        return (
          <tr key={i}>
            <td className="text-break" title={meaning ? meaning : undefined}>
              <span className="machine-data">{entry.key}</span>
            </td>
            <td className="text-break">
              {entry.value === null || entry.value === ""
                ? <span className="text-muted">None</span>
                : <span className="machine-data">{entry.value}</span>}
              <AssetsFilterLink field="mdns_txt" value={entry.string} title="Show all assets with this TXT string" />
            </td>
          </tr>
        )
      })}
      </tbody>
    </table>
  )
}

function TxtRecord({service}) {
  const entries = service.txt.map((string) => ({...parseTxtString(string), string: string}));

  const first = entries.length <= TXT_ONE_TABLE_MAX ? entries.length : Math.ceil(entries.length / 2);

  return (
    <div className="row">
      <div className="col-6"><TxtTable serviceType={service.service_type} entries={entries.slice(0, first)} /></div>
      {first < entries.length
        ? <div className="col-6"><TxtTable serviceType={service.service_type} entries={entries.slice(first)} /></div>
        : null}
    </div>
  )
}

export default function AssetMdnsServicesCard({asset, organizationId, tenantId, revision, onRefresh}) {

  const [services, setServices] = useState(null);
  const [expanded, setExpanded] = useState([]);

  useEffect(() => {
    let current = true;

    setServices(null);
    assetsService.getAssetProfileMdnsServices(asset.uuid, organizationId, tenantId, (response) => {
      if (current) {
        setServices(response);
      }
    });

    return () => { current = false; }
  }, [asset.uuid, organizationId, tenantId, revision]);

  const title = (
    <React.Fragment>
      <CardTitleWithControls title="mDNS Services"
                             refreshAction={onRefresh}
                             helpLink="https://go.nzyme.org/ethernet-assets-mdns-services" />

      <p className="text-muted">
        Services this asset announces on the local network, with the name, endpoint and TXT record of every instance.
      </p>
    </React.Fragment>
  );

  if (!services) {
    return <React.Fragment>{title}<LoadingSpinner /></React.Fragment>
  }

  // An entry without an instance only says that the service exists. It adds nothing next to an instance of it.
  const withInstance = new Set(services.services.filter((s) => s.instance !== null).map((s) => s.service_type));
  const rows = services.services.filter((s) => s.instance !== null || !withInstance.has(s.service_type));

  if (rows.length === 0) {
    return (
      <React.Fragment>
        {title}
        <div className="alert alert-info mb-0">No mDNS services recorded for this asset.</div>
      </React.Fragment>
    )
  }

  const instancesPerService = {};
  rows.forEach((s) => { instancesPerService[s.service_type] = (instancesPerService[s.service_type] || 0) + 1; });
  const limited = rows.length >= services.max_services
      || Object.values(instancesPerService).some((count) => count >= services.max_instances_per_service);

  const isExpanded = (service) => expanded.includes(serviceKey(service));

  const toggle = (e, service) => {
    e.preventDefault();

    const key = serviceKey(service);
    setExpanded(expanded.includes(key) ? expanded.filter((k) => k !== key) : expanded.concat([key]));
  }

  const txtRecord = (service) => {
    if (service.instance === null || service.txt === null) {
      return <span className="text-muted">Not seen</span>
    }

    if (service.txt.length === 0) {
      return <span className="text-muted">Empty</span>
    }

    return (
      <React.Fragment>
        {formatCount(service.txt.length)} {service.txt.length === 1 ? "string" : "strings"}&nbsp;&nbsp;
        <a href="#" title={isExpanded(service) ? "Hide TXT Record" : "Show TXT Record"} onClick={(e) => toggle(e, service)}>
          <i className={"fa-solid " + (isExpanded(service) ? "fa-chevron-up" : "fa-chevron-down")}></i>
        </a>
      </React.Fragment>
    )
  }

  const columns = [
    {
      key: "service_type", label: "Service", value: (s) => s.service_type,
      render: (s) => (
        <React.Fragment>
          <span className="machine-data">{s.service_type}</span>
          <AssetsFilterLink field="mdns_service" value={s.service_type} title="Show all assets that announce this service" />
        </React.Fragment>
      )
    },
    {
      key: "description", label: "Description", value: (s) => (mdnsServiceTitle(s.service_type) || "").toLowerCase(),
      render: (s) => mdnsServiceTitle(s.service_type) || <span className="text-muted">Unknown</span>
    },
    {
      key: "instance", label: "Instance", value: (s) => (s.instance || "").toLowerCase(),
      render: (s) => s.instance === null ? <span className="text-muted">Unknown</span> : (
        <span className="text-break">
          {s.instance}
          <AssetsFilterLink field="mdns_instance" value={s.instance} title="Show all assets with this instance name" />
        </span>
      )
    },
    {
      key: "endpoint", label: "Endpoint", value: (s) => endpoint(s),
      render: (s) => endpoint(s) ? <span className="machine-data text-break">{endpoint(s)}</span> : <span className="text-muted">Unknown</span>
    },
    {
      key: "model", label: "Model", value: (s) => (mdnsModel(s.service_type, s.txt) || "").toLowerCase(),
      render: (s) => mdnsModel(s.service_type, s.txt)
          ? <span className="text-break">{mdnsModel(s.service_type, s.txt)}</span> : <span className="text-muted">Unknown</span>
    },
    {key: "txt", label: "TXT Record", value: (s) => s.txt ? s.txt.length : -1, render: txtRecord},
    {key: "first_seen", label: "First Seen", value: (s) => moment(s.first_seen).valueOf(), render: (s) => time(s.first_seen)},
    {key: "last_seen", label: "Last Seen", value: (s) => moment(s.last_seen).valueOf(), render: (s) => time(s.last_seen)}
  ];

  return (
    <React.Fragment>
      {title}

      <SortableTable columns={columns}
                     rows={rows}
                     rowKey={serviceKey}
                     defaultColumn="service_type"
                     defaultDirection="ASC"
                     expandedRow={(s) => isExpanded(s) && s.txt && s.txt.length > 0 ? <TxtRecord service={s} /> : null} />

      {limited
        ? <p className="text-muted mt-2 mb-0">
            The {formatCount(services.max_instances_per_service)} most recently announced instances of a service and{' '}
            {formatCount(services.max_services)} entries per asset are kept.
          </p>
        : null}
    </React.Fragment>
  )

}
