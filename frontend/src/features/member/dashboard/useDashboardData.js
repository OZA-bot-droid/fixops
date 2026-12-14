import {useEffect,useState} from 'react';
import {reports} from '../../workorder/api/reportApi';
import {orders} from '../../workorder/api/workOrderApi';
import {bookings} from '../../workorder/api/bookingApi';
import {get} from '../../workorder/api/http';
import {assertListScope} from '../../workorder/utils/queryScope';
import {validatePage} from './dashboardAccessPolicy.mjs';
export async function loadMetric(item,scope,role,signal){
 const params={...scope,page:0,size:5,...(item.status?{status:item.status}:{})};
 let data;
 switch(item.key){
 case 'reports':data=assertListScope(await reports.list(item.mine,params,signal),params);break;
 case 'orders':data=assertListScope(await orders.list(item.mine,params,signal),params);break;
 case 'bookings':data=assertListScope(await bookings.list(role,{...params,sort:'startAt,asc'},signal),params);break;
 case 'parts':data=await get('/inventory/parts',{...params,status:'ACTIVE',lowStockOnly:true,sort:'sku,asc'},signal);break;
 case 'requests':data=await get('/inventory/part-requests',params,signal);break;
 default:throw Error('UNKNOWN_METRIC');
 }
 return validatePage(data);
}
export function useDashboardData(item,scope,role){
 const [state,setState]=useState({loading:true}),[revision,setRevision]=useState(0);
 const scopeKey=JSON.stringify(scope);
 const requestKey=JSON.stringify([scopeKey,role,item.key,item.status,item.mine,revision]);
 useEffect(()=>{
  const c=new AbortController();
  setState({requestKey,loading:true});
  loadMetric(item,scope,role,c.signal).then(data=>{if(!c.signal.aborted)setState({requestKey,data});}).catch(()=>{if(!c.signal.aborted)setState({requestKey,error:true});});
  return()=>c.abort();
 },[requestKey]);
 return {...(state.requestKey===requestKey?state:{loading:true}),retry:()=>setRevision(v=>v+1)};
}
