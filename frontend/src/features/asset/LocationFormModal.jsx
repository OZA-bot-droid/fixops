import { useRef, useState } from "react";
import { Alert, Button, Field, Modal } from "../../components/ui";
import { allowedTypes, LOCATION_LABELS } from "./locationRules";
import { explainError } from "../../api/errors";

export default function LocationFormModal({ open, kind, complex, parent, item, onClose, onExited, onSave }) {
  const types = allowedTypes(kind, parent);
  const initialType = item?.locationType || types[0] || "";
  const [type, setType] = useState(initialType);
  // 공식 K-apt 단지는 새 루트 위치를 만들 때 단지코드를 위치 코드로 사용한다.
  const [code, setCode] = useState(
    item?.code || (initialType === "COMPLEX" ? complex?.kapt_code || "" : ""),
  );
  const [name, setName] = useState(item?.name || "");
  const [businessRegistrationNumber, setBusinessRegistrationNumber] = useState(item?.businessRegistrationNumber || "");
  const [status, setStatus] = useState(item?.status || "ACTIVE");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const pending = useRef(false);
  const usesOfficialComplexCode = !item && type === "COMPLEX" && !!complex?.kapt_code;
  const modalDescription = item
    ? "위치 정보를 수정합니다. 위치 유형은 변경할 수 없습니다."
    : parent
      ? "선택한 위치 아래에 하위 위치를 등록합니다."
      : "조직의 최상위 위치를 등록합니다.";
  async function submit(e) {
    e.preventDefault();
    if (pending.current || !code.trim() || !name.trim() || (!item && !types.includes(type))
        || (type === "FACTORY" && !/^[0-9]{10}$/.test(businessRegistrationNumber.trim()))) return;
    pending.current = true; setBusy(true); setError("");
    try {
      await onSave(item
        ? { code: code.trim(), name: name.trim(), status,
            businessRegistrationNumber: type === "FACTORY" ? businessRegistrationNumber.trim() : null }
        : { code: code.trim(), name: name.trim(), parentId: parent?.id ?? null, locationType: type,
            businessRegistrationNumber: type === "FACTORY" ? businessRegistrationNumber.trim() : null });
      onClose();
    } catch (e) { setError(explainError(e)); }
    finally { pending.current = false; setBusy(false); }
  }
  return <Modal open={open} title={item ? "위치 수정" : "위치 등록"} description={modalDescription} onClose={() => { if (!pending.current) onClose(); }} onExited={onExited}>
    <form className="grid gap-4" onSubmit={submit}>
      <Field label="위치 유형" as="select" value={type} disabled={busy || !!item} onChange={e => setType(e.target.value)} required>
        {(item ? [item.locationType] : types).map(t => <option key={t} value={t}>{LOCATION_LABELS[t]}</option>)}
      </Field>
      <Field
        label="위치 코드"
        value={code}
        maxLength={100}
        required
        disabled={busy || usesOfficialComplexCode}
        hint={usesOfficialComplexCode ? "공식 K-apt 단지코드를 루트 위치 코드로 사용합니다." : undefined}
        onChange={e => setCode(e.target.value)}
      />
      <Field label="위치명" value={name} maxLength={200} required disabled={busy} onChange={e => setName(e.target.value)} />
      {type === "FACTORY" && <>
        <Field label="사업자등록번호" value={businessRegistrationNumber} maxLength={10} required disabled={busy} inputMode="numeric" placeholder="숫자 10자리" onChange={e => setBusinessRegistrationNumber(e.target.value.replace(/[^0-9]/g, ""))} />
        <p className="text-sm text-fixops-muted">공장 설비 관리번호의 앞부분으로 사용합니다. 숫자 10자리를 입력해 주세요.</p>
      </>}
      {["BUILDING","UNIT"].includes(type) && <Alert>
        주민 등록 연동을 위해 동·호수 코드는 입주자 명부의 값과 정확하게 일치해야 합니다.
        <br />예: 코드 101 / 표시 이름 101동
      </Alert>}
      {item && <><Field label="상태" as="select" value={status} disabled={busy} onChange={e => setStatus(e.target.value)}><option value="ACTIVE">활성</option><option value="INACTIVE">비활성</option></Field>
      {(status === "INACTIVE" || code.trim() !== item.code) && <Alert>
        코드 변경 또는 비활성화는 기존 세대 연결 및 하위 위치 이용에 영향을 줄 수 있습니다.
        <br />관련 업무를 확인한 후 저장하세요.
      </Alert>}</>}
      {error && <Alert tone="error">{error}</Alert>}
      <div className="flex justify-end gap-2"><Button variant="secondary" disabled={busy} onClick={onClose}>취소</Button><Button type="submit" disabled={busy || !code.trim() || !name.trim() || (!item && !types.includes(type)) || (type === "FACTORY" && !/^[0-9]{10}$/.test(businessRegistrationNumber.trim()))}>{busy ? "저장 중…" : "저장"}</Button></div>
    </form>
  </Modal>;
}
