import { useEffect, useState } from 'react';
import MonitoringPanel from '../../monitoring/MonitoringPanel';
import { Link } from 'react-router-dom';
import { Card, Button } from '../../../components/ui';
import Icon from '../../../components/ui/Icon';
import { PageHeader } from '../../../components/layout/AppLayout';
import api, { unwrap } from '../../../api/client';

const SIZE = 20;
const entries = [
  { key: 'organizations', icon: 'building-plus', title: '승인 대기 조직', url: '/platform/organizations', endpoint: '/platform/organizations/pending', paged: false, name: x => x.name, description: '신규 조직 개설 신청 검토' },
  { key: 'complexes', icon: 'clipboard-check', title: '심사 대기 단지', url: '/platform/complex-managements', endpoint: '/platform/complex-managements/pending', paged: true, name: x => x.display_name, description: '단지 관리권 및 동일 주소 검토' },
  { key: 'invitations', icon: 'user-plus', title: '조직 개설 초대', url: '/platform/organizations', endpoint: '/platform/organizations/onboarding-invitations', paged: true, name: x => x.organization_name, description: '플랫폼 발급 초대 및 수락 상태 확인' },
];
const invitationLabels = { PENDING: '대기', ACCEPTED: '수락', REVOKED: '회수', EXPIRED: '만료' };

function PlatformMetric({ entry, revision }) {
  const [state, setState] = useState({ loading: true });
  const [retry, setRetry] = useState(0);
  const requestKey = `${revision}:${retry}`;
  useEffect(() => {
    const controller = new AbortController();
    setState({ requestKey, loading: true });
    api.get(entry.endpoint, { ...(entry.paged ? { params: { page: 0, size: SIZE } } : {}), signal: controller.signal })
      .then(unwrap)
      .then(rows => {
        if (!Array.isArray(rows) || rows.some(row => !row || typeof row !== 'object') || (entry.paged && rows.length > SIZE)) throw new Error('INVALID_RESPONSE');
        if (!controller.signal.aborted) setState({ requestKey, rows });
      })
      .catch(() => { if (!controller.signal.aborted) setState({ requestKey, error: true }); });
    return () => controller.abort();
  }, [entry, requestKey]);
  const current = state.requestKey === requestKey ? state : { loading: true };
  const rows = current.rows ?? [];
  const invite = entry.key === 'invitations';
  const count = invite ? rows.filter(row => row.status === 'PENDING').length : rows.length;
  const suffix = !invite && entry.paged && rows.length === SIZE ? '+' : '';
  return <Card className="grid content-start gap-3 p-5">
    <div className="flex items-center justify-between gap-2"><h3 className="text-sm font-medium text-fixops-muted">{entry.title}</h3><Icon name={entry.icon} className="text-fixops-primary" /></div>
    {current.loading ? <p role="status" className="text-sm text-fixops-muted">조회 중…</p> : current.error ? <div className="flex flex-wrap items-center gap-2"><span role="status" className="text-sm text-fixops-danger">조회 실패</span><Button variant="secondary" onClick={() => setRetry(v => v + 1)}>다시 조회</Button></div> : <>
      <p className="text-3xl font-bold tabular-nums">{count.toLocaleString('ko-KR')}{suffix}<span className="ml-1 text-sm font-normal text-fixops-muted">건</span></p>
      <p className="text-xs text-fixops-muted">{invite ? `첫 페이지 ${rows.length}건 중 수락 대기` : entry.paged && rows.length === SIZE ? '첫 페이지 20건 확인 · 추가 신청 가능' : '조회된 대기 목록 기준'}</p>
      {rows.length ? <ul className="grid gap-2 border-t border-fixops-border pt-3" aria-label="조회 목록 일부">{rows.slice(0, 3).map((row, i) => <li key={i} className="flex items-start justify-between gap-2 text-xs"><span className="min-w-0 break-all">{entry.name(row) || '신청 정보'}</span><span className="shrink-0 text-fixops-muted">{invite ? invitationLabels[row.status] || row.status || '상태 미확인' : '검토 대기'}</span></li>)}</ul> : <p className="text-xs text-fixops-muted">조회된 항목이 없습니다.</p>}
    </>}
    <Link to={entry.url} className="mt-auto inline-flex items-center gap-1 text-xs font-semibold text-fixops-primary">업무 화면 <Icon name="arrow-right" size={14}/></Link>
  </Card>;
}

function PlatformWorkspace({ user }) {
  const [revision, setRevision] = useState(0);
  const actions = [...entries, { key: 'profile', icon: 'user', title: '내 프로필', url: '/profile', description: '계정 및 보안 설정' }];
  return <>
    <PageHeader title="플랫폼 운영 현황" description="신규 조직과 단지 관리권 신청을 확인하세요." />
    <div className="mb-6 rounded-2xl bg-fixops-sidebar p-6 text-white sm:p-8">
      <p className="text-xs font-semibold tracking-widest text-blue-300">FIXOPS WORKSPACE</p>
      <h2 className="mt-3 text-2xl font-bold">FixOps 플랫폼 운영</h2>
      <p className="mt-2 text-sm text-[#b8c9e4]">플랫폼 관리자{user?.name ? ` · ${user.name}` : ''}</p>
      <p className="mt-3 text-sm text-[#b8c9e4]">조직 개설, 단지 관리권 심사 및 초대 업무를 관리합니다.</p>
    </div>
    <section className="mb-7" aria-label="업무 현황">
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2"><h2 className="text-lg font-bold">업무 현황</h2><Button variant="secondary" onClick={() => setRevision(v => v + 1)}><Icon name="refresh" size={16}/> 전체 현황 새로고침</Button></div>
      <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-3">{entries.map(entry => <PlatformMetric key={entry.key} entry={entry} revision={revision}/>)}</div>
    </section>
    <MonitoringPanel compact />
    <section className="mb-7" aria-label="빠른 업무 이동">
      <h2 className="mb-3 text-lg font-bold">빠른 업무 이동</h2>
      <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">{actions.map(action => <Link key={action.key} to={action.url} className="flex items-center gap-3 rounded-xl border border-fixops-border bg-white p-4 hover:border-fixops-primary"><span className="grid size-10 shrink-0 place-items-center rounded-lg bg-blue-50 text-fixops-primary"><Icon name={action.icon}/></span><span className="min-w-0 flex-1"><span className="block font-semibold">{action.key === 'organizations' ? '조직 개설 관리' : action.key === 'complexes' ? '단지 심사' : action.title}</span><span className="mt-1 block text-xs text-fixops-muted">{action.description}</span></span><Icon name="chevron-right" size={16} className="text-fixops-muted"/></Link>)}</div>
    </section>
    <Card className="grid gap-3 p-5"><div className="flex items-center gap-2"><Icon name="shield" className="text-fixops-primary"/><h2 className="font-semibold">플랫폼 심사 안내</h2></div><p className="text-sm leading-6 text-fixops-muted">공동주택 조직은 단지 관리권 심사를 먼저 완료해야 합니다. 승인, 반려 및 초대 발급은 기존 관리 화면에서 진행하세요.</p></Card>
  </>;
}

export default function PlatformDashboard({ user }) {
  if (user?.platformAdmin !== true) return null;
  return <PlatformWorkspace key={String(user.id)} user={user}/>;
}
