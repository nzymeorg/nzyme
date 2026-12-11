import React, {useContext, useEffect, useMemo, useState} from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import LoadingSpinner from "../../misc/LoadingSpinner";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import LocationsService from "../../../services/LocationsService";
import ApiRoutes from "../../../util/ApiRoutes";
import {UserContext} from "../../../App";
import SignalStrength, {signalStrengthClassName} from "../SignalStrength";
import BuildingView from "../../locations/building/BuildingView";
import {timelineBuckets, trackPoints, trackStays, windowReadings} from "./TrilaterationTrack";
import TrilaterationTimeline from "./TrilaterationTimeline";
import {Absolute} from "../timerange/TimeRange";
import VizExportMenu from "../viz/VizExportMenu";
import {EXPORT_SCALE, exportCanvasAsPng, exportSvg, timeRangeText} from "../viz/VizExport";
import {colorsForMode} from "../viz/VizTheme";
import Store from "../../../util/Store";
import {buildingFromApi, floorById, floorTitle} from "../../locations/building/BuildingModel";
import Paginator from "../../misc/Paginator";
import TapLink from "../taps/TapLink";
import LocationLink from "../locations/LocationLink";

const locationsService = new LocationsService();

const DIRECTIONS = ["North", "North-East", "East", "South-East", "South", "South-West", "West", "North-West"];
const directionName = degrees => DIRECTIONS[Math.round(degrees / 45) % 8];

const distance = (meters, units) => units === "ft" ? Math.round(meters / 0.3048) + "′" : Math.round(meters) + " m";

const TAPS_PER_PAGE = 10;

