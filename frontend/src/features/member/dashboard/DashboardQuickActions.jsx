import {Link} from 'react-router-dom';
import Icon from '../../../components/ui/Icon';
const operational=['/workorder','/booking','/asset','/inventory','/ai'];
const complexRequired=new Set([...operational,'/households/manage','/roster']);
const descriptions={'/workorder':'신고 및 작업 처리 현황','/booking':'방문 예약과 일정 확인','/asset':'설비 및 위치 정보','/inventory':'부품 요청과 재고 관리','/ai':'시설관리 AI 기술지원','/members/manage':'구성원 및 초대 관리','/members/permissions':'업무 및 단지 접근 권한','/households/manage':'세대 계정 발급 및 관리','/roster':'입주자 명부 관리','/complexes/manage':'관리 대상 단지','/audit':'권한 변경 기록'};
export function dashboardActions(visibleNav,ready){return visibleNav.filter(n=>descriptions[n.url]&&(!complexRequired.has(n.url)||ready));}
export default function DashboardQuickActions({actions,household,order=[],includeProfile=true}){
 const rank=url=>{const i=order.indexOf(url);return i<0?order.length:i;};
 const sorted=[...actions].sort((a,b)=>rank(a.url)-rank(b.url));
 return <section className="mb-7"><h2 className="mb-3 text-lg font-bold">빠른 업무 이동</h2><div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">{sorted.map(n=><Link to={n.url} key={n.key??n.url} className="flex items-center gap-3 rounded-xl border border-fixops-border bg-white p-4 hover:border-fixops-primary"><span className="grid size-10 shrink-0 place-items-center rounded-lg bg-blue-50 text-fixops-primary"><Icon name={n.icon}/></span><span className="min-w-0 flex-1"><span className="block font-semibold">{n.name}</span><span className="mt-1 block text-xs text-fixops-muted">{n.description??descriptions[n.url]}</span></span><Icon name="chevron-right" size={16} className="text-fixops-muted"/></Link>)}{includeProfile&&<Link to={household?'/household/profile':'/profile'} className="flex items-center gap-3 rounded-xl border border-fixops-border bg-white p-4 hover:border-fixops-primary"><Icon name="user" className="text-fixops-primary"/>{household?'내 세대 정보':'내 프로필'}</Link>}</div></section>;
}
