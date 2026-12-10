// Markdown 표의 한 행을 셀 단위로 분리
function parseTableRow(line) {
  return line
    .trim()
    .replace(/^\|/, "")
    .replace(/\|$/, "")
    .split("|")
    .map((cell) => cell.trim());
}

// 표의 구분선인지 확인
function isTableSeparator(line, columnCount) {
  if (!line || !line.includes("|")) {
    return false;
  }

  const cells = parseTableRow(line);

  return (
    cells.length === columnCount &&
    cells.every((cell) => /^:?-{3,}:?$/.test(cell))
  );
}

// 구분선을 기준으로 셀 정렬 방식 결정
function parseTableAlignment(line) {
  return parseTableRow(line).map((cell) => {
    if (cell.startsWith(":") && cell.endsWith(":")) {
      return "center";
    }

    if (cell.endsWith(":")) {
      return "right";
    }

    return "left";
  });
}

export function parseMessageLines(content) {
  const result = [];

  const lines = String(content ?? "").split(/\r?\n/);

  let code = null;

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i];

    // 1. 코드 블록
    if (/^\s*```/.test(line)) {
      if (code === null) {
        code = [];
      } else {
        result.push({
          kind: "code",
          text: code.join("\n"),
        });

        code = null;
      }

      continue;
    }

    if (code !== null) {
      code.push(line);
      continue;
    }

    // 2. 구분선 (목록보다 먼저 검사)
    if (/^\s*(?:(?:-\s*){3,}|(?:\*\s*){3,}|(?:_\s*){3,})$/.test(line)) {
      result.push({ kind: "divider" });
      continue;
    }

    // 3. Markdown 표
    if (line.includes("|")) {
      const headers = parseTableRow(line);

      if (
        headers.length >= 2 &&
        isTableSeparator(lines[i + 1], headers.length)
      ) {
        const alignments = parseTableAlignment(lines[i + 1]);

        const rows = [];

        i += 2;

        while (
          i < lines.length &&
          lines[i].includes("|") &&
          !/^\s*```/.test(lines[i])
        ) {
          const row = parseTableRow(lines[i]);

          if (row.length !== headers.length) {
            break;
          }

          rows.push(row);
          i++;
        }

        result.push({
          kind: "table",
          headers,
          alignments,
          rows,
        });

        i--;
        continue;
      }
    }

    // 4. 제목
    const heading = line.match(/^(#{1,6})[ \t]+(.+)$/);
    const list = line.match(/^([ \t]*)([-*+]|\d{1,9}[.)])[ \t]+(.*)$/);
    const quote = line.match(/^\s*>[ \t]?(.*)$/);

    if (heading) {
      result.push({ kind: "heading", level: heading[1].length, text: heading[2] });
    }

    // 5. 목록: 원본 번호를 유지하고 들여쓰기는 화면 폭에 맞춰 제한한다.
    else if (list) {
      const indent = list[1].replace(/\t/g, "    ").length;
      result.push({
        kind: /^\d/.test(list[2]) ? "ordered" : "bullet",
        marker: list[2],
        depth: Math.min(3, Math.floor(indent / 2)),
        text: list[3],
      });
    }

    // 6. 인용문
    else if (quote) {
      result.push({ kind: "quote", text: quote[1] });
    }

    // 7. 일반 문자열
    else {
      result.push({
        kind: "text",
        text: line,
      });
    }
  }

  // 아직 닫히지 않은 코드 블록
  if (code !== null) {
    result.push({
      kind: "code",
      text: code.join("\n"),
    });
  }

  return result;
}
