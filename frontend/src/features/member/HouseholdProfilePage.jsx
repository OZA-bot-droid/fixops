import { useProfileTabs, ProfileTabPanel, ProfileNotificationNotice } from "./ProfileTabs";
import { useEffect, useState } from "react";
import { Navigate } from "react-router-dom";
import { useAuth } from "./AuthProvider";
import { householdScope } from "./onboardingPolicy";
import { myResidentUnits } from "./complexApi";
import { Alert, Button, Card } from "../../components/ui";
import { PageHeader } from "../../components/layout/AppLayout";

export default function HouseholdProfilePage(){
  const {user,signOut,signingOut}=useAuth();
  const scope=householdScope(user);
  if(!scope)return <Navigate to="/member" replace/>;
  return <HouseholdInfo key={JSON.stringify([user.id,user.occupancyVersion,scope.organizationId,scope.complexId,scope.locationId])} user={user} scope={scope} signOut={signOut} signingOut={signingOut}/>;
}
function HouseholdInfo({user,scope,signOut,signingOut}){
  const {organizationId,complexId,locationId}=scope;
  const {tab,navigation}=useProfileTabs(["profile","organization","security","notification"]);
  const [revision,setRevision]=useState(0);
  const [state,setState]=useState({loading:true,unit:null,error:""});
  useEffect(()=>{
    const controller=new AbortController();
    setState({loading:true,unit:null,error:""});
    myResidentUnits(organizationId,complexId,controller.signal).then(rows=>{
      if(controller.signal.aborted)return;
      if(!Array.isArray(rows)||rows.length!==1||String(rows[0].location_id)!==String(locationId))throw new Error("INVALID_SCOPE");
      setState({loading:false,unit:rows[0],error:""});
    }).catch(()=>{
      if(!controller.signal.aborted)setState({loading:false,unit:null,error:"현재 입주 정보를 확인할 수 없습니다."});
    });
    return ()=>controller.abort();
  },[organizationId,complexId,locationId,revision]);
  const fields=[
    ["소속 조직",user.memberships[0].organizationName || "조직 #"+organizationId],
    ["소속 단지",scope.complexName || "단지 #"+complexId],
    ["동",state.unit?.building_no],
    ["호수",state.unit?.unit_no],
    ["입주 상태","입주 중"],
  ];
  return <>
    <PageHeader title="내 프로필" description="현재 활성 입주에 연결된 세대 계정 정보를 확인합니다."/>
    {navigation}
    <ProfileTabPanel tab="profile" active={tab}><Card className="grid gap-4 p-6"><h2 className="font-bold">기본 정보</h2><dl><dt className="text-sm text-fixops-muted">로그인 ID</dt><dd className="mt-1 break-words font-medium">{user.loginId??"미등록"}</dd></dl><Alert>계정 정보 수정은 관리사무소에 요청해 주세요.</Alert></Card></ProfileTabPanel>
    <ProfileTabPanel tab="organization" active={tab}><Card className="grid gap-5 p-6">
      <div className="flex flex-wrap items-center justify-between gap-3"><h2 className="font-bold">세대 기본 정보</h2><Button variant="secondary" disabled={state.loading} onClick={()=>setRevision(v=>v+1)}>다시 조회</Button></div>
      {state.loading?<p role="status">입주 정보 확인 중…</p>:state.error?<Alert tone="error">{state.error}</Alert>:<dl className="grid gap-4 sm:grid-cols-2">{fields.map(([label,value])=><div key={label}><dt className="text-sm text-fixops-muted">{label}</dt><dd className="mt-1 break-words font-medium">{value??"미등록"}</dd></div>)}</dl>}
      <Alert>세대 정보 수정, 비밀번호 재설정 및 계정 관련 문의는 관리사무소에 요청해 주세요.</Alert>
    </Card></ProfileTabPanel>
    <ProfileTabPanel tab="security" active={tab}><Card className="mt-5 grid gap-4 p-6"><h2 className="font-bold">계정 보안</h2><p className="text-sm text-fixops-muted">현재 기기의 로그인 세션을 종료할 수 있습니다.</p><div><Button variant="secondary" disabled={signingOut} onClick={()=>signOut().catch(()=>{})}>로그아웃</Button></div></Card></ProfileTabPanel>
    <ProfileTabPanel tab="notification" active={tab}><ProfileNotificationNotice /></ProfileTabPanel>
  </>;
}
