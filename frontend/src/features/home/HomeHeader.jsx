import { Link } from 'react-router-dom';
const primary='inline-flex min-h-11 items-center justify-center gap-2 rounded-xl bg-fixops-primary px-5 py-3 text-sm font-semibold text-white! hover:bg-fixops-primary-hover';
const secondary='inline-flex min-h-11 items-center justify-center gap-2 rounded-xl border border-fixops-border px-5 py-3 text-sm font-semibold';
export default function HomeHeader({signed}) {
 return (<header className="border-b border-fixops-border bg-white"><div className="mx-auto flex max-w-[1280px] flex-wrap items-center justify-between gap-3 px-5 py-4 sm:px-8">
   <Link to="/" className="text-2xl font-bold tracking-tight">✦ FixOps</Link>
   <nav aria-label="홈 메뉴" className="hidden items-center gap-7 text-sm text-fixops-muted md:flex"><a href="#features">주요 기능</a><a href="#start">이용 안내</a><a href="#ai">AI 점검센터</a></nav>
   <div className="flex flex-wrap gap-2">{signed?<Link className={primary} to="/member">업무 화면</Link>:<><Link className={secondary} to="/login">로그인</Link><Link className={primary} to="/signup">시작하기</Link></>}</div>
  </div></header>);
}
