import React, {useContext} from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {UserContext} from "../../../App";
import {userHasPermission} from "../../../util/Tools";
import Dot11Service from "../../../services/Dot11Service";
import FindingsBulkActions from "../../ethernet/assets/identity/FindingsBulkActions";
import useRowSelection from "../../ethernet/assets/identity/useRowSelection";
import bulkDeleteAction from "../../ethernet/assets/identity/bulkDeleteAction";
import {SelectAllRowsCell, SelectRowCell} from "../../ethernet/assets/identity/RowSelectionCells";
import GenericWidgetLoadingSpinner from "../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../misc/Paginator";
import ColumnSorting from "../../shared/ColumnSorting";
import FilterValueIcon from "../../shared/filtering/FilterValueIcon";
import BanditDetectionActiveIndicator from "./BanditDetectionActiveIndicator";
import AutomaticDot11MacAddressLink from "../../shared/context/macs/AutomaticDot11MacAddressLink";
import ApiRoutes from "../../../util/ApiRoutes";
import {BANDIT_DETECTION_FILTER_FIELDS} from "./BanditDetectionFilterFields";
import SignalStrength from "../../shared/SignalStrength";

const dot11Service = new Dot11Service();

const SSIDS_SHOWN = 3;

const DEVICE_ID_CHARACTERS = 12;

const deviceLabel = (detection) => {
  if (detection.device_name) {
    return detection.device_name;
  }

  return detection.device_id ? detection.device_id.substring(0, DEVICE_ID_CHARACTERS) : null;
}

const senderCount = (detection) => {
  if (detection.device_id) {
    return <span className="text-muted">N/A</span>
  }

  if (detection.sender_count === null || detection.sender_count === undefined) {
    return <span className="text-muted">Unknown</span>
  }

  return detection.sender_count === 0
      ? <span className="text-muted">None</span> : numeral(detection.sender_count).format("0,0");
}

export default function BanditDetectionsTable(props) {

  const detections = props.detections;
  const page = props.page;
  const setPage = props.setPage;
  const perPage = props.perPage;
  const setFilters = props.setFilters;
  const bulk = props.bulk;
  const selectedTaps = props.selectedTaps;

  const user = useContext(UserContext);
  const selection = useRowSelection(detections ? detections.detections : []);
  const canManage = Boolean(bulk) && userHasPermission(user, "dot11_monitoring_manage");

  const deleteAction = bulkDeleteAction({
    selection: selection,
    noun: "detection",
    consequence: "A bandit that is still in range is recorded again.",
    deleteSelected: (uuids, onDeleted) => dot11Service.deleteBanditDetections(
        uuids, bulk.organizationId, bulk.tenantId, onDeleted),
    deleteMatching: (onDeleted) => dot11Service.deleteFilteredBanditDetections(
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
                            fields={BANDIT_DETECTION_FILTER_FIELDS}
                            field={field}
                            value={value} />
  }

  if (!detections) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (detections.total === 0) {
    return <div className="alert alert-info mb-0">No bandits detected.</div>
  }

  return (
      <React.Fragment>
        {canManage ?
            <div className="d-flex align-items-center mb-2">
              <FindingsBulkActions selectedCount={selection.selected.length}
                                   matchingCount={detections.total}
                                   noun="detection"
                                   actions={[deleteAction]} />

              <span className="ms-3"><strong>Total:</strong> {numeral(detections.total).format("0,0")}</span>
            </div>
            : <p className="mb-2 mt-0">
              <strong>Total:</strong> {numeral(detections.total).format("0,0")}
            </p>}

        <table className="table table-sm table-hover table-striped mb-4 mt-3">
          <thead>
          <tr>
            {canManage ? <SelectAllRowsCell selection={selection} /> : null}
            <th style={{width: 25}}></th>
            <th>Bandit {columnSorting("bandit_name")}</th>
            <th>BSSID {columnSorting("bssid")}</th>
            <th>Advertised SSIDs</th>
            <th>Senders</th>
            <th>Signal Strength {columnSorting("signal_strength")}</th>
            <th style={{width: 210}}>First Seen {columnSorting("first_seen")}</th>
            <th style={{width: 210}}>Last Seen {columnSorting("last_seen")}</th>
          </tr>
          </thead>
          <tbody>
          {detections.detections.map((detection) => {
            return (
                <tr key={detection.uuid}>
                  {canManage ? <SelectRowCell selection={selection} uuid={detection.uuid} /> : null}
                  <td>
                    <BanditDetectionActiveIndicator active={detection.is_active}
                                                    excluded={detection.is_excluded}
                                                    definitionExists={detection.definition_exists}
                                                    detectionEnabled={detection.detection_enabled}
                                                    banditEnabled={detection.bandit_enabled} />
                  </td>
                  <td className="text-break" style={{minWidth: 160, maxWidth: 320}}>
                    <Link to={ApiRoutes.DOT11.BANDITS.DETECTION_DETAILS(detection.uuid)}>
                      <bdi>{detection.bandit_name}</bdi>
                      {deviceLabel(detection) ? <span> (<bdi>{deviceLabel(detection)}</bdi>)</span> : null}
                    </Link>
                    {filterIcon("bandit_name", detection.bandit_name)}
                  </td>
                  <td>
                    <AutomaticDot11MacAddressLink mac={detection.bssid.mac.address}
                                                  type={detection.bssid.type}
                                                  addressWithContext={detection.bssid.mac}
                                                  filterElement={filterIcon("bssid", detection.bssid.mac.address)} />
                  </td>
                  <td className="text-break" style={{minWidth: 160, maxWidth: 320}}>
                    {detection.ssids.length === 0 ? <span className="text-muted">None</span> : null}
                    {detection.ssids.slice(0, SSIDS_SHOWN).map((ssid, i) => {
                      return (
                          <span key={i}>
                            {i === 0 ? null : ", "}<bdi>{ssid}</bdi>{filterIcon("ssid", ssid)}
                          </span>
                      )
                    })}
                    {detection.ssids.length > SSIDS_SHOWN ?
                        <span className="text-muted">
                          , +{numeral(detection.ssids.length - SSIDS_SHOWN).format("0,0")} more
                        </span> : null}
                  </td>
                  <td>{senderCount(detection)}</td>
                  <td>
                    {detection.signal_strength === null || detection.signal_strength === undefined
                        ? <span className="text-muted">Unknown</span>
                        : <SignalStrength strength={detection.signal_strength}
                                          selectedTapCount={selectedTaps === "*" ? null : selectedTaps.length}
                                          unavailableReason={!detection.device_id && detection.sender_count > 1
                                              ? "Not available when several senders use the BSSID." : null} />}
                  </td>
                  <td>{moment(detection.first_seen).format()}</td>
                  <td>{moment(detection.last_seen).format()}</td>
                </tr>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={detections.total} perPage={perPage} setPage={setPage} page={page} />
      </React.Fragment>
  )

}
