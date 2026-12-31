import React from "react";
import Dot11Service from "../../../../services/Dot11Service";
import ListPicker from "../../../shared/ListPicker";
import {banditSourceToName} from "../BanditSources";

const dot11Service = new Dot11Service();

export default function BanditPicker({id, organizationId, tenantId, selected, onSelect}) {

  const load = (search, limit, onLoaded, onFailed, signal) => {
    const filters = search ? {name: [{field: "name", operator: "contains", value: search}]} : {};

    dot11Service.findBanditDefinitions(organizationId, tenantId, filters, "name", "ASC", limit, 0,
        (response) => onLoaded({total: response.total, items: response.definitions}), onFailed, signal);
  }

  return <ListPicker id={id}
                     selected={selected}
                     onSelect={(bandit) => onSelect(bandit ? {source: bandit.source, id: bandit.id, name: bandit.name}
                         : null)}
                     isSame={(a, b) => a.source === b.source && a.id === b.id}
                     itemKey={(bandit) => bandit.source + ":" + bandit.id}
                     renderItem={(bandit) => (
                         <span><bdi>{bandit.name}</bdi> ({banditSourceToName(bandit.source, bandit.source_title)})</span>
                     )}
                     allLabel="All Bandits"
                     itemsName="bandits"
                     load={load}
                     loadKey={organizationId + "/" + tenantId} />

}
