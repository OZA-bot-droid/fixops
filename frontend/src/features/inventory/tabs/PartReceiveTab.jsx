import { useToast } from "../../../components/ui/ToastProvider";
import { useOrganization } from "../../member/OrganizationProvider";
import {
  partCapabilities,
  canSavePartForm,
} from "../inventoryPermissionPolicy.mjs";
import { useState } from "react";
import { Alert, Button, Card, Field } from "../../../components/ui";
import {
  captureInventoryScope,
  isCurrentInventoryScope,
  createPart,
  inventoryErrorMessage,
  listParts,
  newOperationKey,
  receiveStock,
  updatePart,
  uploadPartImage,
} from "../inventoryApi";
import {
  ImagePicker,
  PartImage,
  usePrefillRequestImage,
} from "../inventoryImages";
import useLoad from "./useLoad";
import { receiveDiffHint } from "../inventoryUi";

/**
 * ADMIN · 부품 등록·입고 (Figma 25)
 *   신규 부품: POST /inventory/parts → (입고 수량이 있으면) POST /inventory/receipts
 *   기존 부품: POST /inventory/receipts
 *   부품 사진 (선택, 1장)
 *     신규 부품: 부품과 같은 요청(multipart)으로 저장
 *     기존 부품: 입고 전에 PUT /inventory/parts/{id}/image 로 넣거나 바꾼다 (있던 사진은 새 사진으로 바뀜)
 *   안전 재고(기존 부품): 바꿨을 때만 입고 전에 PATCH /inventory/parts/{id} { safetyStock }
 *     입고 수량 0 이면 입고 없이 안전 재고·사진만 저장한다
 *   부품 요청 관리의 [입고 등록 →] 으로 오면 요청에 첨부된 사진을 사진칸으로 불러온다 (필요 없으면 × 로 뺀다)
 *   요청으로 왔으면 요청한 부품을 고정한다 (2026-12-07): 기존 부품 입고는 부품 칸을 바꿀 수 없고,
 *     [신규 부품]/[기존 부품 입고] 전환도 막는다. 요청과 연결된 입고를 마치면 풀려서 일반 입고를 이어서 할 수 있다.
 *     (다른 부품으로 바꾸면 요청과 연결되지 않은 채 요청의 메모·사진이 다른 부품에 저장되는 문제가 있었다)
 * 멱등 키는 폼마다 하나. 실패 후 다시 저장하면 같은 키로 재시도, 성공하면 새 키.
 */
export default function PartReceiveTab({ prefill }) {
  const caps = partCapabilities(useOrganization());
  // 부품 요청 관리에서 [입고 등록]으로 오면: 등록된 부품이면 "기존 부품 입고", 새 부품이면 "신규 부품"으로 미리 채움
  const [mode, setMode] = useState(() => {
    const wanted = prefill
      ? prefill.partId
        ? "existing"
        : "new"
      : caps.modes[0];
    return caps.modes.includes(wanted) ? wanted : caps.modes[0];
  });
  const { notify } = useToast();
  const [requestDone, setRequestDone] = useState(false); // 요청과 연결된 입고를 마쳤나 (그 뒤로는 일반 입고)
  const locked = !!prefill?.requestId && !requestDone; // 요청한 부품 고정 중
  if (
    !caps.modes.length ||
    (locked &&
      (!caps.requests ||
        !caps.stock ||
        !caps.modes.includes(prefill.partId ? "existing" : "new")))
  )
    return <Alert tone="error">이 업무를 수행할 권한이 없습니다.</Alert>;
  return (
    <>
      <div className="grid gap-5 lg:grid-cols-[1fr_340px]">
        <Card className="p-7">
          <div className="mb-6 flex items-center justify-between gap-3">
            <h2 className="text-[18px] font-bold">기본 정보</h2>
            <div className="flex gap-2 text-[12px]">
              {[
                ["new", "신규 부품"],
                ["existing", caps.stock ? "기존 부품 입고" : "기존 부품 수정"],
              ]
                .filter(([k]) => caps.modes.includes(k))
                .map(([k, l]) => (
                  <button
                    key={k}
                    type="button"
                    onClick={() => setMode(k)}
                    disabled={locked && mode !== k}
                    title={
                      locked && mode !== k
                        ? `부품 요청 #${prefill.requestId} 를 처리하는 중이라 바꿀 수 없습니다`
                        : undefined
                    }
                    className={`rounded-full px-4 py-2 font-semibold disabled:cursor-not-allowed disabled:opacity-40 ${mode === k ? "bg-blue-50 text-fixops-primary" : "bg-fixops-background text-fixops-muted"}`}
                  >
                    {l}
                  </button>
                ))}
            </div>
          </div>
          {mode === "new" ? (
            <NewPartForm
              caps={caps}
              onDone={(message) => notify(message, { tone: "success" })}
              prefill={prefill}
              requestDone={requestDone}
              onRequestDone={() => setRequestDone(true)}
            />
          ) : (
            <ExistingReceiptForm
              caps={caps}
              onDone={(message) => notify(message, { tone: "success" })}
              prefill={prefill}
              requestDone={requestDone}
              onRequestDone={() => setRequestDone(true)}
            />
          )}
        </Card>
        <Card className="h-fit p-6">
          <h2 className="text-[16px] font-bold">입력 가이드</h2>
          <ul className="mt-4 grid gap-2 text-[13px] text-fixops-muted">
            <li>· SKU는 조직 안에서 중복될 수 없습니다.</li>
            <li>· 등록 직후 재고는 0이며, 입고로만 늘어납니다.</li>
            <li>· 안전 재고보다 적으면 목록에 "부족"으로 표시됩니다.</li>
            <li>· 비활성 부품에는 입고할 수 없습니다.</li>
          </ul>
          <span className="mt-5 inline-flex rounded-full bg-emerald-50 px-3 py-1 text-xs font-semibold text-emerald-700">
            모든 입고는 원장에 기록됩니다
          </span>
        </Card>
      </div>
    </>
  );
}

