const paths = {
  "arrow-right": <path d="M4 12h15m-6-6 6 6-6 6" />,
  "rotate-ccw": <path d="M3 12a9 9 0 1 1 2.6 6.4M3 4v8h8" />,
  building: (
    <>
      <rect x="5" y="3" width="14" height="18" rx="2" />
      <path d="M9 7h1m4 0h1M9 11h1m4 0h1M9 15h1m4 0h1M10 21v-3h4v3" />
    </>
  ),
  house: (
    <>
      <path d="m3 10 9-7 9 7M5 9v12h14V9M10 21v-7h4v7" />
    </>
  ),
  factory: (
    <>
      <path d="M3 21V10l6-4v5l6-4v5h6v9H3ZM7 16h2m3 0h2m3 0h1" />
    </>
  ),
  chevron: <path d="m6 9 6 6 6-6" />,
  check: <path d="m5 12 4 4L19 6" />,
  search: (
    <>
      <circle cx="11" cy="11" r="7" />
      <path d="m16 16 5 5" />
    </>
  ),
  refresh: (
    <>
      <path d="M20 11a8 8 0 1 0-2 6M20 4v7h-7" />
    </>
  ),
  shield: (
    <>
      <path d="M12 22s8-4 8-12V5l-8-3-8 3v5c0 8 8 12 8 12Z" />
      <path d="m9 12 2 2 4-4" />
    </>
  ),
  dashboard: (
    <>
      <rect x="3" y="3" width="7" height="9" rx="1" />
      <rect x="14" y="3" width="7" height="5" rx="1" />
      <rect x="14" y="12" width="7" height="9" rx="1" />
      <rect x="3" y="16" width="7" height="5" rx="1" />
    </>
  ),
  wrench: (
    <path d="M14 6a5 5 0 0 0-6 6L3 17a2 2 0 0 0 3 3l5-5a5 5 0 0 0 6-6l-3 3-3-3 3-3Z" />
  ),
  clipboard: (
    <>
      <rect x="5" y="5" width="14" height="16" rx="2" />
      <rect x="9" y="3" width="6" height="4" rx="1" fill="none" />
      <path d="M9 11h6m-6 4h6m-6 3h4" />
    </>
  ),
  "map-pin": (
    <>
      <path d="M20 10c0 5-8 11-8 11S4 15 4 10a8 8 0 1 1 16 0Z" />
      <circle cx="12" cy="10" r="2.5" />
    </>
  ),
  calendar: (
    <>
      <rect x="3" y="5" width="18" height="16" rx="2" />
      <path d="M7 3v4m10-4v4M3 10h18M12 13v4h3" />
    </>
  ),
  boxes: (
    <>
      <rect x="8" y="3" width="8" height="8" rx="1" />
      <rect x="3" y="13" width="8" height="8" rx="1" />
      <rect x="13" y="13" width="8" height="8" rx="1" />
      <path d="M12 3v3M7 13v3m10-3v3" />
    </>
  ),
  sparkles: (
    <path d="m12 3 2.5 6.5L21 12l-6.5 2.5L12 21l-2.5-6.5L3 12l6.5-2.5L12 3ZM19 2v4m-2-2h4M4 18v4m-2-2h4" />
  ),
  users: (
    <>
      <circle cx="9" cy="8" r="3" />
      <path d="M3 20v-2a6 6 0 0 1 12 0v2M16 5a3 3 0 0 1 0 6m2 3a5 5 0 0 1 3 4v2" />
    </>
  ),
  "user-plus": (
    <>
      <circle cx="9" cy="8" r="3" />
      <path d="M3 20v-2a6 6 0 0 1 12 0v2M19 8v6m-3-3h6" />
    </>
  ),
  "user-check": (
    <>
      <circle cx="9" cy="8" r="3" />
      <path d="M3 20v-2a6 6 0 0 1 12 0v2m1-10 2 2 4-4" />
    </>
  ),
  user: (
    <>
      <circle cx="12" cy="12" r="9" />
      <circle cx="12" cy="9" r="3" />
      <path d="M6 19a6 6 0 0 1 12 0" />
    </>
  ),
  "house-plus": (
    <>
      <path d="m3 10 9-7 9 7M5 9v12h9m-4 0v-7h4m5 0v8m-4-4h8" />
    </>
  ),
  notebook: (
    <>
      <rect x="5" y="3" width="15" height="18" rx="2" />
      <path d="M3 7h4m-4 5h4m-4 5h4m4-10h5m-5 5h5m-5 5h3" />
    </>
  ),
  key: (
    <>
      <circle cx="8" cy="8" r="5" />
      <path d="m12 12 9 9m-5-5 3-3m-1 5 3-3" />
    </>
  ),
  "file-search": (
    <>
      <path d="M13 3H5v18h14v-8M13 3v6h6l-6-6Z" />
      <circle cx="11" cy="15" r="3" />
      <path d="m13 17 3 3" />
    </>
  ),
  "file-clock": (
    <>
      <path d="M13 3H5v18h8M13 3v6h6l-6-6Z" />
      <circle cx="17" cy="16" r="5" />
      <path d="M17 13v3l2 1" />
    </>
  ),
  "clipboard-check": (
    <>
      <rect x="5" y="5" width="14" height="16" rx="2" />
      <rect x="9" y="3" width="6" height="4" rx="1" />
      <path d="m8 14 3 3 5-6" />
    </>
  ),
  settings: (
    <>
      <circle cx="12" cy="12" r="3" />
      <path d="m10 3 4 0 1 3 3 1 3 3v4l-3 1-1 3-3 3h-4l-1-3-3-1-3-3v-4l3-1 1-3 3-3Z" />
    </>
  ),
  logout: (
    <path d="M10 17l5-5-5-5M15 12H3M12 3h7a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-7" />
  ),
  "chevron-right": <path d="m9 18 6-6-6-6" />,
  "chevron-up": <path d="m6 15 6-6 6 6" />,
  menu: <path d="M4 6h16M4 12h16M4 18h16" />,
  close: <path d="m6 6 12 12M18 6 6 18" />,
  "building-plus": (
    <>
      <path d="M4 21V3h13v11M8 7h1m3 0h1M8 11h1m3 0h1M8 15h1m3 6H4m14-6v8m-4-4h8" />
    </>
  ),
  eye: (
    <>
      <path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7-10-7-10-7Z" />
      <circle cx="12" cy="12" r="3" />
    </>
  ),

  "eye-off": (
    <>
      <path d="m3 3 18 18" />
      <path d="M10.6 10.6a2 2 0 0 0 2.8 2.8" />
      <path d="M9.9 5.2A10 10 0 0 1 12 5c6.4 0 10 7 10 7a16 16 0 0 1-2 2.9" />
      <path d="M6.2 6.2C3.5 8.2 2 12 2 12s3.6 7 10 7a10 10 0 0 0 4.2-.9" />
    </>
  ),
};

export default function Icon({ name, size = 20, className = "" }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.7"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      focusable="false"
      className={`shrink-0 ${className}`}
    >
      {paths[name] ?? paths["file-search"]}
    </svg>
  );
}
