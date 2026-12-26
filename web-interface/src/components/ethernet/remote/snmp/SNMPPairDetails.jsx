import React, {useContext, useEffect, useMemo, useState} from "react";
import {NOT_AVAILABLE, textOrNotAvailable} from "../shared/RemoteValues";
import numeral from "numeral";
import moment from "moment/moment";
import {TapContext} from "../../../../App";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import LoadError from "../../../shared/LoadError";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import {Presets} from "../../../shared/timerange/TimeRange";
import {useUrlTimeRange} from "../../../shared/timerange/TimeRangeSelector";
import SNMPService from "../../../../services/ethernet/SNMPService";
import L4Address from "../../shared/L4Address";
import InternalAddressOnlyWrapper from "../../shared/InternalAddressOnlyWrapper";
import EthernetMacAddress from "../../../shared/context/macs/EthernetMacAddress";
import RemoteActiveSessionsHistogram from "../shared/RemoteActiveSessionsHistogram";

const snmpService = new SNMPService();


export default function SNMPPairDetails({pairKey}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [organizationId, tenantId] = useSelectedTenant();

  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24);
  const [revision, setRevision] = useState(new Date());

  const [pair, setPair] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [failure, setFailure] = useState(null);

  const pairFilter = useMemo(() => {
    return {pair_key: [{field: "pair_key", operator: "equals", value: pairKey}]};
  }, [pairKey]);

  useEffect(() => {
    enableTapSelector(tapContext);

    return () => {
      disableTapSelector(tapContext);
    }
  }, [tapContext]);

  useEffect(() => {
    let current = true;
    setPair(null);
    setNotFound(false);
    setFailure(null);

    snmpService.findPair(pairKey, organizationId, tenantId, timeRange, selectedTaps,
        (found) => current && setPair(found), () => current && setNotFound(true),
        (error) => current && setFailure(error));

    return () => {
      current = false;
    }
  }, [pairKey, organizationId, tenantId, timeRange, selectedTaps, revision]);

  const text = textOrNotAvailable;
  const count = (value) => numeral(value).format("0,0");

  const asset = (address) => {
    return <InternalAddressOnlyWrapper
        address={address}
        inner={address ? <EthernetMacAddress addressWithContext={address.mac} withAssetLink withAssetName /> : null} />
  }

  const controls = (title, selectable, helpLink) => {
    return <CardTitleWithControls title={title}
                                  helpLink={helpLink}
                                  timeRange={timeRange}
                                  setTimeRange={selectable ? setTimeRange : undefined}
                                  refreshAction={() => setRevision(new Date())} />
  }

  if (failure) {
    return <LoadError error={failure} name="details" className="mt-3" />
  }

  if (notFound) {
    return (
        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                {controls("Details", true)}

                <div className="alert alert-info mb-0">
                  The selected taps recorded no SNMP messages of this manager and agent in the selected time range.
                </div>
              </div>
            </div>
          </div>
        </div>
    )
  }

  if (pair == null) {
    return <LoadingSpinner />
  }

  return (
      <React.Fragment>
        <div className="row mt-3">
          <div className="col-md-4">
            <div className="card">
              <div className="card-body">
                {controls("Details", true)}

                <dl className="mb-0 recorded-values">
                  <dt>Type</dt>
                  <dd>{pair.type}</dd>
                  <dt>Version</dt>
                  <dd>{pair.version}</dd>
                  <dt>Community</dt>
                  <dd>{text(pair.community)}</dd>
                  <dt>User Name</dt>
                  <dd>{text(pair.user_name)}</dd>
                  <dt>Security Level</dt>
                  <dd>{text(pair.security_level)}</dd>
                  <dt>Engine ID</dt>
                  <dd>{text(pair.engine_id)}</dd>
                  <dt>System Name</dt>
                  <dd>{text(pair.system_name)}</dd>
                  <dt>System Description</dt>
                  <dd>{text(pair.system_description)}</dd>
                </dl>
              </div>
            </div>
          </div>

          <div className="col-md-4">
            <div className="card">
              <div className="card-body">
                {controls("Manager and Agent")}

                <dl className="mb-0 recorded-values">
                  <dt>Manager Address</dt>
                  <dd><L4Address full={true} address={pair.manager} hidePort={true} /></dd>
                  <dt>Manager Asset</dt>
                  <dd>{asset(pair.manager)}</dd>
                  <dt>Agent Address</dt>
                  <dd><L4Address full={true} address={pair.agent} hidePort={true} /></dd>
                  <dt>Agent Asset</dt>
                  <dd>{asset(pair.agent)}</dd>
                </dl>
              </div>
            </div>
          </div>

          <div className="col-md-4">
            <div className="card">
              <div className="card-body">
                {controls("Activity", false, "https://go.nzyme.org/ethernet-snmp-counts")}

                <dl className="mb-0 recorded-values">
                  <dt>Read Requests</dt>
                  <dd>{count(pair.read_requests)}</dd>
                  <dt>Write Requests</dt>
                  <dd>{count(pair.write_requests)}</dd>
                  <dt>Responses</dt>
                  <dd>{count(pair.responses)}</dd>
                  <dt>Error Responses</dt>
                  <dd>{count(pair.error_responses)}</dd>
                  <dt>Notifications</dt>
                  <dd>{count(pair.notifications)}</dd>
                  <dt>Messages</dt>
                  <dd>{count(pair.messages)}</dd>
                  <dt>Bytes</dt>
                  <dd>{numeral(pair.bytes_count).format("0,0b")}</dd>
                  <dt>First Seen</dt>
                  <dd>{moment(pair.first_seen).format()}</dd>
                  <dt>Last Seen</dt>
                  <dd>{moment(pair.last_seen).format()}</dd>
                </dl>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                {controls("Messages")}

                <RemoteActiveSessionsHistogram service={snmpService}
                                               timeRange={timeRange}
                                               setTimeRange={setTimeRange}
                                               filters={pairFilter}
                                               revision={revision} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