function NewPartForm({ caps, onDone, prefill, requestDone, onRequestDone }) {
  const empty = {
    sku: "",
    name: "",
    category: "",
    unit: "EA",
    safetyStock: 0,
    initialQuantity: 0,
  };
  // 미등록 부품 요청에서 왔으면 기술자가 적은 부품 정보를 채운다 (관리자가 확인·수정 후 저장)
  const [form, setForm] = useState(() =>
    prefill && !prefill.partId
      ? {
          ...empty,
          name: prefill.partName,
          sku: prefill.sku || "",
          category: prefill.category || "",
          unit: prefill.unit || "EA",
          safetyStock: prefill.safetyStock ?? 0,
          initialQuantity: caps.stock ? prefill.quantity : 0,
        }
      : empty,
  );
  const [createdPart, setCreatedPart] = useState(null);
  const [keys, setKeys] = useState(() => ({
    part: newOperationKey("part"),
    receipt: newOperationKey("receipt"),
  }));
  const [images, setImages] = useState([]);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));
  const fromRequest = !!(prefill && !prefill.partId && prefill.image);
  usePrefillRequestImage(
    caps.requests && prefill && !prefill.partId ? prefill.image : null,
    setImages,
  ); // 요청 사진 불러오기

  async function submit(e) {
    e.preventDefault();
    setError("");
    if (
      !canSavePartForm(caps, {
        mode: "new",
        quantity: Number(form.initialQuantity),
        requestLinked: !!prefill?.requestId && !requestDone,
      })
    )
      return setError(
        "이 작업을 저장할 권한이 없거나 입고 수량이 올바르지 않습니다.",
      );
    if (
      prefill?.requestId &&
      !requestDone &&
      !prefill.partId &&
      form.sku.trim().toLowerCase() !==
        String(prefill.sku ?? "")
          .trim()
          .toLowerCase()
    )
      return setError("승인된 요청의 SKU와 일치해야 합니다.");
    if (!form.sku.trim() || !form.name.trim())
      return setError("SKU와 부품명은 필수입니다.");
    const captured = captureInventoryScope();
    setSaving(true);
    try {
      const part =
        createdPart ??
        (await createPart(
          {
            sku: form.sku.trim(),
            name: form.name.trim(),
            category: form.category || undefined,
            unit: form.unit || undefined,
            safetyStock: Number(form.safetyStock) || 0,
          },
          keys.part,
          images[0],
        ));
      setCreatedPart(part);
      if (!isCurrentInventoryScope(captured))
        throw new Error(
          "업무 범위가 변경되었습니다. 새 화면에서 다시 확인해 주세요.",
        );
      const qty = Number(form.initialQuantity) || 0;
      // 미등록 부품 요청에서 왔으면 그 요청에 "입고 완료"를 남긴다 (입고 수량이 있을 때만)
      const partRequestId =
        prefill && !prefill.partId && !requestDone
          ? prefill.requestId
          : undefined;
      if (qty > 0)
        await receiveStock(
          { partId: part.id, quantity: qty, note: "최초 입고", partRequestId },
          keys.receipt,
        );
      if (qty > 0 && partRequestId) onRequestDone();
      onDone(
        `${part.sku} · ${part.name} 을(를) 등록했습니다${qty > 0 ? ` (입고 ${qty})` : ""}.`,
      );
      setCreatedPart(null);
      setForm(empty);
      setImages([]);
      setKeys({
        part: newOperationKey("part"),
        receipt: newOperationKey("receipt"),
      });
    } catch (err) {
      setError(inventoryErrorMessage(err));
    } finally {
      setSaving(false);
    }
  }

  return (
    <form onSubmit={submit} className="grid gap-5">
      {error && <Alert tone="error">{error}</Alert>}
      {createdPart && (
        <Alert>
          부품 등록은 완료되었습니다. 최초 입고만 같은 요청으로 재시도합니다.
        </Alert>
      )}
      <fieldset disabled={saving || !!createdPart} className="grid gap-5">
        <div className="grid gap-5 md:grid-cols-2">
          <Field
            label="부품명"
            placeholder="예: 급수펌프 베어링"
            value={form.name}
            onChange={set("name")}
          />
          <Field
            label="부품 코드 (SKU)"
            placeholder="예: PRT-0010"
            value={form.sku}
            onChange={set("sku")}
            readOnly={!!prefill?.requestId && !requestDone}
          />
          <Field
            label="분류"
            placeholder="예: 펌프"
            value={form.category}
            onChange={set("category")}
          />
          <Field
            label="단위"
            placeholder="EA"
            value={form.unit}
            onChange={set("unit")}
          />
          <Field
            label="안전 재고"
            type="number"
            min="0"
            value={form.safetyStock}
            onChange={set("safetyStock")}
            hint="이 수량보다 적으면 부족으로 표시"
          />
          {caps.stock && (
            <Field
              label="최초 입고 수량"
              type="number"
              min="0"
              value={form.initialQuantity}
              onChange={set("initialQuantity")}
              hint={
                (prefill &&
                  !prefill.partId &&
                  receiveDiffHint(prefill.quantity, form.initialQuantity)) ||
                "0이면 등록만 합니다"
              }
            />
          )}
        </div>
        <ImagePicker
          files={images}
          onChange={setImages}
          onError={setError}
          disabled={saving}
          label="부품 사진 (선택, 1장)"
          hint={
            fromRequest && images.length
              ? "부품 요청에 첨부된 사진을 불러왔습니다. 필요 없으면 × 로 빼세요."
              : "부품 모양이나 라벨 사진을 붙이면 기술자가 찾기 쉽습니다."
          }
        />
      </fieldset>
      <div className="flex justify-end">
        <Button type="submit" disabled={saving}>
          {saving ? "저장 중…" : createdPart ? "입고 재시도" : "저장 및 계속"}
        </Button>
      </div>
    </form>
  );
}

