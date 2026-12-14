import Icon from '../../components/ui/Icon';
export const features = [
 ['clipboard','작업 관리','고장 신고, 작업 배정 및 처리 이력'],
 ['map-pin','설비·위치','위치 계층과 설비 정보 관리'],
 ['calendar','예약 일정','방문 예약 및 일정 조율'],
 ['boxes','부품·재고','부품 요청, 사용 및 재고 관리'],
 ['sparkles','AI 점검센터','시설관리 지식과 업무 지원'],
 ['shield','조직별 권한','구성원, 위임 관리자 및 세대 계정 관리'],
];
export default function FeatureSection() {
 return (<section id="features" className="scroll-mt-8 border-y border-fixops-border bg-white"><div className="mx-auto max-w-[1280px] px-5 py-16 sm:px-8"><p className="text-xs font-semibold tracking-widest text-fixops-primary">CORE FEATURES</p><h2 className="mt-3 text-3xl font-bold">하나로 연결되는 시설 운영</h2><div className="mt-8 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">{features.map(([i,t,d])=><article key={t} className="rounded-xl border border-fixops-border p-5"><Icon name={i} size={24} className="text-fixops-primary"/><h3 className="mt-3 font-bold">{t}</h3><p className="mt-2 text-sm text-fixops-muted">{d}</p></article>)}</div><div className="mt-8 grid gap-4 sm:grid-cols-2">{[['building','공동주택','단지·세대·공용시설 관리'],['factory','산업시설','설비·작업지시·부품 관리']].map(([i,t,d])=><div key={t} className="flex items-center gap-4 rounded-xl bg-fixops-background p-5"><Icon name={i} size={32} className="text-fixops-primary"/><div><h3 className="font-bold">{t}</h3><p className="mt-1 text-sm text-fixops-muted">{d}</p></div></div>)}</div></div></section>);
}
