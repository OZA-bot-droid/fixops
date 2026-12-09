import { useEffect, useId, useState } from "react";
import api, { unwrap } from "../../api/client";
import { explainError } from "../../api/errors";
import { Alert, Button, Field, Modal } from "../../components/ui";
import { householdId, parseRosterCandidates, initialRosterSelection, selectedRosterCandidate, rosterIssueRequest, manualIssueRequest } from "./householdRosterSelection.mjs";

// Mounted only while open; closing or switching organization discards all candidate data.
export default function HouseholdRosterCandidateModal({ base, target, onClose, busy, issueError, onIssue }) {
  const group = useId();
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState({ loading: true, error: "", data: null });
  const [selected, setSelected] = useState("");
  const [failed, setFailed] = useState(false);
  const [skip, setSkip] = useState(false);
  const [manual, setManual] = useState(false);
  const [name, setName] = useState("");
  const [contact, setContact] = useState("");
  const memberId = target.member_id;
  useEffect(() => {
    const controller = new AbortController();
    setState({ loading: true, error: "", data: null });
    setSelected("");setFailed(false);setSkip(false);setManual(false);setName("");setContact("");
    async function load() {
      try {
        const id = householdId(memberId);
        const raw = unwrap(await api.get(`${base}/${id}/roster-candidates`, { signal: controller.signal }));
        const data = parseRosterCandidates(raw, id);
        if (controller.signal.aborted) return;
        setState({ loading: false, error: "", data });
        setSelected(initialRosterSelection(data));
      } catch (error) {
        if (controller.signal.aborted) return;
        setState({ loading: false, error: error?.message === "INVALID_RESPONSE" ? "명부 응답 형식이 올바르지 않습니다." : explainError(error), data: null });
      }
    }
    load();
    return () => controller.abort();
  }, [base, memberId, revision]);
  const data = state.data;
  const stale = data && (data.occupancyStatus !== target.occupancy_status || String(target.occupancy_version) !== data.occupancyVersion);
  const candidate = stale ? null : selectedRosterCandidate(data, selected);
  let manualBody = null;
  if(manual && data && !stale){try{manualBody=manualIssueRequest(data,name,contact);}catch{/* Invalid input keeps issue disabled. */}}
  const canIssue = !busy && !state.loading && !state.error && !stale && !failed && data?.occupancyStatus === "VACANT" && (data.matchType === "NONE" ? (!manual || !!manualBody) : !!candidate || skip);
  async function issue(){
    if(!canIssue)return;
    const ok=await onIssue(manual ? manualBody : rosterIssueRequest(data,skip?"":selected));
    if(!ok)setFailed(true);
  }
  return <Modal open title="세대 계정 활성화 코드 발급" description={`${target.building_no ?? ""} / ${target.unit_no ?? ""}`} onClose={onClose}
    footer={<><Button variant="secondary" disabled={busy} onClick={onClose}>취소</Button><Button disabled={!canIssue} onClick={issue}>{busy?"발급 중…":"활성화 코드 발급"}</Button></>}>
    <div className="grid max-h-[60vh] gap-4 overflow-y-auto pr-1">
      <Alert>명부 정보는 입주 확인 또는 본인인증을 의미하지 않습니다. 선택된 성명과 연락처는 발급 시 서버에서 암호화하여 저장됩니다.</Alert>
      {issueError && failed && <Alert tone="error">{issueError} · 명부를 다시 조회하거나 창을 닫고 세대 목록을 확인해 주세요.</Alert>}
      {state.loading && <p role="status" className="text-sm text-fixops-muted">입주자 명부 조회 중…</p>}
      {state.error && <><Alert tone="error">{state.error}</Alert><Button variant="secondary" disabled={busy} onClick={()=>setRevision(v=>v+1)}>다시 조회</Button></>}
      {stale && <Alert tone="warning">세대 상태가 변경되었습니다. 창을 닫고 세대 목록을 다시 조회해 주세요.</Alert>}
      {data && !stale && <>
        {data.matchType === "NONE" ? <>
          <Alert>일치하는 활성 입주자 명부가 없습니다. 직접 등록하거나 개인정보 없이 발급할 수 있습니다.</Alert>
          <label className="flex gap-2 text-sm"><input type="checkbox" checked={manual} disabled={busy} onChange={e=>{setManual(e.target.checked);setName("");setContact("");}}/> 개인정보 직접 입력</label>
          {manual && <section className="grid gap-3 rounded-xl border border-fixops-border p-4">
            <Field label="성명 (선택)" value={name} maxLength={100} autoComplete="off" disabled={busy} onChange={e=>setName(e.target.value)}/>
            <Field label="연락처 (선택)" type="tel" value={contact} maxLength={30} autoComplete="off" disabled={busy} onChange={e=>setContact(e.target.value)} hint="국내 휴대전화 번호"/>
            <p className="text-xs text-fixops-muted">최소 한 항목을 입력해 주세요. 직접 입력은 본인인증이나 입주 승인이 아닙니다.</p>
            {!manualBody && (name.trim() || contact.trim()) && <Alert tone="warning">성명 또는 연락처 입력 형식을 확인해 주세요.</Alert>}
          </section>}
        </> : <fieldset disabled={busy||skip} className="grid min-w-0 gap-2">
          <legend className="mb-2 text-sm font-semibold">대표 입주민 후보 ({data.candidateCount}명)</legend>
          <p className="text-xs text-fixops-muted">{data.matchType === "SINGLE" ? "한 명의 후보를 자동 선택했습니다." : "대표 입주민을 직접 선택해 주세요."}</p>
          {data.candidates.map(c=><label key={c.rosterEntryId} className={`flex cursor-pointer items-center gap-3 rounded-xl border p-3 ${selected===c.rosterEntryId ? "border-fixops-primary" : "border-fixops-border"}`}>
            <input type="radio" name={group} value={c.rosterEntryId} checked={selected===c.rosterEntryId} onChange={()=>setSelected(c.rosterEntryId)} />
            <span className="min-w-0"><span className="block break-words text-sm font-semibold">{c.name}</span><span className="block text-xs text-fixops-muted">{c.maskedContact}</span></span>
          </label>)}
        </fieldset>}
        {data.matchType!=="NONE" && <label className="flex gap-2 text-sm"><input type="checkbox" checked={skip} disabled={busy} onChange={e=>setSkip(e.target.checked)}/> 개인정보 없이 발급</label>}
        {candidate && !skip && <section className="grid gap-3 rounded-xl border border-fixops-border p-4">
          <h3 className="text-sm font-semibold">선택 정보 미리보기 (미저장)</h3>
          <Field label="성명" value={candidate.name} readOnly />
          <Field label="연락처 (마스킹)" value={candidate.maskedContact} readOnly />
        </section>}
        <Button variant="secondary" disabled={busy} onClick={()=>setRevision(v=>v+1)}>명부 다시 조회</Button>
      </>}
    </div>
  </Modal>;
}
