// Browsers only offer the clipboard to pages that were loaded over HTTPS or from localhost.
export function copyToClipboard(text) {
  if (!navigator.clipboard) {
    return Promise.reject(new Error("Clipboard is not available."));
  }

  return navigator.clipboard.writeText(text);
}
