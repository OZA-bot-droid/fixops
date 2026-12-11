import { createContext, useContext } from "react";
import useAIChatSession from "./hooks/useAIChatSession.js";

const AIChatContext = createContext(null);

// 업무 범위가 변경되면 상위의 key를 통해 세션 전체를 초기화한다.
export default function AIChatProvider({ children }) {
  const session = useAIChatSession();
  return (
    <AIChatContext.Provider value={session}>
      {children}
    </AIChatContext.Provider>
  );
}

export function useAIChat() {
  const session = useContext(AIChatContext);
  if (!session) throw new Error("useAIChat requires AIChatProvider");
  return session;
}
