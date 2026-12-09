"""Request-scoped Asset tools; independent response verification before LLM use."""
import json
from datetime import datetime
from fastapi import HTTPException
from langchain_core.tools import tool
from pydantic import Field
from app.core.config import get_settings
from app.api.dependencies.authorization import authorize_asset_read
from app.integrations.mcp_client import invoke_tool

def validate_asset_result(name, arguments, payload, organization_id, complex_id):
    def positive(v):
        return type(v) is int and 0 < v <= 2**63-1
    def timestamp(v):
        return isinstance(v,str) and len(v)<=40 and datetime.fromisoformat(v.replace("Z","+00:00")).tzinfo is not None
    def row(r):
        if not isinstance(r,dict) or not all(positive(r.get(k)) for k in ("id","organizationId","locationId","categoryId")):
            raise ValueError()
        if r["organizationId"]!=organization_id or "complexId" not in r or r["complexId"]!=complex_id or (complex_id is not None and not positive(r["complexId"])):
            raise ValueError()
        if r.get("status") not in ("ACTIVE","INACTIVE") or not all(timestamp(r.get(k)) for k in ("createdAt","updatedAt")):
            raise ValueError()
        fields=("id","organizationId","complexId","locationId","categoryId","status","createdAt","updatedAt","name","assetCode","categoryName")
        if not all(isinstance(r.get(k),str) and len(r[k])<=200 for k in ("name","assetCode","categoryName")):
            raise ValueError()
        out={k:r[k] for k in fields}
        if "description" in r:
            if r["description"] is not None and (not isinstance(r["description"],str) or len(r["description"])>200):
                raise ValueError()
            out["description"]=r["description"]
        for k in ("truncated","descriptionTruncated"):
            if k in r:
                if type(r[k]) is not bool: raise ValueError()
                out[k]=r[k]
        return out
    try:
        meta=payload["meta"]
        if payload["ok"] is not True or meta["sourceService"]!="asset" or meta["visibility"]!=("complex" if complex_id is not None else "organization") or not timestamp(meta["checkedAt"]):
            raise ValueError()
        clean={k:meta[k] for k in ("sourceService","visibility","checkedAt")}
        if name=="get_asset_info":
            data=row(payload["data"])
            if data["id"]!=arguments["assetId"] or meta["resourceId"]!=str(data["id"]): raise ValueError()
            clean["resourceId"]=meta["resourceId"]
        elif name=="search_assets":
            rows=payload["data"]["assets"]
            if not isinstance(rows,list) or len(rows)>min(arguments["limit"],50): raise ValueError()
            rows=[row(r) for r in rows]
            ids=[str(r["id"]) for r in rows]
            if len(set(ids))!=len(ids) or meta["resourceIds"]!=ids: raise ValueError()
            data={"assets":rows}
            clean["resourceIds"]=ids
        else: raise ValueError()
        return {"ok":True,"data":data,"meta":clean}
    except (ValueError,KeyError,TypeError,AttributeError,OverflowError):
        raise HTTPException(status_code=503,detail="Invalid Asset MCP result") from None

def create_asset_tools(*,user,complex_id,access_token,sources):
    settings=get_settings()
    if not settings.mcp_tools_enabled or user.account_type!="PERSONAL" or user.role not in ("ADMIN","TECHNICIAN"):
        return []
    if len(settings.mcp_service_key.encode("utf-8"))<43:
        raise HTTPException(status_code=503,detail="Asset MCP auth unavailable")
    headers={"Authorization":f"Bearer {access_token}","X-FixOps-MCP-Key":settings.mcp_service_key,"X-Organization-Id":str(user.organization_id)}
    if complex_id is not None: headers["X-Complex-Id"]=str(complex_id)
    async def invoke(name,args):
        await authorize_asset_read(user=user,complex_id=complex_id,access_token=access_token)
        payload=await invoke_tool(name,args,headers=headers)
        if payload["ok"] is False:
            code=payload["error"]["code"]
            if code in ("UNAUTHENTICATED","ORG_ACCESS_DENIED"):
                raise HTTPException(status_code=403,detail="Asset access denied")
            if code in ("DEPENDENCY_UNAVAILABLE","RATE_LIMITED"):
                raise HTTPException(status_code=503,detail="Asset unavailable")
            return json.dumps({"ok":False,"error":{"code":code,"retryable":payload["error"]["retryable"]}})
        result=validate_asset_result(name,args,payload,user.organization_id,complex_id)
        await authorize_asset_read(user=user,complex_id=complex_id,access_token=access_token)
        marker={"kind":"asset_read"}
        if marker not in sources: sources.append(marker)
        return json.dumps(result,ensure_ascii=False)

    @tool("get_asset_info")
    async def get_asset_info(assetId: int=Field(gt=0,strict=True)) -> str:
        """현재 조직 및 단지에서 설비 ID로 정보를 조회한다."""
        return await invoke("get_asset_info",{"assetId":assetId})

    @tool("search_assets")
    async def search_assets(query: str=Field(min_length=1,max_length=100),limit: int=Field(default=10,ge=1,le=50,strict=True)) -> str:
        """현재 조직 및 단지에서 설비명 또는 코드로 검색한다."""
        return await invoke("search_assets",{"query":query,"limit":limit})
    return [get_asset_info,search_assets]
