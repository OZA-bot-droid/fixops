export const COMPLETION_REPORT_MAX = 2000;

function validText(value) {
  return typeof value === "string" &&
    value.length <= COMPLETION_REPORT_MAX && value.trim().length > 0;
}

export function completionReportValid(failureCause, workContent) {
  return validText(failureCause) && validText(workContent);
}

export function normalizeCompletionReport(failureCause, workContent) {
  if (!completionReportValid(failureCause, workContent)) {
    throw new Error("고장 원인과 작업 내용을 각각 1~2000자로 작성해 주세요.");
  }
  return { failureCause: failureCause.trim(), workContent: workContent.trim() };
}
