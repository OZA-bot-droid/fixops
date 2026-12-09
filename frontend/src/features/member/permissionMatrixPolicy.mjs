export function permissionRows(catalog,permissions){
 const byCode=new Map(permissions.map(p=>[p.code,p])), used=new Set(), rows=[];
 for(const b of catalog.bundles){
  const items=[...new Set(catalog.bundleItems.filter(i=>i.bundle_code===b.code).map(i=>i.permission_code))].map(c=>byCode.get(c)).filter(Boolean);
  if(items.length){rows.push({code:b.code,label:b.display_name,permissions:items});items.forEach(p=>used.add(p.code));}
 }
 const rest=permissions.filter(p=>!used.has(p.code));
 if(rest.length)rows.push({code:"__other",label:"기타 권한",permissions:rest});
 return rows;
}
