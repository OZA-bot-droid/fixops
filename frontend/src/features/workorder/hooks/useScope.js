import { useOrganization } from '../../member/OrganizationProvider';
import { useAuth } from '../../member/AuthProvider';

export function useScope() {
    const o = useOrganization();
    const { user } = useAuth();
    const scope = { organizationId: o.activeOrganizationId, complexId: o.activeOrganizationKind === 'BUILDING' ? o.activeComplexId : null };
    return { scope, role: o.activeRole, actor: user?.id, orgName: o.activeOrganizationName, building: o.activeOrganizationKind === 'BUILDING' };
}