export default function TrilaterationBuilding({data: result, source, error, onRetry, onRefresh, timeRange, setTimeRange}) {

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const units = user && user.unit_system === "imperial" ? "ft" : "m";

  const [building, setBuilding] = useState(null);
  const [buildingFailed, setBuildingFailed] = useState(false);
  const [buildingRevision, setBuildingRevision] = useState(0);
  const [engine, setEngine] = useState(null);
  const [page, setPage] = useState(1);

  const [last, setLast] = useState(null);
  useEffect(() => {
    if (result) {
      setLast(result);
    }
  }, [result]);
  useEffect(() => {
    setLast(null);
  }, [source]);

  const data = result || last;
  const loading = !result;

  const locationId = data ? data.location_id : null;

  useEffect(() => {
    setBuilding(null);
    setBuildingFailed(false);
    if (!locationId) {
      return undefined;
    }

    let current = true;
    locationsService.findBuilding(locationId, organizationId, tenantId, found => current && setBuilding(found),
      () => current && setBuildingFailed(true));

    return () => {
      current = false;
    };
  }, [locationId, organizationId, tenantId, buildingRevision]);

  const model = useMemo(() => building ? buildingFromApi(building) : null, [building]);

  const directionOnly = Boolean(data && (data.is_position_outside_of_taps || data.is_sender_weaker_than_usual));
  const [timeWindow, setTimeWindow] = useState(null);
  const timeline = useMemo(() => data ? timelineBuckets(data.timeline, data.positions) : null, [data]);
  useEffect(() => {
    setTimeWindow(null);
  }, [data]);

  const taps = useMemo(() => {
    if (!data || !timeWindow || !timeline) {
      return data ? data.taps : [];
    }

    const readings = windowReadings(timeline.buckets, timeWindow);
    return data.taps.map((tap, i) => ({...tap, signal_strength: readings[i] ? readings[i].signal_strength : null}));
  }, [data, timeline, timeWindow]);

  const stays = useMemo(() => {
    const points = data && !directionOnly ? trackPoints(data.positions) : [];
    const found = trackStays(timeWindow ? points.filter(p => p.time >= timeWindow.from && p.time < timeWindow.to) : points);
    const oneDay = found.length > 0 && moment(found[0].from).isSame(found[found.length - 1].to, "day");
    const time = at => moment(at).format(oneDay ? "HH:mm" : "MMM D, HH:mm");

    return found.map(stay => ({...stay, label: time(stay.from) + (stay.to > stay.from ? " to " + time(stay.to) : "")}));
  }, [data, directionOnly, timeWindow]);

  // For a source that moved, the position of the time range lies between its places, so the last of these is marked.
  const marked = useMemo(() => {
    if (!data || directionOnly || (!timeWindow && stays.length < 2)) {
      return data ? data.position : null;
    }

    const last = stays[stays.length - 1];
    return last ? {floor_id: last.floor, x: last.x, y: last.y, accuracy: last.accuracy} : null;
  }, [data, directionOnly, timeWindow, stays]);

  const overlay = useMemo(() => {
    if (!data) {
      return null;
    }

    const recording = taps.filter(tap => tap.moved_at === null && tap.signal_strength !== null);
    const strongest = recording.reduce((best, tap) => !best || tap.signal_strength > best.signal_strength ? tap : best, null);

    const notice = timeWindow && !directionOnly && !marked ? {title: "No position in this window",
      detail: taps.every(tap => tap.signal_strength === null) ? "No tap recorded the source."
        : "Fewer than " + data.taps_required + " taps at different places recorded the source."} : null;

    return {
      notice: notice,
      track: stays,
      likelihood: directionOnly || timeWindow ? {}
        : Object.fromEntries(data.likelihood.map(floor => [floor.floor_id, {cellSize: floor.cell_size, cells: floor.cells}])),
      position: marked
        ? {floor: marked.floor_id, x: marked.x, y: marked.y, accuracy: marked.accuracy,
          direction: directionOnly ? data.direction_on_plan : null,
          directionOnly: directionOnly,
          callout: data.direction === null ? null : {title: "Signal from " + directionName(data.direction),
            values: [{caption: "Distance", value: "≈ " + distance(data.direction_distance, units)}]}} : null,
      taps: Object.fromEntries(recording.map(tap => [tap.uuid, {note: Math.round(tap.signal_strength) + " dBm",
        strongest: tap === strongest && recording.length > 1,
        level: (signalStrengthClassName(tap.signal_strength) || "").replace("signal-strength-", "")}]))
    };
  }, [data, units, directionOnly, timeWindow, stays, marked, taps]);

  const floorId = marked ? marked.floor_id : data ? data.floor_id : null;
  useEffect(() => {
    if (engine && model && floorId && floorById(model, floorId)) {
      engine.select({type: "floor", id: floorId});
      engine.focusFloor(floorId);
    }
  }, [engine, model, floorId]);

  if (error) {
    return (
      <div className="alert alert-info mb-0">
        {error}
        <hr />
        <button type="button" className="btn btn-secondary btn-sm" onClick={onRetry}>Retry</button>
      </div>
    );
  }

  if (buildingFailed) {
    return (
      <div className="alert alert-info mb-0">
        The building of the location could not be loaded.
        <hr />
        <button type="button" className="btn btn-secondary btn-sm" onClick={() => setBuildingRevision(r => r + 1)}>Retry</button>
      </div>
    );
  }

  if (!data || !model) {
    return <LoadingSpinner />;
  }

  const floorName = id => {
    const floor = floorById(model, id);
    return floor ? floorTitle(floor) + (floor.name ? " " + floor.name : "") : "n/a";
  };

  const position = marked, accessPoint = data.access_point;
  const tapsPage = Math.max(1, Math.min(page, Math.ceil(taps.length / TAPS_PER_PAGE)));

  const exportImage = format => {
    if (!engine) {
      return;
    }

    const colors = colorsForMode(Boolean(Store.get("dark_mode")));
    const caption = ["Location of " + data.target_description + " at " + data.location_name,
      [timeRange ? timeRangeText(timeRange) : null,
        timeWindow ? "Window " + moment(timeWindow.from).format("YYYY-MM-DD HH:mm") + " to " + moment(timeWindow.to).format("YYYY-MM-DD HH:mm") : null,
        "Generated at " + moment(data.generated_at).format()].filter(Boolean).join(", ")];
    if (format === "svg") {
      exportSvg(engine.drawing(), caption, colors, "trilateration");
    } else {
      exportCanvasAsPng(engine.picture(EXPORT_SCALE), caption, colors, "trilateration");
    }
  };

  const controls = (
    <>
      {onRefresh ?
        <button type="button" className="btn btn-sm btn-outline-secondary me-1" title="Refresh" onClick={onRefresh}>
          <i className="fa-solid fa-refresh" />
        </button> : null}
      <span className="me-1">
        <VizExportMenu items={[{label: "Image (PNG)", onClick: () => exportImage("png")},
          {label: "Image (SVG)", onClick: () => exportImage("svg")}]} />
      </span>
    </>
  );

  return (
    <div style={loading ? {opacity: 0.5} : null}>
      {position || timeWindow ? null :
        <div className="alert alert-warning">
          A position needs {data.taps_required} taps that are not in one line and recorded the source at the same
          time. A position cannot be calculated.
        </div>}

      {data.taps_omitted > 0 ?
        <div className="alert alert-info">
          The {data.taps_limit} taps with the strongest signal are used. {data.taps_omitted} more recorded the source.
        </div> : null}

      {directionOnly ?
        <div className="alert alert-warning">
          {data.is_position_outside_of_taps ? "The source appears to be outside of the area that the taps surround."
            : "The signal is weaker than that of a usual access point between the taps. The source may be further "
              + "away, on another floor or behind thick walls."}{" "}
          {data.direction === null
            ? "No direction is shown, because the recorded signal strengths fit directions that are too far apart."
            : "Only the direction of the signal and an approximate distance are shown."}
        </div> : null}

      <BuildingView model={model} canEdit={false} fixedLayout={true} labels="off" overlay={overlay} controls={controls}
                    onEngine={setEngine} height={520} />

      {timeline && timeline.buckets.length > 1 ?
        <div className="mt-3">
          <TrilaterationTimeline timeline={timeline} timeWindow={timeWindow} setTimeWindow={setTimeWindow}
                                 onApply={setTimeRange ? w => setTimeRange(Absolute(new Date(w.from), new Date(w.to))) : null} />
          {timeWindow ? null : <div className="small text-muted mt-1">Drag across the bars to set a time window.</div>}
        </div> : null}

      <div className="row mt-3">
        <div className="col-xl-5">
          <dl className="mb-0">
            <dt>Location</dt>
            <dd><Link to={ApiRoutes.LOCATIONS.BUILDING(data.location_id)}>{data.location_name}</Link></dd>
            <dt>Floor</dt>
            <dd>
              {position && !directionOnly
                ? <Link to={ApiRoutes.LOCATIONS.FLOOR(data.location_id, position.floor_id)}>{floorName(position.floor_id)}</Link>
                : "n/a"}
            </dd>
            <dt>Accuracy</dt>
            <dd>{position && !directionOnly ? "About " + distance(position.accuracy, units) : "n/a"}</dd>
            {stays.length > 1 ?
              <>
                <dt>Movement</dt>
                <dd>The source was at {stays.length} places.</dd>
              </> : null}
            {data.direction === null || !directionOnly ? null :
              <>
                <dt>Direction</dt>
                <dd>{directionName(data.direction)} of the center of the taps</dd>
                <dt>Distance</dt>
                <dd>
                  About {distance(data.direction_distance, units)} ({distance(data.direction_distance_minimum, units)} to{" "}
                  {distance(data.direction_distance_maximum, units)})
                </dd>
              </>}
            {accessPoint ?
              <>
                <dt>Access Point</dt>
                <dd>
                  <Link to={ApiRoutes.LOCATIONS.FLOOR(accessPoint.location_id, accessPoint.floor_id)}>{accessPoint.name}</Link>
                  {accessPoint.location_id !== data.location_id
                    ? <> at <LocationLink id={accessPoint.location_id} name={accessPoint.location_name} /></> : null}
                  {data.access_point_distance !== null && !directionOnly && !timeWindow && stays.length < 2
                    ? ", " + distance(data.access_point_distance, units) + " from the calculated position" : null}
                </dd>
              </> : null}
          </dl>
        </div>

        <div className="col-xl-7 mt-3 mt-xl-0">
          <table className="table table-sm table-hover table-striped mb-0">
            <thead>
            <tr>
              <th>Tap</th>
              <th>Floor</th>
              <th>Signal Strength</th>
            </tr>
            </thead>
            <tbody>
            {taps.slice((tapsPage - 1) * TAPS_PER_PAGE, tapsPage * TAPS_PER_PAGE).map(tap => (
              <tr key={tap.uuid + (tap.moved_at || "")} style={tap.moved_at === null ? {cursor: "pointer"} : null}
                  onMouseEnter={() => engine && tap.moved_at === null && engine.set("hover", {type: "tap", id: tap.uuid})}
                  onMouseLeave={() => engine && engine.set("hover", null)}>
                <td>
                  <TapLink uuid={tap.uuid} name={tap.name} />
                  {tap.moved_at === null ? null :
                    <div className="text-muted">Position until {moment(tap.moved_at).format()}</div>}
                </td>
                <td>{floorName(tap.floor_id)}</td>
                <td>{tap.signal_strength === null ? "n/a" : <SignalStrength strength={tap.signal_strength} />}</td>
              </tr>
            ))}
            </tbody>
          </table>
          {taps.length > TAPS_PER_PAGE ?
            <div className="mt-3">
              <Paginator itemCount={taps.length} perPage={TAPS_PER_PAGE} setPage={setPage} page={tapsPage} />
            </div> : null}
        </div>
      </div>

      <p className="text-muted mt-3 mb-0">
        Generated at {moment(data.generated_at).format()}
      </p>
    </div>
  );

}
