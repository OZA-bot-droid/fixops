import {useEffect,useRef,useState} from "react";
import {createPortal} from "react-dom";
import {activationAvailability} from "./adminActivationPolicy.mjs";
export default function AdminInvitationActions({row,lifecycle,lifecycleError,busy,catalogReady,onEdit,onActivate,onRevoke,onCancel}){
 const [position,setPosition]=useState(null),trigger=useRef(null),menu=useRef(null);
 const open=position!==null;
 useEffect(()=>{
  if(!open)return;
  function outside(e){if(!trigger.current?.contains(e.target)&&!menu.current?.contains(e.target))setPosition(null)}
  function close(){setPosition(null)}
  function key(e){if(e.key==="Escape"){close();trigger.current?.focus()}}
  document.addEventListener("pointerdown",outside);document.addEventListener("keydown",key);window.addEventListener("resize",close);window.addEventListener("scroll",close,true);
  return()=>{document.removeEventListener("pointerdown",outside);document.removeEventListener("keydown",key);window.removeEventListener("resize",close);window.removeEventListener("scroll",close,true)};
 },[open]);
 const pending=["INVITED","PENDING_ACTIVATION"].includes(row.status),active=row.status==="ACTIVE",activation=activationAvailability(row,lifecycle,lifecycleError);
 if(!pending&&!active)return null;
 const item=(label,fn,disabled=false,reason="",danger=false)=><button type="button" disabled={disabled} className={`block w-full rounded-md px-3 py-2 text-left text-sm hover:bg-fixops-background disabled:cursor-not-allowed disabled:opacity-60 ${danger?"text-red-600":""}`} onClick={()=>{setPosition(null);fn()}}>{label}{reason&&<span className="block whitespace-normal text-xs text-fixops-muted">{reason}</span>}</button>;
 return <><button ref={trigger} type="button" aria-label={row.email+" 관리 메뉴"} aria-expanded={open} className="flex size-8 shrink-0 items-center justify-center rounded-md text-xl hover:bg-fixops-background" onClick={()=>{if(open){setPosition(null);return}const r=trigger.current.getBoundingClientRect();setPosition({left:Math.max(8,Math.min(r.right-224,window.innerWidth-232)),top:r.bottom+4,above:window.innerHeight-r.bottom<220,anchorTop:r.top})}}>⋮</button>
 {open&&createPortal(<div ref={menu} className="fixed z-[100] w-56 rounded-lg border border-fixops-border bg-white p-1 shadow-lg" style={{left:position.left,...(position.above?{bottom:window.innerHeight-position.anchorTop+4}:{top:position.top})}}>
 {item(active?"활성 권한 변경":"범위·권한 설정",onEdit,busy||!catalogReady||(active&&lifecycle?.enabled!==true))}
 {activation.visible&&item("관리자 활성화",onActivate,busy||!catalogReady||!activation.allowed,activation.reason)}
 {pending&&item("초대 취소",onCancel,busy,"",true)}
 {active&&item("관리자 해제",onRevoke,busy||lifecycle?.enabled!==true,"",true)}
 </div>,document.body)}</>;
}
