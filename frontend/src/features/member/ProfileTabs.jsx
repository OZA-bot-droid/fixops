import { useTabMotion } from "../../components/ui/TabTransition";
import { useSearchParams } from "react-router-dom";
import { Card } from "../../components/ui";

const labels = { profile: "기본 정보", organization: "소속 정보", security: "보안 설정", notification: "알림 설정" };

export function useProfileTabs(tabs) {
  const [params, setParams] = useSearchParams();
  const requested = params.get("tab");
  const tab = tabs.includes(requested) ? requested : tabs[0];
  function select(next) {
    setParams(previous => {
      const updated = new URLSearchParams(previous);
      updated.set("tab", next);
      return updated;
    }, { preventScrollReset: true });
  }
  const navigation = <div role="tablist" aria-label="내 프로필 설정" className="mb-6 flex overflow-x-auto border-b border-fixops-border">
    {tabs.map((id, index) => <button key={id} id={`profile-tab-${id}`} type="button" role="tab" aria-selected={tab === id} aria-controls={`profile-panel-${id}`} tabIndex={tab === id ? 0 : -1}
      onClick={() => select(id)}
      onKeyDown={event => {
        const offset = event.key === "ArrowRight" ? 1 : event.key === "ArrowLeft" ? -1 : 0;
        if (!offset && !["Home", "End"].includes(event.key)) return;
        event.preventDefault();
        const next = tabs[event.key === "Home" ? 0 : event.key === "End" ? tabs.length - 1 : (index + offset + tabs.length) % tabs.length];
        select(next);
        document.getElementById(`profile-tab-${next}`)?.focus();
      }}
      className={`shrink-0 whitespace-nowrap border-b-2 px-5 py-3 text-sm font-semibold transition-colors duration-200 ease-out motion-reduce:transition-none focus-visible:outline-2 focus-visible:outline-fixops-primary ${tab === id ? "border-fixops-primary text-fixops-primary" : "border-transparent text-fixops-muted hover:text-fixops-primary"}`}>{labels[id]}</button>)}
  </div>;
  return { tab, tabs, navigation };
}

export function ProfileTabPanel({ tab, active, children }) {
  const motionRef = useTabMotion(active, tab === active);
  return <section ref={motionRef} className="relative min-w-0" id={`profile-panel-${tab}`} role="tabpanel" aria-labelledby={`profile-tab-${tab}`} hidden={tab !== active}>{tab === active ? children : null}</section>;
}

export function ProfileNotificationNotice() {
  return <Card className="grid gap-3 p-7"><h2 className="text-lg font-bold">알림 설정</h2><p className="text-sm text-fixops-muted">알림은 상단 알림 메뉴에서 확인할 수 있습니다. 유형별 수신 설정은 아직 지원되지 않습니다.</p></Card>;
}
