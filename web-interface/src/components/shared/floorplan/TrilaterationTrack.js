const SMOOTHING_REACH = 2;
const MINIMUM_REACH_METERS = 3;
const BRIEF_STAY_BUCKETS = 2;

const median = values => {
  const sorted = values.slice().sort((a, b) => a - b);
  return sorted.length % 2 === 1 ? sorted[(sorted.length - 1) / 2] : (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) / 2;
};

export function trackPoints(positions) {
  return Object.entries(positions || {})
    .map(([time, p]) => ({time: Date.parse(time), floor: p.floor_id, x: p.x, y: p.y, accuracy: p.accuracy}))
    .filter(p => !Number.isNaN(p.time))
    .sort((a, b) => a.time - b.time);
}

const apart = (a, b) => a.floor !== b.floor ? Infinity : Math.hypot(a.x - b.x, a.y - b.y);

function withoutStrays(points, reach) {
  return points.map((point, i) => {
    const near = points.slice(Math.max(0, i - SMOOTHING_REACH), i + SMOOTHING_REACH + 1).filter(p => p !== point);
    const company = of => near.filter(p => p !== of && apart(of, p) <= reach).length;
    const agreed = near.reduce((best, candidate) => company(candidate) > company(best) ? candidate : best, point);
    const stray = company(point) === 0 && company(agreed) >= 1 && apart(point, agreed) > reach;

    return stray ? {...point, floor: agreed.floor, x: agreed.x, y: agreed.y} : point;
  });
}

const place = points => ({x: median(points.map(p => p.x)), y: median(points.map(p => p.y))});

export function trackStays(points) {
  if (points.length === 0) {
    return [];
  }

  const reach = Math.max(MINIMUM_REACH_METERS, median(points.map(p => p.accuracy)) / 3);
  let stays = [];
  for (const point of withoutStrays(points, reach)) {
    const last = stays[stays.length - 1];
    if (last && apart(last, point) <= reach) {
      last.points.push(point);
      Object.assign(last, place(last.points));
    } else {
      stays.push({floor: point.floor, x: point.x, y: point.y, points: [point]});
    }
  }

  for (let merged = true; merged;) {
    merged = false;
    for (let i = 0; i + 1 < stays.length; i++) {
      const brief = i + 2 < stays.length && stays[i + 1].points.length < BRIEF_STAY_BUCKETS && apart(stays[i], stays[i + 2]) <= reach;
      const unsettled = (i === 0 && stays[i].points.length < BRIEF_STAY_BUCKETS)
        || (i + 2 === stays.length && stays[i + 1].points.length < BRIEF_STAY_BUCKETS);
      if (brief || apart(stays[i], stays[i + 1]) <= (unsettled ? 2 * reach : reach)) {
        const points = stays[i].points.concat(brief ? stays[i + 2].points : stays[i + 1].points);
        stays.splice(i, brief ? 3 : 2, {floor: stays[i].floor, ...place(points), points: points});
        merged = true;
        break;
      }
    }
  }

  return stays.map(stay => ({floor: stay.floor, x: stay.x, y: stay.y, accuracy: median(stay.points.map(p => p.accuracy)),
    from: stay.points[0].time, to: stay.points[stay.points.length - 1].time, buckets: stay.points.length}));
}

const MAXIMUM_TIMELINE_BUCKETS = 3000;

export function timelineBuckets(timeline, positions) {
  const recorded = (timeline ? timeline.buckets : []).map(b => ({time: Date.parse(b.bucket), readings: b.readings}))
    .filter(b => !Number.isNaN(b.time));
  if (recorded.length === 0 || !(timeline.bucket_size_ms > 0)) {
    return null;
  }

  const size = timeline.bucket_size_ms, first = recorded[0].time, last = recorded[recorded.length - 1].time + size;
  const from = timeline.from ? Date.parse(timeline.from) : first, to = timeline.to ? Date.parse(timeline.to) : last;
  let start = first - Math.ceil(Math.max(0, first - from) / size) * size;
  let count = Math.round((last - start) / size) + Math.floor(Math.max(0, to - last) / size);
  if (count > MAXIMUM_TIMELINE_BUCKETS) {
    start = first;
    count = Math.min(MAXIMUM_TIMELINE_BUCKETS, Math.round((last - first) / size));
  }

  const located = new Set(Object.keys(positions || {}).map(time => Date.parse(time)));
  const buckets = Array.from({length: count}, (unused, i) => ({time: start + i * size, readings: [], located: false}));
  for (const bucket of recorded) {
    const index = Math.round((bucket.time - start) / size);
    if (index >= 0 && index < count) {
      buckets[index].readings = bucket.readings;
      buckets[index].located = located.has(bucket.time);
    }
  }

  return {start: start, size: size, buckets: buckets};
}

export function windowReadings(buckets, timeWindow) {
  const sums = {};
  for (const bucket of buckets) {
    if (bucket.time >= timeWindow.from && bucket.time < timeWindow.to) {
      for (const [tap, strength] of bucket.readings) {
        const sum = sums[tap] || (sums[tap] = {total: 0, buckets: 0});
        sum.total += strength;
        sum.buckets++;
      }
    }
  }

  return Object.fromEntries(Object.entries(sums).map(([tap, sum]) => [tap, {signal_strength: sum.total / sum.buckets, buckets: sum.buckets}]));
}
