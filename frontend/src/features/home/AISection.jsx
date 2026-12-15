import { Card } from '../../components/ui';
import Icon from '../../components/ui/Icon';
export default function AISection() {
 return (<section id="ai" className="mx-auto max-w-[1280px] scroll-mt-8 px-5 py-16 sm:px-8"><Card className="grid gap-5 bg-blue-50! p-6 sm:p-10 md:grid-cols-2"><div><Icon name="sparkles" size={32} className="text-fixops-info"/><h2 className="mt-3 text-3xl font-bold">AI 점검센터</h2><p className="mt-3 text-sm leading-7 text-fixops-muted">시설관리 지식과 업무 데이터를 연결합니다. 허용된 조직 및 업무 권한 범위에서 AI 지원을 이용할 수 있습니다.</p></div><Card className="p-5"><p className="text-xs font-semibold text-fixops-muted">질문 예시</p><p className="mt-3 font-medium">담당 작업의 현황을 확인하고 점검 방법을 알려줘.</p><p className="mt-4 border-t border-fixops-border pt-3 text-xs text-fixops-muted">예시 문구이며 실제 AI 응답이 아닙니다.</p></Card></Card></section>);
}
