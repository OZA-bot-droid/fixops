import { Card, LinkButton } from '../../components/ui';
import { buttonBase, buttonVariants, buttonSizes } from '../../components/ui/buttonStyles';
import Icon from '../../components/ui/Icon';
import { features } from './FeatureSection';
export default function HeroSection({signed}) {
 return (<section className="relative overflow-hidden bg-fixops-sidebar text-white"><div className="mx-auto grid max-w-[1280px] items-center gap-10 px-5 py-16 sm:px-8 lg:grid-cols-[1fr_1fr] lg:py-24">
    <div className="grid gap-6"><p className="text-xs font-semibold tracking-[.2em] text-blue-300">SMART FACILITY OPERATIONS</p><h1 className="text-4xl font-bold leading-tight tracking-tight sm:text-5xl">시설 운영을 연결하고,<br/>유지보수를 혁신하다.</h1><p className="max-w-lg text-base leading-8 text-[#b8c9e4]">공동주택과 산업시설을 위한 통합 시설관리 플랫폼. 고장 접수부터 작업 배정, 예약, 부품관리, AI 점검까지.</p><div className="flex flex-wrap gap-3"><LinkButton to={signed?'/member':'/signup'} variant="primary" size="lg">{signed?'업무 화면으로':'FixOps 시작하기'}</LinkButton><a href="#features" className={`${buttonBase} ${buttonVariants.plain} ${buttonSizes.lg} border border-white/25 hover:bg-white/10`}>주요 기능 살펴보기</a></div></div>
    <Card className="border-white/15! bg-[#1e2c46]! p-4 sm:p-6"><div className="mb-5 flex items-center justify-between"><span className="text-sm font-semibold">FixOps Workspace</span><span className="text-xs text-blue-200">통합 업무 구성</span></div><div className="grid grid-cols-2 gap-3 sm:grid-cols-3">{features.map(([i,t,d])=><Card key={t} className="rounded-xl! border-transparent! bg-[#23385b]! p-4"><Icon name={i} size={24} className="mb-3 text-blue-300"/><p className="text-sm font-semibold">{t}</p><p className="mt-2 text-xs leading-5 text-[#b8c9e4]">{d}</p></Card>)}</div><div className="mt-4 flex flex-wrap items-center gap-2 text-xs text-[#b8c9e4]"><Icon name="shield" size={18}/> 조직 및 업무 권한에 따른 접근 제어</div></Card>
   </div></section>);
}
