export function certificatePublicKey(certificate) {
  if (!certificate.public_key_algorithm) {
    return null;
  }

  const detail = certificate.public_key_curve ? certificate.public_key_curve : certificate.public_key_bits;

  return certificate.public_key_algorithm + (detail ? " " + detail : "");
}

// A curve of an unknown name is an object identifier of any length.
export const PUBLIC_KEY_COLUMN_LENGTH = 30;