function ExistingReceiptForm({
  caps,
  onDone,
  prefill,
  requestDone,
  onRequestDone,
}) {
  const { data, reload } = useLoad(
    (signal) => listParts({ status: "ACTIVE", size: 100 }, signal),
    [],
  );
  const parts = data?.content || [];
  const [form, setForm] = useState(() =>
    prefill?.partId
      ? {
          partId: String(prefill.partId),
          quantity: caps.stock ? prefill.quantity : 0,
          note: `부품 요청 #${prefill.requestId}`,
          safetyStock: caps.write ? (prefill.safetyStock ?? null) : null,
          category: caps.write ? (prefill.category ?? null) : null,
        } // 요청의 안전 재고·분류 제안 (없으면 null = 지금 값)
      : {
          partId: "",
          quantity: caps.stock ? 1 : 0,
          note: "",
          safetyStock: null,
          category: null,
        },
  ); // safetyStock·category null: 고치지 않음 (지금 값을 보여 줌)
  const [key, setKey] = useState(() => newOperationKey("receipt"));
  const [images, setImages] = useState([]);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const set = (k) => (e) => setForm((f) => ({ ...f, [k]: e.target.value }));
  const selected = parts.find((p) => String(p.id) === form.partId);
  // 부품을 바꾸면 안전 재고·분류 입력도 그 부품의 지금 값으로 돌아간다
  const pickPart = (e) =>
    setForm((f) => ({
      ...f,
      partId: e.target.value,
      safetyStock: null,
      category: null,
    }));
  const safetyValue = form.safetyStock ?? selected?.safetyStock ?? "";
  const safetyChanged =
    selected != null &&
    form.safetyStock !== null &&
    form.safetyStock !== "" &&
    Number(form.safetyStock) !== selected.safetyStock;
  // 분류 (2026-12-04): 자유 글자, 64자까지. 비우면 분류 없음으로 저장한다
  const categoryValue = form.category ?? selected?.category ?? "";
  const categoryChanged =
    selected != null &&
    form.category !== null &&
    form.category.trim() !== (selected.category || "");
  const fromRequest = !!(prefill?.partId && prefill.image);
  const partLocked = !!prefill?.partId && !requestDone; // 요청한 부품 고정 (2026-12-07)
  // 요청한 그 부품을 입고할 때만 요청과 연결한다 (다른 부품으로 바꾸면 일반 입고)
  const partRequestId =
    prefill?.partId && !requestDone && String(prefill.partId) === form.partId
      ? prefill.requestId
      : undefined;
  usePrefillRequestImage(
    caps.write && caps.requests && prefill?.partId ? prefill.image : null,
    setImages,
  ); // 요청 사진 불러오기

  async function submit(e) {
    e.preventDefault();
    setError("");
    const qty = Number(form.quantity);
    if (
      !canSavePartForm(caps, {
        mode: "existing",
        quantity: qty,
        changes: !!(images[0] || safetyChanged || categoryChanged),
        requestLinked: !!partRequestId,
      })
    )
      return setError(
        "이 작업을 저장할 권한이 없거나 입력이 올바르지 않습니다.",
      );
    if (!selected || !form.partId || !Number.isInteger(qty) || qty < 0)
      return setError("부품과 입고 수량을 확인해 주세요.");
    if (
      form.safetyStock !== null &&
      (form.safetyStock === "" ||
        !Number.isInteger(Number(form.safetyStock)) ||
        Number(form.safetyStock) < 0)
    )
      return setError("안전 재고는 0 이상의 정수로 입력해 주세요.");
    if (categoryChanged && form.category.trim().length > 64)
      return setError("분류는 64자까지 입력할 수 있습니다.");
    if (qty === 0 && !safetyChanged && !categoryChanged && !images[0])
      return setError(
        "입고 수량을 1 이상 입력하거나, 안전 재고·분류·사진을 바꿔 주세요.",
      );
    const captured = captureInventoryScope();
    setSaving(true);
    try {
      const partId = Number(form.partId);
      // 사진·안전 재고·분류를 먼저 저장한다. 모두 "값으로 바꾸기"라 입고가 실패해 다시 저장해도 결과가 같다 (입고는 멱등 키로 한 번만)
      if (images[0]) await uploadPartImage(partId, images[0]);
      if (!isCurrentInventoryScope(captured))
        throw new Error("업무 범위가 변경되었습니다.");
      if (safetyChanged || categoryChanged) {
        await updatePart(partId, {
          ...(safetyChanged ? { safetyStock: Number(form.safetyStock) } : {}),
          ...(categoryChanged ? { category: form.category.trim() } : {}), // 바꾼 것만 보낸다 (PATCH)
        });
      }
      if (!isCurrentInventoryScope(captured))
        throw new Error("업무 범위가 변경되었습니다.");
      const done = [];
      if (qty > 0) {
        const r = await receiveStock(
          { partId, quantity: qty, note: form.note, partRequestId },
          key,
        );
        if (partRequestId) onRequestDone();
        done.push(`입고했습니다. 현재 재고 ${r.remainingQuantity}`);
      }
      if (safetyChanged)
        done.push(
          `안전 재고 ${selected.safetyStock} → ${Number(form.safetyStock)}`,
        );
      if (categoryChanged)
        done.push(
          `분류 ${selected.category || "없음"} → ${form.category.trim() || "없음"}`,
        );
      if (images[0]) done.push("부품 사진 저장");
      onDone(
        qty > 0
          ? `${done[0]}${done.length > 1 ? ` (${done.slice(1).join(", ")})` : ""}`
          : `저장했습니다: ${done.join(", ")}`,
      );
      setForm({
        partId: "",
        quantity: caps.stock ? 1 : 0,
        note: "",
        safetyStock: null,
        category: null,
      });
      setImages([]);
      setKey(newOperationKey("receipt"));
      if (images[0] || safetyChanged || categoryChanged) reload(); // 부품 목록의 hasImage·안전 재고·분류 새로 고침
    } catch (err) {
      setError(inventoryErrorMessage(err));
    } finally {
      setSaving(false);
    }
  }

  return (
    <form onSubmit={submit} className="grid gap-5">
      {error && <Alert tone="error">{error}</Alert>}
      <Field
        label="부품"
        as="select"
        searchable
        value={form.partId}
        onChange={pickPart}
        disabled={partLocked}
        hint={
          partLocked
            ? `부품 요청 #${prefill.requestId} 에서 요청한 부품입니다. 입고를 마치면 다른 부품을 고를 수 있습니다.`
            : undefined
        }
      >
        <option value="">부품을 선택하세요</option>
        {parts.map((p) => (
          <option key={p.id} value={p.id}>
            {p.sku} · {p.name} (현재 {p.quantity})
          </option>
        ))}
      </Field>
      {/* 요청으로 들어왔으면 요청 수량과 다를 때 안내 (실제 들어온 수량을 적는다, 2026-12-07) */}
      {caps.stock && (
        <Field
          label="입고 수량"
          type="number"
          min="0"
          value={form.quantity}
          onChange={set("quantity")}
          hint={
            (partRequestId &&
              receiveDiffHint(prefill.quantity, form.quantity)) ||
            "0이면 입고 없이 안전 재고·분류·사진만 저장합니다"
          }
        />
      )}
      {/* 부품 기본 정보 수정 (안전 재고·분류). 바꾼 것만 입고와 함께 저장된다 */}
      {caps.write && (
        <div className="grid gap-5 sm:grid-cols-2">
          <Field
            label="안전 재고"
            type="number"
            min="0"
            value={safetyValue}
            onChange={set("safetyStock")}
            disabled={!form.partId}
            hint={
              !form.partId
                ? "부품을 먼저 선택하세요."
                : safetyChanged
                  ? `저장하면 ${selected.safetyStock} → ${Number(form.safetyStock)} 으로 바뀝니다.${prefill?.partId && String(prefill.partId) === form.partId && prefill.safetyStock === Number(form.safetyStock) ? " (기술자 제안)" : ""}`
                  : "이 수량보다 적으면 부족으로 표시됩니다. 바꾸면 입고와 함께 저장됩니다."
            }
          />
          <Field
            label="분류"
            placeholder="예: 펌프"
            maxLength={64}
            value={categoryValue}
            onChange={set("category")}
            disabled={!form.partId}
            hint={
              !form.partId
                ? "부품을 먼저 선택하세요."
                : categoryChanged
                  ? `저장하면 "${selected.category || "없음"}" → "${form.category.trim() || "없음"}" 으로 바뀝니다.`
                  : "부품 카드에 표시됩니다. 비우면 분류 없음으로 저장됩니다."
            }
          />
        </div>
      )}
      {caps.stock && (
        <Field
          label="메모"
          placeholder="예: 11월 정기 입고"
          value={form.note}
          onChange={set("note")}
        />
      )}
      {caps.write && selected?.hasImage && (
        <div className="flex items-center gap-3 rounded-xl bg-fixops-background p-3">
          <PartImage part={selected} className="h-14 w-14" />
          <p className="text-[12px] text-fixops-muted">
            지금 부품 사진입니다. 아래에 새 사진을 넣으면 이 사진이 바뀝니다.
          </p>
        </div>
      )}
      {caps.write && (
        <ImagePicker
          files={images}
          onChange={setImages}
          onError={setError}
          disabled={saving || !form.partId}
          label={
            selected?.hasImage
              ? "부품 사진 바꾸기 (선택, 1장)"
              : "부품 사진 (선택, 1장)"
          }
          hint={
            !form.partId
              ? "부품을 먼저 선택하세요."
              : fromRequest && images.length
                ? "부품 요청에 첨부된 사진을 불러왔습니다. 저장하면 부품 사진으로 저장됩니다. 필요 없으면 × 로 빼세요."
                : "부품 모양이나 라벨 사진을 붙이면 기술자가 찾기 쉽습니다."
          }
        />
      )}
      <div className="flex justify-end">
        <Button type="submit" disabled={saving}>
          {saving
            ? "저장 중…"
            : Number(form.quantity) === 0
              ? "저장"
              : "입고 등록"}
        </Button>
      </div>
    </form>
  );
}
