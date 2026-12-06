import React from 'react'
import SimpleLineChart from '../../../../../widgets/charts/SimpleLineChart'
import LoadingSpinner from '../../../../../misc/LoadingSpinner'
import Store from '../../../../../../util/Store'

const MINUTE_MS = 60 * 1000
const OFFLINE_AFTER_MS = 2 * MINUTE_MS
const SMALLEST_LABELED_SHARE = 0.08

function TapMetricsChart (props) {
  if (!props.data) {
    return <LoadingSpinner />
  }

  if (!props.data.values) {
    return <div className="alert alert-warning">No recent data.</div>
  }

  const offline = props.markOffline ? offlineSpans(props.data.values, props.tapActive === false) : []
  const times = Object.keys(props.data.values).map((key) => new Date(key).getTime())
  const from = Math.min(...times)
  const to = offline.length > 0 ? Math.max(...times, offline[offline.length - 1].to) : Math.max(...times)
  const dark = Store.get('dark_mode')

  return (
    <React.Fragment>
      <SimpleLineChart
        height={200}
        data={formatData(props.data.values, props.conversion)}
        customMarginLeft={85}
        customMarginRight={25}
        ticksuffix={props.valueType ? ' ' + props.valueType : undefined}
        tickformat={'.2~f'}
        timeRange={offline.length > 0 ? { type: 'absolute', from: new Date(from), to: new Date(to) } : undefined}
        shapes={offline.map((span) => ({
          type: 'rect',
          xref: 'x',
          yref: 'paper',
          x0: new Date(span.from),
          x1: new Date(span.to),
          y0: 0,
          y1: 1,
          fillcolor: dark ? 'rgba(255, 255, 255, 0.2)' : 'rgba(0, 0, 0, 0.2)',
          line: { width: 0 },
          layer: 'below'
        }))}
        annotations={offline.filter((span) => (span.to - span.from) / (to - from) >= SMALLEST_LABELED_SHARE).map((span) => ({
          xref: 'x',
          yref: 'paper',
          x: new Date((span.from + span.to) / 2),
          y: 1,
          yshift: -4,
          text: 'Tap offline',
          showarrow: false,
          xanchor: 'center',
          yanchor: 'top',
          font: { size: 11, color: dark ? '#f9f9f9' : '#111111' }
        }))}
      />

      {offline.length > 0 && props.offlineHelp ? <p className="help-text mb-0">{props.offlineHelp}</p> : null}
    </React.Fragment>
  )
}

// A tap that cannot reach a node reports no metrics, so a gap in the history is time the tap was offline.
function offlineSpans (values, offlineNow) {
  const times = Object.keys(values).map((key) => new Date(key).getTime()).sort((a, b) => a - b)
  const spans = []

  for (let i = 1; i < times.length; i++) {
    if (times[i] - times[i - 1] > OFFLINE_AFTER_MS) {
      spans.push({ from: times[i - 1] + MINUTE_MS, to: times[i] })
    }
  }

  const last = times[times.length - 1]
  if (offlineNow && Date.now() - last > OFFLINE_AFTER_MS) {
    spans.push({ from: last + MINUTE_MS, to: Date.now() })
  }

  return spans
}

function formatData (data, conversion) {
  const result = {}

  Object.keys(data).sort().forEach(function (key) {
    if (conversion) {
      result[key] = conversion(data[key].average)
    } else {
      result[key] = data[key].average
    }
  })

  return result
}

export default TapMetricsChart;
