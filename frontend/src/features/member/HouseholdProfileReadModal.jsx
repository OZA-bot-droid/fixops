import { useEffect, useState } from "react";
import api, { unwrap } from "../../api/client";
import { Alert, Button, Field, Modal } from "../../components/ui";
import { explainError } from "../../api/errors";
import { householdId } from "./householdRosterSelection.mjs";
import { parseMaskedProfile } from "./householdMaskedProfile.mjs";

export default function HouseholdProfileReadModal({base,target,onClose}) {
  const [state,setState]=useState({loading:true,error:"",data:null});
  useEffect(()=>{
    const controller=new AbortController();
    async function load(){
      try {
        const id=householdId(target.member_id);
        const version=target.occupancy_version;
        if(typeof version!=="string" && !Number.isSafeInteger(version))throw new Error("INVALID_RESPONSE");
        const raw=unwrap(await api.get(`${base}/${id}/profile`,{params:{occupancyVersion:String(version)},signal:controller.signal}));
        const data=parseMaskedProfile(raw,id,String(version));
        if(!controller.signal.aborted)setState({loading:false,error:"",data});
      }catch(e){if(!controller.signal.aborted)setState({loading:false,error:e?.message==="INVALID_RESPONSE"?"개인정보 응답 형식이 올바르지 않습니다.":explainError(e),data:null});}
    }
    load();return ()=>controller.abort();
  },[base,target]);
  return <Modal open title="세대 개인정보 확인" description={`${target.building_no ?? ""} / ${target.unit_no ?? ""}`} onClose={onClose} footer={<Button variant="secondary" onClick={onClose}>닫기</Button>}>
    <div className="grid gap-3">
      <Alert>개인정보는 마스킹하여 표시하며 조회 이력을 기록합니다. 등록 정보는 본인인증을 의미하지 않습니다.</Alert>
      {state.loading&&<p role="status">조회 중…</p>}
      {state.error&&<Alert tone="error">{state.error}</Alert>}
      {state.data&&<><Field label="등록 방식" readOnly value={({NONE:"미등록",MANUAL:"직접 등록",ROSTER:"명부 등록"})[state.data.profileSource]}/><Field label="성명 (마스킹)" readOnly value={state.data.maskedName??"미등록"}/><Field label="연락처 (마스킹)" readOnly value={state.data.maskedContact??"미등록"}/></>}
    </div>
  </Modal>;
}
