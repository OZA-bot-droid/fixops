import {Card,LinkButton} from '../../../components/ui';
import {PageHeader} from '../../../components/layout/AppLayout';
import {isHousehold,canApplyOrganization,canJoinOrganization} from '../onboardingPolicy';
function Action({title,description,to,label}){return <Card className="grid content-start gap-3 p-6"><h2 className="text-lg font-semibold">{title}</h2><p className="text-sm text-fixops-muted">{description}</p><div><LinkButton to={to}>{label}</LinkButton></div></Card>;}
export default function OnboardingDashboard({user,scope}){
 const household=isHousehold(user),verified=household||user?.emailVerified===true;
 const memberships=Array.isArray(user?.memberships)?user.memberships:[];
 const headline=!verified?'이메일 인증을 완료해 주세요':!memberships.length?'소속 시설을 연결해 주세요':'조직 소속 확인이 필요합니다';
 const description=!verified?'이메일 인증 후 조직 이용을 진행할 수 있습니다.':!memberships.length?'관리자 초대를 수락하거나 조직 개설을 진행하세요. 아파트 입주민은 관리사무소에서 세대 계정을 발급받으세요.':'관리자에게 소속 상태를 확인해 주세요.';
 return <><PageHeader title="대시보드" description="계정 상태와 다음 업무를 확인하세요."/><Card className="mb-6 grid gap-3 p-7"><h2 className="text-xl font-bold">{headline}</h2><p className="text-sm text-fixops-muted">{description}</p>{!verified&&<div><LinkButton to="/email-verification" variant="primary">이메일 인증하기</LinkButton></div>}</Card>
 <div className="mb-6 grid gap-4 sm:grid-cols-3">{[['내 조직 수',memberships.length],['계정 인증',verified?'완료':'미인증'],['현재 조직',scope.activeOrganizationName||'미선택']].map(([label,value])=><Card key={label} className="p-5"><p className="text-sm text-fixops-muted">{label}</p><p className="mt-3 break-all text-xl font-semibold">{value}</p></Card>)}</div>
 <div className="grid gap-4 lg:grid-cols-2">{canJoinOrganization(user)&&<Action title="기존 조직 초대 수락" description="관리자에게 받은 초대 코드로 기존 조직에 연결합니다." to="/organizations/join" label="초대 수락"/>}{canApplyOrganization(user)&&<Action title="새로운 조직 개설" description="신규 조직 개설 신청과 진행 상태를 확인합니다." to="/organizations/apply" label="조직 개설 신청"/>}{!household&&<Action title="내 계정" description="프로필, 연결된 조직과 보안 설정을 확인합니다." to="/profile" label="프로필 보기"/>}</div></>;
}
