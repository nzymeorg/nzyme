import React from "react";

export default function InlineValue({children}) {
  return <strong className="inline-value"><bdi>{children}</bdi></strong>
}
