export const names={gateway:'API Gateway',member:'Member Service',asset:'Asset Service',workorder:'WorkOrder Service',inventory:'Inventory Service',ai:'AI Service',mcp:'MCP Server',frontend:'Frontend',postgres:'PostgreSQL',redis:'Redis',rabbitmq:'RabbitMQ',jaeger:'Jaeger','otel-collector':'OTel Collector',monitoring:'Monitoring Service'};
export const business=['gateway','member','asset','workorder','inventory','ai','mcp','frontend'];
export const tones={UP:['정상','bg-emerald-500'],DOWN:['장애','bg-red-500'],WARNING:['경고','bg-amber-500'],SLOW:['성능 저하','bg-amber-400'],SEVERE:['심각한 지연','bg-orange-600'],UNKNOWN:['미확인','bg-slate-300'],REACHABLE:['연결 가능','bg-blue-400']};
export function statusOf(s){if(s?.status==='UP'&&Number.isFinite(s.ms)){if(s.ms>=3000)return 'SEVERE';if(s.ms>=1000)return 'SLOW';}return Object.hasOwn(tones,s?.status)?s.status:'UNKNOWN';}
export function historyOf(s){return Array.isArray(s?.history)&&s.history.length===30?s.history:Array.from({length:30},()=>({status:'UNKNOWN',count:0}));}

// FIXOPS_BUCKET_LABEL
export function formatBucketDuration(minutes, count = 30) {
  if (!Number.isFinite(Number(minutes)) || Number(minutes) <= 0 || !Number.isInteger(count) || count <= 0) return '—';
  const seconds = Math.round(Number(minutes) * 60 / count);
  return [[Math.floor(seconds / 3600), '시간'], [Math.floor(seconds % 3600 / 60), '분'], [seconds % 60, '초']].filter(([v]) => v > 0).map(([v, unit]) => `${v}${unit}`).join(' ') || '0초';
}
