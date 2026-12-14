export default function WorkspaceBanner({title,roleLabel,description,children}) {
  return <div className="mb-6 rounded-2xl bg-fixops-sidebar p-6 text-white sm:p-8">
    <p className="text-xs font-semibold tracking-widest text-blue-300">FIXOPS WORKSPACE</p>
    <h2 className="mt-3 break-words text-2xl font-bold">{title}</h2>
    <p className="mt-2 text-sm text-[#b8c9e4]">{roleLabel}</p>
    {description&&<p className="mt-3 text-sm text-[#b8c9e4]">{description}</p>}
    {children}
  </div>;
}
