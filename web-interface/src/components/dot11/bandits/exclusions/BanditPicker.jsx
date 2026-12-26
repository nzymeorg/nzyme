import React, {useEffect, useState} from "react";
import Dot11Service from "../../../../services/Dot11Service";
import {banditSourceToName} from "../BanditSources";

const dot11Service = new Dot11Service();

const RESULTS = 10;

export default function BanditPicker({organizationId, tenantId, selected, onSelect}) {

  const [search, setSearch] = useState("");
  const [results, setResults] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    if (selected) {
      return undefined;
    }

    const request = new AbortController();
    const query = search.trim();
    const filters = query ? {name: [{field: "name", operator: "contains", value: query}]} : {};

    setResults(null);
    setFailed(false);

    const timer = setTimeout(() => {
      dot11Service.findBanditDefinitions(organizationId, tenantId, filters, "name", "ASC", RESULTS, 0, (response) => {
        setResults({total: response.total, bandits: response.definitions});
      }, () => setFailed(true), request.signal);
    }, 300);

    return () => {
      clearTimeout(timer);
      request.abort();
    }
  }, [selected, search, organizationId, tenantId]);

  if (selected) {
    return (
        <div className="d-flex align-items-center">
          <span className="text-break">
            <bdi>{selected.name}</bdi> ({banditSourceToName(selected.source)})
          </span>
          <button type="button" className="btn btn-sm btn-secondary ms-3" onClick={() => onSelect(null)}>
            Remove
          </button>
        </div>
    )
  }

  return (
      <React.Fragment>
        <input type="text" className="form-control" aria-label="Name of the bandit" placeholder="Search by name"
               maxLength={128} value={search} onChange={(e) => setSearch(e.target.value)} />

        <div className="mt-2">
          {failed ? <span className="text-warning">The bandits could not be loaded.</span> : null}
          {!failed && !results ? <span className="text-muted">Loading ...</span> : null}
          {results && results.total === 0 ? <span className="text-muted">No bandits found.</span> : null}
          {results && results.total > 0 ?
              <div className="list-group">
                {results.bandits.map((bandit) => {
                  return (
                      <button type="button" key={bandit.source + ":" + bandit.id}
                              className="list-group-item list-group-item-action text-break"
                              onClick={() => onSelect({source: bandit.source, id: bandit.id, name: bandit.name})}>
                        <bdi>{bandit.name}</bdi> ({banditSourceToName(bandit.source, bandit.source_title)})
                      </button>
                  )
                })}
              </div> : null}
          {results && results.total > results.bandits.length ?
              <div className="form-text">
                The list shows the first {RESULTS} bandits. Search by name to narrow it down.
              </div> : null}
        </div>
      </React.Fragment>
  )

}
