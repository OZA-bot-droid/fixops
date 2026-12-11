import { PageHeader } from "../../components/layout/AppLayout.jsx";

// 실제 채팅은 공통 레이아웃에서 유지하고 이 경로는 전체 화면 제목을 표시한다.
export default function AIChatPage() {
  return (
    <PageHeader
      title="AI 점검·채팅센터"
      description="설비 매뉴얼과 과거 점검 이력을 기반으로 AI가 답합니다."
    />
  );
}
