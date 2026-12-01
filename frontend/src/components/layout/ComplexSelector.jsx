import { useOrganization } from "../../features/member/OrganizationProvider";
import ContextSelector from "./ContextSelector";
export default function ComplexSelector() {
  const {
    activeOrganizationKind,
    complexes,
    activeComplexId,
    complexesLoading,
    complexesError,
    selectComplex,
    reloadComplexes,
  } = useOrganization();
  if (activeOrganizationKind !== "BUILDING") return null;
  const options = complexes.map((c) => ({
    value: String(c.id),
    label: c.display_name || c.displayName || `단지 #${c.id}`,
  }));
  if (options.length)
    options.unshift({
      value: "",
      label: "단지 선택",
      description: "관리 단지 선택 해제",
    });
  return (
    <ContextSelector
      label="관리 단지"
      icon="house"
      options={options}
      value={activeComplexId}
      onChange={selectComplex}
      onRefresh={reloadComplexes}
      loading={complexesLoading}
      error={complexesError}
      placeholder={complexes.length ? "단지 선택" : "접근 가능한 단지 없음"}
      emptyMessage="접근 가능한 단지가 없습니다."
    />
  );
}
