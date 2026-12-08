import { Fragment } from "react";
import { parseMessageLines } from "../util/messageFormat.js";

function Inline({ text }) {
  return text.split(/(\*\*[^*\n]+\*\*|`[^`\n]+`)/g).map((part, index) =>
    part.startsWith("**") && part.endsWith("**") && part.length > 4
      ? <strong key={index}>{part.slice(2, -2)}</strong>
      : part.startsWith("`") && part.endsWith("`") && part.length > 2
        ? <code key={index} className="rounded bg-white px-1 break-all">{part.slice(1, -1)}</code>
        : <Fragment key={index}>{part}</Fragment>
  );
}

export default function AssistantMessage({ content }) {
  return <div className="space-y-1 whitespace-pre-wrap break-words">
    {parseMessageLines(content).map((line, index) => {
      if (line.kind === "code") return <pre key={index} className="overflow-x-auto whitespace-pre rounded bg-white p-2 text-xs"><code>{line.text}</code></pre>;
      if (line.kind === "heading") return <p key={index} className="font-bold"><Inline text={line.text}/></p>;
      if (line.kind === "bullet") return <div key={index} className="flex gap-2"><span aria-hidden="true">•</span><span className="min-w-0"><Inline text={line.text}/></span></div>;
      return <div key={index}><Inline text={line.text || " "}/></div>;
    })}
  </div>;
}
