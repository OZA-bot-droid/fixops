import { Fragment } from "react";
import { parseMessageLines } from "../util/messageFormat.js";

function Inline({ text }) {
  return text.split(/(\*\*[^*\n]+\*\*|`[^`\n]+`)/g).map((part, index) =>
    part.startsWith("**") && part.endsWith("**") && part.length > 4 ? (
      <strong key={index}>{part.slice(2, -2)}</strong>
    ) : part.startsWith("`") && part.endsWith("`") && part.length > 2 ? (
      <code key={index} className="rounded bg-white px-1 break-all">
        {part.slice(1, -1)}
      </code>
    ) : (
      <Fragment key={index}>{part}</Fragment>
    ),
  );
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

export default function AssistantMessage({ content }) {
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
            <p key={index} className="font-bold">
              <Inline text={line.text} />
            </p>
          );
        if (line.kind === "bullet")
          return (
            <div key={index} className="flex gap-2">
              <span aria-hidden="true">•</span>
              <span className="min-w-0">
                <Inline text={line.text} />
              </span>
            </div>
          );

        return (
          <div key={index}>
            <Inline text={line.text || " "} />
          </div>
        );
      })}
    </div>
  );
}
