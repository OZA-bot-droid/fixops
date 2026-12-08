import api from "../../../api/client.js";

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

  return response.data?.data ?? response.data;
}

export async function getRagDocuments({
  organizationId,
  complexId,
}) {
  const params =
    complexId == null ? {} : { complex_id: complexId };

  const response = await api.get("/ai/documents", {
    params,
    headers: {
      "X-Organization-Id": organizationId,
    },
  });

  // FastAPI 원본 응답과 Gateway 래핑 응답 모두 지원
  const documents =
    response.data?.data ?? response.data;

  if (!Array.isArray(documents)) {
    console.error(
      "[AI] Invalid document list response:",
      response.data
    );

    throw new Error("INVALID_DOCUMENT_LIST");
  }

  return documents;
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

export async function reindexRagDocument({
  documentId,
  organizationId,
  complexId,
}) {
  const params =
    complexId == null ? {} : { complex_id: complexId };

  const response = await api.post(
    `/ai/documents/${documentId}/reindex`,
    null,
    {
      params,
      headers: {
        "X-Organization-Id": organizationId,
      },
      timeout: 180000,
    },
  );

  return response.data;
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

  return response.data?.data ?? response.data;
}
