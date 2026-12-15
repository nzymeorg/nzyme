import React, {useContext, useState} from "react";
import IntegrationsService from "../../../../services/IntegrationsService";
import {UserContext} from "../../../../App";

const integrationsService = new IntegrationsService();

function requestFailure(error) {
  if (error.response && error.response.status === 422) {
    return {sent: false, error: "The recipient is not a valid email address."};
  }

  if (error.response && error.response.status === 429) {
    return {sent: false, error: "Another test email is being sent. Try again when it has finished."};
  }

  if (error.response && error.response.status < 500) {
    return {sent: false, error: "The request failed. (HTTP " + error.response.status + ")"};
  }

  return {
    unknown: true,
    error: "The request failed. " + (error.response ? "(HTTP " + error.response.status + ")" : "No response.")
        + " The test email may still have been sent."
  };
}

function SmtpTestEmail({configurationRevision}) {

  const user = useContext(UserContext);

  const [recipient, setRecipient] = useState(user && user.email ? user.email : "");
  const [sending, setSending] = useState(false);
  const [result, setResult] = useState(null);

  const shownResult = result && result.revision === configurationRevision ? result : null;

  const send = (e) => {
    e.preventDefault();

    if (sending) {
      return;
    }

    const sentTo = recipient.trim();
    const finish = (outcome) => {
      setSending(false);
      setResult({...outcome, revision: configurationRevision});
    }

    setSending(true);
    setResult(null);

    integrationsService.sendSmtpTestEmail(sentTo, (response) => {
      finish({sent: response.data.sent, recipient: sentTo, error: response.data.error});
    }, (error) => {
      finish(requestFailure(error));
    });
  }

  return (
    <form onSubmit={send}>
      <label htmlFor="smtp-test-recipient" className="form-label">Test Email Recipient</label>
      <div className="input-group input-group-sm">
        <input type="text"
               className="form-control"
               id="smtp-test-recipient"
               maxLength={254}
               value={recipient}
               readOnly={sending}
               onChange={(e) => setRecipient(e.target.value)} />
        <button className="btn btn-secondary" type="submit" disabled={sending || recipient.trim() === ""}>
          {sending
            ? <span><i className="fa-solid fa-circle-notch fa-spin"></i> &nbsp;Sending ...</span>
            : "Send Test Email"}
        </button>
      </div>

      {shownResult && shownResult.sent ?
        <div className="alert alert-success mt-3 mb-0" role="status">
          The SMTP server accepted the test email for {shownResult.recipient}.
        </div> : null}

      {shownResult && shownResult.unknown ?
        <div className="alert alert-warning mt-3 mb-0" role="alert">
          {shownResult.error}
        </div> : null}

      {shownResult && !shownResult.sent && !shownResult.unknown ?
        <div className="alert alert-danger mt-3 mb-0" role="alert">
          <strong>The test email was not sent.</strong>
          {/* Contained: a long line would otherwise widen the page and squeeze the sidebar. */}
          <div className="mt-1" style={{whiteSpace: "pre-wrap", overflowWrap: "anywhere", contain: "inline-size"}}>
            {shownResult.error}
          </div>
        </div> : null}
    </form>
  )

}

export default SmtpTestEmail;
