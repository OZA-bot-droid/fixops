import {Link} from 'react-router-dom';
import {Card,Button} from '../../../components/ui';
import Icon from '../../../components/ui/Icon';
import DashboardRecentTasks from './DashboardRecentTasks';
import {useDashboardData} from './useDashboardData';
export default function DashboardMetricCard({item,scope,role}){
 const state=useDashboardData(item,scope,role);
 return <Card className="grid content-start gap-3 p-5"><div className="flex items-center justify-between gap-2"><span className="text-sm font-medium text-fixops-muted">{item.title}</span><Icon name={item.icon} className="text-fixops-primary"/></div>
 {state.loading?<p role="status" className="text-sm text-fixops-muted">조회 중…</p>:state.error?<div className="flex flex-wrap items-center gap-2"><span role="status" className="text-sm text-fixops-danger">조회 실패</span><Button variant="secondary" onClick={state.retry}>다시 조회</Button></div>:<><p className="text-3xl font-bold tabular-nums">{state.data.totalElements.toLocaleString('ko-KR')}<span className="ml-1 text-sm font-normal text-fixops-muted">건</span></p><DashboardRecentTasks item={item} rows={state.data.content}/></>}
 <Link to={item.path} className="mt-auto inline-flex items-center gap-1 text-xs font-semibold text-fixops-primary">업무 화면 <Icon name="arrow-right" size={14}/></Link></Card>;
}
