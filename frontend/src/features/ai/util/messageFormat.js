// Deliberately limited Markdown subset. No HTML or executable links.
export function parseMessageLines(content) {
  const result = [];
  let code = null;
  for (const line of String(content ?? "").split("\n")) {
    if (/^\s*```/.test(line)) {
      if (code === null) code = [];
      else { result.push({ kind: "code", text: code.join("\n") }); code = null; }
    } else if (code !== null) code.push(line);
    else if (/^#{1,6}\s+/.test(line)) result.push({ kind: "heading", text: line.replace(/^#{1,6}\s+/, "") });
    else if (/^\s*[-*]\s+/.test(line)) result.push({ kind: "bullet", text: line.replace(/^\s*[-*]\s+/, "") });
    else result.push({ kind: "text", text: line });
  }
  if (code !== null) result.push({ kind: "code", text: code.join("\n") });
  return result;
}
