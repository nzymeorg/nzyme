import React, {useContext, useEffect, useState} from "react";
import {Link, useParams} from "react-router-dom";
import ApiRoutes from "../../../../util/ApiRoutes";
import Dot11Service from "../../../../services/Dot11Service";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import usePageTitle from "../../../../util/UsePageTitle";
import {TapContext, UserContext} from "../../../../App";
import {userHasPermission} from "../../../../util/Tools";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import PageActions, {PageAction} from "../../../shared/PageActions";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import PivotsDrawer from "../../../shared/PivotsDrawer";
import {Presets} from "../../../shared/timerange/TimeRange";
import {useUrlTimeRange} from "../../../shared/timerange/TimeRangeSelector";
import {connectLevelToName} from "../../../../util/ConnectLevels";
import {banditDetectionsLink} from "../../bandits/BanditLinks";
import {bssidsRecognizedAsLink, createDeviceExclusionLink, DEVICE_DEFINITIONS_HELP_LINKS} from "./DeviceDefinitionLinks";
import RecognizedBssids from "./RecognizedBssids";

const dot11Service = new Dot11Service();

export default function DeviceDefinitionDetailsPage() {

  const {id} = useParams();

  const tapContext = useContext(TapContext);
  const user = useContext(UserContext);

  const [definition, setDefinition] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24);
  const [revision, setRevision] = useState(new Date());

  usePageTitle(definition ? `WiFi Device: ${definition.name}` : "WiFi Device Definition");

  useEffect(() => {
    enableTapSelector(tapContext);

    return () => {
      disableTapSelector(tapContext);
    }
  }, [tapContext]);

  useEffect(() => {
    const request = new AbortController();

    setDefinition(null);
    setLoadError(null);
    dot11Service.findDeviceDefinition(id, setDefinition, setLoadError, request.signal);

    return () => request.abort();
  }, [id]);

  if (loadError && !definition) {
    return (
        <div className="alert alert-warning">
          {loadError.response && loadError.response.status === 404
              ? "Device definition not found. It may no longer be part of the definitions from Nzyme Connect."
              : "The device definition could not be loaded."}{" "}
          <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.INDEX}>Back to Device Definitions</Link>
        </div>
    )
  }

  if (!definition) {
    return <LoadingSpinner />
  }

  const pivots = [{
    title: "BSSIDs",
    links: [{title: "BSSIDs Recognized as This Device", to: bssidsRecognizedAsLink(definition.name, timeRange)}]
  }];

  if (definition.bandit) {
    pivots.push({
      title: "Bandits",
      links: [
        ...(userHasPermission(user, "dot11_monitoring_manage") ? [{
          title: "Bandit Definition",
          to: ApiRoutes.DOT11.BANDITS.CONNECT_DETAILS(definition.id)
        }] : []),
        {title: "Detections of This Bandit", to: banditDetectionsLink("CONNECT", definition.id, Presets.ALL_TIME)}
      ]
    });
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX}>BSSIDs</Link>
                </li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.INDEX}>Device Definitions</Link>
                </li>
                <li className="breadcrumb-item active text-break" aria-current="page">{definition.name}</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-8">
            <h1 className="text-break">Device Definition &quot;{definition.name}&quot;</h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.INDEX}
                         help={DEVICE_DEFINITIONS_HELP_LINKS.DEFINITIONS}>
              {userHasPermission(user, "dot11_monitoring_manage") ?
                  <PageAction to={createDeviceExclusionLink({definition_id: definition.id})}>
                    Create Exclusion
                  </PageAction> : null}
            </PageActions>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Details" helpLink={DEVICE_DEFINITIONS_HELP_LINKS.DEFINITIONS} />

                <dl className="mb-0">
                  <dt>Name</dt>
                  <dd className="text-break">{definition.name}</dd>
                  <dt>Category</dt>
                  <dd className="text-break">
                    {definition.category ? <bdi>{definition.category}</bdi> : <span className="text-muted">None</span>}
                  </dd>
                  <dt>Bandit</dt>
                  <dd>{definition.bandit ? "Yes" : "No"}</dd>
                  <dt>Source</dt>
                  <dd>Nzyme Connect</dd>
                  {definition.level ?
                      <React.Fragment>
                        <dt>Level</dt>
                        <dd>{connectLevelToName(definition.level)}</dd>
                      </React.Fragment> : null}
                  <dt>ID</dt>
                  <dd className="text-break">{definition.id}</dd>
                  <dt>Description</dt>
                  <dd className="mb-0">
                    {definition.description ?
                        <span className="text-break" style={{whiteSpace: "pre-wrap"}}>{definition.description}</span>
                        : <span className="text-muted">No description.</span>}
                  </dd>
                </dl>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Recognized BSSIDs"
                                       timeRange={timeRange}
                                       setTimeRange={setTimeRange}
                                       refreshAction={() => setRevision(new Date())}
                                       helpLink={DEVICE_DEFINITIONS_HELP_LINKS.RECOGNITION} />

                <RecognizedBssids definitionId={definition.id} timeRange={timeRange} revision={revision} />
              </div>
            </div>
          </div>
        </div>

        <PivotsDrawer groups={pivots} title="Pivot: BSSIDs and bandit detections of this device" />
      </React.Fragment>
  )

}
