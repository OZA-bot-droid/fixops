"""Independent validation and live authorization of booking availability."""
import json
import re
from datetime import date, datetime, timedelta
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError
from fastapi import HTTPException
from langchain_core.tools import tool
from pydantic import Field
from app.core.config import get_settings
from app.integrations.booking_authorization import authorize_booking_availability
from app.integrations.mcp_client import invoke_tool, validate_payload
from app.conversations.access import collect_workorder_dependencies

MAX_ID=2**63-1

def positive(v):
    return type(v) is int and 0<v<=MAX_ID

def instant(v):
    if not isinstance(v,str) or not re.fullmatch(r"[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(?:\.[0-9]{1,9})?(?:Z|\+00:00)",v):
        raise ValueError()
    return datetime.fromisoformat(v.replace("Z","+00:00"))

def validate_booking_result(payload, work_order_id, target_date, organization_id, complex_id):
    try:
        if payload["ok"] is not True or not positive(work_order_id) or not positive(organization_id):
            raise ValueError()
        d,m=payload["data"],payload["meta"]
        if (not positive(d["workOrderId"]) or d["workOrderId"]!=work_order_id or d["date"]!=target_date
            or m["sourceService"]!="workorder" or m["operation"]!="BOOKING_WRITE"
            or m["visibility"]!=("complex" if complex_id is not None else "organization")
            or not positive(m["organizationId"]) or m["organizationId"]!=organization_id
            or m["complexId"]!=complex_id or (complex_id is not None and not positive(m["complexId"]))
            or m["resourceId"]!=str(work_order_id) or m["checkedAt"]!=d["checkedAt"]):
            raise ValueError()
        zone=ZoneInfo(d["timeZone"])
        day=date.fromisoformat(target_date)
        checked=instant(d["checkedAt"])
        duration,interval=d["durationMinutes"],d["slotIntervalMinutes"]
        if not positive(duration) or not positive(interval) or not interval<=duration<=1440 or duration%interval:
            raise ValueError()
        slots,reason=d["slots"],d["unavailableReason"]
        if not isinstance(slots,list) or len(slots)>1440:
            raise ValueError()
        if slots:
            if reason is not None: raise ValueError()
        elif not isinstance(reason,str) or not reason.strip() or len(reason)>200:
            raise ValueError()
        prev=None
        clean=[]
        for s in slots:
            if not isinstance(s,dict) or set(s)!={"startAt","endAt"}: raise ValueError()
            start,end=instant(s["startAt"]),instant(s["endAt"])
            if (start<=checked or start.astimezone(zone).date()!=day or end.astimezone(zone).date()!=day
                or end-start!=timedelta(minutes=duration)
                or (prev is not None and (start<=prev or (start-prev)%timedelta(minutes=interval)!=timedelta(0)))):
                raise ValueError()
            prev=start
            clean.append({"startAt":s["startAt"],"endAt":s["endAt"]})
        # Do not pass arbitrary downstream free text or identifiers to the LLM.
        return {"workOrderId":work_order_id,"date":target_date,"timeZone":d["timeZone"],
                "durationMinutes":duration,"slotIntervalMinutes":interval,"checkedAt":d["checkedAt"],
                "slots":clean,"unavailableReason":None if slots else "예약 가능한 시간 후보가 없습니다."}
    except (ValueError,TypeError,KeyError,AttributeError,OverflowError,ZoneInfoNotFoundError):
        raise HTTPException(503,"Invalid booking MCP result") from None

def create_booking_tools(*,user,complex_id,access_token,sources):
    settings=get_settings()
    if not getattr(settings,"booking_tools_enabled",False) or not settings.mcp_tools_enabled:
        return []
    if user.account_type!="PERSONAL" or user.role not in ("ADMIN","TECHNICIAN"):
        return []
    if not isinstance(access_token,str) or not re.fullmatch(r"[A-Za-z0-9._~+/=-]+",access_token):
        raise HTTPException(401,"Authentication required")
    if not positive(user.member_id) or not positive(user.organization_id) or (complex_id is not None and not positive(complex_id)):
        raise HTTPException(422,"Invalid booking scope")
    key=settings.mcp_service_key
    if not isinstance(key,str) or not re.fullmatch(r"[A-Za-z0-9_+/=-]{43,}",key) or key.startswith("REPLACE_"):
        raise HTTPException(503,"Booking MCP unavailable")
    headers={"Authorization":"Bearer "+access_token,"X-FixOps-MCP-Key":key,"X-Organization-Id":str(user.organization_id)}
    if complex_id is not None: headers["X-Complex-Id"]=str(complex_id)
    @tool("get_available_slots")
    async def get_available_slots(workOrderId:int=Field(gt=0,le=MAX_ID,strict=True),
                                  date:str=Field(pattern=r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))->str:
        """작업지시의 방문 가능 시간 후보를 조회한다. 예약 확정이나 변경은 하지 않는다."""
        if not positive(workOrderId): raise HTTPException(422,"Invalid booking request")
        try:
            if not re.fullmatch(r"[0-9]{4}-[0-9]{2}-[0-9]{2}",date): raise ValueError()
            datetime.fromisoformat(date)
        except (TypeError,ValueError):
            raise HTTPException(422,"Invalid booking date") from None
        scope=dict(user=user,complex_id=complex_id,access_token=access_token,work_order_ids=[workOrderId])
        await authorize_booking_availability(**scope)
        try:
            payload=validate_payload(await invoke_tool("get_available_slots",{"workOrderId":workOrderId,"date":date},headers=headers))
        except (ValueError,TypeError,KeyError):
            raise HTTPException(503,"Invalid booking MCP result") from None
        if payload["ok"] is False:
            code=payload["error"]["code"]
            if code in ("UNAUTHENTICATED","ORG_ACCESS_DENIED","RESOURCE_NOT_FOUND"):
                raise HTTPException(403,"Booking access denied")
            raise HTTPException(422 if code=="INVALID_INPUT" else 503,"Booking lookup unavailable")
        result=validate_booking_result(payload,workOrderId,date,user.organization_id,complex_id)
        await authorize_booking_availability(**scope)
        marker={"kind":"booking_availability_read","work_order_ids":[workOrderId]}
        pending=list(sources)
        if marker not in pending: pending.append(marker)
        try: collect_workorder_dependencies(pending)
        except ValueError: raise HTTPException(503,"Booking dependency limit exceeded") from None
        sources[:]=pending
        return json.dumps(result,ensure_ascii=False)
    return [get_available_slots]
