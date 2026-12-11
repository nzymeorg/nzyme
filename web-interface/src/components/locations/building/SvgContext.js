import {svgElement} from "../../shared/viz/VizExport";

const XLINK_NAMESPACE = "http://www.w3.org/1999/xlink";

const round = v => Math.round(v * 100) / 100;

// Names come from users and from the network. A control character in one makes the file unreadable as XML.
// eslint-disable-next-line no-control-regex
const printable = text => String(text).replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\uFFFE\uFFFF]/g, " ");
const STATE = ["globalAlpha", "fillStyle", "strokeStyle", "lineWidth", "lineCap", "lineJoin", "font", "textAlign", "letterSpacing"];

// Transparency is written as an opacity next to the color, because not every program reads it from the color.
export default function svgContext(width, height) {
  const svg = svgElement("svg", {width: width, height: height, viewBox: "0 0 " + width + " " + height});
  const defs = svgElement("defs", {});
  svg.appendChild(defs);

  const measuring = document.createElement("canvas").getContext("2d");
  const saved = [];
  let parent = svg, path = "", dash = [], ids = 0, alpha = 1;

  const add = (name, attributes, text = null) => {
    const element = svgElement(name, attributes, text);
    parent.appendChild(element);
    return element;
  };

  const group = attributes => {
    parent = add("g", attributes);
  };

  const paint = style => {
    if (style && style.stops) {
      const id = "gradient-" + (ids++);
      const gradient = svgElement("linearGradient", {id: id, gradientUnits: "userSpaceOnUse", x1: round(style.from[0]),
        y1: round(style.from[1]), x2: round(style.to[0]), y2: round(style.to[1])});
      for (const [offset, color] of style.stops) {
        const stop = paint(color);
        gradient.appendChild(svgElement("stop", {offset: offset, "stop-color": stop.color, "stop-opacity": round(stop.opacity)}));
      }
      defs.appendChild(gradient);
      return {color: "url(#" + id + ")", opacity: 1};
    }

    const parts = /^rgba?\(([^)]+)\)$/.exec(style);
    if (!parts) {
      return {color: style, opacity: 1};
    }

    const values = parts[1].split(",").map(value => parseFloat(value));
    return {color: "rgb(" + values[0] + "," + values[1] + "," + values[2] + ")", opacity: values.length > 3 ? values[3] : 1};
  };

  const filled = () => {
    const fill = paint(context.fillStyle), opacity = fill.opacity * context.globalAlpha;
    return opacity < 0.004 ? null : {fill: fill.color, "fill-opacity": round(opacity)};
  };

  const stroked = () => {
    const stroke = paint(context.strokeStyle), opacity = stroke.opacity * context.globalAlpha;
    if (opacity < 0.004) {
      return null;
    }

    const attributes = {fill: "none", stroke: stroke.color, "stroke-opacity": round(opacity), "stroke-width": context.lineWidth,
      "stroke-linecap": context.lineCap, "stroke-linejoin": context.lineJoin};
    if (dash.length > 0) {
      attributes["stroke-dasharray"] = dash.join(" ");
    }

    return attributes;
  };

  const point = (x, y) => round(x) + " " + round(y);

  // Text is placed by its middle. Programs differ in how they read a baseline, so it is written as a place.
  const textAttributes = (x, y) => {
    const font = /^(?:(\d+)\s+)?([\d.]+)px\s+(.+)$/.exec(context.font) || [null, null, "11", "sans-serif"];
    const size = parseFloat(font[2]);
    const attributes = {x: round(x), y: round(y + size * 0.35), "font-family": font[3], "font-size": size,
      "font-weight": font[1] || "400", "xml:space": "preserve",
      "text-anchor": context.textAlign === "center" ? "middle" : context.textAlign === "right" ? "end" : "start"};
    if (parseFloat(context.letterSpacing) > 0) {
      attributes["letter-spacing"] = context.letterSpacing;
    }

    return attributes;
  };

  const context = {
    svg: svg,
    get globalAlpha() {
      return alpha;
    },
    set globalAlpha(value) {
      if (value >= 0 && value <= 1) {
        alpha = value;
      }
    },
    fillStyle: "#000000", strokeStyle: "#000000", lineWidth: 1, lineCap: "butt", lineJoin: "miter",
    font: "11px sans-serif", textAlign: "left", textBaseline: "middle", letterSpacing: "0px",
    imageSmoothingEnabled: true, imageSmoothingQuality: "high",

    setTransform() { },
    save() {
      const state = {};
      STATE.forEach(key => { state[key] = context[key]; });
      saved.push({parent: parent, dash: dash, state: state});
    },
    restore() {
      const last = saved.pop();
      if (last) {
        parent = last.parent;
        dash = last.dash;
        STATE.forEach(key => { context[key] = last.state[key]; });
      }
    },
    transform(a, b, c, d, e, f) {
      group({transform: "matrix(" + [a, b, c, d, e, f].map(v => Math.round(v * 10000) / 10000).join(" ") + ")"});
    },
    clip() {
      const id = "clip-" + (ids++), clip = svgElement("clipPath", {id: id});
      clip.appendChild(svgElement("path", {d: path}));
      defs.appendChild(clip);
      group({"clip-path": "url(#" + id + ")"});
    },

    beginPath() {
      path = "";
    },
    moveTo(x, y) {
      path += "M" + point(x, y);
    },
    lineTo(x, y) {
      path += (path ? "L" : "M") + point(x, y);
    },
    closePath() {
      path += "Z";
    },
    rect(x, y, w, h) {
      path += "M" + point(x, y) + "h" + round(w) + "v" + round(h) + "h" + round(-w) + "Z";
    },
    roundRect(x, y, w, h, r) {
      const corner = (dx, dy) => "a" + r + " " + r + " 0 0 1 " + round(dx) + " " + round(dy);
      path += "M" + point(x + r, y) + "h" + round(w - 2 * r) + corner(r, r) + "v" + round(h - 2 * r) + corner(-r, r)
        + "h" + round(2 * r - w) + corner(-r, -r) + "v" + round(2 * r - h) + corner(r, -r) + "Z";
    },
    arc(x, y, r, from, to, counterclockwise = false) {
      const at = angle => point(x + r * Math.cos(angle), y + r * Math.sin(angle));
      path += (path ? "L" : "M") + at(from);
      if (Math.abs(to - from) >= Math.PI * 2 - 1e-6) {
        path += "A" + r + " " + r + " 0 1 1 " + at(from + Math.PI) + "A" + r + " " + r + " 0 1 1 " + at(from);
        return;
      }

      const turn = (((counterclockwise ? from - to : to - from) % (Math.PI * 2)) + Math.PI * 2) % (Math.PI * 2);
      path += "A" + r + " " + r + " 0 " + (turn > Math.PI ? 1 : 0) + " " + (counterclockwise ? 0 : 1) + " " + at(to);
    },
    // The engine draws whole ellipses that are not turned.
    ellipse(x, y, rx, ry) {
      const half = "A" + round(rx) + " " + round(ry) + " 0 1 1 ";
      path += "M" + point(x + rx, y) + half + point(x - rx, y) + half + point(x + rx, y);
    },

    fill() {
      const attributes = filled();
      if (attributes && path) {
        add("path", {d: path, ...attributes});
      }
    },
    stroke() {
      const attributes = stroked();
      if (attributes && path) {
        add("path", {d: path, ...attributes});
      }
    },
    fillRect(x, y, w, h) {
      const attributes = filled();
      if (attributes) {
        add("rect", {x: round(x), y: round(y), width: round(w), height: round(h), ...attributes});
      }
    },
    strokeRect(x, y, w, h) {
      const attributes = stroked();
      if (attributes) {
        add("rect", {x: round(x), y: round(y), width: round(w), height: round(h), ...attributes});
      }
    },
    fillText(text, x, y) {
      const attributes = filled();
      if (attributes) {
        add("text", {...textAttributes(x, y), ...attributes}, printable(text));
      }
    },
    strokeText(text, x, y) {
      const attributes = stroked();
      if (attributes) {
        add("text", {...textAttributes(x, y), ...attributes}, printable(text));
      }
    },
    measureText(text) {
      measuring.font = context.font;
      measuring.letterSpacing = context.letterSpacing;
      return measuring.measureText(text);
    },

    setLineDash(segments) {
      dash = segments;
    },
    createLinearGradient(x0, y0, x1, y1) {
      const gradient = {from: [x0, y0], to: [x1, y1], stops: []};
      gradient.addColorStop = (offset, color) => gradient.stops.push([offset, color]);
      return gradient;
    },
    drawImage(image, x, y) {
      if (context.globalAlpha < 0.004) {
        return;
      }

      const address = image.toDataURL("image/png");
      const element = add("image", {x: x, y: y, width: image.width, height: image.height, preserveAspectRatio: "none",
        opacity: round(context.globalAlpha), href: address});
      element.setAttributeNS(XLINK_NAMESPACE, "xlink:href", address);
    }
  };

  return context;
}
