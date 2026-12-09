export const nav = [
  { name: "대시보드", url: "/member", icon: "dashboard" },
  {
    name: "작업 관리",
    url: "/workorder",
    icon: "clipboard",
    roles: ["ADMIN", "TECHNICIAN", "USER"],
  },
  {
    name: "설비·위치",
    url: "/asset",
    icon: "map-pin",
    roles: ["ADMIN", "TECHNICIAN"],
  },
  {
    name: "예약 일정",
    url: "/booking",
    icon: "calendar",
    roles: ["ADMIN", "TECHNICIAN", "USER"],
  },
  {
    name: "부품·재고",
    url: "/inventory",
    icon: "boxes",
    roles: ["ADMIN", "TECHNICIAN"],
  },
  {
    name: "AI 점검센터",
    url: "/ai",
    icon: "sparkles",
    roles: ["ADMIN", "TECHNICIAN"],
  },
  {
    name: "서비스 도입 신청",
    url: "/organizations/apply",
    icon: "building-plus",
    onboarding: true,
  },
  {
    name: "조직 가입·초대 수락",
    url: "/organizations/join",
    icon: "user-plus",
    join: true,
  },
  {
    name: "단지 등록·관리",
    url: "/complexes/manage",
    icon: "building",
    buildingManagement: true,
  },
  {
    name: "세대 계정 관리",
    url: "/households/manage",
    icon: "key",
    roles: ["ADMIN"],
    buildingOnly: true,
  },
  {
    name: "입주자 명부",
    url: "/roster",
    icon: "notebook",
    roles: ["ADMIN"],
    buildingOnly: true,
  },
  {
    name: "단지 접근 권한",
    url: "/complexes/access",
    icon: "shield",
    roles: ["ADMIN"],
    buildingOnly: true,
  },
  {
    name: "구성원 관리",
    url: "/members/manage",
    icon: "users",
    roles: ["ADMIN"],
  },
  { name: "권한 관리", url: "/members/permissions", icon: "shield", roles: ["ADMIN"] },
  { name: "감사 로그", url: "/audit", icon: "file-search", roles: ["ADMIN"] },
];
export const navigationGroups = [
  { title: "홈", urls: ["/member"] },
  {
    title: "시설 운영",
    urls: ["/workorder", "/asset", "/booking", "/inventory", "/ai"],
  },
  {
    title: "조직·구성원",
    urls: [
      "/organizations/apply",
      "/organizations/join",
      "/complexes/manage",
      "/members/manage",
      "/members/permissions",
      "/complexes/access",
    ],
  },
  {
    title: "입주자 관리",
    urls: [
      "/households/manage",
      "/roster",
    ],
  },
  { title: "시스템 관리", urls: ["/audit"] },
];
