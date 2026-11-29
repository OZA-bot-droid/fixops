import { useState } from 'react';
import { Button, Field } from '../../../components/ui';
import { listMembers } from '../../member/organizationApi';
import { useQuery } from '../hooks/useQuery';
import { sameId } from '../utils/ids';

export function TechnicianField({ scope, value, onChange, disabled }) {
    const [page, setPage] = useState(0);
    const q = useQuery(`${scope.organizationId}:${page}`, s => listMembers(scope.organizationId, page, 20, s));
    const rows = Array.isArray(q.data) ? q.data : [];
    const techs = rows.filter(x => x.role === 'TECHNICIAN');
    return <div className="grid gap-2">
        <Field
            label="기술자 ID"
            type="number"
            min="1"
            step="1"
            required
            value={value}
            disabled={disabled}
            onChange={e => onChange(e.target.value)}
            hint="조직 구성원에서 선택하거나 임시 통합용 실제 회원 ID 입력"/>
        {techs.length > 0 && <Field
                label="조직 기술자 선택"
                as="select"
                value={techs.some(x => sameId(x.member_id, value)) ? value : ''}
                disabled={disabled}
                onChange={e => onChange(e.target.value)}>
            <option value="">기술자 선택</option>
            {techs.map(x => <option value={x.member_id} key={x.member_id}>{x.display_name} (#{x.member_id})</option>)}
        </Field>}
        {!q.loading && !q.error && <div className="flex gap-2">
            <Button variant="secondary" disabled={disabled || page === 0} onClick={() => setPage(p => p - 1)}>이전 구성원</Button>
            <Button variant="secondary" disabled={disabled || rows.length < 20} onClick={() => setPage(p => p + 1)}>다음 구성원</Button>
        </div>}
        {q.error && <p className="text-xs text-fixops-muted">구성원 목록 조회 불가: {q.error}</p>}
        <p className="text-xs text-fixops-muted">단지 접근 권한 및 실제 배정 가능 여부는 서버에서 검증해야 합니다.</p>
    </div>;
}
