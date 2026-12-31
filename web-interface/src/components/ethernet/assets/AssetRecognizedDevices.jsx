import React from "react";

const CONFLICT = "Multiple devices";

const byCategory = (recognitions) => {
  const categories = [];
  recognitions.forEach((recognition) => {
    const category = categories.find((c) => c.id === recognition.category_id);
    if (category) {
      category.recognitions.push(recognition);
    } else {
      categories.push({id: recognition.category_id, recognitions: [recognition]});
    }
  });

  return categories;
}

const conflicting = (category) => category.recognitions.some((r) => r.conflicting);

export const recognizedDeviceNames = (recognitions) => {
  return byCategory(recognitions || [])
      .flatMap((category) => conflicting(category) ? [CONFLICT] : category.recognitions.map((r) => r.name));
}

export default function AssetRecognizedDevices({recognitions, filterElementOf = undefined,
                                                conflictFilterElement = undefined}) {

  if (!recognitions || recognitions.length === 0) {
    return <span className="text-muted">None</span>;
  }

  const categories = byCategory(recognitions);

  const devices = (category) => {
    if (conflicting(category)) {
      return (
        <React.Fragment>
          <span title={category.recognitions.map((r) => r.name).join(", ")}>{CONFLICT}</span>
          {conflictFilterElement}
        </React.Fragment>
      )
    }

    return category.recognitions.map((recognition, i) => {
      return (
        <React.Fragment key={recognition.definition_id}>
          {i > 0 ? ", " : null}
          {recognition.name}
          {filterElementOf ? filterElementOf(recognition.name) : null}
        </React.Fragment>
      )
    });
  }

  return (
    <span>
      {categories.map((category, i) => {
        return <React.Fragment key={category.id}>{i > 0 ? ", " : null}{devices(category)}</React.Fragment>
      })}
    </span>
  )

}
