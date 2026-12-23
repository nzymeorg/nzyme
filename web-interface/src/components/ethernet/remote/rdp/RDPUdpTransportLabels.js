const HANDSHAKES = {
  Completed: "Completed",
  Unanswered: "Unanswered",
  NotObserved: "Not Observed"
};

const LINK_METHODS = {
  CorrelationId: "Correlation ID",
  Addresses: "Addresses and Time"
};

export const udpHandshakeTitle = (handshake) => HANDSHAKES[handshake] || handshake;

export const udpLinkMethodTitle = (method) => LINK_METHODS[method] || method;
