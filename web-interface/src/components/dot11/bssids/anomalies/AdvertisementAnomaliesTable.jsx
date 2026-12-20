import React, {useContext} from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {UserContext} from "../../../../App";
import {userHasPermission} from "../../../../util/Tools";
import Dot11Service from "../../../../services/Dot11Service";
import FindingsBulkActions from "../../../ethernet/assets/identity/FindingsBulkActions";
import useRowSelection from "../../../ethernet/assets/identity/useRowSelection";
import bulkDeleteAction from "../../../ethernet/assets/identity/bulkDeleteAction";
import {SelectAllRowsCell, SelectRowCell} from "../../../ethernet/assets/identity/RowSelectionCells";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../../misc/Paginator";
import ColumnSorting from "../../../shared/ColumnSorting";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import AutomaticDot11MacAddressLink from "../../../shared/context/macs/AutomaticDot11MacAddressLink";
import TapLink from "../../../shared/taps/TapLink";
import ApiRoutes from "../../../../util/ApiRoutes";
import {ADVERTISEMENT_ANOMALY_FILTER_FIELDS} from "./AdvertisementAnomalyFilterFields";
import {advertisementAnomalyTypeToName, countAtLimit} from "./AdvertisementAnomalyTypes";

const dot11Service = new Dot11Service();

export default function AdvertisementAnomaliesTable(props) {

  const anomalies = props.anomalies;
  const page = props.page;
  const setPage = props.setPage;
  const perPage = props.perPage;
  const setFilters = props.setFilters;
  const bulk = props.bulk;

  const user = useContext(UserContext);
  const selection = useRowSelection(anomalies ? anomalies.anomalies : []);
  const canManage = Boolean(bulk) && userHasPermission(user, "dot11_monitoring_manage");

  const deleteAction = bulkDeleteAction({
    selection: selection,
    noun: "anomaly",
    nounPlural: "anomalies",
    consequence: "A Multiple SSIDs anomaly that is still going on is recorded again. The BSSIDs of a deleted "
        + "beacon swarm count as known.",
    deleteSelected: (uuids, onDeleted) => dot11Service.deleteAdvertisementAnomalies(
        uuids, bulk.organizationId, bulk.tenantId, onDeleted),
    deleteMatching: (onDeleted) => dot11Service.deleteFilteredAdvertisementAnomalies(
        bulk.organizationId, bulk.tenantId, bulk.timeRange, bulk.filters, bulk.taps, onDeleted),
    onDeleted: () => bulk.onChanged()
  });

  const columnSorting = (columnName) => {
    return <ColumnSorting thisColumn={columnName}
                          orderColumn={props.orderColumn}
                          setOrderColumn={props.setOrderColumn}
                          orderDirection={props.orderDirection}
                          setOrderDirection={props.setOrderDirection} />
  }

  const filterIcon = (field, value) => {
    if (!setFilters) {
      return null;
    }

    return <FilterValueIcon setFilters={setFilters}
                            fields={ADVERTISEMENT_ANOMALY_FILTER_FIELDS}
                            field={field}
                            value={value} />
  }

  const bssids = (anomaly) => {
    if (anomaly.bssid_count === null || anomaly.bssid_count === undefined) {
      return <span className="text-muted">None</span>
    }

    return countAtLimit(anomaly.bssid_count, anomaly.bssid_limit)
        + (anomaly.bssid_count === 1 ? " BSSID" : " BSSIDs");
  }

  if (!anomalies) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (anomalies.total === 0) {
    return <div className="alert alert-info mb-0">No anomalies recorded.</div>
  }

  return (
      <React.Fragment>
        {canManage ?
            <div className="d-flex align-items-center mb-2">
              <FindingsBulkActions selectedCount={selection.selected.length}
                                   matchingCount={anomalies.total}
                                   noun="anomaly"
                                   nounPlural="anomalies"
                                   actions={[deleteAction]} />

              <span className="ms-3"><strong>Total:</strong> {numeral(anomalies.total).format("0,0")}</span>
            </div>
            : <p className="mb-2 mt-0">
              <strong>Total:</strong> {numeral(anomalies.total).format("0,0")}
            </p>}

        <table className="table table-sm table-hover table-striped mb-4 mt-3">
          <thead>
          <tr>
            {canManage ? <SelectAllRowsCell selection={selection} /> : null}
            <th>Anomaly {columnSorting("anomaly_type")}</th>
            <th>BSSID {columnSorting("bssid")}</th>
            <th>Advertised SSIDs {columnSorting("ssid_count")}</th>
            <th>First SSIDs</th>
            <th>Requested SSIDs</th>
            <th>Clients</th>
            <th>Tap</th>
            <th style={{width: 210}}>First Seen {columnSorting("first_seen")}</th>
            <th style={{width: 210}}>Last Seen {columnSorting("last_seen")}</th>
          </tr>
          </thead>
          <tbody>
          {anomalies.anomalies.map((anomaly) => {
            return (
                <tr key={anomaly.uuid}>
                  {canManage ? <SelectRowCell selection={selection} uuid={anomaly.uuid} /> : null}
                  <td>
                    <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.DETAILS(anomaly.uuid)}>
                      {advertisementAnomalyTypeToName(anomaly.anomaly_type, anomaly.anomaly_title)}
                    </Link>
                    {filterIcon("anomaly_type", anomaly.anomaly_type)}
                  </td>
                  <td>
                    {anomaly.bssid ?
                        <AutomaticDot11MacAddressLink mac={anomaly.bssid.mac.address}
                                                      type={anomaly.bssid.type}
                                                      addressWithContext={anomaly.bssid.mac}
                                                      filterElement={filterIcon("bssid", anomaly.bssid.mac.address)} />
                        : bssids(anomaly)}
                  </td>
                  <td>{countAtLimit(anomaly.ssid_count, anomaly.ssid_limit)}</td>
                  <td className="text-break" style={{minWidth: 200, maxWidth: 320}}>
                    {anomaly.sample_ssids.map((ssid, i) => {
                      return (
                          <span key={i}>
                            {i === 0 ? null : ", "}<bdi>{ssid}</bdi>{filterIcon("ssid", ssid)}
                          </span>
                      )
                    })}
                    {anomaly.ssid_count > anomaly.sample_ssids.length ?
                        <span className="text-muted">
                          , +{numeral(anomaly.ssid_count - anomaly.sample_ssids.length).format("0,0")}
                          {anomaly.ssid_count >= anomaly.ssid_limit ? " or more" : " more"}
                        </span> : null}
                  </td>
                  <td>{numeral(anomaly.requested_ssid_count).format("0,0")}</td>
                  <td>{countAtLimit(anomaly.client_count, anomaly.client_limit)}</td>
                  <td className="text-break" style={{minWidth: 100, maxWidth: 200}}>
                    {anomaly.tap_name ? <TapLink uuid={anomaly.tap_uuid} name={anomaly.tap_name} icon={true} />
                        : <span className="text-muted">Unknown</span>}
                  </td>
                  <td>{moment(anomaly.first_seen).format()}</td>
                  <td>{anomaly.is_active ? "Ongoing" : moment(anomaly.last_seen).format()}</td>
                </tr>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={anomalies.total} perPage={perPage} setPage={setPage} page={page} />
      </React.Fragment>
  )

}
