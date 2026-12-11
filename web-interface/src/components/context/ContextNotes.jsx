import React from "react";
import {renderMarkdown} from "../../util/Markdown";

function ContextNotes(props) {

  const notes = props.notes;

  const emptyText = props.emptyText ? props.emptyText : "This context has no notes attached to it.";

  if (!notes || !notes.trim()) {
    return <div className="alert alert-info mb-0">{emptyText}</div>
  }

  return <div className="rendered-markdown"
              dangerouslySetInnerHTML={{ __html: renderMarkdown(notes) }} />;

}

export default ContextNotes;