import { Link } from 'react-router-dom';
import Icon from '../../components/ui/Icon';
const entries = [
 ['building-plus','새로운 조직 개설','아파트 또는 공장의 시설관리 조직을 개설합니다.','플랫폼 관리자 승인 필요','/signup?onboarding=organization','조직 개설하기'],
 ['users','기존 조직 참여','관리자에게 받은 초대 코드로 조직에 참여합니다.','조직 관리자 초대 필요','/signup?onboarding=member','초대받은 구성원'],
 ['house','아파트 입주민','관리사무소에서 발급받은 세대 계정을 이용합니다.','별도 회원가입 불필요','/login?account=household','세대 계정 로그인'],
];
const secondary='inline-flex min-h-11 items-center justify-center gap-2 rounded-xl border border-fixops-border px-5 py-3 text-sm font-semibold';
export default function ServiceEntrySection({signed}) {
 return (<section id="start" className="mx-auto max-w-[1280px] scroll-mt-8 px-5 py-16 sm:px-8"><p className="text-xs font-semibold tracking-widest text-fixops-primary">GET STARTED</p><h2 className="mt-3 text-3xl font-bold">FixOps 이용 방법</h2><p className="mt-3 text-fixops-muted">이용 목적에 맞는 방법으로 시작하세요.</p><div className="mt-8 grid gap-4 md:grid-cols-3">{entries.map(([i,t,d,r,url,a])=><article key={t} className="flex flex-col rounded-2xl border border-fixops-border bg-white p-6"><span className="mb-4 grid size-12 place-items-center rounded-xl bg-blue-50 text-fixops-primary"><Icon name={i} size={25}/></span><h3 className="text-xl font-bold">{t}</h3><p className="mt-3 flex-1 text-sm leading-6 text-fixops-muted">{d}</p><p className="mt-4 text-xs font-medium text-fixops-muted">{r}</p><Link to={signed?'/member':url} className={`${secondary} mt-5 text-fixops-primary`}>{signed?'업무 화면':a}<Icon name="arrow-right" size={16}/></Link>{i==='house'&&!signed&&<Link to="/household/activate" className="mt-3 text-center text-sm font-semibold text-fixops-primary">처음 이용 · 세대 계정 활성화</Link>}</article>)}</div>{!signed&&<p className="mt-5 text-sm text-fixops-muted">플랫폼 조직 개설 초대를 받으셨나요? <Link className="font-semibold text-fixops-primary underline" to="/signup?onboarding=invitation">초대 수락 시작</Link></p>}</section>);
}
