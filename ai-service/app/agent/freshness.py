"""최신 업무 데이터 조회가 필요한 질문을 판별하고 필수 Tool의 실행 여부를 검증"""
import json
import re

INVENTORY = frozenset({"search_parts", "get_part_stock", "get_low_stock_parts"})


def required_tool_groups(message: str, history=None) -> list[frozenset[str]]:
    """사용자의 질문과 이전 대화를 분석하여 반드시 실행해야 하는 Tool Group을 반환한다."""
    text = message.lower()

    # 새로운 조회 요청 없이 이전 대화 내용을 참조하는 질문은 허용
    historical = re.search(r"아까|방금|이전|앞서|지난번|previous|earlier", text)
    refresh = re.search(r"현재|지금|최신|다시\s*(?:확인|조회|검색)|실시간|current|latest|refresh", text)
    lookup = re.search(r"조회|검색|확인|알려|몇\s*개|얼마|how many|check", text)
    retrospective = re.search(r"요약|정리|번역|뭐였|얼마였|몇\s*개였|summari[sz]e|translate", text)
    document_summary = bool(re.search(r"pdf|매뉴얼|문서", text) and re.search(r"요약|정리|summari[sz]e", text) and re.search(r"등록|접근\s*가능|전체|모두|각\s*문서", text) and not historical)

    if not document_summary and not refresh and (retrospective or (historical and not lookup)):
        return []

    # 조회 대상이 생략된 짧은 후속 질문은 가장 최근 사용자 메시지를 기준으로 보완
    if not re.search(r"재고|stock|inventory|부품|pdf|매뉴얼|문서", text) and (refresh or lookup):
        if re.search(r"그럼|그러면|해당|그거|그\s*부품|다시|몇\s*개|얼마", text):
            previous = next((turn.content for turn in reversed(history or []) if turn.role == "user"), "")

            if re.search(r"재고|stock|inventory|부품", previous.lower()):
                text += " 재고"
            elif re.search(r"pdf|매뉴얼|문서", previous.lower()):
                text += " 문서 확인"

    groups = []

    # 재고 관련 질문에 필요한 Inventory Tool을 결정
    if re.search(r"재고|stock|inventory|부품\s*목록|등록된\s*부품", text):

        if re.search(r"안전재고\s*미만|low.stock", text):
            groups.append(frozenset({"get_low_stock_parts"}))
        elif re.search(r"안전재고|부족\s*(?:량|수량)", text):
            groups.append(frozenset({"get_part_stock"}))
        else:
            groups.append(frozenset({"search_parts", "get_part_stock"}))

    # 문서 관련 질문에 필요한 RAG Tool을 결정
    if document_summary:
        groups.append(frozenset({"summarize_facility_documents"}))
    elif re.search(r"pdf|매뉴얼|문서", text) and re.search(r"목록|등록된\s*(?:pdf\s*)?문서", text):
        groups.append(frozenset({"list_facility_documents"}))
    elif re.search(r"pdf|매뉴얼|문서", text) and re.search(r"검색|확인|점검|내용|절차", text):
        groups.append(frozenset({"search_facility_manuals"}))
    return groups


def successful_tools(messages) -> set[str]:
    """Tool Message의 상태와 응답 형식을 검증하여 정상 실행된 Tool의 이름을 반환한다."""
    names = set()

    for item in messages:
        # Tool Message가 아니거나 실행에 실패한 메시지는 제외한다.
        if getattr(item, "type", None) != "tool" or getattr(item, "status", None) == "error":
            continue

        name = getattr(item, "name", None)
        content = getattr(item, "content", None)

        # Inventory Tool의 JSON 응답이 정상적인 성공 형식인지 검증
        if name in INVENTORY:
            try:
                payload = json.loads(content)
            except (TypeError, ValueError):
                continue

            if isinstance(payload, dict) and payload.get("ok") is True and payload.get("toolName") == name:
                names.add(name)

        elif name == "search_facility_manuals" and isinstance(content, str) and content.startswith("다음은 검색된 PDF의 참고 자료입니다."):
            names.add(name)

        elif name == "list_facility_documents" and isinstance(content, str):
            if content == "현재 접근 가능한 등록 PDF 문서가 없습니다.":
                names.add(name)
            else:
                try:
                    payload = json.loads(content)
                except (TypeError, ValueError):
                    continue

                if isinstance(payload, dict) and isinstance(payload.get("documents"), list):
                    names.add(name)

    return names
