import {Card,LinkButton} from '../../../components/ui';
import Icon from '../../../components/ui/Icon';
import {PageHeader} from '../../../components/layout/AppLayout';
const entries=[['building-plus','조직 개설 관리','개설 신청과 초대 내역을 관리합니다.','/platform/organizations'],['clipboard-check','단지 심사','단지 관리권 신청을 확인합니다.','/platform/complex-managements'],['user','내 계정','프로필과 보안 설정을 확인합니다.','/profile']];
export default function PlatformDashboard(){return <><PageHeader title="플랫폼 운영 현황" description="신규 조직과 단지 관리권 신청을 확인하세요."/><div className="grid gap-4 lg:grid-cols-2">{entries.map(([icon,title,description,to])=><Card key={to} className="grid content-start gap-3 p-6"><Icon name={icon} className="text-fixops-primary" size={28}/><h2 className="text-lg font-semibold">{title}</h2><p className="text-sm text-fixops-muted">{description}</p><div><LinkButton to={to}>{title}</LinkButton></div></Card>)}</div></>;}
