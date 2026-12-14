import OperationalDashboard from './OperationalDashboard';
import AdminStatisticsPanel from '../AdminStatisticsPanel';
import AdminStatisticsAuditPanel from '../AdminStatisticsAuditPanel';
import {allowsAdminOperation} from '../businessPermissionPolicy.mjs';
import {allowsStatisticsAudit} from '../statisticsAuditPolicy.mjs';
import {validWorkScope} from './dashboardAccessPolicy.mjs';
export default function AdminDashboard(props){
 const {user,scope}=props;
 const stats=validWorkScope(user,scope)&&allowsAdminOperation(scope,'STATISTICS_READ');
 const complexId=scope.activeOrganizationKind==='BUILDING'?scope.activeComplexId:null;
 const key=JSON.stringify([user.id,scope.activeMembershipId,scope.activeOrganizationId,complexId,scope.adminKind]);
 return <OperationalDashboard {...props} title="시설 운영 대시보드" description="허용된 업무 범위에서 시설 운영 현황을 확인하세요." roleLabel={scope.adminKind==='OWNER'?'대표 관리자':'위임 관리자'} order={['/workorder','/booking','/asset','/inventory','/ai','/members/manage','/members/permissions']}>
 {stats&&<AdminStatisticsPanel key={`${key}:stats`} organizationId={scope.activeOrganizationId} complexId={complexId}/>}
 {stats&&allowsStatisticsAudit(scope)&&<AdminStatisticsAuditPanel key={`${key}:audit`} organizationId={scope.activeOrganizationId} complexId={complexId}/>}
 </OperationalDashboard>;
}
