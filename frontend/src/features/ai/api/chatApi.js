import api, { unwrap } from "../../../api/client.js";

export async function uploadRagDocument({
  file,
  organizationId,
  complexId,
  visibility,
}) {
  const formData = new FormData();

  formData.append("file", file);
  formData.append("visibility", visibility);

  if (complexId != null) {
    formData.append("complex_id", String(complexId));
  }

  const response = await api.post(
    "/ai/documents/upload",
    formData,
    {
      headers: {
        "X-Organization-Id": organizationId,
      },
      timeout: 180000,
    }
  );

  return unwrap(response);
}

export async function getRagDocuments({
  organizationId,
  complexId,
  limit = 20,
  cursor = null,
}) {
  const params = {
    ...(complexId == null ? {} : { complex_id: complexId }),
    limit,
    ...(cursor == null ? {} : { cursor }),
  };

  const response = await api.get("/ai/documents", {
    params,
    headers: {
      "X-Organization-Id": organizationId,
    },
  });

  // FastAPI 원본 응답과 Gateway 래핑 응답 모두 지원
  const page = unwrap(response);

  if (
    !page ||
    !Array.isArray(page.items) ||
    !page.items.every((item) => typeof item.document_id === "string" && /^[1-9]\d*$/.test(item.document_id)) ||
    typeof page.has_more !== "boolean" ||
    (page.has_more
      ? typeof page.next_cursor !== "string" || !/^[1-9]\d*$/.test(page.next_cursor) || page.items.at(-1)?.document_id !== page.next_cursor
      : page.next_cursor !== null)
  ) {
    console.error("[AI] Invalid document list response");

    throw new Error("INVALID_DOCUMENT_LIST");
  }

  return page;
}

export async function deleteRagDocument({
  documentId,
  organizationId,
  complexId,
}) {
  const params =
    complexId == null ? {} : { complex_id: complexId };

  await api.delete(`/ai/documents/${documentId}`, {
    params,
    headers: {
      "X-Organization-Id": organizationId,
    },
    timeout: 30000,
  });
}

export async function updateRagDocumentVisibility({
  documentId,
  organizationId,
  complexId,
  visibility,
}) {
  const params =
    complexId == null ? {} : { complex_id: complexId };

  const response = await api.patch(
    `/ai/documents/${documentId}/visibility`,
    { visibility },
    {
      params,
      headers: {
        "X-Organization-Id": organizationId,
      },
      timeout: 30000,
    }
  );

  return unwrap(response);
}
