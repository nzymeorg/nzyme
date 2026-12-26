import React, {useId} from "react";

export default function CardTapSelector({taps, tap, setTap}) {

  const id = useId();

  return (
      <div className="d-flex align-items-center">
        <label htmlFor={id} className="me-2 small text-muted mb-0">Tap</label>
        <select id={id}
                className="form-select form-select-sm w-auto"
                value={tap}
                onChange={(e) => setTap(e.target.value)}>
          {taps.map((t) => {
            return <option key={t.uuid} value={t.uuid}>{t.name}{t.is_online ? "" : " (Offline)"}</option>
          })}
        </select>
      </div>
  )

}
