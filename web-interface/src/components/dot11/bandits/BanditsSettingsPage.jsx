import React, {useEffect, useRef, useState} from "react";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import SectionMenuBar from "../../shared/SectionMenuBar";
import ApiRoutes from "../../../util/ApiRoutes";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import PageActions from "../../shared/PageActions";
import ConfigurationSectionTable from "../../configuration/ConfigurationSectionTable";
import Dot11Service from "../../../services/Dot11Service";
import usePageTitle from "../../../util/UsePageTitle";
import {BANDITS_MENU_ITEMS} from "./BanditsMenuItems";
import {BANDITS_HELP_LINKS} from "./BanditLinks";

const dot11Service = new Dot11Service();

export default function BanditsSettingsPage() {

  usePageTitle("WiFi Bandit Settings");

  const [organizationId, tenantId] = useSelectedTenant();

  const [configurationFailed, setConfigurationFailed] = useState(false);
  const configurationRequest = useRef(null);

  useEffect(() => {
    setConfigurationFailed(false);

    return () => {
      if (configurationRequest.current) {
        configurationRequest.current.controller.abort();
        configurationRequest.current = null;
      }
    }
  }, [organizationId, tenantId]);

  const getConfiguration = (organization, tenant, setConfiguration) => {
    if (!configurationRequest.current) {
      const request = {controller: new AbortController(), waiting: []};
      const finished = () => {
        if (configurationRequest.current === request) {
          configurationRequest.current = null;
        }
      }

      configurationRequest.current = request;
      dot11Service.getBanditsConfiguration(organization, tenant, (configuration) => {
        finished();
        request.waiting.forEach((set) => set(configuration));
      }, () => {
        finished();
        setConfigurationFailed(true);
      }, request.controller.signal);
    }

    configurationRequest.current.waiting.push(setConfiguration);
  }

  const configuration = (section) => {
    if (configurationFailed) {
      return <div className="alert alert-warning mb-0">The settings could not be loaded.</div>
    }

    return <ConfigurationSectionTable organizationId={organizationId}
                                      tenantId={tenantId}
                                      section={section}
                                      getConfiguration={getConfiguration}
                                      updateConfiguration={dot11Service.updateBanditsConfiguration} />
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-9">
            <SectionMenuBar items={BANDITS_MENU_ITEMS} activeRoute={ApiRoutes.DOT11.BANDITS.SETTINGS} />
          </div>

          <div className="col-md-3 text-end">
            <PageActions help={BANDITS_HELP_LINKS.SETTINGS} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Detection" helpLink={BANDITS_HELP_LINKS.SETTINGS} />

                {configuration("detection")}
              </div>
            </div>
          </div>

          <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Alerts" helpLink={BANDITS_HELP_LINKS.ALERTS} />

                {configuration("alerts")}
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
