import {escapePlotlyText, truncate} from "../../../util/Tools";

const HOVER_LINE_LENGTH = 80;

export default function chartLabels(values, maxLength) {
  const labels = [];
  const hovertext = [];
  const used = {};

  values.forEach((value) => {
    if (!maxLength || typeof value !== "string") {
      labels.push(escapePlotlyText(value));
      hovertext.push(escapePlotlyText(value));
      return;
    }

    // Plotly draws equal labels as one bar.
    let label = truncate(value, maxLength, false) || "";
    used[label] = (used[label] || 0) + 1;
    if (used[label] > 1) {
      label += " (" + used[label] + ")";
    }

    labels.push(escapePlotlyText(label));
    hovertext.push((value.match(new RegExp(".{1," + HOVER_LINE_LENGTH + "}", "g")) || [])
        .map(escapePlotlyText).join("<br>"));
  });

  return {labels: labels, hovertext: hovertext};
}
