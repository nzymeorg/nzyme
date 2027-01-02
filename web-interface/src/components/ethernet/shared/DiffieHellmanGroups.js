const SOURCES = [
  [/^modp(768|1024)$/, "RFC 2409"],
  [/^modp\d+$/, "RFC 3526"],
  [/^modp\d+s\d+$/, "RFC 5114"],
  [/^ffdhe\d+$/, "RFC 7919"]
];

export function dhGroupTitle(name) {
  const source = SOURCES.find(([pattern]) => pattern.test(name));

  return source ? name + " (" + source[1] + ")" : name;
}
