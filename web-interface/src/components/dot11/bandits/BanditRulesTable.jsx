import React, {useState} from "react";
import numeral from "numeral";

const VALUES_SHOWN = 8;

export default function BanditRulesTable({rules, options}) {

  const [open, setOpen] = useState([]);

  const observable = (key) => options ? options.observables.find((o) => o.key === key) : null;

  const observableTitle = (key) => {
    const found = observable(key);
    return found ? found.title : key;
  }

  const matchTitle = (condition) => {
    const found = observable(condition.observable);
    const match = found ? found.match_types.find((m) => m.key === condition.match) : null;
    return match ? match.title : condition.match;
  }

  const values = (condition, key) => {
    const all = open.includes(key);
    const shown = all ? condition.values : condition.values.slice(0, VALUES_SHOWN);

    return (
        <React.Fragment>
          <ul className="list-unstyled mb-0">
            {shown.map((value, i) => <li key={i} className="text-break"><bdi>{value}</bdi></li>)}
          </ul>

          {condition.values.length > VALUES_SHOWN ?
              <a href="#" onClick={(e) => {
                e.preventDefault();
                setOpen(all ? open.filter((k) => k !== key) : [...open, key]);
              }}>
                {all ? "Show Fewer Values" : "Show All " + numeral(condition.values.length).format("0,0") + " Values"}
              </a> : null}
        </React.Fragment>
    )
  }

  if (rules.length === 0) {
    return <div className="alert alert-warning mb-0">This bandit has no rules and is not detected.</div>
  }

  return (
      <table className="table table-sm table-hover mb-0">
        <thead>
        <tr>
          <th style={{minWidth: 160}}>Rule</th>
          <th>Condition</th>
          <th>Observable</th>
          <th>Match</th>
          <th style={{width: "45%"}}>Values</th>
        </tr>
        </thead>
        <tbody>
        {rules.map((rule) => rule.conditions.map((condition, index) => {
          return (
              <tr key={rule.id + " " + index}>
                {index === 0 ?
                    <td rowSpan={rule.conditions.length} className="align-top text-break">
                      {rule.id}
                      {rule.description ? <div className="text-muted mt-1">{rule.description}</div> : null}
                    </td> : null}
                <td className="align-top text-nowrap">{condition.negate ? "Must not match" : "Must match"}</td>
                <td className="align-top">{observableTitle(condition.observable)}</td>
                <td className="align-top">{matchTitle(condition)}</td>
                <td className="align-top">{values(condition, rule.id + " " + index)}</td>
              </tr>
          )
        }))}
        </tbody>
      </table>
  )

}
