import {Link} from 'react-router-dom';
import {Alert} from '../../../components/ui';
import Icon from '../../../components/ui/Icon';
import {PageHeader} from '../../../components/layout/AppLayout';
import {isHousehold,householdScope} from '../onboardingPolicy';
import {dashboardPlan,validWorkScope} from './dashboardAccessPolicy.mjs';
import DashboardMetricCard from './DashboardMetricCard';
import DashboardQuickActions,{dashboardActions} from './DashboardQuickActions';
// Shared layout only; each role owns its composition and priorities.
export default function OperationalDashboard({user,scope,visibleNav,title,description,roleLabel,order=[],metricOrder=[],children,reportCta=false}){
 const household=isHousehold(user),role=scope.activeRole,building=scope.activeOrganizationKind==='BUILDING';
 const ready=validWorkScope(user,scope);
 const rank=k=>{const i=metricOrder.indexOf(k);return i<0?metricOrder.length:i;};
 const plan=dashboardPlan(user,scope,visibleNav).sort((a,b)=>rank(a.key)-rank(b.key));
 const context={organizationId:scope.activeOrganizationId,...(building?{complexId:scope.activeComplexId}:{}),...(household?{locationId:Number(householdScope(user)?.locationId)}:{})};
 const actions=dashboardActions(visibleNav,ready);
 const key=JSON.stringify([user.id,scope.activeMembershipId,scope.activeOrganizationId,scope.activeComplexId,scope.activeRole,scope.adminKind,user.occupancyVersion,context.locationId]);
 return <><PageHeader title={title} description={description}/><div className="mb-6 rounded-2xl bg-fixops-sidebar p-6 text-white sm:p-8"><p className="text-xs font-semibold tracking-widest text-blue-300">FIXOPS WORKSPACE</p><h2 className="mt-3 text-2xl font-bold">{scope.activeOrganizationName||'소속 조직'}</h2><p className="mt-2 text-sm text-[#b8c9e4]">{roleLabel}</p>{reportCta&&actions.some(a=>a.url==='/workorder')&&<Link to="/workorder?tab=report" className="mt-5 inline-flex items-center gap-2 rounded-xl bg-fixops-primary px-5 py-3 text-sm font-semibold text-white!">고장 신고 및 처리 현황<Icon name="arrow-right" size={16}/></Link>}</div>
 {!ready&&<div className="mb-6"><Alert>업무 단지 또는 소속 범위를 확인해 주세요. 범위 확인 전에는 관련 데이터를 조회하지 않습니다.</Alert></div>}
 {plan.length>0&&<section className="mb-7" aria-label="업무 현황"><h2 className="mb-3 text-lg font-bold">업무 현황</h2><div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">{plan.map(item=><DashboardMetricCard key={`${key}:${item.key}:${item.status??''}`} item={item} scope={context} role={role}/>)}</div></section>}
 <DashboardQuickActions actions={actions} household={household} order={order}/>{children}</>;
}
