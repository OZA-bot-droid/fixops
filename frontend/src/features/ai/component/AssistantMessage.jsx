import { Fragment, memo } from "react";
import { parseMessageLines } from "../util/messageFormat.js";

function Inline({ text }) {
  // HTML을 삽입하지 않고 지원하는 인라인 문법만 React 요소로 렌더링한다.
  const pattern = /(\x60[^\x60\n]+\x60|\*\*\*[^*\x60\n]+\*\*\*|\*\*[^*\x60\n]+\*\*|~~[^~\x60\n]+~~|(?<!\*)\*(?!\s|\*)[^*\x60\n]+(?<!\s)\*(?!\*)|(?<![\p{L}\p{N}_])_(?!\s|_)[^_\x60\n]+(?<!\s)_(?![\p{L}\p{N}_]))/gu;

  return text.split(pattern).map((part, index) => {
    if (index % 2 === 0) return <Fragment key={index}>{part}</Fragment>;
    if (part.startsWith("\x60") && part.endsWith("\x60") && part.length > 2) {
      return <code key={index} className="rounded bg-white px-1 break-all">{part.slice(1, -1)}</code>;
    }
    if (part.startsWith("***") && part.endsWith("***") && part.length > 6) {
      return <strong key={index}><em>{part.slice(3, -3)}</em></strong>;
    }
    if (part.startsWith("**") && part.endsWith("**") && part.length > 4) {
      return <strong key={index}>{part.slice(2, -2)}</strong>;
    }
    if (part.startsWith("~~") && part.endsWith("~~") && part.length > 4) {
      return <del key={index}>{part.slice(2, -2)}</del>;
    }
    if ((part.startsWith("*") && part.endsWith("*") || part.startsWith("_") && part.endsWith("_")) && part.length > 2) {
      return <em key={index}>{part.slice(1, -1)}</em>;
    }
    return <Fragment key={index}>{part}</Fragment>;
  });
}

function MessageTable({ headers, rows, alignments }) {
  return (
    <div className="my-3 w-full min-w-0 max-w-full overflow-x-auto rounded-lg border border-fixops-border">
      <table className="w-max min-w-full border-collapse text-sm whitespace-normal">
        <thead className="bg-gray-100">
          <tr>
            {headers.map((header, index) => (
              <th
                key={index}
                scope="col"
                className="border-b border-fixops-border px-3 py-2 font-semibold"
                style={{
                  textAlign: alignments[index],
                }}
              >
                <Inline text={header} />
              </th>
            ))}
          </tr>
        </thead>

        <tbody>
          {rows.map((row, rowIndex) => (
            <tr
              key={rowIndex}
              className="border-b border-fixops-border last:border-b-0"
            >
              {row.map((cell, cellIndex) => (
                <td
                  key={cellIndex}
                  className="px-3 py-2"
                  style={{
                    textAlign: alignments[cellIndex],
                  }}
                >
                  <Inline text={cell} />
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function AssistantMessage({ content }) {
  return (
    <div className="space-y-1 whitespace-pre-wrap break-words">
      {parseMessageLines(content).map((line, index) => {
        if (line.kind === "table") {
          return (
            <MessageTable
              key={index}
              headers={line.headers}
              rows={line.rows}
              alignments={line.alignments}
            />
          );
        }

        if (line.kind === "code")
          return (
            <pre
              key={index}
              className="overflow-x-auto whitespace-pre rounded bg-white p-2 text-xs"
            >
              <code>{line.text}</code>
            </pre>
          );
        if (line.kind === "heading")
          return (
            <div key={index} role="heading" aria-level={Math.min(6, line.level + 2)} className={line.level <= 2 ? "mt-3 font-bold text-base" : "mt-2 font-bold"}>
              <Inline text={line.text} />
            </div>
          );
        if (line.kind === "bullet" || line.kind === "ordered")
          return (
            <div key={index} className="flex gap-2" style={{ paddingInlineStart: `${line.depth * 0.75}rem` }}>
              <span className="shrink-0">{line.kind === "ordered" ? line.marker : line.depth % 2 ? "◦" : "•"}</span>
              <span className="min-w-0">
                <Inline text={line.text} />
              </span>
            </div>
          );
        if (line.kind === "quote")
          return (
            <blockquote key={index} className="my-2 border-l-2 border-fixops-border pl-3 text-fixops-muted">
              <Inline text={line.text} />
            </blockquote>
          );
        if (line.kind === "divider")
          return <hr key={index} className="my-3 border-0 border-t border-fixops-border" />;

        return (
          <div key={index}>
            <Inline text={line.text || " "} />
          </div>
        );
      })}
    </div>
  );
}

export default memo(AssistantMessage);
