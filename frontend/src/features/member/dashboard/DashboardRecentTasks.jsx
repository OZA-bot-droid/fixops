import {Link} from 'react-router-dom';
import {labels} from '../../workorder/utils/constants';
export default function DashboardRecentTasks({item,rows}){
 if(!['reports','orders','bookings'].includes(item.key)||!rows.length)return null;
 return <ul className="grid gap-2 border-t border-fixops-border pt-3" aria-label="조회 목록 일부">
 {rows.slice(0,3).map((r,i)=>{
  const id=typeof r.id==='number'&&!Number.isSafeInteger(r.id)?'':String(r.id??'');
  const to=/^[1-9]\d*$/.test(id)?(item.key==='bookings'?`/booking?scheduleId=${id}`:`/workorder?tab=${item.key==='reports'?'report':'order'}&id=${id}`):item.path;
  return <li key={id||`row-${i}`} className="flex items-start justify-between gap-2 text-xs"><Link to={to} className="min-w-0 break-all hover:underline">{r.title||r.workOrderTitle||(id?`#${id}`:'상세 조회')}</Link><span className="shrink-0 text-fixops-muted">{labels[r.status]||r.status}</span></li>;
 })}</ul>;
}
