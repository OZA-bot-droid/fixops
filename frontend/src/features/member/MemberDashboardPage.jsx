// FIXOPS_HOME_MODULAR_V3
import {useOutletContext} from 'react-router-dom';
import {useAuth} from './AuthProvider';
import {useOrganization} from './OrganizationProvider';
import {isHousehold} from './onboardingPolicy';
import {dashboardReady} from './dashboard/dashboardAccessPolicy.mjs';
import AdminDashboard from './dashboard/AdminDashboard';
import TechnicianDashboard from './dashboard/TechnicianDashboard';
import HouseholdDashboard from './dashboard/HouseholdDashboard';
import UserDashboard from './dashboard/UserDashboard';
import PlatformDashboard from './dashboard/PlatformDashboard';
import OnboardingDashboard from './dashboard/OnboardingDashboard';
export default function MemberDashboardPage(){
 const {user}=useAuth();const scope=useOrganization();const {visibleNav=[]}=useOutletContext()||{};
 const props={user,scope,visibleNav};
 if(user?.platformAdmin===true)return <PlatformDashboard {...props}/>;
 if(!dashboardReady(user,scope))return <OnboardingDashboard {...props}/>;
 if(isHousehold(user))return <HouseholdDashboard {...props}/>;
 if(scope.activeRole==='ADMIN')return <AdminDashboard {...props}/>;
 if(scope.activeRole==='TECHNICIAN')return <TechnicianDashboard {...props}/>;
 return <UserDashboard {...props}/>;
}
