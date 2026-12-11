// Incremental SSE framing; incomplete events are never dispatched.
export function createSseParser(onEvent) {
  const decoder = new TextDecoder();
  let line = "";
  let skipLF = false;
  let name = "message";
  let data = [];
  let stopped = false;

  function acceptLine() {
    if (line === "") {
      if (data.length) {
        const event = { name, data: data.join("\n") };
        name = "message";
        data = [];
        stopped = onEvent(event) === false;
      } else {
        name = "message";
      }
    } else if (!line.startsWith(":")) {
      const colon = line.indexOf(":");
      const field = colon < 0 ? line : line.slice(0, colon);
      let value = colon < 0 ? "" : line.slice(colon + 1);
      if (value.startsWith(" ")) value = value.slice(1);
      if (field === "event") name = value || "message";
      if (field === "data") data.push(value);
    }
    line = "";
  }

  return {
    push(bytes) {
      if (stopped) return;
      for (const char of decoder.decode(bytes, { stream: true })) {
        if (skipLF) {
          skipLF = false;
          if (char === "\n") continue;
        }
        if (char === "\r" || char === "\n") {
          acceptLine();
          skipLF = char === "\r";
          if (stopped) break;
        } else {
          line += char;
        }
      }
    },
  };
}
