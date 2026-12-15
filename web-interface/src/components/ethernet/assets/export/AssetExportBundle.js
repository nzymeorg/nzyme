const FLUSH_BYTES = 8*1024*1024;

// The node writes frames of at most 64 KB. Anything far larger is not a bundle.
const MAX_FRAME_BYTES = 16*1024*1024;

function file() {
  return {blob: new Blob([]), parts: [], buffered: 0, size: 0};
}

// What arrived is moved into a blob in steps. The browser keeps a large blob outside of the memory of the page.
function flush(f) {
  f.blob = new Blob([f.blob, ...f.parts]);
  f.parts = [];
  f.buffered = 0;
}

function add(f, bytes) {
  f.parts.push(bytes);
  f.buffered += bytes.length;
  f.size += bytes.length;

  if (f.buffered >= FLUSH_BYTES) {
    flush(f);
  }
}

function incomplete() {
  return new Error("The export did not arrive completely. Create it again.");
}

// A bundle is a sequence of frames: one type byte, a length of four bytes, and that many bytes. M tells what the
// export is about, P is plain text, E is the encrypted message, and D ends a bundle that is whole.
export async function readExportBundle(response, onProgress) {
  const reader = response.body.getReader();
  const plain = file();
  const encrypted = file();

  let pending = new Uint8Array(0);
  let about = null;
  let end = null;

  try {
    while (true) {
      const {value, done} = await reader.read();
      if (done) {
        break;
      }

      let data = value;
      if (pending.length > 0) {
        data = new Uint8Array(pending.length + value.length);
        data.set(pending);
        data.set(value, pending.length);
      }

      let offset = 0;
      while (data.length - offset >= 5) {
        const length = new DataView(data.buffer, data.byteOffset + offset + 1, 4).getUint32(0);
        if (length > MAX_FRAME_BYTES || end) {
          throw incomplete();
        }

        if (data.length - offset - 5 < length) {
          break;
        }

        const type = String.fromCharCode(data[offset]);
        // A copy: a view would keep the whole chunk it was cut from.
        const payload = data.slice(offset + 5, offset + 5 + length);

        if (type === "M") {
          if (about) {
            throw incomplete();
          }

          about = JSON.parse(new TextDecoder().decode(payload));
        } else if (type === "P") {
          add(plain, payload);
        } else if (type === "E") {
          add(encrypted, payload);
        } else if (type === "D") {
          end = length > 0 ? JSON.parse(new TextDecoder().decode(payload)) : {};
        } else {
          throw incomplete();
        }

        offset += 5 + length;
      }

      pending = data.slice(offset);
      onProgress(plain.size, encrypted.size);
    }
  } catch (e) {
    reader.cancel().catch(() => {});
    throw e instanceof SyntaxError ? incomplete() : e;
  }

  if (!end || !about || typeof about.file_name !== "string" || pending.length > 0) {
    throw incomplete();
  }

  flush(plain);
  flush(encrypted);

  return {
    about: about,
    limited: Array.isArray(end.limited) ? end.limited : [],
    plain: new Blob([plain.blob], {type: "application/json"}),
    encrypted: new Blob([encrypted.blob], {type: "application/pgp-encrypted"})
  };
}
