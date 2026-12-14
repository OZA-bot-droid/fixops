import {useLayoutEffect,useRef,useState} from "react";
// Only retain an already-mounted dialog on a logical close. Parent unmount stays immediate.
export default function useModalPresence(open) {
  const [retained,setRetained]=useState(Boolean(open));
  const openRef=useRef(Boolean(open));
  useLayoutEffect(()=>{
    openRef.current=Boolean(open);
    if(open){setRetained(true);return;}
    if(!retained)return;
    if(window.matchMedia?.("(prefers-reduced-motion: reduce)").matches){setRetained(false);return;}
    const timer=setTimeout(()=>{if(!openRef.current)setRetained(false);},200);
    return ()=>clearTimeout(timer);
  },[open,retained]);
  function finish(event){if(event.target===event.currentTarget&&event.animationName==="fixops-modal-exit"&&!openRef.current)setRetained(false);}
  return {present:Boolean(open)||retained,state:open?"open":"closing",finish};
}
