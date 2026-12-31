import React from "react";
import Dot11Service from "../../../../../services/Dot11Service";
import ListPicker from "../../../../shared/ListPicker";

const dot11Service = new Dot11Service();

export default function DeviceDefinitionPicker({id, selected, onSelect}) {

  const load = (search, limit, onLoaded, onFailed, signal) => {
    const filters = search ? {name: [{field: "name", operator: "contains", value: search}]} : {};

    dot11Service.findDeviceDefinitions(filters, "name", "ASC", limit, 0,
        (response) => onLoaded({total: response.total, items: response.definitions}), onFailed, signal);
  }

  return <ListPicker id={id}
                     selected={selected}
                     onSelect={(definition) => onSelect(definition ? {id: definition.id, name: definition.name} : null)}
                     isSame={(a, b) => a.id === b.id}
                     itemKey={(definition) => definition.id}
                     renderItem={(definition) => <bdi>{definition.name}</bdi>}
                     allLabel="All Device Definitions"
                     itemsName="device definitions"
                     load={load}
                     loadKey="" />

}
