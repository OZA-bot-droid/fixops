import { LinkButton } from '../../components/ui';
import { Link } from 'react-router-dom';
export default function HomeHeader({signed}) {
 return (<header className="border-b border-fixops-border bg-white"><div className="mx-auto flex max-w-[1280px] flex-wrap items-center justify-between gap-3 px-5 py-4 sm:px-8">
   <Link to="/" className="text-2xl font-bold tracking-tight">✦ FixOps</Link>
   <nav aria-label="홈 메뉴" className="hidden items-center gap-7 text-sm text-fixops-muted md:flex"><a href="#features">주요 기능</a><a href="#start">이용 안내</a><a href="#ai">AI 점검센터</a></nav>
   <div className="flex flex-wrap gap-2">{signed?<LinkButton variant="primary" arrow={false} to="/member">업무 화면</LinkButton>:<><LinkButton variant="secondary" arrow={false} to="/login">로그인</LinkButton><LinkButton variant="primary" arrow={false} to="/signup">시작하기</LinkButton></>}</div>
  </div></header>);
}
